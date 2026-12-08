package com.hippo.ehviewer.hitomi

import com.hippo.ehviewer.updater.GitHubReleases
import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseVersionTest {
    @Test fun `published tags compare numerically`() {
        assertTrue(GitHubReleases.isNewer("v1.1.10", "1.1.9"))
        assertFalse(GitHubReleases.isNewer("v1.1.7", "1.1.7"))
        assertFalse(GitHubReleases.isNewer("v1.1.6", "1.1.7"))
        assertTrue(GitHubReleases.isNewer("v1.2.0", "1.1.99"))
    }

    @Test(expected = IOException::class) fun `unexpected tags cannot become release links`() {
        GitHubReleases.isNewer("v1.2.0/other", "1.1.7")
    }
}
