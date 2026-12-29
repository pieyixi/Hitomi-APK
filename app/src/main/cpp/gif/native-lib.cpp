#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include "gif_lib.h"
#include <android/log.h>
#include <android/bitmap.h>

#define LOG_TAG "GifHandler"
#define argb(a, r, g, b) ((((uint32_t)(a) & 0xffu) << 24) | (((uint32_t)(b) & 0xffu) << 16) | (((uint32_t)(g) & 0xffu) << 8) | ((uint32_t)(r) & 0xffu))

#define dispose(ext) ((((ext)->Bytes[0]) & 0x1c) >> 2)
#define trans_index(ext) ((ext)->Bytes[3])
#define transparency(ext) (((ext)->Bytes[0]) & 1)
#define delay_ms(ext) (10 * ((((int)((uint8_t)(ext)->Bytes[2])) << 8) | ((int)((uint8_t)(ext)->Bytes[1]))))

typedef struct GifBean {
    int current_frame;
    int total_frame;
    int *delays;
} GifBean;

extern "C"
JNIEXPORT jlong JNICALL
Java_app_hitomi_core_util_GifHandler_loadPath(JNIEnv *env, jobject instance, jstring path_) {
    if (path_ == nullptr) {
        return 0;
    }
    const char *path = env->GetStringUTFChars(path_, nullptr);
    if (path == nullptr) {
        return 0;
    }
    int err = 0;
    GifFileType *gifFileType = DGifOpenFileName(path, &err);
    env->ReleaseStringUTFChars(path_, path);
    if (gifFileType == nullptr) {
        return 0;
    }
    if (DGifSlurp(gifFileType) != GIF_OK || gifFileType->ImageCount <= 0 ||
        gifFileType->SWidth <= 0 || gifFileType->SHeight <= 0) {
        DGifCloseFile(gifFileType);
        return 0;
    }

    GifBean *gifBean = (GifBean *) calloc(1, sizeof(GifBean));
    if (gifBean == nullptr) {
        DGifCloseFile(gifFileType);
        return 0;
    }
    gifBean->delays = (int *) calloc((size_t) gifFileType->ImageCount, sizeof(int));
    if (gifBean->delays == nullptr) {
        free(gifBean);
        DGifCloseFile(gifFileType);
        return 0;
    }

    gifBean->total_frame = gifFileType->ImageCount;
    gifBean->current_frame = 0;
    gifFileType->UserData = gifBean;

    for (int i = 0; i < gifFileType->ImageCount; ++i) {
        ExtensionBlock *ext = nullptr;
        SavedImage *frame = &gifFileType->SavedImages[i];
        for (int j = 0; j < frame->ExtensionBlockCount; ++j) {
            if (frame->ExtensionBlocks[j].Function == GRAPHICS_EXT_FUNC_CODE &&
                frame->ExtensionBlocks[j].ByteCount >= 4 &&
                frame->ExtensionBlocks[j].Bytes != nullptr) {
                ext = &frame->ExtensionBlocks[j];
                break;
            }
        }
        int frame_delay = ext ? delay_ms(ext) : 100;
        if (frame_delay < 20) {
            frame_delay = 100;
        }
        gifBean->delays[i] = frame_delay;
    }

    return (jlong) (intptr_t) gifFileType;
}

extern "C"
JNIEXPORT jint JNICALL
Java_app_hitomi_core_util_GifHandler_getWidth__J(JNIEnv *env, jobject instance, jlong ndkGif) {
    GifFileType *gifFileType = (GifFileType *) (intptr_t) ndkGif;
    return gifFileType ? gifFileType->SWidth : 0;
}

extern "C"
JNIEXPORT jint JNICALL
Java_app_hitomi_core_util_GifHandler_getHeight__J(JNIEnv *env, jobject instance, jlong ndkGif) {
    GifFileType *gifFileType = (GifFileType *) (intptr_t) ndkGif;
    return gifFileType ? gifFileType->SHeight : 0;
}

extern "C"
JNIEXPORT void JNICALL
Java_app_hitomi_core_util_GifHandler_nativeClose(JNIEnv *env, jobject instance, jlong ndkGif) {
    GifFileType *gifFileType = (GifFileType *) (intptr_t) ndkGif;
    if (gifFileType == nullptr) {
        return;
    }
    GifBean *gifBean = (GifBean *) gifFileType->UserData;
    if (gifBean != nullptr) {
        free(gifBean->delays);
        free(gifBean);
        gifFileType->UserData = nullptr;
    }
    DGifCloseFile(gifFileType);
}

