// Encodes a small animation, decodes it again with libwebp's decoder, and checks the result.
// Optionally writes the file (argv[1]) for use as a Kotlin test fixture.
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "anim_encoder.h"
#include "webp/demux.h"

#define W 64
#define H 64
#define FRAMES 3

static int failures = 0;
#define CHECK(cond)                                                    \
    do {                                                               \
        if (!(cond)) {                                                 \
            fprintf(stderr, "%s:%d: CHECK failed: %s\n", __FILE__, __LINE__, #cond); \
            failures++;                                                \
        }                                                              \
    } while (0)

int main(int argc, char** argv) {
    static uint8_t rgba[FRAMES * W * H * 4];
    const uint8_t colors[FRAMES][3] = {{255, 0, 0}, {0, 255, 0}, {0, 0, 255}};
    for (int f = 0; f < FRAMES; ++f) {
        for (int i = 0; i < W * H; ++i) {
            uint8_t* p = rgba + ((size_t)f * W * H + i) * 4;
            const int x = i % W;
            // Left half opaque colour, right half fully transparent.
            if (x < W / 2) {
                memcpy(p, colors[f], 3);
                p[3] = 255;
            } else {
                p[0] = p[1] = p[2] = p[3] = 0;
            }
        }
    }
    const int durations[FRAMES] = {50, 100, 150};

    StikerinWebpOutput out;
    CHECK(stikerin_encode_animation(rgba, W, H, FRAMES, durations, 75.f, 4, &out) == 0);
    CHECK(out.size > 0);
    stikerin_free(out.data);
    CHECK(stikerin_encode_animation(NULL, W, H, FRAMES, durations, 75.f, 4, &out) < 0);
    CHECK(stikerin_encode_animation(rgba, W, H, FRAMES, durations, 75.f, 4, &out) == 0);
    if (argc > 1) {
        FILE* file = fopen(argv[1], "wb");
        CHECK(file != NULL);
        if (file) {
            fwrite(out.data, 1, out.size, file);
            fclose(file);
        }
    }

    WebPAnimDecoderOptions options;
    WebPAnimDecoderOptionsInit(&options);
    options.color_mode = MODE_RGBA;
    WebPData data = {out.data, out.size};
    WebPAnimDecoder* decoder = WebPAnimDecoderNew(&data, &options);
    CHECK(decoder != NULL);
    if (decoder) {
        WebPAnimInfo info;
        CHECK(WebPAnimDecoderGetInfo(decoder, &info));
        CHECK(info.canvas_width == W && info.canvas_height == H);
        CHECK(info.frame_count == FRAMES);
        CHECK(info.loop_count == 0);
        int previous = 0;
        for (int f = 0; f < FRAMES && WebPAnimDecoderHasMoreFrames(decoder); ++f) {
            uint8_t* pixels;
            int timestamp;
            CHECK(WebPAnimDecoderGetNext(decoder, &pixels, &timestamp));
            CHECK(timestamp - previous == durations[f]);
            previous = timestamp;
            const uint8_t* left = pixels + ((size_t)(H / 2) * W + 4) * 4;
            const uint8_t* right = pixels + ((size_t)(H / 2) * W + W - 4) * 4;
            CHECK(left[3] == 255);
            CHECK(right[3] == 0);
            for (int c = 0; c < 3; ++c) CHECK(abs(left[c] - colors[f][c]) < 24);
        }
        WebPAnimDecoderDelete(decoder);
    }
    stikerin_free(out.data);

    // Streaming API: frames added one at a time; a zero duration is rejected.
    StikerinAnimEncoder* e = stikerin_anim_new(W, H, 75.f, 4);
    CHECK(e != NULL);
    CHECK(stikerin_anim_add(e, rgba, W * 4, 0) < 0);
    CHECK(stikerin_anim_finish(e, &out) < 0);  // no frames yet
    CHECK(stikerin_anim_add(e, rgba, W * 4, 40) == 0);
    CHECK(stikerin_anim_add(e, rgba + W * H * 4, W * 4, 60) == 0);
    CHECK(stikerin_anim_finish(e, &out) == 0);
    stikerin_anim_delete(e);
    data.bytes = out.data;
    data.size = out.size;
    decoder = WebPAnimDecoderNew(&data, &options);
    CHECK(decoder != NULL);
    if (decoder) {
        WebPAnimInfo info;
        CHECK(WebPAnimDecoderGetInfo(decoder, &info));
        CHECK(info.frame_count == 2);
        WebPAnimDecoderDelete(decoder);
    }
    stikerin_free(out.data);

    // Identical frames: libwebp alone would emit a still image, which WhatsApp rejects in an
    // animated pack. The output must stay animated with the full duration.
    e = stikerin_anim_new(W, H, 75.f, 4);
    CHECK(e != NULL);
    for (int i = 0; i < 4; ++i) CHECK(stikerin_anim_add(e, rgba, W * 4, 100) == 0);
    CHECK(stikerin_anim_finish(e, &out) == 0);
    stikerin_anim_delete(e);
    data.bytes = out.data;
    data.size = out.size;
    decoder = WebPAnimDecoderNew(&data, &options);
    CHECK(decoder != NULL);
    if (decoder) {
        WebPAnimInfo info;
        CHECK(WebPAnimDecoderGetInfo(decoder, &info));
        CHECK(info.frame_count == 2);
        CHECK(info.canvas_width == W && info.canvas_height == H);
        int timestamp = 0;
        uint8_t* pixels = NULL;
        while (WebPAnimDecoderHasMoreFrames(decoder)) CHECK(WebPAnimDecoderGetNext(decoder, &pixels, &timestamp));
        CHECK(timestamp == 400);
        CHECK(pixels != NULL && pixels[((H / 2) * W + 4) * 4 + 3] == 255);
        CHECK(pixels != NULL && pixels[((H / 2) * W + W - 4) * 4 + 3] == 0);
        WebPAnimDecoderDelete(decoder);
    }
    stikerin_free(out.data);

    if (failures == 0) printf("anim_encoder_test: OK\n");
    return failures == 0 ? 0 : 1;
}
