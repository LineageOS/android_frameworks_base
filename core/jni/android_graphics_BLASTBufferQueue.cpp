/*
 * Copyright (C) 2019 The Android Open Source Project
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

#define LOG_TAG "BLASTBufferQueue"

#include <android/gui/ITransactionHangCallback.h>
#include <android/gui/ITransactionReadyCallback.h>
#include <android_os_Parcel.h>
#include <android_runtime/AndroidRuntime.h>
#include <android_runtime/android_view_Surface.h>
#include <android_util_Binder.h>
#include <gui/BLASTBufferQueue.h>
#include <gui/CornerRadii.h>
#include <gui/Surface.h>
#include <gui/SurfaceComposerClient.h>
#include <nativehelper/JNIHelp.h>
#include <utils/Log.h>
#include <utils/RefBase.h>
#include <utils/StrongPointer.h>

#include "core_jni_helpers.h"

namespace android {

static struct {
    jclass clazz;
    jmethodID ctor;
} gTransactionClassInfo;

struct {
    jmethodID accept;
} gTransactionConsumer;

static JNIEnv* getenv(JavaVM* vm) {
    JNIEnv* env;
    auto result = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (result == JNI_EDETACHED) {
        if (vm->AttachCurrentThreadAsDaemon(&env, nullptr) != JNI_OK) {
            LOG_ALWAYS_FATAL("Failed to AttachCurrentThread!");
        }
    } else if (result != JNI_OK) {
        LOG_ALWAYS_FATAL("Failed to get JNIEnv for JavaVM: %p", vm);
    }
    return env;
}

struct {
    jmethodID onWaitForBufferRelease;
} gWaitForBufferReleaseCallback;

class WaitForBufferReleaseCallbackWrapper
      : public LightRefBase<WaitForBufferReleaseCallbackWrapper> {
public:
    explicit WaitForBufferReleaseCallbackWrapper(JNIEnv* env, jobject jobject) {
        env->GetJavaVM(&mVm);
        mWaitForBufferReleaseObject = env->NewGlobalRef(jobject);
        LOG_ALWAYS_FATAL_IF(!mWaitForBufferReleaseObject, "Failed to make global ref");
    }

    ~WaitForBufferReleaseCallbackWrapper() {
        if (mWaitForBufferReleaseObject != nullptr) {
            getenv(mVm)->DeleteGlobalRef(mWaitForBufferReleaseObject);
            mWaitForBufferReleaseObject = nullptr;
        }
    }

    void onWaitForBufferRelease(const nsecs_t durationNanos) {
        JNIEnv* env = getenv(mVm);
        getenv(mVm)->CallVoidMethod(mWaitForBufferReleaseObject,
                                    gWaitForBufferReleaseCallback.onWaitForBufferRelease,
                                    durationNanos);
        DieIfException(env, "Uncaught exception in WaitForBufferReleaseCallback.");
    }

private:
    JavaVM* mVm;
    jobject mWaitForBufferReleaseObject;
};

struct {
    jmethodID onCornerRadiiChanged;
} gCornerRadiiCallback;

class CornerRadiiCallbackWrapper : public LightRefBase<CornerRadiiCallbackWrapper> {
public:
    explicit CornerRadiiCallbackWrapper(JNIEnv* env, jobject jobject) {
        env->GetJavaVM(&mVm);
        mCornerRadiiCallbackObject = env->NewGlobalRef(jobject);
        LOG_ALWAYS_FATAL_IF(!mCornerRadiiCallbackObject, "Failed to make global ref");
    }

    ~CornerRadiiCallbackWrapper() {
        if (mCornerRadiiCallbackObject != nullptr) {
            getenv(mVm)->DeleteGlobalRef(mCornerRadiiCallbackObject);
            mCornerRadiiCallbackObject = nullptr;
        }
    }

    void onCornerRadiiChanged(const gui::CornerRadii cornerRadii) {
        JNIEnv* env = getenv(mVm);
        ScopedLocalRef<jfloatArray> javaCornerRadiiArray(env, env->NewFloatArray(4));
        if (javaCornerRadiiArray == nullptr) {
            ALOGE("Failed to create new Java float array for cornerRadii");
            return;
        }

        jfloat tempCornerRadii[4];
        tempCornerRadii[0] = cornerRadii.topLeft.x;
        tempCornerRadii[1] = cornerRadii.topRight.x;
        tempCornerRadii[2] = cornerRadii.bottomLeft.x;
        tempCornerRadii[3] = cornerRadii.bottomRight.x;

        env->SetFloatArrayRegion(javaCornerRadiiArray.get(), 0, 4, tempCornerRadii);
        getenv(mVm)->CallVoidMethod(mCornerRadiiCallbackObject,
                                    gCornerRadiiCallback.onCornerRadiiChanged,
                                    javaCornerRadiiArray.get());

        DieIfException(env, "Uncaught exception in CornerRadiiCallback.");
    }

private:
    JavaVM* mVm;
    jobject mCornerRadiiCallbackObject;
};

static BLASTBufferQueue::PerformOnJVMAttachedThread createPerformThunk(JNIEnv* env) {
    JavaVM* vm = nullptr;
    env->GetJavaVM(&vm);
    return [vm](std::function<void()> func, std::binary_semaphore& semaphore) {
        JNIEnv* env = nullptr;
        bool shouldDetach = false;

        if (vm->GetEnv((void**)&env, JNI_VERSION_1_4) != JNI_OK) {
            if (vm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
                shouldDetach = true;
            } else {
                ALOGE("Failed to attach current thread to JVM in BBQ JNI perform thunk");
                env = nullptr;
            }
        }

        if (env != nullptr) {
            func();

            if (shouldDetach) {
                vm->DetachCurrentThread();
            }
        } else {
            ALOGE("Unable to attach current thread to JVM in BBQ JNI perform thunk");
        }

        semaphore.release();
    };
}


static jlong nativeCreate(JNIEnv* env, jclass clazz, jstring jName,
                          jboolean updateDestinationFrame) {
    ScopedUtfChars name(env, jName);
    sp<BLASTBufferQueue> queue = sp<BLASTBufferQueue>::make(name.c_str(), updateDestinationFrame);
    queue->setPerformOnJVMAttachedThread(createPerformThunk(env));
    queue->incStrong((void*)nativeCreate);
    return reinterpret_cast<jlong>(queue.get());
}

static void nativeDestroy(JNIEnv* env, jclass clazz, jlong ptr) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    queue->decStrong((void*)nativeCreate);
}

static jobject nativeGetSurface(JNIEnv* env, jclass clazz, jlong ptr,
                                jboolean includeSurfaceControlHandle) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    return android_view_Surface_createFromSurface(env,
                                                  queue->getSurface(includeSurfaceControlHandle));
}

static bool nativeSyncNextTransaction(JNIEnv* env, jclass clazz, jlong ptr, jobject callback,
                                      jboolean acquireSingleBuffer) {
    LOG_ALWAYS_FATAL_IF(callback == nullptr,
                        "callback passed in to syncNextTransaction must not be NULL");

    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    sp<IBinder> binder = ibinderForJavaObject(env, callback);
    if (binder == nullptr) {
        return false;
    }
    auto aidlCallback = interface_cast<gui::ITransactionReadyCallback>(binder);
    return queue->syncNextTransaction(aidlCallback, acquireSingleBuffer);
}

static void nativeStopContinuousSyncTransaction(JNIEnv* env, jclass clazz, jlong ptr) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    queue->stopContinuousSyncTransaction();
}

static void nativeClearSyncTransaction(JNIEnv* env, jclass clazz, jlong ptr) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    queue->clearSyncTransaction();
}

static void nativeUpdate(JNIEnv* env, jclass clazz, jlong ptr, jlong surfaceControlPtr, jlong width,
                         jlong height, jint format) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    auto surfaceControl = SpFromRawPtr<SurfaceControl>(surfaceControlPtr);
    queue->update(surfaceControl, width, height, format);
}

static void nativeMergeWithNextTransaction(JNIEnv*, jclass clazz, jlong ptr, jlong transactionPtr,
                                           jlong framenumber) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    auto transaction = reinterpret_cast<SurfaceComposerClient::Transaction*>(transactionPtr);
    queue->mergeWithNextTransaction(transaction, CC_UNLIKELY(framenumber < 0) ? 0 : framenumber);
}

static jlong nativeGetLastAcquiredFrameNum(JNIEnv* env, jclass clazz, jlong ptr) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    return queue->getLastAcquiredFrameNum();
}

static void nativeApplyPendingTransactions(JNIEnv* env, jclass clazz, jlong ptr, jlong frameNum) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    queue->applyPendingTransactions(frameNum);
}

static bool nativeIsSameSurfaceControl(JNIEnv* env, jclass clazz, jlong ptr,
                                       jlong surfaceControlPtr) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    auto surfaceControl = SpFromRawPtr<SurfaceControl>(surfaceControlPtr);
    return queue->isSameSurfaceControl(surfaceControl);
}

static void nativeSetTransactionHangCallback(JNIEnv* env, jclass clazz, jlong ptr,
                                             jobject transactionHangCallback) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    if (transactionHangCallback == nullptr) {
        queue->setTransactionHangCallback(nullptr);
    } else {
        sp<IBinder> binder = ibinderForJavaObject(env, transactionHangCallback);
        if (binder != nullptr) {
            auto callback = interface_cast<gui::ITransactionHangCallback>(binder);
            queue->setTransactionHangCallback(callback);
        }
    }
}

static jobject nativeGatherPendingTransactions(JNIEnv* env, jclass clazz, jlong ptr,
                                               jlong frameNum) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    SurfaceComposerClient::Transaction* transaction = queue->gatherPendingTransactions(frameNum);
    return env->NewObject(gTransactionClassInfo.clazz, gTransactionClassInfo.ctor,
                          reinterpret_cast<jlong>(transaction));
}

static void nativeSetApplyToken(JNIEnv* env, jclass clazz, jlong ptr, jobject applyTokenObject) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    sp<IBinder> token(ibinderForJavaObject(env, applyTokenObject));
    return queue->setApplyToken(std::move(token));
}

static void nativeSetCornerRadiiCallback(JNIEnv* env, jclass clazz, jlong ptr,
                                         jobject cornerRadiiCallback) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    if (cornerRadiiCallback == nullptr) {
        queue->setCornerRadiiCallback(nullptr);
    } else {
        auto wrapper = sp<CornerRadiiCallbackWrapper>::make(env, cornerRadiiCallback);
        queue->setCornerRadiiCallback([wrapper](const gui::CornerRadii cornerRadii) {
            wrapper->onCornerRadiiChanged(cornerRadii);
        });
    }
}

static void nativeSetWaitForBufferReleaseCallback(JNIEnv* env, jclass clazz, jlong ptr,
                                                  jobject waitForBufferReleaseCallback) {
    auto queue = reinterpret_cast<BLASTBufferQueue*>(ptr);
    if (waitForBufferReleaseCallback == nullptr) {
        queue->setWaitForBufferReleaseCallback(nullptr);
    } else {
        auto wrapper =
                sp<WaitForBufferReleaseCallbackWrapper>::make(env, waitForBufferReleaseCallback);
        queue->setWaitForBufferReleaseCallback([wrapper](const nsecs_t durationNanos) {
            wrapper->onWaitForBufferRelease(durationNanos);
        });
    }
}

// Wrapper to ensure that the nativeAidl* functions below only access the BBQ through the
// AIDL-compatible IBLASTBufferQueue interface
template <typename F>
auto withIBLASTBufferQueue(jlong ptr, F&& func) {
    auto queue = sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(ptr));
    LOG_ALWAYS_FATAL_IF(queue == nullptr, "BLASTBufferQueue is null");
    gui::IBLASTBufferQueue* ibbq = queue.get();
    return func(ibbq);
}

static bool nativeAidlSyncNextTransaction(JNIEnv* env, jclass clazz, jlong ptr, jobject callback,
                                          jboolean acquireSingleBuffer) {
    return withIBLASTBufferQueue(ptr, [&](gui::IBLASTBufferQueue* ibbq) {
        LOG_ALWAYS_FATAL_IF(callback == nullptr,
                            "callback passed in to syncNextTransaction must not be NULL");
        sp<IBinder> binder = ibinderForJavaObject(env, callback);
        if (binder == nullptr) {
            return false;
        }
        auto aidlCallback = interface_cast<gui::ITransactionReadyCallback>(binder);
        bool success = false;
        ibbq->syncNextTransaction(acquireSingleBuffer, aidlCallback, &success);
        return success;
    });
}

static void nativeAidlStopContinuousSyncTransaction(JNIEnv* env, jclass clazz, jlong ptr) {
    withIBLASTBufferQueue(ptr, [&](gui::IBLASTBufferQueue* ibbq) {
        ibbq->stopContinuousSyncTransaction();
    });
}

static void nativeAidlUpdate(JNIEnv* env, jclass clazz, jlong ptr, jlong surfaceControlPtr,
                             jlong width, jlong height, jint format) {
    withIBLASTBufferQueue(ptr, [&](gui::IBLASTBufferQueue* ibbq) {
        auto surfaceControl = SpFromRawPtr<SurfaceControl>(surfaceControlPtr);
        ibbq->update(surfaceControl, width, height, format);
    });
}

static void nativeAidlMergeWithNextTransaction(JNIEnv*, jclass clazz, jlong ptr,
                                               jlong transactionPtr) {
    withIBLASTBufferQueue(ptr, [&](gui::IBLASTBufferQueue* ibbq) {
        auto transaction = reinterpret_cast<SurfaceComposerClient::Transaction*>(transactionPtr);
        ibbq->mergeWithNextTransaction(transaction);
    });
}

static void nativeAidlSetRemoteForTest(JNIEnv* env, jclass clazz, jlong ptr,
                                       jobject remoteBbqBinderObj) {
    withIBLASTBufferQueue(ptr, [&](gui::IBLASTBufferQueue* ibbq) {
        sp<IBinder> binder = ibinderForJavaObject(env, remoteBbqBinderObj);
        sp<gui::IBLASTBufferQueue> remoteBBQ = interface_cast<gui::IBLASTBufferQueue>(binder);
        gui::BLASTBufferQueueState state;
        ibbq->setRemote(remoteBBQ, &state);
    });
}

static jobject nativeAidlGetSurfaceForPixelCopy(JNIEnv* env, jclass clazz, jlong ptr) {
    return withIBLASTBufferQueue(ptr, [&](gui::IBLASTBufferQueue* ibbq) {
        android::view::Surface surface;
        binder::Status status = ibbq->getSurfaceForPixelCopy(&surface);
        if (!status.isOk()) {
            return (jobject)nullptr;
        }
        return android_view_Surface_createFromSurface(env, surface.toSurface());
    });
}

static jobject nativeGetIBinder(JNIEnv* env, jclass clazz, jlong ptr) {
    auto queue = sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(ptr));
    if (queue == nullptr) {
        return nullptr;
    }
    sp<IBinder> binder = IInterface::asBinder(queue);
    return android::javaObjectForIBinder(env, binder);
}

static const JNINativeMethod gMethods[] = {
        /* name, signature, funcPtr */
        // clang-format off
        {"nativeCreate", "(Ljava/lang/String;Z)J", (void*)nativeCreate},
        {"nativeGetSurface", "(JZ)Landroid/view/Surface;", (void*)nativeGetSurface},
        {"nativeDestroy", "(J)V", (void*)nativeDestroy},
        {"nativeSyncNextTransaction", "(JLandroid/gui/ITransactionReadyCallback;Z)Z",
         (void*)nativeSyncNextTransaction},
        {"nativeStopContinuousSyncTransaction", "(J)V", (void*)nativeStopContinuousSyncTransaction},
        {"nativeClearSyncTransaction", "(J)V", (void*)nativeClearSyncTransaction},
        {"nativeUpdate", "(JJJJI)V", (void*)nativeUpdate},
        {"nativeMergeWithNextTransaction", "(JJJ)V", (void*)nativeMergeWithNextTransaction},
        {"nativeGetLastAcquiredFrameNum", "(J)J", (void*)nativeGetLastAcquiredFrameNum},
        {"nativeApplyPendingTransactions", "(JJ)V", (void*)nativeApplyPendingTransactions},
        {"nativeIsSameSurfaceControl", "(JJ)Z", (void*)nativeIsSameSurfaceControl},
        {"nativeGatherPendingTransactions", "(JJ)Landroid/view/SurfaceControl$Transaction;", (void*)nativeGatherPendingTransactions},
        {"nativeSetTransactionHangCallback",
         "(JLandroid/gui/ITransactionHangCallback;)V",
         (void*)nativeSetTransactionHangCallback},
        {"nativeSetApplyToken", "(JLandroid/os/IBinder;)V", (void*)nativeSetApplyToken},
        {"nativeSetWaitForBufferReleaseCallback",
         "(JLandroid/graphics/BLASTBufferQueue$WaitForBufferReleaseCallback;)V",
         (void*)nativeSetWaitForBufferReleaseCallback},
        {"nativeSetCornerRadiiCallback",
         "(JLandroid/graphics/BLASTBufferQueue$CornerRadiiCallback;)V",
         (void*)nativeSetCornerRadiiCallback},
        {"nativeGetIBinder", "(J)Landroid/os/IBinder;", (void*)nativeGetIBinder},
        {"nativeAidlSyncNextTransaction", "(JLandroid/gui/ITransactionReadyCallback;Z)Z",
         (void*)nativeAidlSyncNextTransaction},
        {"nativeAidlStopContinuousSyncTransaction", "(J)V",
         (void*)nativeAidlStopContinuousSyncTransaction},
        {"nativeAidlUpdate", "(JJJJI)V", (void*)nativeAidlUpdate},
        {"nativeAidlMergeWithNextTransaction", "(JJ)V", (void*)nativeAidlMergeWithNextTransaction},
        {"nativeAidlSetRemoteForTest", "(JLandroid/os/IBinder;)V",
         (void*)nativeAidlSetRemoteForTest},
        {"nativeAidlGetSurfaceForPixelCopy", "(J)Landroid/view/Surface;",
         (void*)nativeAidlGetSurfaceForPixelCopy},
        // clang-format on
};

