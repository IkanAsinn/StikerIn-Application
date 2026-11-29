// Portable animated WebP encoding on top of libwebp's WebPAnimEncoder. Kept free of JNI and
// Android APIs so it can be tested on the build machine (see src/test/cpp).
#ifndef STIKERIN_ANIM_ENCODER_H
#define STIKERIN_ANIM_ENCODER_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct {
    uint8_t* data;  // owned by the caller after a successful call; free with stikerin_free
    size_t size;
} StikerinWebpOutput;

// Encodes [frame_count] frames of [width] x [height] unpremultiplied RGBA pixels (rows of
// width * 4 bytes, [rgba] holds the frames back to back). [durations_ms] holds each frame's
// display time. [quality] is 0..100 (lossy), [method] 0 (fast) .. 6 (small).
// Returns 0 on success, a negative code otherwise.
int stikerin_encode_animation(const uint8_t* rgba, int width, int height, int frame_count,
                              const int* durations_ms, float quality, int method,
                              StikerinWebpOutput* out);

void stikerin_free(void* data);

#ifdef __cplusplus
}
#endif

#endif  // STIKERIN_ANIM_ENCODER_H
