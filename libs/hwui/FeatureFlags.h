/*
 * Copyright (C) 2023 The Android Open Source Project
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

#ifndef ANDROID_HWUI_FEATURE_FLAGS_H
#define ANDROID_HWUI_FEATURE_FLAGS_H

#include <android_view_accessibility.h>
#include <com_android_text_flags.h>

namespace android {

namespace text_feature {

inline bool letter_spacing_justification() {
    return com_android_text_flags_letter_spacing_justification();
}

inline bool use_fontation_by_default() {
    static bool flag = com_android_text_flags_use_fontation_by_default();
    return flag;
}

inline bool lazy_font_loading() {
    static bool flag = com_android_text_flags_lazy_font_loading();
    return flag;
}

}  // namespace text_feature

namespace view_accessibility_flags {

inline bool force_invert_color() {
    static bool flag = android::view::accessibility::force_invert_color();
    return flag;
}

}  // namespace view_accessibility_flags

}  // namespace android

#endif  // ANDROID_HWUI_FEATURE_FLAGS_H
