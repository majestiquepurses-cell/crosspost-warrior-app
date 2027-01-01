package com.example

import com.example.data.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class CrosspostWarriorUnitTest {

    @Test
    fun safeUrlValidator_blocksHttpAndLocalhostAndPrivateIps() {
        assertFalse(SafeUrlValidator.validateSyntax("http://example.com/video.mp4").valid)
        assertFalse(SafeUrlValidator.validateSyntax("https://localhost/video.mp4").valid)
        assertFalse(SafeUrlValidator.validateSyntax("https://metadata.google.internal/x").valid)
        assertFalse(SafeUrlValidator.validateSyntax("https://user:pass@example.com/v.mp4").valid)
        assertTrue(SafeUrlValidator.validateSyntax("https://cdn.example.com/sample.mp4").valid)

        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("127.0.0.1")))
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("10.0.0.5")))
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("192.168.1.10")))
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("169.254.169.254")))
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("172.16.0.1")))
        assertFalse(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("93.184.216.34")))
    }

    @Test
    fun safeUrlValidator_allowsOnlyVideoMimeTypes() {
        assertTrue(SafeUrlValidator.isAllowedMimeType("video/mp4"))
        assertTrue(SafeUrlValidator.isAllowedMimeType("video/webm; codecs=vp9"))
        assertTrue(SafeUrlValidator.isAllowedMimeType("video/quicktime"))
        assertFalse(SafeUrlValidator.isAllowedMimeType("text/html"))
        assertFalse(SafeUrlValidator.isAllowedMimeType("application/x-dex"))
    }

    @Test
    fun aspectRatioPreset_detectsOrientationAccurately() {
        assertEquals(AspectRatioPreset.PORTRAIT, AspectRatioPreset.detect(1080, 1920))
        assertEquals(AspectRatioPreset.LANDSCAPE, AspectRatioPreset.detect(1920, 1080))
        assertEquals(AspectRatioPreset.SQUARE, AspectRatioPreset.detect(1080, 1080))
    }

    @Test
    fun formatters_renderCleanDurationAndFileSize() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("1:05", formatDuration(65_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
        assertEquals("512 B", formatFileSize(512))
        assertEquals("1.0 MB", formatFileSize(1024L * 1024L))
    }

    @Test
    fun enumSafeParsing_fallsBackGracefullyOnUnknownRawValues() {
        assertEquals(Platform.YOUTUBE, Platform.fromRaw("UNKNOWN_PLATFORM"))
        assertEquals(BatchState.QUEUED, BatchState.fromRaw("STALE_STATE"))
        assertEquals(ConnectionStatus.DISCONNECTED, ConnectionStatus.fromRaw(null))
        assertEquals(AutonomyMode.BATCH, AutonomyMode.fromRaw("INVALID"))
    }

    @Test
    fun safeUrlValidator_blocksLiteralPrivateIpsAndIpv6MappedAddresses() {
        assertFalse(SafeUrlValidator.validateSyntax("https://127.0.0.1/video.mp4").valid)
        assertFalse(SafeUrlValidator.validateSyntax("https://169.254.169.254/latest/meta-data").valid)
        assertFalse(SafeUrlValidator.validateSyntax("https://10.0.0.8/video.mp4").valid)
        assertFalse(SafeUrlValidator.validateSyntax("https://192.168.1.2/clip.mp4").valid)
        assertFalse(SafeUrlValidator.validateSyntax("https://[::1]/clip.mp4").valid)
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("::ffff:127.0.0.1")))
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("::ffff:169.254.169.254")))
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("::ffff:10.0.0.5")))
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("100.64.0.1"))) // CGNAT
        assertTrue(SafeUrlValidator.isBlockedAddress(InetAddress.getByName("198.18.0.1"))) // benchmark space
    }

    @Test
    fun safeUrlValidator_rejectsProtectedSocialPagesAndValidatesRedirects() {
        assertNotNull(SafeUrlValidator.checkUnsupportedProtectedSource("https://www.youtube.com/watch?v=abc123"))
        assertNotNull(SafeUrlValidator.checkUnsupportedProtectedSource("https://youtu.be/abc123"))
        assertNotNull(SafeUrlValidator.checkUnsupportedProtectedSource("https://www.tiktok.com/@creator/video/123"))
        assertNotNull(SafeUrlValidator.checkUnsupportedProtectedSource("https://www.instagram.com/reel/abc/"))
        assertNotNull(SafeUrlValidator.checkUnsupportedProtectedSource("https://www.facebook.com/watch/?v=123"))
        assertNull(SafeUrlValidator.checkUnsupportedProtectedSource("https://cdn.example.com/media/demo.mp4"))

        // Redirect safety
        assertFalse(SafeUrlValidator.resolveRedirect("https://cdn.example.com/a.mp4", "http://cdn.example.com/b.mp4").valid)
        assertFalse(SafeUrlValidator.resolveRedirect("https://cdn.example.com/a.mp4", "https://127.0.0.1/b.mp4").valid)
        assertFalse(SafeUrlValidator.resolveRedirect("https://cdn.example.com/a.mp4", "https://metadata.google.internal/x").valid)
        assertFalse(SafeUrlValidator.resolveRedirect("https://cdn.example.com/a.mp4", "https://user:pass@cdn.example.com/b.mp4").valid)
        val okRelative = SafeUrlValidator.resolveRedirect("https://cdn.example.com/dir/a.mp4", "../media/final.mp4")
        assertTrue(okRelative.valid)
        assertEquals("https://cdn.example.com/media/final.mp4", okRelative.sanitizedUrl)
    }

    @Test
    fun safeUrlValidator_verifiesVideoMagicBytesAndRejectsTextPayloads() {
        val mp4Header = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
            0x00, 0x00, 0x02, 0x00
        )
        assertEquals("video/mp4", SafeUrlValidator.detectVideoMagicBytes(mp4Header))

        val movHeader = byteArrayOf(
            0x00, 0x00, 0x00, 0x14,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'q'.code.toByte(), 't'.code.toByte(), ' '.code.toByte(), ' '.code.toByte(),
            0x00, 0x00, 0x00, 0x00
        )
        assertEquals("video/quicktime", SafeUrlValidator.detectVideoMagicBytes(movHeader))

        val webmHeader = byteArrayOf(
            0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(),
            0x01, 0x00, 0x00, 0x00,
            'w'.code.toByte(), 'e'.code.toByte(), 'b'.code.toByte(), 'm'.code.toByte(),
            0x00, 0x00, 0x00, 0x00
        )
        assertEquals("video/webm", SafeUrlValidator.detectVideoMagicBytes(webmHeader))

        val htmlBytes = "<!DOCTYPE html><html>login</html>".toByteArray(Charsets.ISO_8859_1)
        assertNull(SafeUrlValidator.detectVideoMagicBytes(htmlBytes))

        val jsonBytes = "{\"error\":\"unauthorized\"}".toByteArray(Charsets.ISO_8859_1)
        assertNull(SafeUrlValidator.detectVideoMagicBytes(jsonBytes))
    }

    @Test
    fun safeUrlValidator_sanitizesFilenamesAgainstPathTraversal() {
        val cleaned = SafeUrlValidator.sanitizeFilename("../../secret/my video:clip?.mp4", "mp4")
        assertFalse(cleaned.contains(".."))
        assertFalse(cleaned.contains('/'))
        assertFalse(cleaned.contains('\\'))
        assertTrue(cleaned.endsWith(".mp4"))

        val withExt = SafeUrlValidator.sanitizeFilename("no_extension_file", "webm")
        assertEquals("no_extension_file.webm", withExt)
    }

    @Test
    fun downloadFormatters_renderSpeedAndEtaCleanly() {
        assertEquals("—", formatDownloadSpeed(0L))
        assertEquals("1.0 MB/s", formatDownloadSpeed(1024L * 1024L))
        assertEquals("—", formatEta(null))
        assertEquals("42s left", formatEta(42L))
        assertEquals("2m 5s left", formatEta(125L))
    }

    @Test
    fun bulkUrlParser_parsesDeduplicatesAndStripsComments() {
        val raw = """
            # Sample list
            https://cdn.example.com/a.mp4
            https://cdn.example.com/a.mp4
            https://cdn.example.com/b.webm, https://cdn.example.com/c.mov;
            # another comment
            https://www.youtube.com/watch?v=dQw4w9WgXcQ
        """.trimIndent()
        val parsed = BulkUrlParser.parseLines(raw)
        assertEquals(4, parsed.size)
        assertEquals("https://cdn.example.com/a.mp4", parsed[0])
        assertEquals("https://cdn.example.com/b.webm", parsed[1])
        assertEquals("https://cdn.example.com/c.mov", parsed[2])
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", parsed[3])
    }

    @Test
    fun bulkUrlParser_classifiesDirectBackendDrmAndInvalidUrls() {
        assertEquals(
            SourceClassification.DIRECT_HTTPS,
            BulkUrlParser.classifyUrl("https://cdn.example.com/clip.mp4").first
        )
        assertEquals(
            SourceClassification.BACKEND_YTDLP,
            BulkUrlParser.classifyUrl("https://www.youtube.com/watch?v=abc123").first
        )
        assertEquals(
            SourceClassification.UNSUPPORTED_DRM,
            BulkUrlParser.classifyUrl("https://www.netflix.com/watch/12345").first
        )
        assertEquals(
            SourceClassification.INVALID,
            BulkUrlParser.classifyUrl("http://insecure.example.com/video.mp4").first
        )
        assertEquals(
            SourceClassification.INVALID,
            BulkUrlParser.classifyUrl("https://127.0.0.1/video.mp4").first
        )
    }

    @Test
    fun bulkUrlParser_computesOverallQueueProgressAndFiltersDiscovery() {
        val queue = listOf(
            BulkQueueItem(
                id = "1",
                url = "https://a.example.com/1.mp4",
                title = "1",
                classification = SourceClassification.DIRECT_HTTPS,
                sourceLabel = "Direct HTTPS",
                status = QueueItemStatus.COMPLETED
            ),
            BulkQueueItem(
                id = "2",
                url = "https://a.example.com/2.mp4",
                title = "2",
                classification = SourceClassification.DIRECT_HTTPS,
                sourceLabel = "Direct HTTPS",
                status = QueueItemStatus.DOWNLOADING,
                bytesDownloaded = 50L,
                totalBytes = 100L
            )
        )
        assertEquals(0.75f, BulkUrlParser.computeOverallProgress(queue), 0.001f)
        assertEquals(0f, BulkUrlParser.computeOverallProgress(emptyList()), 0.001f)

        val videos = listOf(
            DiscoveredVideo(id = "v1", title = "Low", channelTitle = "C", sourceUrl = "https://youtu.be/1", viewCount = 500L, likeCount = 10L, engagementRate = 2.0),
            DiscoveredVideo(id = "v2", title = "High", channelTitle = "C", sourceUrl = "https://youtu.be/2", viewCount = 50_000L, likeCount = 5_000L, engagementRate = 10.0),
            DiscoveredVideo(id = "v3", title = "Mid", channelTitle = "C", sourceUrl = "https://youtu.be/3", viewCount = 20_000L, likeCount = 4_000L, engagementRate = 20.0)
        )
        val filtered = BulkUrlParser.filterAndSortDiscovered(
            videos,
            DiscoveryFilter(minViews = 10_000L, sortBy = DiscoverySort.ENGAGEMENT)
        )
        assertEquals(listOf("v3", "v2"), filtered.map { it.id })
    }

    @Test
    fun bulkUrlParser_formatsCompactCountsAndIsoDurations() {
        assertEquals("950", BulkUrlParser.formatCompactCount(950L))
        assertEquals("12.3K", BulkUrlParser.formatCompactCount(12_345L))
        assertEquals("2.5M", BulkUrlParser.formatCompactCount(2_500_000L))
        assertEquals(185_000L, BulkUrlParser.parseIso8601DurationMs("PT3M5S"))
        assertEquals(3_723_000L, BulkUrlParser.parseIso8601DurationMs("PT1H2M3S"))
        assertEquals(0L, BulkUrlParser.parseIso8601DurationMs("invalid"))
    }

    @Test
    fun viralIntelligenceEngine_scoresDeterministicallyWithClearExplanation() {
        val fixedNow = java.time.Instant.parse("2026-12-31T12:00:00Z").toEpochMilli()
        val freshHigh = DiscoveredVideo(
            id = "hi",
            title = "Hot clip",
            channelTitle = "Creator",
            sourceUrl = "https://www.youtube.com/watch?v=1",
            viewCount = 1_500_000L,
            engagementRate = 9.0,
            publishedAt = "2026-12-31T06:00:00Z"
        )
        val oldLow = DiscoveredVideo(
            id = "lo",
            title = "Old clip",
            channelTitle = "Creator",
            sourceUrl = "https://www.youtube.com/watch?v=2",
            viewCount = 200L,
            engagementRate = 0.5,
            publishedAt = "2025-01-01T00:00:00Z"
        )
        val scoredHigh = ViralIntelligenceEngine.scoreVideo(freshHigh, fixedNow)
        val scoredLow = ViralIntelligenceEngine.scoreVideo(oldLow, fixedNow)

        assertEquals(100, scoredHigh.opportunityScore)
        assertTrue(scoredHigh.opportunityReason.contains("1M+ views"))
        assertTrue(scoredHigh.opportunityReason.contains("<24h ago"))
        assertTrue(scoredLow.opportunityScore < scoredHigh.opportunityScore)
    }

    @Test
    fun pausedQueueItem_retainsProgressFraction() {
        val paused = BulkQueueItem(
            id = "p1",
            url = "https://cdn.example.com/big.mp4",
            title = "Big Video",
            classification = SourceClassification.DIRECT_HTTPS,
            sourceLabel = "Direct HTTPS",
            status = QueueItemStatus.PAUSED,
            bytesDownloaded = 40L,
            totalBytes = 100L
        )
        assertEquals(0.4f, paused.progressFraction, 0.001f)
    }

    @Test
    fun integrationsRegistry_containsAllTenPlatformsWithAccurateFieldPolicies() {
        val ids = IntegrationId.entries.toSet()
        assertEquals(10, ids.size)
        assertTrue(IntegrationId.YOUTUBE in ids)
        assertTrue(IntegrationId.TIKTOK in ids)
        assertTrue(IntegrationId.INSTAGRAM in ids)
        assertTrue(IntegrationId.FACEBOOK in ids)
        assertTrue(IntegrationId.X in ids)
        assertTrue(IntegrationId.REDDIT in ids)
        assertTrue(IntegrationId.PINTEREST in ids)
        assertTrue(IntegrationId.VIMEO in ids)
        assertTrue(IntegrationId.GEMINI in ids)
        assertTrue(IntegrationId.GOOGLE_TRENDS in ids)

        // Zero-credential integrations never prompt for required keys
        assertFalse(IntegrationId.GEMINI.requiresCredentials)
        assertTrue(IntegrationId.GEMINI.credentialFields().isEmpty())
        assertFalse(IntegrationId.GOOGLE_TRENDS.requiresCredentials)
        assertTrue(IntegrationId.GOOGLE_TRENDS.credentialFields().isEmpty())
        assertFalse(IntegrationId.REDDIT.requiresCredentials)

        // Key-saved state is NEVER treated as connected until live test passes
        val untested = IntegrationState(
            id = IntegrationId.YOUTUBE,
            status = ConnectionStatus.CONFIGURED_NOT_TESTED,
            configuredFieldMasks = mapOf("api_key" to "••••••••1234")
        )
        assertTrue(untested.hasCredentials)
        assertFalse(untested.isConnected)
    }

    @Test
    fun secretMasking_neverExposesFullToken() {
        assertEquals("••••••••9x2a", SecureTokenVault.maskSecret("sk_live_abcdefgh9x2a"))
        assertEquals("••••", SecureTokenVault.maskSecret("abc"))
        assertEquals("", SecureTokenVault.maskSecret("   "))
    }

    @Test
    fun demoDataCatalog_alwaysStampsIsDemoDataTrue() {
        val filter = DiscoveryFilter(
            selectedPlatforms = setOf(DiscoverySourcePlatform.YOUTUBE, DiscoverySourcePlatform.REDDIT),
            demoMode = true
        )
        val items = DemoDataCatalog.sampleResults(filter)
        assertTrue(items.isNotEmpty())
        assertTrue(items.all { it.isDemoData })
        assertTrue(items.all { it.title.startsWith("[DEMO]") })
    }
}

