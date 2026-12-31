package com.example.data

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

data class UrlValidationResult(
    val valid: Boolean,
    val sanitizedUrl: String? = null,
    val error: String? = null
)

/**
 * Validates direct video import URLs against SSRF, private IP ranges, loopback,
 * link-local metadata endpoints, and non-HTTPS schemes.
 */
object SafeUrlValidator {

    val ALLOWED_VIDEO_MIME_TYPES = setOf(
        "video/mp4",
        "video/webm",
        "video/quicktime",
        "video/x-matroska",
        "video/3gpp",
        "video/x-m4v"
    )

    val ALLOWED_VIDEO_EXTENSIONS = setOf(
        "mp4", "m4v", "mov", "webm", "mkv", "3gp"
    )

    private val BLOCKED_HOSTNAMES = setOf(
        "localhost",
        "localhost.localdomain",
        "metadata.google.internal",
        "metadata.goog",
        "169.254.169.254",
        "0.0.0.0",
        "::1"
    )

    /**
     * Social-media watch/profile pages that require scraping, DRM bypass, or session cookies.
     * Direct official CDN/API media links are unaffected unless they point to watch pages.
     */
    private val UNSUPPORTED_PAGE_PATTERNS = listOf(
        Regex("""^(www\.|m\.|music\.)?youtube\.com/(watch|shorts|live|playlist|channel|@)""", RegexOption.IGNORE_CASE),
        Regex("""^youtu\.be/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.|m\.|vm\.|vt\.)?tiktok\.com/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.|m\.)?instagram\.com/(reel|reels|p|tv|stories)/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.|m\.|web\.)?facebook\.com/(watch|reel|share|video|.*/videos/)""", RegexOption.IGNORE_CASE),
        Regex("""^fb\.watch/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.|mobile\.)?(twitter|x)\.com/.*/status/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.)?vimeo\.com/\d+""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.)?(netflix|hulu|disneyplus|max|primevideo)\.com/""", RegexOption.IGNORE_CASE),
        Regex("""^(www\.|m\.)?twitch\.tv/""", RegexOption.IGNORE_CASE)
    )

