/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.internal.widget.remotecompose.player.platform;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.graphics.Typeface;

/** Interface for resolving fonts. */
public interface TypefaceResolver {
    /** Resolves a typeface by standard type. */
    @NonNull
    FontInstance resolve(
            int fontType,
            int weight,
            boolean italic,
            @Nullable Typeface fallbackTypeface,
            int fallbackWeight,
            boolean fallbackItalic);

    /** Resolves a typeface by string name. */
    @NonNull
    FontInstance resolve(
            @NonNull String fontName,
            int weight,
            boolean italic,
            @Nullable Typeface fallbackTypeface,
            int fallbackWeight,
            boolean fallbackItalic);
}
