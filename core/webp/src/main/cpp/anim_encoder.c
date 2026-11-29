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

/*
 * WebPAnimEncoder turns an animation whose frames are all identical into a still image, and
 * WhatsApp rejects still images in an animated pack. Rebuilds such output as two frames that
 * share the image and split the duration. Output that already has 2+ frames is left as is.
 */
static int ensure_two_frames(WebPData* data, int width, int height, int total_ms) {
    WebPMux* mux = WebPMuxCreate(data, 0);
    if (mux == NULL) return 0;
    int frames = 0;
    if (WebPMuxNumChunks(mux, WEBP_CHUNK_ANMF, &frames) != WEBP_MUX_OK) frames = 0;
    if (frames >= 2) {
        WebPMuxDelete(mux);
        return 1;
    }
    WebPMuxFrameInfo frame;
    if (WebPMuxGetFrame(mux, 1, &frame) != WEBP_MUX_OK) {
        WebPMuxDelete(mux);
        return 0;
    }
    WebPMuxDelete(mux);

    int ok = 0;
    WebPMux* out = WebPMuxNew();
    WebPData assembled;
    WebPDataInit(&assembled);
    if (out != NULL) {
        WebPMuxAnimParams params = {0 /* transparent background */, 0 /* loop forever */};
        const int first = total_ms / 2;
        frame.id = WEBP_CHUNK_ANMF;
        frame.dispose_method = WEBP_MUX_DISPOSE_NONE;
        frame.blend_method = WEBP_MUX_NO_BLEND;
        frame.duration = first;
        ok = WebPMuxSetCanvasSize(out, width, height) == WEBP_MUX_OK &&
             WebPMuxSetAnimationParams(out, &params) == WEBP_MUX_OK &&
             WebPMuxPushFrame(out, &frame, 1) == WEBP_MUX_OK;
        frame.duration = total_ms - first;
        ok = ok && WebPMuxPushFrame(out, &frame, 1) == WEBP_MUX_OK &&
             WebPMuxAssemble(out, &assembled) == WEBP_MUX_OK;
        WebPMuxDelete(out);
    }
    WebPDataClear(&frame.bitstream);
    if (!ok) {
        WebPDataClear(&assembled);
        return 0;
    }
    WebPDataClear(data);
    *data = assembled;
    return 1;
}

int stikerin_anim_finish(StikerinAnimEncoder* e, StikerinWebpOutput* out) {
    if (e == NULL || out == NULL || e->frames == 0) return ERR_ARGS;
    out->data = NULL;
    out->size = 0;
    WebPData data;
    WebPDataInit(&data);
    // A NULL frame marks the end; its timestamp sets the last frame's duration.
    if (!WebPAnimEncoderAdd(e->encoder, NULL, e->timestamp, NULL) ||
        !WebPAnimEncoderAssemble(e->encoder, &data) ||
        !ensure_two_frames(&data, e->width, e->height, e->timestamp)) {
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