    fun validateSyntax(rawUrl: String): UrlValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult(false, error = "URL cannot be empty.")
        }
        if (trimmed.length > 2048) {
            return UrlValidationResult(false, error = "URL exceeds maximum allowed length (2048 chars).")
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return UrlValidationResult(false, error = "Invalid URL format.")
        }

        if (!"https".equals(uri.scheme, ignoreCase = true)) {
            return UrlValidationResult(false, error = "Only HTTPS URLs are allowed for secure video imports.")
        }

        val host = uri.host?.lowercase()?.trimEnd('.')
            ?: return UrlValidationResult(false, error = "URL is missing a valid hostname.")

        if (host in BLOCKED_HOSTNAMES || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost")) {
            return UrlValidationResult(false, error = "Private or internal hostnames are blocked.")
        }

        if (!uri.rawUserInfo.isNullOrEmpty()) {
            return UrlValidationResult(false, error = "Embedded URL credentials are not permitted.")
        }

        val port = uri.port
        if (port != -1 && port != 443 && port != 8443) {
            return UrlValidationResult(false, error = "Only standard HTTPS ports (443/8443) are allowed.")
        }

        // Reject literal IPv4/IPv6 private hostnames before DNS
        val cleanHost = host.removePrefix("[").removeSuffix("]")
        if (looksLikeIpLiteral(cleanHost)) {
            val addr = try {
                InetAddress.getByName(cleanHost)
            } catch (_: Exception) {
                return UrlValidationResult(false, error = "Invalid IP address in URL.")
            }
            if (isBlockedAddress(addr)) {
                return UrlValidationResult(false, error = "Target IP belongs to a restricted private or local network.")
            }
        }

        return UrlValidationResult(true, sanitizedUrl = uri.toString())
    }

    /**
     * Checks whether the URL points to a social-media web page or DRM-protected streaming site
     * rather than a direct authorized media file or API download endpoint.
     */
    fun checkUnsupportedProtectedSource(rawUrl: String): String? {
        val uri = try { URI(rawUrl.trim()) } catch (_: Exception) { return null }
        val host = uri.host?.lowercase()?.trimEnd('.') ?: return null
        val path = uri.rawPath.orEmpty()
        val ext = path.substringAfterLast('.', "").lowercase()
        if (ext in ALLOWED_VIDEO_EXTENSIONS) return null
        val hostAndPath = "$host$path"
        if (UNSUPPORTED_PAGE_PATTERNS.any { it.containsMatchIn(hostAndPath) }) {
            return "This looks like a social-media or protected streaming page. Crosspost Warrior only downloads direct authorized HTTPS video files, official download API endpoints, or permitted cloud-storage links."
        }
        return null
    }

    /**
     * Resolves a redirect Location header relative to the current validated URL and enforces
     * HTTPS, port, credentials, and hostname rules.
     */
    fun resolveRedirect(currentUrl: String, locationHeader: String?): UrlValidationResult {
        if (locationHeader.isNullOrBlank()) {
            return UrlValidationResult(false, error = "Redirect response is missing a Location header.")
        }
        val resolved = try {
            URI(currentUrl).resolve(locationHeader.trim()).toString()
        } catch (_: Exception) {
            return UrlValidationResult(false, error = "Malformed redirect URL.")
        }
        val syntax = validateSyntax(resolved)
        if (!syntax.valid) {
            return UrlValidationResult(false, error = "Blocked unsafe redirect: ${syntax.error}")
        }
        return syntax
    }

    /**
     * Performs DNS resolution and rejects any address mapping to loopback, private RFC 1918,
     * link-local, site-local, multicast, or unspecified space (guards against DNS rebinding).
     */
    fun validateWithDns(rawUrl: String): UrlValidationResult {
        val syntax = validateSyntax(rawUrl)
        if (!syntax.valid) return syntax
        val uri = URI(syntax.sanitizedUrl!!)
        val host = uri.host!!.removePrefix("[").removeSuffix("]")

        val resolved = resolveAndValidateAddresses(host)
        return resolved.fold(
            onSuccess = { syntax },
            onFailure = { UrlValidationResult(false, error = it.message ?: "Unable to resolve hostname.") }
        )
    }

    /**
     * Single-shot DNS resolver used by OkHttp's pinned Dns hook to prevent DNS rebinding TOCTOU.
     */
    fun resolveAndValidateAddresses(host: String): Result<List<InetAddress>> {
        val cleanHost = host.lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
        if (cleanHost in BLOCKED_HOSTNAMES || cleanHost.endsWith(".local") || cleanHost.endsWith(".internal") || cleanHost.endsWith(".localhost")) {
            return Result.failure(SecurityException("Private or internal hostnames are blocked."))
        }
        val addresses = try {
            InetAddress.getAllByName(cleanHost)
        } catch (_: Exception) {
            return Result.failure(IllegalStateException("Unable to resolve hostname '$cleanHost'."))
        }
        if (addresses.isEmpty()) {
            return Result.failure(IllegalStateException("Hostname did not resolve to a valid IP."))
        }
        for (addr in addresses) {
            if (isBlockedAddress(addr)) {
                return Result.failure(SecurityException("Target host resolves to a restricted network address."))
            }
        }
        return Result.success(addresses.toList())
    }

    fun isBlockedAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) return true

        val bytes = addr.address
        if (addr is Inet4Address && bytes.size == 4) {
            return isBlockedIpv4Bytes(bytes[0].toInt() and 0xFF, bytes[1].toInt() and 0xFF, bytes[2].toInt() and 0xFF)
        } else if (addr is Inet6Address && bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            if ((b0 and 0xFE) == 0xFC) return true // ULA fc00::/7
            // IPv4-mapped IPv6 ::ffff:a.b.c.d
            val isV4Mapped = (0..9).all { bytes[it] == 0.toByte() } &&
                bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
            if (isV4Mapped) {
                return isBlockedIpv4Bytes(
                    bytes[12].toInt() and 0xFF,
                    bytes[13].toInt() and 0xFF,
                    bytes[14].toInt() and 0xFF
                )
            }
        }
        return false
    }

    private fun isBlockedIpv4Bytes(b0: Int, b1: Int, b2: Int): Boolean {
        if (b0 == 0) return true
        if (b0 == 10) return true
        if (b0 == 100 && b1 in 64..127) return true // CGNAT
        if (b0 == 127) return true
        if (b0 == 169 && b1 == 254) return true // link-local / cloud metadata
        if (b0 == 172 && b1 in 16..31) return true
        if (b0 == 192 && b1 == 0 && b2 == 0) return true // IETF protocol assignments
        if (b0 == 192 && b1 == 168) return true
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return true // benchmark space
        if (b0 >= 224) return true // multicast + reserved
        return false
    }

    private fun looksLikeIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        return host.matches(Regex("""^\d{1,3}(\.\d{1,3}){3}$"""))
    }

    fun isAllowedMimeType(mimeType: String?): Boolean {
        if (mimeType.isNullOrBlank()) return false
        val normalized = mimeType.substringBefore(';').trim().lowercase()
        return normalized in ALLOWED_VIDEO_MIME_TYPES
    }

    fun hasAllowedVideoExtension(urlOrFilename: String?): Boolean {
        if (urlOrFilename.isNullOrBlank()) return false
        val pathPart = urlOrFilename.substringBefore('?').substringBefore('#')
        val ext = pathPart.substringAfterLast('.', "").lowercase()
        return ext in ALLOWED_VIDEO_EXTENSIONS
    }

    /**
     * Inspects leading container bytes to verify a response actually contains a supported video
     * stream (prevents HTML login pages, executables, or spoofed MIME headers from being saved).
     */
    fun detectVideoMagicBytes(header: ByteArray, length: Int = header.size): String? {
        if (length < 12) return null

        // Reject common HTML / XML / script payloads immediately
        val asciiPrefix = String(header, 0, minOf(length, 32), Charsets.ISO_8859_1).trimStart().lowercase()
        if (asciiPrefix.startsWith("<!doctype") ||
            asciiPrefix.startsWith("<html") ||
            asciiPrefix.startsWith("<?xml") ||
            asciiPrefix.startsWith("{\"")
        ) {
            return null
        }

        // ISO Base Media File Format: bytes 4..7 == "ftyp"
        if (header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            val brand = String(header, 8, 4, Charsets.ISO_8859_1).lowercase()
            return when {
                brand.startsWith("qt") -> "video/quicktime"
                brand.startsWith("3g") -> "video/3gpp"
                else -> "video/mp4"
            }
        }

        // EBML (WebM / Matroska): 1A 45 DF A3
        if ((header[0].toInt() and 0xFF) == 0x1A &&
            (header[1].toInt() and 0xFF) == 0x45 &&
            (header[2].toInt() and 0xFF) == 0xDF &&
            (header[3].toInt() and 0xFF) == 0xA3
        ) {
            val window = String(header, 0, minOf(length, 64), Charsets.ISO_8859_1).lowercase()
            return if (window.contains("webm")) "video/webm" else "video/x-matroska"
        }

        return null
    }

    /**
     * Strips path separators and unsafe filesystem characters from remote filenames.
     */
    fun sanitizeFilename(rawName: String?, fallbackExt: String = "mp4"): String {
        val base = rawName.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .substringBefore('?')
            .substringBefore('#')
            .replace(Regex("""[^A-Za-z0-9._ -]"""), "_")
            .trim()
            .trim('.')
            .take(120)
        val ext = fallbackExt.lowercase().takeIf { it in ALLOWED_VIDEO_EXTENSIONS } ?: "mp4"
        if (base.isBlank()) return "video_${System.currentTimeMillis()}.$ext"
        return if (hasAllowedVideoExtension(base)) base else "$base.$ext"
    }

    fun extensionForMime(mimeType: String?): String = when (mimeType?.substringBefore(';')?.trim()?.lowercase()) {
        "video/webm" -> "webm"
        "video/quicktime" -> "mov"
        "video/x-matroska" -> "mkv"
        "video/3gpp" -> "3gp"
        "video/x-m4v" -> "m4v"
        else -> "mp4"
    }
}