int register_android_graphics_BLASTBufferQueue(JNIEnv* env) {
    int res = jniRegisterNativeMethods(env, "android/graphics/BLASTBufferQueue",
            gMethods, NELEM(gMethods));
    LOG_ALWAYS_FATAL_IF(res < 0, "Unable to register native methods.");

    jclass transactionClazz = FindClassOrDie(env, "android/view/SurfaceControl$Transaction");
    gTransactionClassInfo.clazz = MakeGlobalRefOrDie(env, transactionClazz);
    gTransactionClassInfo.ctor =
            GetMethodIDOrDie(env, gTransactionClassInfo.clazz, "<init>", "(J)V");

    jclass consumer = FindClassOrDie(env, "java/util/function/Consumer");
    gTransactionConsumer.accept =
            GetMethodIDOrDie(env, consumer, "accept", "(Ljava/lang/Object;)V");
    jclass waitForBufferReleaseClass =
            FindClassOrDie(env, "android/graphics/BLASTBufferQueue$WaitForBufferReleaseCallback");
    gWaitForBufferReleaseCallback.onWaitForBufferRelease =
            GetMethodIDOrDie(env, waitForBufferReleaseClass, "onWaitForBufferRelease", "(J)V");
    jclass cornerRadiiCallbackClass =
            FindClassOrDie(env, "android/graphics/BLASTBufferQueue$CornerRadiiCallback");
    gCornerRadiiCallback.onCornerRadiiChanged =
            GetMethodIDOrDie(env, cornerRadiiCallbackClass, "onCornerRadiiChanged", "([F)V");

    return 0;
}

} // namespace android
