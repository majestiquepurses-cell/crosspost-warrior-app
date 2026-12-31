package com.example.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

enum class DownloadStorageTarget(val label: String, val subtitle: String) {
    APP_LOCAL(
        label = "App Local Storage",
        subtitle = "Private app Movies folder (no broad permissions required)"
    ),
    AUTHORIZED_FOLDER(
        label = "Authorized Folder",
        subtitle = "Save to a folder you pick using Android's system picker"
    )
}

enum class DownloadPhase(val label: String) {
    IDLE("Ready"),
    VALIDATING("Validating"),
    VALIDATED("Validated"),
    DOWNLOADING("Downloading"),
    VERIFYING("Verifying"),
    SAVING("Saving"),
    COMPLETED("Verified & Added"),
    CANCELLED("Cancelled"),
    FAILED("Failed")
}

data class LinkValidationResult(
    val valid: Boolean,
    val originalUrl: String,
    val finalUrl: String? = null,
    val filename: String = "",
    val mimeType: String? = null,
    val contentLengthBytes: Long = -1L,
    val supportsResume: Boolean = false,
    val redirectCount: Int = 0,
    val availableStorageBytes: Long = 0L,
    val hasPartialResumeFile: Boolean = false,
    val partialBytesOnDisk: Long = 0L,
    val duplicateByUrlTitle: String? = null,
    val warning: String? = null,
    val error: String? = null
)

data class DownloadVerificationSteps(
    val fileExists: Boolean = false,
    val mediaInspected: Boolean = false,
    val thumbnailGenerated: Boolean = false,
    val metadataSaved: Boolean = false,
    val addedToLibrary: Boolean = false
)

data class LinkDownloadState(
    val phase: DownloadPhase = DownloadPhase.IDLE,
    val validation: LinkValidationResult? = null,
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val statusMessage: String = "Paste a direct HTTPS video URL to begin.",
    val errorMessage: String? = null,
    val storageTarget: DownloadStorageTarget = DownloadStorageTarget.APP_LOCAL,
    val authorizedFolderLabel: String? = null,
    val verification: DownloadVerificationSteps = DownloadVerificationSteps(),
    val completedVideo: VideoRecord? = null,
    val duplicateHashDetected: Boolean = false,
    val canRetry: Boolean = false,
    val resumedFromBytes: Long = 0L
)

data class VerifiedDownloadOutcome(
    val inspected: InspectedVideo,
    val verifiedMimeType: String,
    val savedDisplayLocation: String,
    val resumedFromBytes: Long,
    val finalSourceUrl: String
)

/**
 * Secure, streaming HTTPS direct-video downloader with:
 * - Zero credential exposure (isolated OkHttpClient with no auth headers/cookies)
 * - DNS-rebinding protection via single-shot pinned Dns resolution
 * - Manual redirect validation (HTTPS-only, public IPs only, max 5 hops)
 * - MIME & container magic-byte verification (rejects HTML/JSON/executables)
 * - Size caps, StatFs storage checks, speed/ETA telemetry, cancellation
 * - Interrupted download recovery via HTTP Range / .part files
 * - Canonical path confinement & zero-permission app-scoped / SAF folder saving
 */
class VideoLinkDownloader(private val appContext: Context) {

    companion object {
        const val MAX_REDIRECTS = 5
        const val DEFAULT_MAX_FILE_SIZE_BYTES = 500L * 1024L * 1024L // 500 MB default cap
        const val STORAGE_HEADROOM_BYTES = 32L * 1024L * 1024L // 32 MB free buffer
        private const val BUFFER_BYTES = 32 * 1024
        private const val PROGRESS_UPDATE_INTERVAL_MS = 180L
        private const val USER_AGENT = "CrosspostWarrior-Android/1.0"
    }

    private val activeCallRef = AtomicReference<Call?>(null)

