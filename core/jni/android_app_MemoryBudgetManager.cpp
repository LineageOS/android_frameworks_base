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

#define LOG_TAG "MemoryBudget"

#include <android-base/file.h>
#include <core_jni_helpers.h>
#include <nativehelper/JNIHelp.h>
#include <processgroup/processgroup.h>
#include <stdlib.h>

#include <filesystem>
#include <string>

namespace {

// Placeholder, until this method is connected to the native library.
// constexpr long STATUS_SUCCESS = 0;
/** Memory limit is disabled. */
constexpr long STATUS_LIMIT_IS_DISABLED = -1;
/** Invalid argument passed (e.g., negative budget value). */
// constexpr long STATUS_ERROR_INVALID_ARGUMENT = -2;
/** The caller does not have the required permissions to set the budget. */
constexpr long STATUS_ERROR_PERMISSION_DENIED = -3;
/** The requested budget exceeds either the manifest or physical system memory limit. */
// constexpr long STATUS_ERROR_EXCEEDS_LIMIT = -4;
/** Error reading the package or process budget. */
constexpr long STATUS_ERROR_READING_BUDGET = -5;

// Given a path to a cgroup file, return its contents.  This converts the string "max" to
// LIMIT_IS_DISABLED.
int64_t readCgroupFile(JNIEnv* env, std::string const& path) {
    std::error_code err;
    if (!std::filesystem::exists(path, err)) {
        // If the path does not exist it is likely because the uid supplied was for an isolated
        // process.  Report this as a security exception.
        jniThrowException(env, "java/lang/SecurityException", nullptr);
        return STATUS_ERROR_PERMISSION_DENIED;
    }

    std::string content;
    if (!android::base::ReadFileToString(path, &content, false)) {
        if (errno == EPERM) {
            jniThrowException(env, "java/lang/SecurityException", nullptr);
            return STATUS_ERROR_PERMISSION_DENIED;
        } else {
            jniThrowRuntimeException(env, "unable read cgroup file");
            return STATUS_ERROR_READING_BUDGET;
        }
    }

    if (strncmp(content.c_str(), "max", 3) == 0) {
        return STATUS_LIMIT_IS_DISABLED;
    } else {
        errno = 0;
        int64_t result = strtoll(content.c_str(), nullptr, 10);
        if (errno != 0) {
            jniThrowRuntimeException(env, "unable to parse cgroup content");
            return STATUS_ERROR_READING_BUDGET;
        }
        return result;
    }
}

// Read and return the current package budget.
jlong getPackageBudget(JNIEnv* env, jclass) {
    std::string path;
    uid_t uid = getuid();
    if (!CgroupGetAttributePathForUser("MemHigh", uid, path)) {
        jniThrowRuntimeException(env, "unable to form cgroup user path");
        return STATUS_ERROR_READING_BUDGET;
    }
    return readCgroupFile(env, path);
}

// Read and return the current process budget.
jlong getProcessBudget(JNIEnv* env, jclass) {
    std::string path;
    pid_t pid = getpid();
    uid_t uid = getuid();
    if (!CgroupGetAttributePathForProcess("MemHigh", uid, pid, path)) {
        jniThrowRuntimeException(env, "unable to form cgroup process path");
        return STATUS_ERROR_READING_BUDGET;
    }
    return readCgroupFile(env, path);
}

static const JNINativeMethod gMethods[] = {
        {"nativeGetPackageBudget", "()J", (void*)getPackageBudget},
        {"nativeGetProcessBudget", "()J", (void*)getProcessBudget},
};

static const char* kClassName = "android/app/MemoryBudgetManager";

} // anonymous namespace

namespace android {

int register_android_app_MemoryBudgetManager(JNIEnv* env) {
    RegisterMethodsOrDie(env, kClassName, gMethods, NELEM(gMethods));
    return JNI_OK;
}

} // namespace android
