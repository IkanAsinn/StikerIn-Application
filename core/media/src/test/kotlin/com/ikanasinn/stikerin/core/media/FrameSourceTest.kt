package com.ikanasinn.stikerin.core.media

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FrameSourceTest {
    private fun gif(name: String) = GifFrameSource(checkNotNull(javaClass.classLoader!!.getResourceAsStream(name)).readBytes())

    @Test
    fun sampleTimes_coverRangeAtFps() {
        assertThat(sampleTimes(0, 1_000, 10, 5_000)).containsExactly(0L, 100L, 200L, 300L, 400L, 500L, 600L, 700L, 800L, 900L).inOrder()
        assertThat(sampleTimes(4_900, 9_000, 10, 5_000)).containsExactly(4_900L)
        assertThat(sampleTimes(200, 200, 20, 5_000)).containsExactly(200L)
    }

    @Test
    fun gif_framesFollowDelays() {
        // Delays 100/200/300 ms: red [0,100), green [100,300), blue [300,600).
        val frames = gif("timing.gif").frames(0, 600, 10, 512)
        assertThat(frames).hasSize(6)
        assertThat(frames.map { it.getPixel(0, 0) }).containsExactly(
            Color.RED, Color.GREEN, Color.GREEN, Color.BLUE, Color.BLUE, Color.BLUE,
        ).inOrder()
    }

    @Test
    fun gif_trimAndScale() {
        val source = gif("interlaced.gif")
        val frame = source.frameAt(0, maxSize = 16)
        assertThat(frame.width).isEqualTo(16)
        assertThat(frame.height).isEqualTo(16)
        val frames = gif("timing.gif").frames(300, 600, 20, 4)
        assertThat(frames.first().getPixel(0, 0)).isEqualTo(Color.BLUE)
        assertThat(frames.first().width).isEqualTo(4)
    }

    @Test
    fun gif_thumbnails() {
        val thumbs = gif("timing.gif").thumbnails(3, 8)
        assertThat(thumbs.map { it.getPixel(0, 0) }).containsExactly(Color.RED, Color.GREEN, Color.BLUE).inOrder()
    }

    @Test
    fun video_readsMetadataAndFrames() {
        val path = "/videos/clip.mp4"
        val source = DataSource.toDataSource(path)
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH, "1920")
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT, "1080")
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION, "90")
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_DURATION, "2000")
        val red = Bitmap.createBitmap(288, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        ShadowMediaMetadataRetriever.addScaledFrame(source, 0, 288, 512, red)
        ShadowMediaMetadataRetriever.addScaledFrame(source, 500_000, 288, 512, red)

        VideoFrameSource(path).use { video ->
            assertThat(video.width).isEqualTo(1080) // rotated
            assertThat(video.height).isEqualTo(1920)
            assertThat(video.durationMs).isEqualTo(2_000)
            val frames = video.frames(0, 1_000, 2, 512)
            assertThat(frames).hasSize(2)
            assertThat(frames.first().getPixel(0, 0)).isEqualTo(Color.RED)
        }
    }
}
