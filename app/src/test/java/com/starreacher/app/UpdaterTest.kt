package com.starreacher.app

import com.starreacher.app.update.Updater
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {

    @Test
    fun comparesDottedVersions() {
        assertTrue(Updater.isNewer("0.3.0", "0.2.0"))
        assertFalse(Updater.isNewer("0.2.0", "0.2.0"))
        assertFalse(Updater.isNewer("0.1.9", "0.2.0"))
        assertTrue(Updater.isNewer("v1.0.0", "0.9.9"))
        assertTrue(Updater.isNewer("0.2.1", "0.2"))
        assertEquals(0, Updater.compareVersions("0.2.0", "v0.2.0"))
    }

    @Test
    fun preReleaseIsOlderThanItsRelease() {
        assertFalse(Updater.isNewer("0.2.0-alpha", "0.2.0"))
        assertTrue(Updater.isNewer("0.2.0", "0.2.0-alpha"))
        assertFalse(Updater.isNewer("0.2.0-alpha", "0.2.0-alpha"))
        assertTrue(Updater.isNewer("0.3.0-alpha", "0.2.0"))
    }

    @Test
    fun extractsVersionFromReleaseNameOrTag() {
        assertEquals("0.1.0-alpha", Updater.extractVersion("v0.1.0-alpha", "alpha"))
        assertEquals("0.2.0", Updater.extractVersion("StarReacher 0.2.0", "v0.2.0"))
        assertEquals("1.2.3", Updater.extractVersion("", "1.2.3"))
        assertNull(Updater.extractVersion("beta", "nightly"))
    }

    private fun release(tag: String, name: String, asset: String = "app-debug.apk") = """
        {
          "tag_name": "$tag",
          "name": "$name",
          "body": "notes for $name",
          "draft": false,
          "prerelease": ${if (name.contains("-")) "true" else "false"},
          "assets": [
            {"name": "$asset", "browser_download_url": "https://example.test/$asset", "size": 1234}
          ]
        }
    """.trimIndent()

    private fun jsonArray(vararg releases: String): String =
        releases.joinToString(separator = ",", prefix = "[", postfix = "]")

    @Test
    fun picksTheNewestNewerReleaseFromGitHubJson() {
        val payload = jsonArray(release("alpha", "v0.1.0-alpha"))
        // Already on (or ahead of) that release: nothing to offer.
        assertNull(Updater.pickFromJson(payload, "0.2.0"))
        assertNull(Updater.pickFromJson(payload, "0.1.0-alpha"))

        val newer = Updater.pickFromJson(payload, "0.0.9")
        assertNotNull(newer)
        assertEquals("0.1.0-alpha", newer!!.version)
        assertEquals("https://example.test/app-debug.apk", newer.apkUrl)
        assertEquals("app-debug.apk", newer.apkName)
        assertEquals("notes for v0.1.0-alpha", newer.notes)
    }

    @Test
    fun stableReleaseBeatsAPreReleaseOfTheSameVersion() {
        val payload = jsonArray(release("v0.3.0-alpha", "v0.3.0-alpha"), release("v0.3.0", "v0.3.0"))
        val picked = Updater.pickFromJson(payload, "0.2.0")
        assertEquals("0.3.0", picked!!.version)
        assertEquals("v0.3.0", picked.tag)
    }

    private val atom = """
        <?xml version="1.0" encoding="UTF-8"?>
        <feed xmlns="http://www.w3.org/2005/Atom">
          <title>Release notes from StarReacher</title>
          <entry>
            <title>v0.5.0</title>
            <link rel="alternate" type="text/html" href="https://github.com/aerodevxp/StarReacher/releases/tag/v0.5.0"/>
            <content type="html"><p>&lt;strong>Full Changelog</strong&gt;&lt;/p></content>
          </entry>
          <entry>
            <title>v0.4.0</title>
            <link rel="alternate" type="text/html" href="https://github.com/aerodevxp/StarReacher/releases/tag/v0.4.0"/>
            <content type="html">&lt;p>older</p></content>
          </entry>
        </feed>
    """.trimIndent()

    @Test
    fun readsTheAtomFeedWhenTheApiIsRateLimited() {
        val info = Updater.pickFromAtom(atom, "0.4.0")
        assertNotNull(info)
        assertEquals("0.5.0", info!!.version)
        assertEquals("v0.5.0", info.tag)
        assertEquals(
            "https://github.com/aerodevxp/StarReacher/releases/download/v0.5.0/starreacher-0.5.0.apk",
            info.apkUrl,
        )
        assertEquals("starreacher-0.5.0.apk", info.apkName)
        assertTrue(info.notes.contains("Full Changelog"))
        assertFalse(info.notes.contains("<p>"))

        // Already current: nothing to offer.
        assertNull(Updater.pickFromAtom(atom, "0.5.0"))
        // Garbage is no update, not a crash.
        assertNull(Updater.pickFromAtom("not a feed", "0.1.0"))
    }

    @Test
    fun ignoresReleasesWithoutAnApkAssetOrVersion() {
        val payload = jsonArray(release("nightly", "nightly build", asset = "notes.txt"))
        assertNull(Updater.pickFromJson(payload, "0.2.0"))
        assertNull(Updater.pickFromJson("not json", "0.2.0"))
    }
}
