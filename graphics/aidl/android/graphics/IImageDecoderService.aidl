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

import android.graphics.ImageDecoderInfo;
import android.os.ParcelFileDescriptor;

/**
 * Interface for the ImageDecoder sandbox binder service. This interface acts as
 * a factory for creating handles to individual sandboxed ImageDecoder instances.
 *
 * @hide
 */
interface IImageDecoderService {
    /**
     * Simple connectivity check.
     */
    void ping();

    /**
     * Crash the service for testing recovery.
     */
    void crash();

    /**
     * Create a new decoder instance.
     *
     * @param pfd ParcelFileDescriptor containing the input image data.
     * @param offset Offset within the ParcelFileDescriptor to start reading image data.
     * @param length Length of the image data in bytes.
     * @param preferAnimation Whether to prefer creating an animated decoder.
     *
     * @return Information about the created decoder.
     */
    ImageDecoderInfo createDecoder(in ParcelFileDescriptor pfd, long offset, long length,
                                   boolean preferAnimation);
}
