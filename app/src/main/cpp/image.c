#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include <android/bitmap.h>
#include <android/log.h>

#include <GLES2/gl2.h>
#include <jni.h>

#define TAG "ImageDecoder_wrapper"

#include "ehviewer.h"

#define IMAGE_TILE_MAX_SIZE (512 * 512)

static uint8_t tile_buffer[IMAGE_TILE_MAX_SIZE * 4];
static pthread_mutex_t tile_mutex = PTHREAD_MUTEX_INITIALIZER;

static bool copyPixels(const void *src, int src_w, int src_h, size_t src_stride, int src_x, int src_y,
                       void *dst, int dst_w, int dst_h, size_t dst_stride, int dst_x, int dst_y,
                       int width, int height) {
    if (src == NULL || dst == NULL || src_w <= 0 || src_h <= 0 || dst_w <= 0 || dst_h <= 0 ||
        width <= 0 || height <= 0) {
        return false;
    }

    // Clip negative source/destination offsets (shrink width/height!)
    if (src_x < 0) {
        width += src_x;
        dst_x -= src_x;
        src_x = 0;
    }
    if (dst_x < 0) {
        width += dst_x;
        src_x -= dst_x;
        dst_x = 0;
    }
    if (width <= 0) {
        return false;
    }
    if (src_y < 0) {
        height += src_y;
        dst_y -= src_y;
        src_y = 0;
    }
    if (dst_y < 0) {
        height += dst_y;
        src_y -= dst_y;
        dst_y = 0;
    }
    if (height <= 0) {
        return false;
    }

    if (src_x >= src_w || dst_x >= dst_w || src_y >= src_h || dst_y >= dst_h) {
        return false;
    }

    int max_src_w = src_w - src_x;
    int max_dst_w = dst_w - dst_x;
    if (width > max_src_w) width = max_src_w;
    if (width > max_dst_w) width = max_dst_w;
    if (width <= 0) {
        return false;
    }

    int max_src_h = src_h - src_y;
    int max_dst_h = dst_h - dst_y;
    if (height > max_src_h) height = max_src_h;
    if (height > max_dst_h) height = max_dst_h;
    if (height <= 0) {
        return false;
    }

    size_t line_bytes = (size_t) width * 4;
    if ((size_t) src_x * 4 + line_bytes > src_stride ||
        (size_t) dst_x * 4 + line_bytes > dst_stride) {
        return false;
    }

    const uint8_t *src_ptr = (const uint8_t *) src + (size_t) src_y * src_stride + (size_t) src_x * 4;
    uint8_t *dst_ptr = (uint8_t *) dst + (size_t) dst_y * dst_stride + (size_t) dst_x * 4;

    for (int line = 0; line < height; line++) {
        memcpy(dst_ptr, src_ptr, line_bytes);
        src_ptr += src_stride;
        dst_ptr += dst_stride;
    }

    return true;
}

JNIEXPORT void JNICALL
Java_app_hitomi_core_lib_image_Image_nativeRender(JNIEnv *env, jclass clazz, jobject srcBitmap, jint src_x,
                                                  jint src_y, jobject dst, jint dst_x, jint dst_y, jint width,
                                                  jint height) {
    if (srcBitmap == NULL || dst == NULL || width <= 0 || height <= 0) {
        return;
    }
    AndroidBitmapInfo srcInfo;
    AndroidBitmapInfo dstInfo;
    if (AndroidBitmap_getInfo(env, srcBitmap, &srcInfo) != ANDROID_BITMAP_RESULT_SUCCESS ||
        AndroidBitmap_getInfo(env, dst, &dstInfo) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return;
    }
    if (srcInfo.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
        dstInfo.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        return;
    }

    void *srcPixels = NULL;
    void *dstPixels = NULL;
    if (AndroidBitmap_lockPixels(env, srcBitmap, &srcPixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
        srcPixels == NULL) {
        return;
    }
    if (AndroidBitmap_lockPixels(env, dst, &dstPixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
        dstPixels == NULL) {
        AndroidBitmap_unlockPixels(env, srcBitmap);
        return;
    }

    copyPixels(srcPixels, (int) srcInfo.width, (int) srcInfo.height, srcInfo.stride, src_x, src_y,
               dstPixels, (int) dstInfo.width, (int) dstInfo.height, dstInfo.stride, dst_x, dst_y,
               width, height);

    AndroidBitmap_unlockPixels(env, dst);
    AndroidBitmap_unlockPixels(env, srcBitmap);
}

JNIEXPORT void JNICALL
Java_app_hitomi_core_lib_image_Image_nativeTexImage(JNIEnv *env, jclass clazz, jobject bitmap, jboolean init,
                                                    jint offset_x, jint offset_y, jint width, jint height) {
    if (bitmap == NULL || width <= 0 || height <= 0) {
        return;
    }
    int64_t pixel_count = (int64_t) width * (int64_t) height;
    if (pixel_count <= 0 || pixel_count > IMAGE_TILE_MAX_SIZE) {
        return;
    }

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return;
    }
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        return;
    }

    void *pixels = NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
        pixels == NULL) {
        return;
    }

    pthread_mutex_lock(&tile_mutex);
    memset(tile_buffer, 0, (size_t) pixel_count * 4);
    copyPixels(pixels, (int) info.width, (int) info.height, info.stride, offset_x, offset_y,
               tile_buffer, width, height, (size_t) width * 4, 0, 0, width, height);
    AndroidBitmap_unlockPixels(env, bitmap);

    if (init) {
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE,
                     tile_buffer);
    } else {
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE,
                        tile_buffer);
    }
    pthread_mutex_unlock(&tile_mutex);
}
