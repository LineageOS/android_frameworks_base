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

#include "CodecRegistration.h"

#include <SkCodec.h>
#include <SkPngRustDecoder.h>
#include <com_android_graphics_hwui_flags.h>

#include <mutex>

namespace android {

__attribute__((visibility("default"))) void EnsureDecodersRegistered() {
    static std::once_flag gRegisterOnce;
    std::call_once(gRegisterOnce, []() {
        if (com::android::graphics::hwui::flags::enable_rust_png()) {
            SkCodecs::Register(SkPngRustDecoder::Decoder());
        }
    });
}

}  // namespace android
