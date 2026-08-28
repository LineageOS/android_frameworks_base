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

package android.graphics;

import android.graphics.DecodedBitmap;
import android.gui.ARect;
import android.gui.Size;

/**
 * Interface for operations on an ImageDecoder handle from the sandboxed ImageDecoder service.
 * Handles can be obtained through the IImageDecoderService factory interface.
 *
 * @hide
 */
interface IImageDecoder {
    /**
     * Get the sampled size for a given sample size.
     */
    Size getSampledSize(int sampleSize);

    /**
     * Decode a bitmap.
     */
    DecodedBitmap decodeBitmap(int targetWidth, int targetHeight, in @nullable ARect cropRect,
                               int allocator, int flags, in @nullable byte[] desiredColorSpaceData,
                               long allocationLimit);
}
