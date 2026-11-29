// JNI bridge for com.ikanasinn.stikerin.core.webp.NativeAnimatedWebpEncoder.
#include <android/bitmap.h>
#include <jni.h>
#include <stdlib.h>
#include <string.h>

#include "anim_encoder.h"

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

JNIEXPORT jbyteArray JNICALL
Java_com_ikanasinn_stikerin_core_webp_NativeAnimatedWebpEncoder_nativeEncode(
        JNIEnv* env, jclass clazz, jobjectArray bitmaps, jintArray durations, jfloat quality,
        jint method) {
    (void)clazz;
    const jsize count = (*env)->GetArrayLength(env, bitmaps);
    if (count <= 0 || (*env)->GetArrayLength(env, durations) != count) return NULL;

    int width = 0;
    int height = 0;
    uint8_t* rgba = NULL;
    size_t frame_bytes = 0;
    int ok = 1;
    for (jsize i = 0; i < count && ok; ++i) {
        jobject bitmap = (*env)->GetObjectArrayElement(env, bitmaps, i);
        AndroidBitmapInfo info;
        void* pixels = NULL;
        if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
            ok = 0;
        } else if (i == 0) {
            width = (int)info.width;
            height = (int)info.height;
            frame_bytes = (size_t)width * 4 * (size_t)height;
            rgba = (uint8_t*)malloc(frame_bytes * (size_t)count);
            if (rgba == NULL) ok = 0;
        } else if ((int)info.width != width || (int)info.height != height) {
            ok = 0;
        }
        if (ok && AndroidBitmap_lockPixels(env, bitmap, &pixels) == ANDROID_BITMAP_RESULT_SUCCESS) {
            uint8_t* dst = rgba + frame_bytes * (size_t)i;
            for (int y = 0; y < height; ++y) {
                unpremultiply_row((const uint8_t*)pixels + (size_t)info.stride * y,
                                  dst + (size_t)width * 4 * y, width);
            }
            AndroidBitmap_unlockPixels(env, bitmap);
        } else {
            ok = 0;
        }
        (*env)->DeleteLocalRef(env, bitmap);
    }

    jbyteArray result = NULL;
    if (ok) {
        jint* d = (*env)->GetIntArrayElements(env, durations, NULL);
        StikerinWebpOutput out;
        const int code = stikerin_encode_animation(rgba, width, height, count, (const int*)d,
                                                   quality, method, &out);
        (*env)->ReleaseIntArrayElements(env, durations, d, JNI_ABORT);
        if (code == 0) {
            result = (*env)->NewByteArray(env, (jsize)out.size);
            if (result != NULL) {
                (*env)->SetByteArrayRegion(env, result, 0, (jsize)out.size, (const jbyte*)out.data);
            }
            stikerin_free(out.data);
        }
    }
    free(rgba);
    return result;
}
