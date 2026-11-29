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

struct StikerinAnimEncoder {
    WebPAnimEncoder* encoder;
    WebPConfig config;
    WebPPicture picture;
    int width;
    int height;
    int timestamp;
    int frames;
};

StikerinAnimEncoder* stikerin_anim_new(int width, int height, float quality, int method) {
    if (width <= 0 || height <= 0) return NULL;
    StikerinAnimEncoder* e = (StikerinAnimEncoder*)calloc(1, sizeof(StikerinAnimEncoder));
    if (e == NULL) return NULL;

    WebPAnimEncoderOptions options;
    if (!WebPAnimEncoderOptionsInit(&options) || !WebPConfigInit(&e->config) ||
        !WebPPictureInit(&e->picture)) {
        free(e);
        return NULL;
    }
    // Loop forever, like a GIF. Keyframes are left to libwebp.
    options.anim_params.loop_count = 0;
    options.allow_mixed = 0;
    e->config.lossless = 0;
    e->config.quality = quality;
    e->config.method = method;
    // The alpha plane stays lossless so antialiased edges keep their shape.
    e->config.alpha_quality = 100;
    if (!WebPValidateConfig(&e->config)) {
        free(e);
        return NULL;
    }
    e->encoder = WebPAnimEncoderNew(width, height, &options);
    if (e->encoder == NULL) {
        free(e);
        return NULL;
    }
    e->picture.width = width;
    e->picture.height = height;
    e->picture.use_argb = 1;
    e->width = width;
    e->height = height;
    return e;
}

int stikerin_anim_add(StikerinAnimEncoder* e, const uint8_t* rgba, int stride, int duration_ms) {
    if (e == NULL || rgba == NULL || stride < e->width * 4 || duration_ms <= 0) return ERR_ARGS;
    if (!WebPPictureImportRGBA(&e->picture, rgba, stride)) return ERR_PICTURE;
    if (!WebPAnimEncoderAdd(e->encoder, &e->picture, e->timestamp, &e->config)) return ERR_FRAME;
    e->timestamp += duration_ms;
    e->frames++;
    return 0;
}

int stikerin_anim_finish(StikerinAnimEncoder* e, StikerinWebpOutput* out) {
    if (e == NULL || out == NULL || e->frames == 0) return ERR_ARGS;
    out->data = NULL;
    out->size = 0;
    WebPData data;
    WebPDataInit(&data);
    // A NULL frame marks the end; its timestamp sets the last frame's duration.
    if (!WebPAnimEncoderAdd(e->encoder, NULL, e->timestamp, NULL) ||
        !WebPAnimEncoderAssemble(e->encoder, &data)) {
        WebPDataClear(&data);
        return ERR_ASSEMBLE;
    }
    out->data = (uint8_t*)data.bytes;
    out->size = data.size;
    return 0;
}

void stikerin_anim_delete(StikerinAnimEncoder* e) {
    if (e == NULL) return;
    WebPPictureFree(&e->picture);
    WebPAnimEncoderDelete(e->encoder);
    free(e);
}

int stikerin_encode_animation(const uint8_t* rgba, int width, int height, int frame_count,
                              const int* durations_ms, float quality, int method,
                              StikerinWebpOutput* out) {
    if (rgba == NULL || durations_ms == NULL || out == NULL || frame_count <= 0) return ERR_ARGS;
    StikerinAnimEncoder* e = stikerin_anim_new(width, height, quality, method);
    if (e == NULL) return ERR_ENCODER;
    const size_t stride = (size_t)width * 4;
    int result = 0;
    for (int i = 0; i < frame_count && result == 0; ++i) {
        result = stikerin_anim_add(e, rgba + stride * (size_t)height * (size_t)i, (int)stride,
                                   durations_ms[i]);
    }
    if (result == 0) result = stikerin_anim_finish(e, out);
    stikerin_anim_delete(e);
    return result;
}

void stikerin_free(void* data) { WebPFree(data); }
