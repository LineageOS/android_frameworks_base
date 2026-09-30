/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "RichTapVibratorService"

#include <aidl/vendor/aac/hardware/richtap/vibrator/BnRichtapCallback.h>
#include <aidl/vendor/aac/hardware/richtap/vibrator/IRichtapVibrator.h>
#include <nativehelper/ScopedPrimitiveArray.h>

#include <memory>
#include <vector>

#include "com_android_server_vibrator_VibratorManagerService.h"

namespace android {
namespace {

using aidl::vendor::aac::hardware::richtap::vibrator::BnRichtapCallback;
using aidl::vendor::aac::hardware::richtap::vibrator::IRichtapVibrator;

class RichtapProvider final : public HalProvider<IRichtapVibrator> {
    std::shared_ptr<IRichtapVibrator> loadHal() override {
        ndk::SpAIBinder vibrator(
                AServiceManager_checkService("android.hardware.vibrator.IVibrator/default"));
        if (vibrator.get() == nullptr) {
            return nullptr;
        }
        ndk::SpAIBinder extension;
        const auto status = AIBinder_getExtension(vibrator.get(), extension.getR());
        if (status != STATUS_OK || extension.get() == nullptr) {
            ALOGE("Vibrator HAL does not expose a RichTap extension (status %d)", status);
            return nullptr;
        }
        return IRichtapVibrator::fromBinder(extension);
    }
};

class RichtapCallback final : public BnRichtapCallback {
    ndk::ScopedAStatus onCallback(int32_t /* result */) override {
        return ndk::ScopedAStatus::ok();
    }
};

RichtapProvider gHal;
const auto gCallback = ndk::SharedRefBase::make<RichtapCallback>();

void checkStatus(const ndk::ScopedAStatus& status, const char* operation) {
    if (!status.isOk()) {
        ALOGE("%s failed: %s", operation, status.getDescription().c_str());
        if (status.getStatus() == STATUS_DEAD_OBJECT) {
            gHal.clear();
        }
    }
}

void nativePerformHe(JNIEnv* env, jclass, jint loop, jint interval, jint amplitude, jint frequency,
                     jintArray pattern) {
    ScopedIntArrayRO data(env, pattern);
    if (data.get() == nullptr) {
        return;
    }
    const std::vector<int32_t> values(data.get(), data.get() + data.size());
    if (auto hal = gHal.getHal()) {
        checkStatus(hal->performHe(loop, interval, amplitude, frequency, values, gCallback),
                    "performHe");
    }
}

void nativePerformHeParam(JNIEnv*, jclass, jint interval, jint amplitude, jint frequency) {
    if (auto hal = gHal.getHal()) {
        checkStatus(hal->performHeParam(interval, amplitude, frequency, gCallback),
                    "performHeParam");
    }
}

void nativePerformEnvelope(JNIEnv* env, jclass, jintArray parameters, jboolean steepMode) {
    ScopedIntArrayRO data(env, parameters);
    if (data.get() == nullptr) {
        return;
    }
    const std::vector<int32_t> values(data.get(), data.get() + data.size());
    if (auto hal = gHal.getHal()) {
        checkStatus(hal->performEnvelope(values, steepMode, gCallback), "performEnvelope");
    }
}

void nativeSetAmplitude(JNIEnv*, jclass, jint amplitude) {
    if (auto hal = gHal.getHal()) {
        checkStatus(hal->setAmplitude(amplitude, gCallback), "setAmplitude");
    }
}

jint nativePerform(JNIEnv*, jclass, jint effectId, jbyte strength) {
    int32_t duration = 0;
    if (auto hal = gHal.getHal()) {
        const auto status = hal->perform(effectId, strength, gCallback, &duration);
        checkStatus(status, "perform");
        if (!status.isOk()) {
            return 0;
        }
    }
    return duration;
}

void nativeStop(JNIEnv*, jclass) {
    if (auto hal = gHal.getHal()) {
        checkStatus(hal->stop(gCallback), "stop");
    }
}

void nativeSetHapticParam(JNIEnv* env, jclass, jintArray parameters, jint length) {
    ScopedIntArrayRO data(env, parameters);
    if (data.get() == nullptr) {
        return;
    }
    const std::vector<int32_t> values(data.get(), data.get() + data.size());
    if (auto hal = gHal.getHal()) {
        checkStatus(hal->setHapticParam(values, length, gCallback), "setHapticParam");
    }
}

const JNINativeMethod gMethods[] = {
        {"nativePerformHe", "(IIII[I)V", reinterpret_cast<void*>(nativePerformHe)},
        {"nativePerformHeParam", "(III)V", reinterpret_cast<void*>(nativePerformHeParam)},
        {"nativePerformEnvelope", "([IZ)V", reinterpret_cast<void*>(nativePerformEnvelope)},
        {"nativeSetAmplitude", "(I)V", reinterpret_cast<void*>(nativeSetAmplitude)},
        {"nativePerform", "(IB)I", reinterpret_cast<void*>(nativePerform)},
        {"nativeStop", "()V", reinterpret_cast<void*>(nativeStop)},
        {"nativeSetHapticParam", "([II)V", reinterpret_cast<void*>(nativeSetHapticParam)},
};

} // namespace

int register_android_server_vibrator_RichTapVibratorService(JNIEnv* env) {
    return RegisterMethodsOrDie(env, "com/android/server/vibrator/RichTapVibratorService", gMethods,
                                NELEM(gMethods));
}

} // namespace android
