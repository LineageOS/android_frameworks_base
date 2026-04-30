/*
 * Copyright (C) 2026 The Android Open Source Project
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

#include "jni.h"
#include <android/gui/ITransactionHangCallback.h>
#include <android/gui/ITransactionReadyCallback.h>

#include <gui/BLASTBufferQueue.h>
#include <gui/SurfaceComposerClient.h>
#include <nativehelper/JNIHelp.h>
#include <private/gui/ComposerService.h>

namespace android {

class BLASTBufferQueueTestHelper {
public:
    static sp<SurfaceControl> getSurfaceControl(const sp<BLASTBufferQueue>& bbq) {
        std::lock_guard lock(bbq->mMutex);
        return bbq->mState.surfaceControl;
    }

    static bool getUpdateDestinationFrame(const sp<BLASTBufferQueue>& bbq) {
        std::lock_guard lock(bbq->mMutex);
        return bbq->mState.updateDestinationFrame;
    }

    static bool hasTransactionReadyCallback(const sp<BLASTBufferQueue>& bbq) {
        std::lock_guard lock(bbq->mMutex);
        return bbq->mState.transactionReadyCallback != nullptr;
    }

    static bool transactionIsStaged(const sp<BLASTBufferQueue>& bbq) {
        std::lock_guard lock(bbq->mMutex);
        return !bbq->mPendingTransactions.empty();
    }

    static void triggerTransactionHangCallback(const sp<BLASTBufferQueue>& bbq,
                                               const std::string& reason) {
        if (bbq->mState.transactionHangCallback) {
            bbq->callTransactionHangCallback(*bbq->mState.transactionHangCallback, reason);
        }
    }

    static void triggerTransactionReadyCallback(const sp<BLASTBufferQueue>& bbq,
                                                const SurfaceComposerClient::Transaction& t) {
        std::lock_guard lock(bbq->mMutex);
        if (bbq->mState.transactionReadyCallback) {
            bbq->callTransactionReadyCallback(*bbq->mState.transactionReadyCallback, t);
        }
    }

    static bool verifyMergedTransactionAlpha(const sp<BLASTBufferQueue>& bbq,
                                             const sp<SurfaceControl>& sc, float expectedAlpha) {
        std::lock_guard lock(bbq->mMutex);
        if (bbq->mPendingTransactions.empty()) {
            ALOGE("verifyMergedTransactionAlpha: mPendingTransactions is empty");
            return false;
        }

        const auto& pendingTransactionTuple = bbq->mPendingTransactions.back();
        const auto& pendingTransaction = std::get<1>(pendingTransactionTuple);
        const auto& composerStates = pendingTransaction.mState.mComposerStates;
        for (const auto& composerState : composerStates) {
            if (composerState.state.surface == sc->getHandle()) {
                if ((composerState.state.what & layer_state_t::eAlphaChanged) &&
                    std::abs(composerState.state.color.a - expectedAlpha) < 0.001f) {
                    return true;
                } else {
                    ALOGE("verifyMergedTransactionAlpha: Alpha not matched. Expected: %f, Actual: "
                          "%f, What: %s",
                          expectedAlpha, (float)composerState.state.color.a,
                          composerState.state.what.to_string().c_str());
                    return false;
                }
            }
        }

        ALOGE("verifyMergedTransactionAlpha: SurfaceControl not found in transaction states");
        return false;
    }
};

static void nativeCallTransactionHangCallbackFromUnattachedThread(JNIEnv* /* env */,
                                                                   jclass /* clazz */,
                                                                   jlong bbqPtr) {
    if (bbqPtr == 0) {
        return;
    }

    auto bbq = sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(bbqPtr));

    std::thread unattachedThread([bbq]() {
        BLASTBufferQueueTestHelper::triggerTransactionHangCallback(bbq, "Test hang reason");
    });
    unattachedThread.join();
}

static void nativeCallTransactionReadyCallbackFromUnattachedThread(JNIEnv* /* env */,
                                                                   jclass /* clazz */,
                                                                   jlong bbqPtr) {
    if (bbqPtr == 0) {
        return;
    }

    auto bbq = reinterpret_cast<BLASTBufferQueue*>(bbqPtr);

    std::thread unattachedThread([bbq]() {
        SurfaceComposerClient::Transaction transaction;
        BLASTBufferQueueTestHelper::triggerTransactionReadyCallback(bbq, transaction);
    });
    unattachedThread.join();
}

