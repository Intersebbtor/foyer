package app.foyer.tv.system

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GithubReleaseTest {
    private val sha = "a".repeat(64)
    private fun json(name: String = "foyer-tv.apk", digest: String = "sha256:$sha", url: String = "https://github.com/x/foyer-tv.apk") =
        """{"tag_name":"v1.2.0","assets":[{"name":"foyer-companion.apk"},{"name":"$name","size":5,"digest":"$digest","browser_download_url":"$url"}]}"""

    @Test fun readsTvAppOfTheRelease() =
        assertEquals(GithubRelease("1.2.0", "https://github.com/x/foyer-tv.apk", 5, sha), GithubRelease.parse(json()))

    @Test fun refusesIncompleteReleases() {
        assertNull(GithubRelease.parse(json(name = "other.apk")))
        assertNull(GithubRelease.parse(json(digest = "")))
        assertNull(GithubRelease.parse(json(url = "http://example.com/foyer-tv.apk")))
    }
}
