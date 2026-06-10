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

#define LOG_TAG "PowerAttributionServiceJNI"

#include <android-base/logging.h>
#include <bpf/BpfMap.h>
#include <bpf_wattson.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedLocalRef.h>
#include <nativehelper/ScopedPrimitiveArray.h>

#include <fstream>
#include <string>

#include "jni.h"

namespace android {
static const char* SOC_MAP_PATH = "/sys/fs/bpf/wattson/map_wattson_global_soc_map";
static const char* ATTRIB_MAP_PATH = "/sys/fs/bpf/wattson/map_wattson_process_attribution_map";

static bpf::BpfMap<uint32_t, struct global_soc_state> gSocMap;
static android::base::unique_fd gProcessAttributionMapFd;

static jclass gIntClass;
static jmethodID gIntInit;
static jmethodID gMapPutMethod;

static jboolean nativeInit(JNIEnv* env, jobject) {
    gSocMap.init(SOC_MAP_PATH);
    if (!gSocMap.isValid()) {
        LOG(INFO) << "PowerAttribution BPF maps not found. Feature is disabled on this device.";
        return JNI_FALSE;
    }

    gProcessAttributionMapFd.reset(android::bpf::bpfFdGet(ATTRIB_MAP_PATH, 0));
    if (gProcessAttributionMapFd.get() < 0) {
        PLOG(WARNING) << "Failed to open PowerAttribution Process Attribution map at "
                      << ATTRIB_MAP_PATH;
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

static void nativePollEnergy(JNIEnv* env, jobject, jobject jStatsMap) {
    if (gProcessAttributionMapFd.get() < 0) {
        LOG(WARNING) << "nativePollEnergy: BPF process attribution map FD is not valid";
        return;
    }

    int count = 0;
    uint32_t curKey;
    int res = android::bpf::getFirstMapKey(gProcessAttributionMapFd, &curKey);
    while (res == 0) {
        uint32_t nextKey;
        int next_res = android::bpf::getNextMapKey(gProcessAttributionMapFd, &curKey, &nextKey);

        struct process_attribution perCpuAttr[MAX_CPUS] = {};
        int lookup_res =
                android::bpf::findAndDeleteMapEntry(gProcessAttributionMapFd, &curKey, perCpuAttr);
        if (lookup_res == 0) {
            count++;
            uint64_t total_energy = 0;
            uint64_t total_duration = 0;
            for (int i = 0; i < MAX_CPUS; i++) {
                total_energy += perCpuAttr[i].energy;
                total_duration += perCpuAttr[i].duration;
            }

            ScopedLocalRef<jobject> jPid(env,
                                         env->NewObject(gIntClass, gIntInit,
                                                        static_cast<jint>(curKey)));
            ScopedLocalRef<jlongArray> jStats(env, env->NewLongArray(2));
            jlong stats[2] = {static_cast<jlong>(total_energy), static_cast<jlong>(total_duration)};
            env->SetLongArrayRegion(jStats.get(), 0, 2, stats);
            ScopedLocalRef<jobject> prev(env,
                                         env->CallObjectMethod(jStatsMap, gMapPutMethod, jPid.get(),
                                                               jStats.get()));
        }
        if (next_res != 0) break;
        curKey = nextKey;
        res = next_res;
    }

    if (count > 0) {
        LOG(DEBUG) << "Consumed " << count
                   << " combined attribution entries from BPF (Per-CPU aggregated)";
    }
}

static void nativeSetTopology(JNIEnv* env, jobject, jintArray jCpuToPolicy) {
    if (!gSocMap.isValid()) return;

    ScopedIntArrayRO cpuToPolicy(env, jCpuToPolicy);
    if (cpuToPolicy.get() == nullptr || cpuToPolicy.size() < MAX_CPUS) {
        jniThrowException(env, "java/lang/IllegalArgumentException", "invalid cpuToPolicy array");
        return;
    }

    uint32_t zero = 0;
    struct global_soc_state soc = {};
    auto read_res = gSocMap.readValue(zero);
    if (read_res.ok()) {
        soc = read_res.value();
    }

    for (int i = 0; i < MAX_CPUS; i++) {
        soc.cpu_to_policy[i] = static_cast<uint32_t>(cpuToPolicy[i]);
    }
    soc.initialized = 1;

    auto res = gSocMap.writeValue(zero, soc, BPF_ANY);
    if (!res.ok()) {
        LOG(ERROR) << "Failed to write global_soc_map topology: " << res.error().message();
    }
}

static const JNINativeMethod gMethods[] = {
        {"nativeInit", "()Z", (void*)nativeInit},
        {"nativePollEnergy", "(Ljava/util/Map;)V", (void*)nativePollEnergy},
        {"nativeSetTopology", "([I)V", (void*)nativeSetTopology},
};

int register_android_server_power_stats_attribution_PowerAttributionService(JNIEnv* env) {
    jclass mapClass = env->FindClass("java/util/Map");
    gMapPutMethod = env->GetMethodID(mapClass, "put",
                                     "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;");
    jclass localClass = env->FindClass("java/lang/Integer");
    gIntClass = (jclass)env->NewGlobalRef(localClass);
    gIntInit = env->GetMethodID(gIntClass, "<init>", "(I)V");
    env->DeleteLocalRef(localClass);

    return jniRegisterNativeMethods(env,
                                    "com/android/server/power/stats/attribution/"
                                    "PowerAttributionService",
                                    gMethods, NELEM(gMethods));
}

} // namespace android
