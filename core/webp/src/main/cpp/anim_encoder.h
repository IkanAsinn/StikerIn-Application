// Portable animated WebP encoding on top of libwebp's WebPAnimEncoder. Kept free of JNI and
// Android APIs so it can be tested on the build machine (see src/test/cpp).
//
// Frames are added one at a time, so callers never need every frame in memory at once.
#ifndef STIKERIN_ANIM_ENCODER_H
#define STIKERIN_ANIM_ENCODER_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct StikerinAnimEncoder StikerinAnimEncoder;

typedef struct {
    uint8_t* data;  // owned by the caller after a successful call; free with stikerin_free
    size_t size;
} StikerinWebpOutput;

// Starts an animation of [width] x [height] frames. [quality] is 0..100 (lossy), [method]
// 0 (fast) .. 6 (small). Returns NULL on failure.
StikerinAnimEncoder* stikerin_anim_new(int width, int height, float quality, int method);

// Adds a frame of unpremultiplied RGBA pixels ([stride] bytes per row) shown for
// [duration_ms]. Returns 0 on success, a negative code otherwise.
int stikerin_anim_add(StikerinAnimEncoder* encoder, const uint8_t* rgba, int stride, int duration_ms);

// Finishes the animation into [out]. Returns 0 on success, a negative code otherwise.
int stikerin_anim_finish(StikerinAnimEncoder* encoder, StikerinWebpOutput* out);

// Frees the encoder (also after stikerin_anim_finish).
void stikerin_anim_delete(StikerinAnimEncoder* encoder);

// Convenience for tests: encodes [frame_count] frames stored back to back.
int stikerin_encode_animation(const uint8_t* rgba, int width, int height, int frame_count,
                              const int* durations_ms, float quality, int method,
                              StikerinWebpOutput* out);

void stikerin_free(void* data);

#ifdef __cplusplus
}
#endif

#endif  // STIKERIN_ANIM_ENCODER_H