    /**
     * Pinned DNS prevents DNS-rebinding TOCTOU: every address returned to OkHttp's
     * socket connector is checked right when the connection is made.
     */
    private val safePinnedDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            return SafeUrlValidator.resolveAndValidateAddresses(hostname).getOrElse { err ->
                throw UnknownHostException(err.message ?: "Blocked hostname '$hostname'.")
            }
        }
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(safePinnedDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun cancelActiveDownload() {
        activeCallRef.getAndSet(null)?.cancel()
    }

    fun getDownloadsDirectory(): File {
        val base = appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: appContext.filesDir
        val dir = File(base, "downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getAvailableStorageBytes(target: DownloadStorageTarget = DownloadStorageTarget.APP_LOCAL): Long {
        return try {
            val dir = if (target == DownloadStorageTarget.APP_LOCAL) getDownloadsDirectory() else appContext.filesDir
            StatFs(dir.absolutePath).availableBytes
        } catch (_: Exception) {
            0L
        }
    }

    private fun confinedFile(baseDir: File, filename: String): File {
        val safeName = filename
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("""[^A-Za-z0-9._ -]"""), "_")
            .trim()
            .trim('.')
            .ifBlank { "video_${System.currentTimeMillis()}.mp4" }
        val target = File(baseDir, safeName)
        val baseCanonical = baseDir.canonicalPath
        val targetCanonical = target.canonicalPath
        if (!targetCanonical.startsWith(baseCanonical + File.separator)) {
            throw SecurityException("Resolved download path escaped authorized storage directory.")
        }
        return target
    }

    private fun partFileForUrl(url: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return confinedFile(getDownloadsDirectory(), "dl_${hash}.part")
    }

    suspend fun validateLink(
        rawUrl: String,
        maxFileSizeBytes: Long = DEFAULT_MAX_FILE_SIZE_BYTES,
        existingVideos: List<VideoRecord> = emptyList()
    ): LinkValidationResult = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        val syntax = SafeUrlValidator.validateSyntax(trimmed)
        if (!syntax.valid) {
            return@withContext LinkValidationResult(false, trimmed, error = syntax.error)
        }

        val protectedErr = SafeUrlValidator.checkUnsupportedProtectedSource(trimmed)
        if (protectedErr != null) {
            return@withContext LinkValidationResult(false, trimmed, error = protectedErr)
        }

        val dnsCheck = SafeUrlValidator.validateWithDns(syntax.sanitizedUrl!!)
        if (!dnsCheck.valid) {
            return@withContext LinkValidationResult(false, trimmed, error = dnsCheck.error)
        }

        try {
            val probe = executeWithValidatedRedirects(
                startUrl = dnsCheck.sanitizedUrl!!,
                method = "HEAD",
                rangeHeader = null
            )
            var response = probe.response
            var finalUrl = probe.finalUrl
            var redirectCount = probe.redirectCount

            // Some authorized CDNs/cloud links reject HEAD (403/405/501) — retry with 1-byte ranged GET
            if (response.code == 405 || response.code == 501 || response.code == 400) {
                response.close()
                val fallback = executeWithValidatedRedirects(
                    startUrl = finalUrl,
                    method = "GET",
                    rangeHeader = "bytes=0-0"
                )
                response = fallback.response
                finalUrl = fallback.finalUrl
                redirectCount += fallback.redirectCount
            }

            response.use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return@withContext LinkValidationResult(
                        valid = false,
                        originalUrl = trimmed,
                        finalUrl = finalUrl,
                        redirectCount = redirectCount,
                        error = "Access denied (HTTP ${resp.code}). This link may require authorization or has expired. Crosspost Warrior does not bypass authentication."
                    )
                }
                if (resp.code == 404) {
                    return@withContext LinkValidationResult(
                        valid = false,
                        originalUrl = trimmed,
                        finalUrl = finalUrl,
                        redirectCount = redirectCount,
                        error = "File not found at this link (HTTP 404)."
                    )
                }
                if (!resp.isSuccessful && resp.code != 206) {
                    return@withContext LinkValidationResult(
                        valid = false,
                        originalUrl = trimmed,
                        finalUrl = finalUrl,
                        redirectCount = redirectCount,
                        error = "Server returned HTTP ${resp.code} ${resp.message}."
                    )
                }

                val rawContentType = resp.header("Content-Type")
                val normalizedMime = rawContentType?.substringBefore(';')?.trim()?.lowercase()
                val contentDisposition = resp.header("Content-Disposition")
                val headerFilename = parseContentDispositionFilename(contentDisposition)
                    ?: finalUrl.substringAfterLast('/').substringBefore('?').takeIf { it.isNotBlank() }

                val mimeOk = SafeUrlValidator.isAllowedMimeType(normalizedMime)
                val octetWithVideoExt = (normalizedMime == "application/octet-stream" || normalizedMime == "binary/octet-stream" || normalizedMime.isNullOrBlank()) &&
                    SafeUrlValidator.hasAllowedVideoExtension(headerFilename ?: finalUrl)

                if (!mimeOk && !octetWithVideoExt) {
                    return@withContext LinkValidationResult(
                        valid = false,
                        originalUrl = trimmed,
                        finalUrl = finalUrl,
                        mimeType = normalizedMime,
                        redirectCount = redirectCount,
                        error = "Unsupported file type (${normalizedMime ?: "unknown"}). Only direct video files (MP4, WebM, MOV, MKV, 3GP) are accepted."
                    )
                }

                val contentLength = extractTotalLength(resp)
                if (contentLength > maxFileSizeBytes) {
                    return@withContext LinkValidationResult(
                        valid = false,
                        originalUrl = trimmed,
                        finalUrl = finalUrl,
                        mimeType = normalizedMime,
                        contentLengthBytes = contentLength,
                        redirectCount = redirectCount,
                        error = "File size (${formatFileSize(contentLength)}) exceeds your configured limit (${formatFileSize(maxFileSizeBytes)})."
                    )
                }

                val freeSpace = getAvailableStorageBytes(DownloadStorageTarget.APP_LOCAL)
                if (contentLength > 0 && freeSpace > 0 && freeSpace < contentLength + STORAGE_HEADROOM_BYTES) {
                    return@withContext LinkValidationResult(
                        valid = false,
                        originalUrl = trimmed,
                        finalUrl = finalUrl,
                        mimeType = normalizedMime,
                        contentLengthBytes = contentLength,
                        availableStorageBytes = freeSpace,
                        redirectCount = redirectCount,
                        error = "Not enough device storage. Need ${formatFileSize(contentLength + STORAGE_HEADROOM_BYTES)} free, available ${formatFileSize(freeSpace)}."
                    )
                }

                val acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true || resp.code == 206
                val resolvedExt = SafeUrlValidator.extensionForMime(normalizedMime)
                val cleanFilename = SafeUrlValidator.sanitizeFilename(headerFilename, resolvedExt)
                val partFile = partFileForUrl(finalUrl)
                val partialBytes = if (partFile.exists()) partFile.length() else 0L
                val urlDuplicate = existingVideos.firstOrNull {
                    it.sourceUrl.equals(trimmed, ignoreCase = true) || it.sourceUrl.equals(finalUrl, ignoreCase = true)
                }?.title

                val warning = when {
                    urlDuplicate != null -> "Already in Library as '$urlDuplicate'. Downloading again will create a duplicate unless cancelled."
                    octetWithVideoExt -> "Server returned generic binary type; file signature will be verified during download."
                    contentLength <= 0L -> "Server did not report total file size; size cap (${formatFileSize(maxFileSizeBytes)}) will still be enforced."
                    else -> null
                }

                LinkValidationResult(
                    valid = true,
                    originalUrl = trimmed,
                    finalUrl = finalUrl,
                    filename = cleanFilename,
                    mimeType = if (mimeOk) normalizedMime else "video/$resolvedExt",
                    contentLengthBytes = contentLength,
                    supportsResume = acceptRanges,
                    redirectCount = redirectCount,
                    availableStorageBytes = freeSpace,
                    hasPartialResumeFile = partialBytes > 0L && acceptRanges,
                    partialBytesOnDisk = partialBytes,
                    duplicateByUrlTitle = urlDuplicate,
                    warning = warning
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LinkValidationResult(
                valid = false,
                originalUrl = trimmed,
                error = friendlyError(e)
            )
        }
    }

    /**
     * Streams, verifies, inspects, thumbnails, and persists a video from a validated HTTPS link.
     * Throws / returns Result.failure if ANY verification step fails.
     */
    suspend fun downloadAndVerifyVideo(
        validation: LinkValidationResult,
        maxFileSizeBytes: Long = DEFAULT_MAX_FILE_SIZE_BYTES,
        storageTarget: DownloadStorageTarget,
        authorizedTreeUri: Uri? = null,
        onProgress: (DownloadPhase, Long, Long, Long, Long?, String) -> Unit,
        onStepUpdate: (DownloadVerificationSteps) -> Unit
    ): Result<VerifiedDownloadOutcome> = withContext(Dispatchers.IO) {
        val startUrl = validation.finalUrl ?: validation.originalUrl
        val syntax = SafeUrlValidator.validateSyntax(startUrl)
        if (!syntax.valid) return@withContext Result.failure(SecurityException(syntax.error))
        val protectedErr = SafeUrlValidator.checkUnsupportedProtectedSource(startUrl)
        if (protectedErr != null) return@withContext Result.failure(IllegalArgumentException(protectedErr))

        if (storageTarget == DownloadStorageTarget.AUTHORIZED_FOLDER && authorizedTreeUri == null) {
            return@withContext Result.failure(IllegalStateException("Choose an authorized folder first, or switch back to App Local Storage."))
        }

        val downloadsDir = getDownloadsDirectory()
        val partFile = partFileForUrl(startUrl)
        var resumedFrom = 0L

        if (partFile.exists()) {
            if (validation.supportsResume && partFile.length() > 0L &&
                (validation.contentLengthBytes <= 0L || partFile.length() < validation.contentLengthBytes)
            ) {
                resumedFrom = partFile.length()
            } else if (validation.contentLengthBytes > 0L && partFile.length() >= validation.contentLengthBytes) {
                // Previous download may already be complete in .part — restart cleanly to guarantee integrity
                partFile.delete()
                resumedFrom = 0L
            } else {
                partFile.delete()
                resumedFrom = 0L
            }
        }

        try {
            val rangeHeader = if (resumedFrom > 0L) "bytes=$resumedFrom-" else null
            onProgress(
                DownloadPhase.DOWNLOADING,
                resumedFrom,
                validation.contentLengthBytes,
                0L,
                null,
                if (resumedFrom > 0L) "Resuming from ${formatFileSize(resumedFrom)}..." else "Connecting securely..."
            )

            val result = executeWithValidatedRedirects(
                startUrl = startUrl,
                method = "GET",
                rangeHeader = rangeHeader
            )
            val finalUrl = result.finalUrl
            result.response.use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    return@withContext Result.failure(SecurityException("Authorization required (HTTP ${resp.code}). Cannot bypass protected links."))
                }
                if (resp.code == 416 && resumedFrom > 0L) {
                    partFile.delete()
                    return@withContext Result.failure(IllegalStateException("Saved partial file was out of range and has been cleared. Tap Retry to download from start."))
                }
                if (!resp.isSuccessful && resp.code != 206) {
                    return@withContext Result.failure(IllegalStateException("Download failed with HTTP ${resp.code} ${resp.message}."))
                }

                // If server ignored Range and sent 200 OK, overwrite from byte 0
                val appending = resp.code == 206 && resumedFrom > 0L
                if (!appending) {
                    resumedFrom = 0L
                }

                val rawContentType = resp.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
                val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Empty response body from server."))
                val expectedTotal = if (appending) {
                    extractTotalLength(resp).takeIf { it > 0L } ?: validation.contentLengthBytes
                } else {
                    body.contentLength().takeIf { it > 0L } ?: validation.contentLengthBytes
                }

                if (expectedTotal > maxFileSizeBytes) {
                    return@withContext Result.failure(IllegalStateException("File exceeds maximum allowed size (${formatFileSize(maxFileSizeBytes)})."))
                }

                val freeSpace = getAvailableStorageBytes(DownloadStorageTarget.APP_LOCAL)
                val remainingNeeded = if (expectedTotal > 0L) (expectedTotal - resumedFrom).coerceAtLeast(0L) else 0L
                if (remainingNeeded > 0L && freeSpace > 0L && freeSpace < remainingNeeded + STORAGE_HEADROOM_BYTES) {
                    return@withContext Result.failure(
                        IllegalStateException("Insufficient storage. Need ${formatFileSize(remainingNeeded + STORAGE_HEADROOM_BYTES)} free.")
                    )
                }

                val inputStream = body.byteStream()
                var bytesWritten = resumedFrom
                val buffer = ByteArray(BUFFER_BYTES)
                val startTimeMs = System.currentTimeMillis()
                var lastReportMs = startTimeMs
                var sessionBytes = 0L
                var headerChecked = appending

                FileOutputStream(partFile, appending).use { out ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = inputStream.read(buffer)
                        if (read == -1) break

                        if (!headerChecked && bytesWritten == 0L && read > 0) {
                            // Verify container signature on the very first chunk
                            val probeBytes = buffer.copyOf(minOf(read, 64))
                            val detected = SafeUrlValidator.detectVideoMagicBytes(probeBytes, probeBytes.size)
                            val mimeAllowed = SafeUrlValidator.isAllowedMimeType(rawContentType)
                            if (detected == null && (!mimeAllowed || looksLikeTextPayload(probeBytes))) {
                                out.close()
                                partFile.delete()
                                return@withContext Result.failure(
                                    IllegalStateException("Downloaded data is not a valid video file (blocked non-video or login page payload).")
                                )
                            }
                            headerChecked = true
                        }

                        bytesWritten += read
                        sessionBytes += read

                        if (bytesWritten > maxFileSizeBytes) {
                            out.close()
                            partFile.delete()
                            return@withContext Result.failure(
                                IllegalStateException("Download aborted: stream exceeded size limit (${formatFileSize(maxFileSizeBytes)}).")
                            )
                        }

                        out.write(buffer, 0, read)

                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= PROGRESS_UPDATE_INTERVAL_MS) {
                            val elapsedSec = ((now - startTimeMs) / 1000.0).coerceAtLeast(0.1)
                            val speed = (sessionBytes / elapsedSec).toLong()
                            val eta = if (expectedTotal > 0L && speed > 0L) {
                                ((expectedTotal - bytesWritten).coerceAtLeast(0L) / speed)
                            } else null
                            onProgress(
                                DownloadPhase.DOWNLOADING,
                                bytesWritten,
                                expectedTotal,
                                speed,
                                eta,
                                if (appending) "Resuming download..." else "Downloading securely..."
                            )
                            lastReportMs = now
                        }
                    }
                    out.flush()
                }

                // Step 1: Verify file exists, non-empty, and size matches expected Content-Length
                onProgress(DownloadPhase.VERIFYING, bytesWritten, expectedTotal, 0L, 0L, "Verifying downloaded video file...")
                if (!partFile.exists() || partFile.length() == 0L) {
                    return@withContext Result.failure(IllegalStateException("Downloaded file is missing or empty."))
                }
                if (expectedTotal > 0L && partFile.length() != expectedTotal) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Incomplete download (${formatFileSize(partFile.length())} of ${formatFileSize(expectedTotal)}). Tap Retry to resume."
                        )
                    )
                }

                // Verify container magic bytes on disk
                val diskHeader = ByteArray(64)
                val headerRead = FileInputStream(partFile).use { it.read(diskHeader) }
                val magicMime = SafeUrlValidator.detectVideoMagicBytes(diskHeader, headerRead)
                if (magicMime == null) {
                    partFile.delete()
                    return@withContext Result.failure(
                        IllegalStateException("Verification failed: file header does not match a supported video format (MP4, WebM, MOV, MKV, 3GP).")
                    )
                }

                var steps = DownloadVerificationSteps(fileExists = true)
                onStepUpdate(steps)

                // Step 2 & 3: Inspect media information and generate thumbnail
                val finalExt = SafeUrlValidator.extensionForMime(magicMime)
                val cleanFilename = uniqueFilename(downloadsDir, SafeUrlValidator.sanitizeFilename(validation.filename, finalExt))
                val tempInspected = MediaInspector.inspectFile(
                    context = appContext,
                    file = partFile,
                    localUriString = Uri.fromFile(partFile).toString(),
                    mimeHint = magicMime,
                    displayFilename = cleanFilename
                )

                if (tempInspected.durationMs <= 0L && tempInspected.width <= 0L && tempInspected.height <= 0L) {
                    partFile.delete()
                    return@withContext Result.failure(
                        IllegalStateException("Verification failed: Android could not decode video metadata from this file.")
                    )
                }

                steps = steps.copy(
                    mediaInspected = true,
                    thumbnailGenerated = !tempInspected.thumbnailBase64.isNullOrBlank()
                )
                onStepUpdate(steps)

                // Step 4: Move/Copy into chosen destination (App Local Storage or Authorized SAF Folder)
                onProgress(DownloadPhase.SAVING, bytesWritten, bytesWritten, 0L, 0L, "Saving to ${storageTarget.label}...")
                val savedUriString: String
                val savedLocationLabel: String

                if (storageTarget == DownloadStorageTarget.AUTHORIZED_FOLDER && authorizedTreeUri != null) {
                    val copiedUri = copyToAuthorizedFolder(partFile, authorizedTreeUri, cleanFilename, magicMime)
                        ?: return@withContext Result.failure(
                            IllegalStateException("Could not write to the selected authorized folder. Check permissions or choose App Local Storage.")
                        )
                    partFile.delete()
                    savedUriString = copiedUri.toString()
                    savedLocationLabel = "Authorized folder · $cleanFilename"
                } else {
                    val finalFile = confinedFile(downloadsDir, cleanFilename)
                    if (!partFile.renameTo(finalFile)) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }
                    if (!finalFile.exists() || finalFile.length() == 0L) {
                        return@withContext Result.failure(IllegalStateException("Failed to finalize file in App Local Storage."))
                    }
                    savedUriString = Uri.fromFile(finalFile).toString()
                    savedLocationLabel = "App Local Storage · $cleanFilename"
                }

                Result.success(
                    VerifiedDownloadOutcome(
                        inspected = tempInspected.copy(
                            localUri = savedUriString,
                            filename = cleanFilename,
                            mimeType = magicMime
                        ),
                        verifiedMimeType = magicMime,
                        savedDisplayLocation = savedLocationLabel,
                        resumedFromBytes = resumedFrom,
                        finalSourceUrl = finalUrl
                    )
                )
            }
        } catch (e: CancellationException) {
            // Preserve .part file when cancelled so user can resume cleanly on Retry
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(friendlyError(e), e))
        } finally {
            activeCallRef.set(null)
        }
    }

    private data class RedirectResponse(
        val response: Response,
        val finalUrl: String,
        val redirectCount: Int
    )

    private fun executeWithValidatedRedirects(
        startUrl: String,
        method: String,
        rangeHeader: String?
    ): RedirectResponse {
        var currentUrl = startUrl
        var redirects = 0

        while (true) {
            val dnsCheck = SafeUrlValidator.validateWithDns(currentUrl)
            if (!dnsCheck.valid) {
                throw SecurityException(dnsCheck.error ?: "Blocked unsafe host.")
            }

            val reqBuilder = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "video/*,application/octet-stream;q=0.8,*/*;q=0.1")

            if (!rangeHeader.isNullOrBlank()) {
                reqBuilder.header("Range", rangeHeader)
            }
            if (method == "HEAD") {
                reqBuilder.head()
            } else {
                reqBuilder.get()
            }

            val call = httpClient.newCall(reqBuilder.build())
            activeCallRef.set(call)
            val resp = call.execute()

            if (resp.code in setOf(301, 302, 303, 307, 308)) {
                val location = resp.header("Location")
                resp.close()
                if (redirects >= MAX_REDIRECTS) {
                    throw SecurityException("Too many redirects (exceeded limit of $MAX_REDIRECTS).")
                }
                val resolved = SafeUrlValidator.resolveRedirect(currentUrl, location)
                if (!resolved.valid) {
                    throw SecurityException(resolved.error ?: "Blocked unsafe redirect.")
                }
                val protectedRedirectErr = SafeUrlValidator.checkUnsupportedProtectedSource(resolved.sanitizedUrl!!)
                if (protectedRedirectErr != null) {
                    throw SecurityException("Redirected to an unsupported protected page.")
                }
                currentUrl = resolved.sanitizedUrl
                redirects++
                continue
            }

            return RedirectResponse(resp, currentUrl, redirects)
        }
    }

    private fun copyToAuthorizedFolder(source: File, treeUri: Uri, displayName: String, mimeType: String): Uri? {
        val resolver = appContext.contentResolver
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val createdDocUri = DocumentsContract.createDocument(resolver, parentDocUri, mimeType, displayName)
            ?: return null
        var copiedBytes = 0L
        resolver.openOutputStream(createdDocUri)?.use { out ->
            FileInputStream(source).use { input ->
                val buf = ByteArray(BUFFER_BYTES)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    copiedBytes += n
                }
                out.flush()
            }
        } ?: return null

        if (copiedBytes != source.length()) {
            try { DocumentsContract.deleteDocument(resolver, createdDocUri) } catch (_: Exception) {}
            return null
        }
        return createdDocUri
    }

    private fun uniqueFilename(dir: File, desired: String): String {
        val candidate = confinedFile(dir, desired)
        if (!candidate.exists()) return candidate.name
        val stem = candidate.name.substringBeforeLast('.')
        val ext = candidate.name.substringAfterLast('.', "mp4")
        return "${stem}_${System.currentTimeMillis()}.$ext"
    }

    private fun extractTotalLength(resp: Response): Long {
        val contentRange = resp.header("Content-Range")
        if (!contentRange.isNullOrBlank()) {
            val totalPart = contentRange.substringAfterLast('/').trim()
            totalPart.toLongOrNull()?.let { return it }
        }
        return resp.header("Content-Length")?.toLongOrNull() ?: -1L
    }

    private fun parseContentDispositionFilename(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("""filename\*\s*=\s*UTF-8''([^;]+)""", RegexOption.IGNORE_CASE).find(header)
        if (utf8Match != null) {
            return try {
                java.net.URLDecoder.decode(utf8Match.groupValues[1].trim(), "UTF-8")
            } catch (_: Exception) {
                utf8Match.groupValues[1].trim()
            }
        }
        val plainMatch = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(header)
        return plainMatch?.groupValues?.get(1)?.trim()
    }

    private fun looksLikeTextPayload(bytes: ByteArray): Boolean {
        val prefix = String(bytes, 0, minOf(bytes.size, 32), Charsets.ISO_8859_1).trimStart().lowercase()
        return prefix.startsWith("<!doctype") ||
            prefix.startsWith("<html") ||
            prefix.startsWith("<?xml") ||
            prefix.startsWith("{")
    }

    private fun friendlyError(e: Exception): String {
        val msg = e.localizedMessage.orEmpty()
        return when {
            e is SecurityException -> msg.ifBlank { "Blocked by URL security policy." }
            e is UnknownHostException -> msg.ifBlank { "Could not resolve the video host securely." }
            msg.contains("SocketTimeout", ignoreCase = true) || msg.contains("timeout", ignoreCase = true) ->
                "Connection timed out. Tap Retry to resume where you left off."
            msg.contains("SSL", ignoreCase = true) || msg.contains("Cert", ignoreCase = true) ->
                "TLS/HTTPS certificate verification failed. Connection refused for safety."
            msg.isNotBlank() -> msg
            else -> "Unexpected error while downloading video."
        }
    }
}

fun formatDownloadSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return "—"
    return "${formatFileSize(bytesPerSec)}/s"
}

fun formatEta(seconds: Long?): String {
    if (seconds == null || seconds < 0L) return "—"
    return when {
        seconds < 60 -> "${seconds}s left"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s left"
        else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m left"
    }
}
