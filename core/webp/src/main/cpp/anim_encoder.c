#include "anim_encoder.h"

#include <stdlib.h>

#include "webp/encode.h"
#include "webp/mux.h"

enum {
    ERR_ARGS = -1,
    ERR_CONFIG = -2,
    ERR_ENCODER = -3,
    ERR_PICTURE = -4,
    ERR_FRAME = -5,
    ERR_ASSEMBLE = -6,
};

int stikerin_encode_animation(const uint8_t* rgba, int width, int height, int frame_count,
                              const int* durations_ms, float quality, int method,
                              StikerinWebpOutput* out) {
    if (rgba == NULL || durations_ms == NULL || out == NULL || width <= 0 || height <= 0 ||
        frame_count <= 0) {
        return ERR_ARGS;
    }
    out->data = NULL;
    out->size = 0;

    WebPAnimEncoderOptions options;
    if (!WebPAnimEncoderOptionsInit(&options)) return ERR_CONFIG;
    // Loop forever, like a GIF. Keyframes are left to libwebp.
    options.anim_params.loop_count = 0;
    options.allow_mixed = 0;

    WebPConfig config;
    if (!WebPConfigInit(&config)) return ERR_CONFIG;
    config.lossless = 0;
    config.quality = quality;
    config.method = method;
    // Smooth alpha keeps antialiased edges; the alpha plane itself stays lossless.
    config.alpha_quality = 100;
    if (!WebPValidateConfig(&config)) return ERR_CONFIG;

    WebPAnimEncoder* encoder = WebPAnimEncoderNew(width, height, &options);
    if (encoder == NULL) return ERR_ENCODER;

    int result = 0;
    WebPPicture picture;
    if (!WebPPictureInit(&picture)) {
        WebPAnimEncoderDelete(encoder);
        return ERR_PICTURE;
    }
    picture.width = width;
    picture.height = height;
    picture.use_argb = 1;

    const size_t stride = (size_t)width * 4;
    const size_t frame_bytes = stride * (size_t)height;
    int timestamp = 0;
    for (int i = 0; i < frame_count && result == 0; ++i) {
        if (!WebPPictureImportRGBA(&picture, rgba + frame_bytes * (size_t)i, (int)stride)) {
            result = ERR_PICTURE;
        } else if (!WebPAnimEncoderAdd(encoder, &picture, timestamp, &config)) {
            result = ERR_FRAME;
        }
        timestamp += durations_ms[i];
    }
    WebPPictureFree(&picture);

    WebPData data;
    WebPDataInit(&data);
    if (result == 0) {
        // A NULL frame marks the end; its timestamp sets the last frame's duration.
        if (!WebPAnimEncoderAdd(encoder, NULL, timestamp, NULL) ||
            !WebPAnimEncoderAssemble(encoder, &data)) {
            result = ERR_ASSEMBLE;
        }
    }
    WebPAnimEncoderDelete(encoder);

    if (result == 0) {
        out->data = (uint8_t*)data.bytes;
        out->size = data.size;
    } else {
        WebPDataClear(&data);
    }
    return result;
}

void stikerin_free(void* data) { WebPFree(data); }
