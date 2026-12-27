package com.notitia.app

import com.notitia.app.domain.update.AppUpdateChecker
import com.notitia.app.domain.update.AppUpdateInstaller
import com.notitia.app.domain.update.AppUpdateWorker
import com.notitia.app.domain.update.UpdateCheckResult
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {

    @Test
    fun versionComparisonHandlesPrefixAndMultiDigitSegments() {
        assertTrue(AppUpdateChecker.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("v1.0.10", "1.0.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("1.1", "1.0.9"))
        assertTrue(AppUpdateChecker.isNewerVersion("V2.0.0-beta1", "1.9.9"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("v0.9.9", "1.0.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("1.0.0", "1.0.1"))
    }

    @Test
    fun parsesNewerReleaseWithApkAsset() {
        val sampleJson = """
            {
              "tag_name": "v1.2.0",
              "draft": false,
              "html_url": "https://github.com/Cealde/notitia/releases/tag/v1.2.0",
              "body": "Added auto-update checker\nBug fixes",
              "published_at": "2026-12-26T10:00:00Z",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://github.com/Cealde/notitia/releases/download/v1.2.0/checksums.txt"
                },
                {
                  "name": "Notitia-v1.2.0.apk",
                  "browser_download_url": "https://github.com/Cealde/notitia/releases/download/v1.2.0/Notitia-v1.2.0.apk"
                }
              ]
            }
        """.trimIndent()

        val result = AppUpdateChecker.parseLatestReleaseJson(sampleJson, "1.0.0")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val info = (result as UpdateCheckResult.UpdateAvailable).info
        assertEquals("v1.2.0", info.tagName)
        assertEquals("1.2.0", info.versionName)
        assertEquals(
            "https://github.com/Cealde/notitia/releases/download/v1.2.0/Notitia-v1.2.0.apk",
            info.apkDownloadUrl
        )
        assertTrue(info.releaseNotes.contains("Added auto-update checker"))
    }

    @Test
    fun returnsUpToDateAndDraftAndNoApkCasesCleanly() {
        val sameJson = """{"tag_name":"v1.0.0","draft":false,"html_url":"https://github.com/Cealde/notitia/releases/tag/v1.0.0","assets":[]}"""
        assertTrue(AppUpdateChecker.parseLatestReleaseJson(sameJson, "1.0.0") is UpdateCheckResult.UpToDate)

        val draftJson = """{"tag_name":"v2.0.0","draft":true,"html_url":"https://github.com/Cealde/notitia/releases/tag/v2.0.0","assets":[]}"""
        assertTrue(AppUpdateChecker.parseLatestReleaseJson(draftJson, "1.0.0") is UpdateCheckResult.NoReleasesYet)

        val noApkJson = """{"tag_name":"v1.1.0","draft":false,"html_url":"https://github.com/Cealde/notitia/releases/tag/v1.1.0","assets":[]}"""
        val res = AppUpdateChecker.parseLatestReleaseJson(noApkJson, "1.0.0")
        assertTrue(res is UpdateCheckResult.UpdateAvailable)
        assertNull((res as UpdateCheckResult.UpdateAvailable).info.apkDownloadUrl)
    }

    @Test
    fun blocksUpdateChecksWhenInternetAccessIsCut() = runBlocking {
        val previous = AppUpdateChecker.internetAccessBlocked
        try {
            AppUpdateChecker.internetAccessBlocked = true
            val result = AppUpdateChecker.checkForUpdate("1.0.0")
            assertTrue(result is UpdateCheckResult.InternetBlocked)
        } finally {
            AppUpdateChecker.internetAccessBlocked = previous
        }
    }

    @Test
    fun allowsOnlyTrustedHttpsGithubDownloadHosts() {
        assertTrue(AppUpdateInstaller.isAllowedDownloadUrl("https://github.com/Cealde/notitia/releases/download/v1.0.6/Notitia-v1.0.6.apk"))
        assertTrue(AppUpdateInstaller.isAllowedDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/123/abc"))
        assertTrue(AppUpdateInstaller.isAllowedDownloadUrl("https://release-assets.githubusercontent.com/abc/def"))
        assertFalse(AppUpdateInstaller.isAllowedDownloadUrl("http://github.com/Cealde/notitia/releases/download/v1.0.6/Notitia.apk"))
        assertFalse(AppUpdateInstaller.isAllowedDownloadUrl("https://evil.example.com/fake.apk"))
    }

    @Test
    fun formatsGithubReleaseNotesCleanly() {
        val raw = """
            ## What's Changed
            * Added **in-app updater** with `download progress`
            - Fixed Pixel Mode switching
            **Full Changelog**: https://github.com/Cealde/notitia/compare/v1.0.5...v1.0.6
        """.trimIndent()
        val formatted = AppUpdateChecker.formatReleaseNotesForDisplay(raw)
        assertTrue(formatted.contains("What's Changed"))
        assertTrue(formatted.contains("• Added in-app updater with download progress"))
        assertTrue(formatted.contains("• Fixed Pixel Mode switching"))
        assertFalse(formatted.contains("**"))
        assertFalse(formatted.contains("`"))
        assertFalse(formatted.contains("Full Changelog"))
        assertFalse(formatted.contains("##"))
    }

    @Test
    fun schedulesNextUpdateCheckAt6AmAnd430Pm() {
        // 04:00 AM -> same day 06:00 AM (2 hours)
        val d1 = AppUpdateWorker.computeNextCheckDelayMillis(LocalDateTime.of(2026, 12, 27, 4, 0))
        assertEquals(2L * 60 * 60 * 1000, d1)
        // 10:00 AM -> same day 16:30 (6.5 hours)
        val d2 = AppUpdateWorker.computeNextCheckDelayMillis(LocalDateTime.of(2026, 12, 27, 10, 0))
        assertEquals((6L * 60 + 30L) * 60 * 1000, d2)
        // 17:00 PM -> next day 06:00 AM (13 hours)
        val d3 = AppUpdateWorker.computeNextCheckDelayMillis(LocalDateTime.of(2026, 12, 27, 17, 0))
        assertEquals(13L * 60 * 60 * 1000, d3)
        // 06:00 AM exact -> same day 16:30 (10.5 hours)
        val d4 = AppUpdateWorker.computeNextCheckDelayMillis(LocalDateTime.of(2026, 12, 27, 6, 0))
        assertEquals((10L * 60 + 30L) * 60 * 1000, d4)
    }

    @Test
    fun extractsExactVersionSectionFromChangelogMarkdown() {
        val md = """
            # Changelog

            ## v1.1.4
            - Fixed Watched WhatsApp Groups Show more reveal.
            - Added Matcha Cream and Synthwave themes.

            ## v1.1.3
            - Added Cyberpunk and Light Vice themes.
        """.trimIndent()

        val v114 = AppUpdateChecker.extractChangelogForVersion(md, "1.1.4")
        assertTrue(v114 != null && v114.contains("Matcha Cream"))
        assertFalse(v114!!.contains("Cyberpunk"))

        val v113 = AppUpdateChecker.extractChangelogForVersion(md, "v1.1.3")
        assertTrue(v113 != null && v113.contains("Cyberpunk"))
        assertNull(AppUpdateChecker.extractChangelogForVersion(md, "9.9.9"))
    }
}
