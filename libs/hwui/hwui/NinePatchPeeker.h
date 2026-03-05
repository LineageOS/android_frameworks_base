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

#include <androidfw/ResourceTypes.h>
#include <cutils/compiler.h>

#include "SkPngChunkReader.h"

namespace android {

class ANDROID_API NinePatchPeeker : public SkPngChunkReader {
public:
    NinePatchPeeker();
    ~NinePatchPeeker() override;

    bool readChunk(const char tag[], const void* data, size_t length) override;

    void scale(float scaleX, float scaleY, int scaledWidth, int scaledHeight);

    Res_png_9patch* mPatch;
    size_t mPatchSize;
    bool mHasInsets;

    int32_t mOpticalInsets[4];
    int32_t mOutlineInsets[4];
    float mOutlineRadius;
    uint8_t mOutlineAlpha;
};

}  // namespace android
