/*
 * Copyright (C) 2021 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#include <android/hardware_buffer.h>
#include <android/hardware_buffer_jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/surface_control.h>
#include <jni.h>
#include <system/window.h>

struct MyWrapper {
    MyWrapper(ANativeWindow* parent) {
        surfaceControl = ASurfaceControl_createFromWindow(parent, "PenLayer");
    }

    ~MyWrapper() { ASurfaceControl_release(surfaceControl); }

    void setBuffer(AHardwareBuffer* buffer) {
        ASurfaceTransaction* transaction = ASurfaceTransaction_create();
        ASurfaceTransaction_setBuffer(transaction, surfaceControl, buffer, -1);
        ASurfaceTransaction_setVisibility(transaction, surfaceControl,
                                          ASURFACE_TRANSACTION_VISIBILITY_SHOW);
        ASurfaceTransaction_apply(transaction);
        ASurfaceTransaction_delete(transaction);
    }

    ASurfaceControl* surfaceControl = nullptr;
};

extern "C" JNIEXPORT jlong JNICALL
Java_com_android_test_hwui_FrontBufferedLayer_nCreate(JNIEnv* env, jclass, jobject jSurface) {
    ANativeWindow* window = ANativeWindow_fromSurface(env, jSurface);
    MyWrapper* wrapper = new MyWrapper(window);
    ANativeWindow_release(window);
    return reinterpret_cast<jlong>(wrapper);
}

extern "C" JNIEXPORT void JNICALL
Java_com_android_test_hwui_FrontBufferedLayer_nDestroy(JNIEnv*, jclass, jlong ptr) {
    MyWrapper* wrapper = reinterpret_cast<MyWrapper*>(ptr);
    delete wrapper;
}

extern "C" JNIEXPORT void JNICALL Java_com_android_test_hwui_FrontBufferedLayer_nUpdateBuffer(
        JNIEnv* env, jclass, jlong ptr, jobject jbuffer) {
    MyWrapper* wrapper = reinterpret_cast<MyWrapper*>(ptr);
    AHardwareBuffer* buffer = AHardwareBuffer_fromHardwareBuffer(env, jbuffer);
    wrapper->setBuffer(buffer);
}

class ScaleModeProducer {
public:
    ScaleModeProducer(ANativeWindow* window) : mWindow(window) {
        ANativeWindow_acquire(mWindow);
        native_window_set_buffers_dimensions(mWindow, 480, 320);
        native_window_set_buffers_format(mWindow, AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM);
        native_window_set_usage(mWindow, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN);
        // Default to SCALE_TO_WINDOW (1)
        setScalingMode(0);
    }

    ~ScaleModeProducer() {
        ANativeWindow_release(mWindow);
    }

    void setScalingMode(int index) {
        // Map Java index (0, 1, 2) to actual scaling modes (1, 2, 3)
        // 0: SCALE_TO_WINDOW (1)
        // 1: SCALE_CROP (2)
        // 2: NO_SCALE_CROP (3)
        mMode = index + 1;
        native_window_set_scaling_mode(mWindow, mMode);
    }

    void draw() {
        ANativeWindow_Buffer buffer;
        if (ANativeWindow_lock(mWindow, &buffer, nullptr) == 0) {
            uint32_t* bits = reinterpret_cast<uint32_t*>(buffer.bits);
            for (int y = 0; y < buffer.height; y++) {
                for (int x = 0; x < buffer.width; x++) {
                    uint32_t color = 0xFF000000; // Black
                    if (x == 0 || x == buffer.width - 1 || y == 0 || y == buffer.height - 1) {
                        color = 0xFF00FFFF; // 1px Yellow border
                    } else if (x < 80 || x >= 400) {
                        // Checkerboard padding
                        if (((x / 20) + (y / 20)) % 2 == 0) {
                            color = 0xFF444444; // Gray
                        } else {
                            color = 0xFF888888; // Light Gray
                        }
                    } else {
                        // Center square (320x320)
                        int cx = x - 80;
                        if (cx == y || (319 - cx) == y) {
                            color = 0xFFFFFFFF; // White 'X' lines
                        } else {
                            // Different color for each scaling mode
                            // AABBGGRR format (Alpha, Blue, Green, Red)
                            switch (mMode) {
                                case 1:
                                    color = 0xFF00FF00;
                                    break; // Green
                                case 2:
                                    color = 0xFFFF0000;
                                    break; // Blue
                                case 3:
                                    color = 0xFF00FFFF;
                                    break; // Yellow
                                default:
                                    color = 0xFF666666;
                                    break;
                            }
                        }
                    }
                    bits[x] = color;
                }
                bits += buffer.stride;
            }
            ANativeWindow_unlockAndPost(mWindow);
        }
    }

private:
    ANativeWindow* mWindow;
    int mMode = 1; // Default to SCALE_TO_WINDOW
};

extern "C" JNIEXPORT jlong JNICALL
Java_com_android_test_hwui_ScaleModeTextureView_nInit(JNIEnv* env, jclass, jobject jSurface) {
    ANativeWindow* window = ANativeWindow_fromSurface(env, jSurface);
    if (!window) return 0;
    ScaleModeProducer* producer = new ScaleModeProducer(window);
    ANativeWindow_release(window);
    return reinterpret_cast<jlong>(producer);
}

extern "C" JNIEXPORT void JNICALL Java_com_android_test_hwui_ScaleModeTextureView_nDraw(JNIEnv*,
                                                                                        jclass,
                                                                                        jlong ptr) {
    ScaleModeProducer* producer = reinterpret_cast<ScaleModeProducer*>(ptr);
    if (producer) producer->draw();
}

extern "C" JNIEXPORT void JNICALL Java_com_android_test_hwui_ScaleModeTextureView_nSetScalingMode(
        JNIEnv*, jclass, jlong ptr, jint mode) {
    ScaleModeProducer* producer = reinterpret_cast<ScaleModeProducer*>(ptr);
    if (producer) {
        producer->setScalingMode(mode);
        producer->draw();
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_android_test_hwui_ScaleModeTextureView_nDestroy(JNIEnv*, jclass, jlong ptr) {
    ScaleModeProducer* producer = reinterpret_cast<ScaleModeProducer*>(ptr);
    delete producer;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_android_test_hwui_ScaleModeSurfaceView_nInit(JNIEnv* env, jclass, jobject jSurface) {
    return Java_com_android_test_hwui_ScaleModeTextureView_nInit(env, nullptr, jSurface);
}

extern "C" JNIEXPORT void JNICALL Java_com_android_test_hwui_ScaleModeSurfaceView_nDraw(JNIEnv* env,
                                                                                        jclass,
                                                                                        jlong ptr) {
    Java_com_android_test_hwui_ScaleModeTextureView_nDraw(env, nullptr, ptr);
}

extern "C" JNIEXPORT void JNICALL Java_com_android_test_hwui_ScaleModeSurfaceView_nSetScalingMode(
        JNIEnv* env, jclass, jlong ptr, jint mode) {
    Java_com_android_test_hwui_ScaleModeTextureView_nSetScalingMode(env, nullptr, ptr, mode);
}

extern "C" JNIEXPORT void JNICALL
Java_com_android_test_hwui_ScaleModeSurfaceView_nDestroy(JNIEnv* env, jclass, jlong ptr) {
    Java_com_android_test_hwui_ScaleModeTextureView_nDestroy(env, nullptr, ptr);
}
