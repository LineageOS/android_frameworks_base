/*
 * Copyright (C) 2011 The Android Open Source Project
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

#ifndef _ANDROID_GRAPHICS_NINE_PATCH_PEEKER_JNI_H_
#define _ANDROID_GRAPHICS_NINE_PATCH_PEEKER_JNI_H_

#include <hwui/NinePatchPeeker.h>
#include <jni.h>

namespace android {

jobject NinePatchPeeker_createNinePatchInsets(JNIEnv* env, const NinePatchPeeker& peeker,
                                              float scale);

void NinePatchPeeker_getPadding(JNIEnv* env, const NinePatchPeeker& peeker, jobject outPadding);

}  // namespace android

#endif  // _ANDROID_GRAPHICS_NINE_PATCH_PEEKER_JNI_H_