static void nativeDestroyOnUnattachedThread(JNIEnv* /* env */, jclass /* clazz */, jlong bbqPtr) {
    if (bbqPtr == 0) {
        return;
    }

    auto bbq = reinterpret_cast<BLASTBufferQueue*>(bbqPtr);

    std::thread unattachedThread([bbq]() {
        bbq->decStrong((void*)nativeDestroyOnUnattachedThread);
    });
    unattachedThread.join();
}

static jlong nativeGetBBQSurfaceControl(JNIEnv* /* env */, jclass, jlong bbqPtr) {
    if (bbqPtr == 0) {
        ALOGE("nativeGetBBQSurfaceControl: bbqPtr is null");
        return 0;
    }

    sp<BLASTBufferQueue> bbq =
            sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(bbqPtr));
    return reinterpret_cast<jlong>(BLASTBufferQueueTestHelper::getSurfaceControl(bbq).get());
}

static jboolean nativeGetUpdateDestinationFrame(JNIEnv* /* env */, jclass, jlong bbqPtr) {
    if (bbqPtr == 0) {
        ALOGE("nativeGetUpdateDestinationFrame: bbqPtr is null");
        return false;
    }

    sp<BLASTBufferQueue> bbq =
            sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(bbqPtr));
    return BLASTBufferQueueTestHelper::getUpdateDestinationFrame(bbq);
}

static jboolean nativeHasTransactionReadyCallback(JNIEnv* /* env */, jclass, jlong bbqPtr) {
    if (bbqPtr == 0) {
        ALOGE("nativeHasTransactionReadyCallback: bbqPtr is null");
        return false;
    }

    sp<BLASTBufferQueue> bbq =
            sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(bbqPtr));
    return BLASTBufferQueueTestHelper::hasTransactionReadyCallback(bbq);
}

static jboolean nativeIsBBQSurfaceControl(JNIEnv* /* env */, jclass, jlong bbqPtr, jlong scPtr) {
    if (bbqPtr == 0) {
        ALOGE("nativeIsBBQSurfaceControl: bbqPtr is null");
        return false;
    }
    if (scPtr == 0) {
        ALOGE("nativeIsBBQSurfaceControl: scPtr is null");
        return false;
    }

    sp<BLASTBufferQueue> bbq =
            sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(bbqPtr));
    SurfaceControl* sc = reinterpret_cast<SurfaceControl*>(scPtr);
    return sc == BLASTBufferQueueTestHelper::getSurfaceControl(bbq).get();
}

static jboolean nativeIsSameSurface(JNIEnv* /* env */, jclass, jlong scPtr1, jlong scPtr2) {
    if (scPtr1 == 0) {
        ALOGE("nativeIsSameSurface: scPtr1 is null");
        return false;
    }
    if (scPtr2 == 0) {
        ALOGE("nativeIsSameSurface: scPtr2 is null");
        return false;
    }

    SurfaceControl* sc1 = reinterpret_cast<SurfaceControl*>(scPtr1);
    SurfaceControl* sc2 = reinterpret_cast<SurfaceControl*>(scPtr2);
    return SurfaceControl::isSameSurface(sp<SurfaceControl>::fromExisting(sc1),
                                         sp<SurfaceControl>::fromExisting(sc2));
}

static jboolean nativeTransactionIsStaged(JNIEnv* /* env */, jclass /* clazz */, jlong bbqPtr) {
    if (bbqPtr == 0) {
        ALOGE("nativeTransactionIsStaged: bbqPtr is null");
        return false;
    }

    sp<BLASTBufferQueue> bbq = reinterpret_cast<BLASTBufferQueue*>(bbqPtr);
    return BLASTBufferQueueTestHelper::transactionIsStaged(bbq);
}

static jboolean nativeTransactionsAreEqual(JNIEnv* /* env */, jclass, jlong t1Ptr, jlong t2Ptr) {
    class TestTransaction : public SurfaceComposerClient::Transaction {
    public:
        bool isSame(const SurfaceComposerClient::Transaction& other) {
            return mState == reinterpret_cast<const TestTransaction&>(other).mState;
        }
    };

    if (t1Ptr == 0) {
        ALOGE("nativeTransactionsAreEqual: t1Ptr is null");
        return false;
    }
    if (t2Ptr == 0) {
        ALOGE("nativeTransactionsAreEqual: t2Ptr is null");
        return false;
    }

    TestTransaction* t1 = reinterpret_cast<TestTransaction*>(t1Ptr);
    SurfaceComposerClient::Transaction* t2 =
            reinterpret_cast<SurfaceComposerClient::Transaction*>(t2Ptr);

    return t1->isSame(*t2);
}

