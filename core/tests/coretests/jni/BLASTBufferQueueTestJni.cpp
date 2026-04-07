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

namespace android {

class BLASTBufferQueueTestHelper {
public:
    static void triggerTransactionHangCallback(const sp<BLASTBufferQueue>& bbq,
                                               const std::string& reason) {
        if (bbq->mTransactionHangCallback) {
             bbq->mTransactionHangCallback->onTransactionHang(String16(reason.c_str()));
        }
    }

    static void triggerTransactionReadyCallback(const sp<BLASTBufferQueue>& bbq,
                                                const SurfaceComposerClient::Transaction& t) {
        std::lock_guard lock(bbq->mMutex);
        if (bbq->mTransactionReadyCallback) {
            bbq->mTransactionReadyCallback->onTransactionReady(t);
        }
    }
};

static void nativeTriggerTransactionHangCallback(JNIEnv* env, jclass, jlong ptr, jstring reason) {
    sp<BLASTBufferQueue> bbq =
            sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(ptr));

    const char* reasonCStr = env->GetStringUTFChars(reason, nullptr);
    BLASTBufferQueueTestHelper::triggerTransactionHangCallback(bbq, reasonCStr);
    env->ReleaseStringUTFChars(reason, reasonCStr);
}

static void nativeTriggerTransactionReadyCallback(JNIEnv*, jclass, jlong ptr,
                                                  jlong transactionPtr) {
    sp<BLASTBufferQueue> bbq =
            sp<BLASTBufferQueue>::fromExisting(reinterpret_cast<BLASTBufferQueue*>(ptr));
    SurfaceComposerClient::Transaction* t =
            reinterpret_cast<SurfaceComposerClient::Transaction*>(transactionPtr);
    BLASTBufferQueueTestHelper::triggerTransactionReadyCallback(bbq, *t);
}

class TestTransaction : public SurfaceComposerClient::Transaction {
public:
    bool isSame(const SurfaceComposerClient::Transaction& other) {
        return mState == reinterpret_cast<const TestTransaction&>(other).mState;
    }
};

static jboolean nativeTransactionsAreEqual(JNIEnv*, jclass, jlong t1Ptr, jlong t2Ptr) {
    if (t1Ptr == 0 || t2Ptr == 0) return false;
    TestTransaction* t1 = reinterpret_cast<TestTransaction*>(t1Ptr);
    SurfaceComposerClient::Transaction* t2 =
            reinterpret_cast<SurfaceComposerClient::Transaction*>(t2Ptr);
    return t1->isSame(*t2);
}

extern "C" jint JNI_OnLoad(JavaVM* vm, void* /* reserved */)
{
    JNIEnv* env;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }

    const JNINativeMethod methodTable[] = {
            {"nativeTriggerTransactionHangCallback", "(JLjava/lang/String;)V",
             (void*)nativeTriggerTransactionHangCallback},
            {"nativeTriggerTransactionReadyCallback", "(JJ)V",
             (void*)nativeTriggerTransactionReadyCallback},
            {"nativeTransactionsAreEqual", "(JJ)Z", (void*)nativeTransactionsAreEqual},
    };

    jniRegisterNativeMethods(env, "android/graphics/BLASTBufferQueueTest", methodTable,
                sizeof(methodTable) / sizeof(JNINativeMethod));

    return JNI_VERSION_1_6;
}

} // namespace android
