package com.ikanasinn.stikerin.core.model

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import org.junit.Test

class StickerSourceJsonTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun animatedSources_roundTrip() {
        val sources = listOf<StickerSource>(
            StickerSource.Image("/a.png"),
            StickerSource.Gif("/a.gif", 0, 2_000, fps = 20, crop = CropState(1.5f, 0.1f, -0.2f)),
            StickerSource.Video("/a.mp4", 500, 3_500),
        )
        sources.forEach { source ->
            val text = json.encodeToString<StickerSource>(source)
            assertThat(json.decodeFromString<StickerSource>(text)).isEqualTo(source)
        }
    }

    @Test
    fun phaseOneJson_withoutFpsAndCrop_stillReads() {
        val old = """{"type":"video","path":"/v.mp4","trimStartMs":0,"trimEndMs":1000}"""
        val source = json.decodeFromString<StickerSource>(old) as StickerSource.Video
        assertThat(source.fps).isEqualTo(StickerSource.Animated.DEFAULT_FPS)
        assertThat(source.crop).isEqualTo(CropState())
    }
}