static void nativeTriggerTransactionHangCallback(JNIEnv* env, jclass, jlong bbqPtr,
                                                 jstring reason) {
    if (bbqPtr == 0) {
        ALOGE("nativeTriggerTransactionHangCallback: bbqPtr is null");
        return;
    }

    sp<BLASTBufferQueue> bbq =
            sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(bbqPtr));

    const char* reasonCStr = env->GetStringUTFChars(reason, nullptr);
    BLASTBufferQueueTestHelper::triggerTransactionHangCallback(bbq, reasonCStr);
    env->ReleaseStringUTFChars(reason, reasonCStr);
}

static void nativeTriggerTransactionReadyCallback(JNIEnv* /* env */, jclass, jlong bbqPtr,
                                                  jlong transactionPtr) {
    if (bbqPtr == 0) {
        ALOGE("nativeTriggerTransactionReadyCallback: bbqPtr is null");
        return;
    }

    sp<BLASTBufferQueue> bbq =
            sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(bbqPtr));
    SurfaceComposerClient::Transaction* t =
            reinterpret_cast<SurfaceComposerClient::Transaction*>(transactionPtr);
    BLASTBufferQueueTestHelper::triggerTransactionReadyCallback(bbq, *t);
}

static jboolean nativeVerifyMergedTransactionAlpha(JNIEnv* /*env*/, jclass /*clazz*/, jlong bbqPtr,
                                                   jlong scPtr, jfloat expectedAlpha) {
    if (bbqPtr == 0) {
        ALOGE("nativeVerifyMergedTransactionAlpha: bbqPtr is null");
        return false;
    }
    if (scPtr == 0) {
        ALOGE("nativeVerifyMergedTransactionAlpha: scPtr is null");
        return false;
    }

    sp<BLASTBufferQueue> bbq = reinterpret_cast<BLASTBufferQueue*>(bbqPtr);
    sp<SurfaceControl> sc = reinterpret_cast<SurfaceControl*>(scPtr);
    return BLASTBufferQueueTestHelper::verifyMergedTransactionAlpha(bbq, sc, expectedAlpha);
}

extern "C" jint JNI_OnLoad(JavaVM* vm, void* /* reserved */)
{
    JNIEnv* env;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }

    const JNINativeMethod methodTable[] = {
            {"nativeCallTransactionHangCallbackFromUnattachedThread", "(J)V",
             (void*)nativeCallTransactionHangCallbackFromUnattachedThread},
            {"nativeCallTransactionReadyCallbackFromUnattachedThread", "(J)V",
             (void*)nativeCallTransactionReadyCallbackFromUnattachedThread},
            {"nativeDestroyOnUnattachedThread", "(J)V", (void*)nativeDestroyOnUnattachedThread},
            {"nativeGetBBQSurfaceControl", "(J)J", (void*)nativeGetBBQSurfaceControl},
            {"nativeGetUpdateDestinationFrame", "(J)Z", (void*)nativeGetUpdateDestinationFrame},
            {"nativeHasTransactionReadyCallback", "(J)Z", (void*)nativeHasTransactionReadyCallback},
            {"nativeIsBBQSurfaceControl", "(JJ)Z", (void*)nativeIsBBQSurfaceControl},
            {"nativeIsSameSurface", "(JJ)Z", (void*)nativeIsSameSurface},
            {"nativeTransactionIsStaged", "(J)Z", (void*)nativeTransactionIsStaged},
            {"nativeTransactionsAreEqual", "(JJ)Z", (void*)nativeTransactionsAreEqual},
            {"nativeTriggerTransactionHangCallback", "(JLjava/lang/String;)V",
             (void*)nativeTriggerTransactionHangCallback},
            {"nativeTriggerTransactionReadyCallback", "(JJ)V",
             (void*)nativeTriggerTransactionReadyCallback},
            {"nativeVerifyMergedTransactionAlpha", "(JJF)Z",
             (void*)nativeVerifyMergedTransactionAlpha},
    };

    jniRegisterNativeMethods(env, "android/graphics/BLASTBufferQueueTest", methodTable,
                sizeof(methodTable) / sizeof(JNINativeMethod));

    return JNI_VERSION_1_6;
}

} // namespace android
