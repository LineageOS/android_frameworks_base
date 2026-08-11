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

#define LOG_TAG "ImageDecoderService"

#include <SkAndroidCodec.h>
#include <SkCodec.h>
#include <SkStream.h>
#include <aidl/android/graphics/BnImageDecoderService.h>
#include <android/binder_ibinder.h>
#include <android/native_service.h>
#include <fcntl.h>
#include <hwui/CodecRegistration.h>
#include <hwui/ImageDecoder.h>
#include <linux/memfd.h>
#include <log/log.h>
#include <sys/mman.h>
#include <sys/syscall.h>
#include <unistd.h>

using namespace aidl::android::graphics;
using namespace android;

class ImageDecoderService : public BnImageDecoderService {
public:
    virtual ~ImageDecoderService() = default;
    ndk::ScopedAStatus ping() override {
        ALOGI("%s", __func__);
        return ndk::ScopedAStatus::ok();
    }

    ndk::ScopedAStatus crash() override {
        ALOGI("ImageDecoderService::crash - intentional abort for testing");
        abort();
        return ndk::ScopedAStatus::ok();
    }
};

extern "C" AIBinder* native_service_onBind(ANativeService* /*service*/, uint64_t /*bindToken*/,
                                           char const* /*action*/, char const* /*data*/) {
    std::shared_ptr<ImageDecoderService> service = ndk::SharedRefBase::make<ImageDecoderService>();

    if (!service) {
        ALOGE("%s: Failed to create ImageDecoderService instance!", __func__);
        return nullptr;
    }

    ndk::SpAIBinder binder = service->asBinder();
    if (!binder.get()) {
        ALOGE("%s: service->asBinder() returned null!", __func__);
        return nullptr;
    }

    ALOGI("%s: successful. binder=%p", __func__, binder.get());
    AIBinder* rawBinder = binder.get();
    AIBinder_incStrong(rawBinder);
    return rawBinder;
}

extern "C" void native_service_createService(ANativeService* service) {
    ALOGI("%s", __func__);
    EnsureDecodersRegistered();
    ANativeService_setOnBindCallback(service, native_service_onBind);
}