static int drawFrame(GifFileType *gif, GifBean *gifBean, AndroidBitmapInfo info, void *pixels,
                     int frameIndex, int depth) {
    if (gif == nullptr || gifBean == nullptr || pixels == nullptr || depth > 8) {
        return 100;
    }
    if (frameIndex < 0 || frameIndex >= gif->ImageCount) {
        return 100;
    }

    int bmpWidth = (int) info.width;
    int bmpHeight = (int) info.height;
    SavedImage *frame = &gif->SavedImages[frameIndex];
    GifImageDesc *frameInfo = &frame->ImageDesc;
    ColorMapObject *colorMap = frameInfo->ColorMap ? frameInfo->ColorMap : gif->SColorMap;
    if (colorMap == nullptr || colorMap->Colors == nullptr || colorMap->ColorCount <= 0) {
        return 100;
    }

    GifColorType *bg = nullptr;
    if (gif->SBackGroundColor >= 0 && gif->SBackGroundColor < colorMap->ColorCount) {
        bg = &colorMap->Colors[gif->SBackGroundColor];
    }

    ExtensionBlock *ext = nullptr;
    for (int j = 0; j < frame->ExtensionBlockCount; j++) {
        if (frame->ExtensionBlocks[j].Function == GRAPHICS_EXT_FUNC_CODE &&
            frame->ExtensionBlocks[j].ByteCount >= 4 &&
            frame->ExtensionBlocks[j].Bytes != nullptr) {
            ext = &frame->ExtensionBlocks[j];
            break;
        }
    }

    if (ext && dispose(ext) == 2 && bg) {
        int clearW = gif->SWidth < bmpWidth ? gif->SWidth : bmpWidth;
        int clearH = gif->SHeight < bmpHeight ? gif->SHeight : bmpHeight;
        uint32_t bgColor = argb(255, bg->Red, bg->Green, bg->Blue);
        for (int y = 0; y < clearH; y++) {
            uint32_t *line = (uint32_t *) ((uint8_t *) pixels + (size_t) y * info.stride);
            for (int x = 0; x < clearW; x++) {
                line[x] = bgColor;
            }
        }
    } else if (ext && dispose(ext) == 3 && frameIndex > 1) {
        drawFrame(gif, gifBean, info, pixels, frameIndex - 2, depth + 1);
    }

    if (frame->RasterBits == nullptr || frameInfo->Width <= 0 || frameInfo->Height <= 0) {
        int d = ext ? delay_ms(ext) : 100;
        return d >= 20 ? d : 100;
    }

    if (frameInfo->Interlace) {
        static const int interlaceOffset[] = {0, 4, 2, 1};
        static const int interlaceJump[] = {8, 8, 4, 2};
        int srcRow = 0;
        for (int pass = 0; pass < 4; pass++) {
            for (int dy = interlaceOffset[pass]; dy < frameInfo->Height && srcRow < frameInfo->Height; dy += interlaceJump[pass], srcRow++) {
                int y = frameInfo->Top + dy;
                if (y < 0 || y >= bmpHeight) continue;
                uint32_t *line = (uint32_t *) ((uint8_t *) pixels + (size_t) y * info.stride);
                for (int dx = 0; dx < frameInfo->Width; dx++) {
                    int x = frameInfo->Left + dx;
                    if (x < 0 || x >= bmpWidth) continue;
                    int loc = srcRow * frameInfo->Width + dx;
                    uint8_t idx = frame->RasterBits[loc];
                    if (ext && idx == trans_index(ext) && transparency(ext)) continue;
                    GifColorType *color = (ext && idx == trans_index(ext))
                            ? bg
                            : (idx < colorMap->ColorCount ? &colorMap->Colors[idx] : nullptr);
                    if (color) {
                        line[x] = argb(255, color->Red, color->Green, color->Blue);
                    }
                }
            }
        }
    } else {
        for (int dy = 0; dy < frameInfo->Height; dy++) {
            int y = frameInfo->Top + dy;
            if (y < 0 || y >= bmpHeight) continue;
            uint32_t *line = (uint32_t *) ((uint8_t *) pixels + (size_t) y * info.stride);
            for (int dx = 0; dx < frameInfo->Width; dx++) {
                int x = frameInfo->Left + dx;
                if (x < 0 || x >= bmpWidth) continue;
                int loc = dy * frameInfo->Width + dx;
                uint8_t idx = frame->RasterBits[loc];
                if (ext && idx == trans_index(ext) && transparency(ext)) continue;
                GifColorType *color = (ext && idx == trans_index(ext))
                        ? bg
                        : (idx < colorMap->ColorCount ? &colorMap->Colors[idx] : nullptr);
                if (color) {
                    line[x] = argb(255, color->Red, color->Green, color->Blue);
                }
            }
        }
    }

    int d = ext ? delay_ms(ext) : 100;
    return d >= 20 ? d : 100;
}

extern "C"
JNIEXPORT jint JNICALL
Java_app_hitomi_core_util_GifHandler_updateFrame__JLandroid_graphics_Bitmap_2(JNIEnv *env,
                                                                              jobject instance,
                                                                              jlong ndkGif,
                                                                              jobject bitmap) {
    GifFileType *gifFileType = (GifFileType *) (intptr_t) ndkGif;
    if (gifFileType == nullptr || bitmap == nullptr) {
        return -1;
    }
    GifBean *gifBean = (GifBean *) gifFileType->UserData;
    if (gifBean == nullptr || gifBean->total_frame <= 0) {
        return -1;
    }

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        return -1;
    }

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
        pixels == nullptr) {
        return -1;
    }

    int frameToDraw = gifBean->current_frame;
    if (frameToDraw < 0 || frameToDraw >= gifBean->total_frame) {
        frameToDraw = 0;
    }
    int delayVal = drawFrame(gifFileType, gifBean, info, pixels, frameToDraw, 0);
    if (gifBean->delays != nullptr && gifBean->delays[frameToDraw] >= 20) {
        delayVal = gifBean->delays[frameToDraw];
    }

    gifBean->current_frame = (frameToDraw + 1) % gifBean->total_frame;
    AndroidBitmap_unlockPixels(env, bitmap);
    return delayVal;
}
