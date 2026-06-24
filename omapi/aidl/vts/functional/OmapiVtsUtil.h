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

#pragma once

#include <string>

namespace android {
namespace se {
namespace omapi {
namespace vts {

extern const std::string ESE_READER_PREFIX;
extern const std::string FEATURE_SE_OMAPI_ESE;
extern const std::string FEATURE_SE_LOW_RAM;
extern const std::string FEATURE_SE_HARDWARE_WATCH;
extern const std::string PKG_SE_OMAPI_SERVICE;
extern const std::string FEATURE_SE_SDK_VERSION;
extern const std::string FEATURE_SE_API_LEVEL;

bool deviceSupportsPackage(const char* package);
bool supportsHardware();
bool supportOMAPIReaders();
bool getFirstApiLevel(int32_t* outApiLevel);
bool isVintfDisabledViaDumpsys();
bool isDummySecureElement();

}  // namespace vts
}  // namespace omapi
}  // namespace se
}  // namespace android
