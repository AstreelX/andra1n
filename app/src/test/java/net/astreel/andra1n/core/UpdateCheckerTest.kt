package net.astreel.andra1n.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `isAutoCheckDue triggers on first launch, after 6h interval, and on clock rollback`() {
        val sixHours = UpdateChecker.CHECK_INTERVAL_MS
        val t0 = 1_700_000_000_000L

        assertTrue(UpdateChecker.isAutoCheckDue(lastCheckMs = 0L, nowMs = t0))
        assertFalse(UpdateChecker.isAutoCheckDue(lastCheckMs = t0, nowMs = t0 + sixHours - 1_000L))
        assertTrue(UpdateChecker.isAutoCheckDue(lastCheckMs = t0, nowMs = t0 + sixHours))
        assertTrue(UpdateChecker.isAutoCheckDue(lastCheckMs = t0, nowMs = t0 - 60_000L))
    }

    @Test
    fun `extractTagFromRedirectLocation extracts version tag from GitHub release URL`() {
        assertEquals(
            "v0.3.8",
            UpdateChecker.extractTagFromRedirectLocation("https://github.com/AstreelX/andra1n/releases/tag/v0.3.8")
        )
        assertEquals(
            "0.4.0-beta1",
            UpdateChecker.extractTagFromRedirectLocation("https://github.com/AstreelX/andra1n/releases/tag/0.4.0-beta1?foo=1")
        )
    }

    @Test
    fun `extractTagFromRedirectLocation returns null when repository has no releases`() {
        assertNull(UpdateChecker.extractTagFromRedirectLocation("https://github.com/AstreelX/andra1n/releases"))
        assertNull(UpdateChecker.extractTagFromRedirectLocation(null))
        assertNull(UpdateChecker.extractTagFromRedirectLocation(""))
    }

    @Test
    fun `normalizeVersion strips leading v prefix and whitespace`() {
        assertEquals("0.3.8", UpdateChecker.normalizeVersion("v0.3.8"))
        assertEquals("1.0.0", UpdateChecker.normalizeVersion(" V1.0.0 "))
        assertEquals("0.3.7", UpdateChecker.normalizeVersion("0.3.7"))
    }

    @Test
    fun `isNewerVersion compares semantic versions accurately`() {
        assertTrue(UpdateChecker.isNewerVersion("v0.3.8", "0.3.7"))
        assertTrue(UpdateChecker.isNewerVersion("0.4.0", "0.3.9"))
        assertTrue(UpdateChecker.isNewerVersion("0.10.0", "0.3.9"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.0", "0.9.9"))
        assertTrue(UpdateChecker.isNewerVersion("0.3.8", "0.3.8-beta1"))
        assertTrue(UpdateChecker.isNewerVersion("0.3.8-beta2", "0.3.8-beta1"))

        assertFalse(UpdateChecker.isNewerVersion("v0.3.7", "0.3.7"))
        assertFalse(UpdateChecker.isNewerVersion("0.3.6", "0.3.7"))
        assertFalse(UpdateChecker.isNewerVersion("0.3.8-beta1", "0.3.8"))
        assertFalse(UpdateChecker.isNewerVersion("invalid", "0.3.7"))
        assertFalse(UpdateChecker.isNewerVersion("0.3.8", "invalid"))
    }

    @Test
    fun `parseReleaseApiJson extracts tag, htmlUrl, changelog, and first apk asset`() {
        val json = """
            {
              "tag_name": "v0.3.8",
              "html_url": "https://github.com/AstreelX/andra1n/releases/tag/v0.3.8",
              "body": "## What's New\r\n- Added update checker\r\n- Updated fork \"hashes\"",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://github.com/AstreelX/andra1n/releases/download/v0.3.8/checksums.txt"
                },
                {
                  "name": "andra1n-v0.3.8.apk",
                  "browser_download_url": "https://github.com/AstreelX/andra1n/releases/download/v0.3.8/andra1n-v0.3.8.apk"
                }
              ]
            }
        """.trimIndent()

        val info = UpdateChecker.parseReleaseApiJson(
            json = json,
            fallbackTag = "v0.3.8",
            fallbackUrl = "https://github.com/AstreelX/andra1n/releases/tag/v0.3.8"
        )

        assertEquals("0.3.8", info.version)
        assertEquals("v0.3.8", info.tagName)
        assertEquals("https://github.com/AstreelX/andra1n/releases/tag/v0.3.8", info.htmlUrl)
        assertEquals(
            "https://github.com/AstreelX/andra1n/releases/download/v0.3.8/andra1n-v0.3.8.apk",
            info.apkDownloadUrl
        )
        assertEquals("## What's New\n- Added update checker\n- Updated fork \"hashes\"", info.changelog)
    }

    @Test
    fun `parseReleaseApiJson falls back gracefully when fields are missing`() {
        val info = UpdateChecker.parseReleaseApiJson(
            json = "{}",
            fallbackTag = "v0.4.0",
            fallbackUrl = "https://github.com/AstreelX/andra1n/releases/tag/v0.4.0"
        )

        assertEquals("0.4.0", info.version)
        assertEquals("v0.4.0", info.tagName)
        assertEquals("https://github.com/AstreelX/andra1n/releases/tag/v0.4.0", info.htmlUrl)
        assertNull(info.apkDownloadUrl)
        assertNull(info.changelog)
    }
}
