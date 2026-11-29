package com.ikanasinn.stikerin.core.data

import android.graphics.Bitmap
import android.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.ikanasinn.stikerin.core.data.render.RenderedFrameCache
import com.ikanasinn.stikerin.core.model.CropState
import com.ikanasinn.stikerin.core.model.StickerSource
import com.ikanasinn.stikerin.core.webp.AnimatedFitResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimatedStickerRendererTest : RepositoryTestBase() {
    /** 2 s at 15 fps: 30 frames. */
    private val clip = StickerSource.Gif("unused.gif", 0, 2_000, fps = 15, crop = CropState())

    @Test
    fun encode_retries_decodeTheClipOnlyOnce() = runTest(dispatcher) {
        // 30 frames x 20 KB is over 500 KB at the first quality, so the fitter retries.
        animatedEncoder.bytesPerFrame = 20_000

        val result = animated.encode(clip, emptyList(), emptyMap(), null)

        assertThat(result).isInstanceOf(AnimatedFitResult.Success::class.java)
        assertThat(animatedEncoder.encodes).isGreaterThan(1)
        assertThat(frameSource.passes).isEqualTo(1)
    }

    @Test
    fun encode_cachedFrames_matchRenderedOnes() = runTest(dispatcher) {
        animatedEncoder.bytesPerFrame = 20_000

        animated.encode(clip, emptyList(), emptyMap(), null) as AnimatedFitResult.Success

        // The last encode read from the cache; FakeFrameSource paints frame t with red = t / 100.
        val frames = animatedEncoder.lastFrames
        assertThat(frames).isNotEmpty()
        assertThat(frames.first().width).isEqualTo(512)
        assertThat(Color.red(frames.first().getPixel(256, 256))).isEqualTo(0)
        assertThat(Color.red(frames.last().getPixel(256, 256))).isGreaterThan(0)
        assertThat(Color.alpha(frames.last().getPixel(256, 256))).isEqualTo(255)
    }

    @Test
    fun encode_stopsAtTheNextFrame_whenCancelled() = runTest(dispatcher) {
        lateinit var job: Deferred<AnimatedFitResult>
        frameSource.onFrame = { index -> if (index == 3) job.cancel() }

        job = async(start = CoroutineStart.LAZY) { animated.encode(clip, emptyList(), emptyMap(), null) }
        val error = runCatching { job.await() }.exceptionOrNull()

        assertThat(error).isInstanceOf(CancellationException::class.java)
        assertThat(animatedEncoder.encodes).isEqualTo(1)
        assertThat(animatedEncoder.lastFrames.size).isAtMost(3)
        assertThat(frameSource.closed).isTrue()
    }

    @Test
    fun estimate_stopsWhenCancelled() = runTest(dispatcher) {
        lateinit var job: Deferred<Int>
        frameSource.onFrame = { index -> if (index == 1) job.cancel() }

        job = async(start = CoroutineStart.LAZY) { animated.estimateBytes(clip, emptyList(), emptyMap(), null) }

        assertThat(runCatching { job.await() }.exceptionOrNull()).isInstanceOf(CancellationException::class.java)
    }

    @Test
    fun frameCache_roundTripsPixels() {
        val cache = checkNotNull(RenderedFrameCache.create(8, frames = 3, dir = tempFolder.newFolder("frames")))
        val colors = listOf(Color.RED, Color.argb(128, 0, 255, 0), Color.TRANSPARENT)
        cache.use {
            colors.forEach { color -> it.append(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }) }
            assertThat(it.count).isEqualTo(3)
            colors.forEachIndexed { i, color -> assertThat(it.read(i).getPixel(3, 3)).isEqualTo(color) }
            assertThat(it.fits(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888))).isFalse()
        }
        assertThat(tempFolder.root.resolve("frames").list()).isEmpty()
    }
}
