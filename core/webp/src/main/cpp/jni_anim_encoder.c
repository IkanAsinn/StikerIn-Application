// JNI bridge for com.ikanasinn.stikerin.core.webp.NativeAnimatedWebpEncoder.
#include <android/bitmap.h>
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "anim_encoder.h"

typedef struct {
    StikerinAnimEncoder* encoder;
    uint8_t* row_buffer;  // one frame of straight-alpha RGBA
    int width;
    int height;
} Handle;

// Android bitmaps are premultiplied; WebP wants straight alpha.
static void unpremultiply_row(const uint8_t* src, uint8_t* dst, int width) {
    for (int x = 0; x < width; ++x) {
        const uint8_t a = src[3];
        if (a == 0) {
            dst[0] = dst[1] = dst[2] = dst[3] = 0;
        } else if (a == 255) {
            memcpy(dst, src, 4);
        } else {
            dst[0] = (uint8_t)((src[0] * 255 + a / 2) / a);
            dst[1] = (uint8_t)((src[1] * 255 + a / 2) / a);
            dst[2] = (uint8_t)((src[2] * 255 + a / 2) / a);
            dst[3] = a;
        }
        src += 4;
        dst += 4;
    }
}

JNIEXPORT jlong JNICALL
Java_com_ikanasinn_stikerin_core_webp_NativeAnimatedWebpEncoder_nativeCreate(
        JNIEnv* env, jclass clazz, jint width, jint height, jfloat quality, jint method) {
    (void)env;
    (void)clazz;
    Handle* h = (Handle*)calloc(1, sizeof(Handle));
    if (h == NULL) return 0;
    h->encoder = stikerin_anim_new(width, height, quality, method);
    h->row_buffer = (uint8_t*)malloc((size_t)width * 4 * (size_t)height);
    if (h->encoder == NULL || h->row_buffer == NULL) {
        stikerin_anim_delete(h->encoder);
        free(h->row_buffer);
        free(h);
        return 0;
    }
    h->width = width;
    h->height = height;
    return (jlong)(intptr_t)h;
}

JNIEXPORT jboolean JNICALL
Java_com_ikanasinn_stikerin_core_webp_NativeAnimatedWebpEncoder_nativeAdd(
        JNIEnv* env, jclass clazz, jlong handle, jobject bitmap, jint duration_ms) {
    (void)clazz;
    Handle* h = (Handle*)(intptr_t)handle;
    if (h == NULL) return JNI_FALSE;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || (int)info.width != h->width ||
        (int)info.height != h->height) {
        return JNI_FALSE;
    }
    void* pixels = NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return JNI_FALSE;
    const size_t stride = (size_t)h->width * 4;
    for (int y = 0; y < h->height; ++y) {
        unpremultiply_row((const uint8_t*)pixels + (size_t)info.stride * y, h->row_buffer + stride * y,
                          h->width);
    }
    AndroidBitmap_unlockPixels(env, bitmap);
    return stikerin_anim_add(h->encoder, h->row_buffer, (int)stride, duration_ms) == 0 ? JNI_TRUE
                                                                                       : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_ikanasinn_stikerin_core_webp_NativeAnimatedWebpEncoder_nativeFinish(
        JNIEnv* env, jclass clazz, jlong handle) {
    (void)clazz;
    Handle* h = (Handle*)(intptr_t)handle;
    if (h == NULL) return NULL;
    StikerinWebpOutput out;
    jbyteArray result = NULL;
    if (stikerin_anim_finish(h->encoder, &out) == 0) {
        result = (*env)->NewByteArray(env, (jsize)out.size);
        if (result != NULL) {
            (*env)->SetByteArrayRegion(env, result, 0, (jsize)out.size, (const jbyte*)out.data);
        }
        stikerin_free(out.data);
    }
    return result;
}

JNIEXPORT void JNICALL
Java_com_ikanasinn_stikerin_core_webp_NativeAnimatedWebpEncoder_nativeRelease(
        JNIEnv* env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    Handle* h = (Handle*)(intptr_t)handle;
    if (h == NULL) return;
    stikerin_anim_delete(h->encoder);
    free(h->row_buffer);
    free(h);
}
