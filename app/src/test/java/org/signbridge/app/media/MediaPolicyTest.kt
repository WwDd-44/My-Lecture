package org.signbridge.app.media

import org.junit.Assert.assertEquals
import org.junit.Test
import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.entry

class MediaPolicyTest {

    private fun resolve(status: ReviewStatus, path: String?, exists: Boolean, demo: Boolean = false) =
        MediaPolicy.resolve(entry("x", "س", status = status, mediaPath = path, isDemo = demo), { exists }, { "uri:$it" })

    @Test
    fun `no media path is not supplied, whatever the status`() {
        ReviewStatus.entries.forEach { status ->
            assertEquals(MediaResolution.NotSupplied, resolve(status, null, exists = true))
            assertEquals(MediaResolution.NotSupplied, resolve(status, "  ", exists = true))
        }
    }

    @Test
    fun `missing file is reported before review status`() {
        assertEquals(MediaResolution.FileMissing("v.mp4"), resolve(ReviewStatus.APPROVED, "v.mp4", exists = false))
        assertEquals(MediaResolution.FileMissing("v.mp4"), resolve(ReviewStatus.PENDING_REVIEW, "v.mp4", exists = false))
    }

    @Test
    fun `only approved non-demo media is ready`() {
        assertEquals(MediaResolution.Ready("uri:v.mp4"), resolve(ReviewStatus.APPROVED, "v.mp4", exists = true))
        assertEquals(
            MediaResolution.NotReviewed(ReviewStatus.APPROVED),
            resolve(ReviewStatus.APPROVED, "v.mp4", exists = true, demo = true),
        )
        listOf(ReviewStatus.PENDING_REVIEW, ReviewStatus.DEMO_PLACEHOLDER, ReviewStatus.REJECTED).forEach { status ->
            assertEquals(MediaResolution.NotReviewed(status), resolve(status, "v.mp4", exists = true))
        }
    }

    @Test
    fun `playback test resolves to a labelled test clip`() {
        assertEquals(
            MediaResolution.PlaybackTestOnly("uri:t.mp4"),
            resolve(ReviewStatus.PLAYBACK_TEST, "t.mp4", exists = true, demo = true),
        )
    }
}
