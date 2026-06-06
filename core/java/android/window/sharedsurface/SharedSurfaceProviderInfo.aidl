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

package android.window.sharedsurface;

import android.graphics.Point;
import android.os.Parcel;
import android.os.Parcelable;
import android.window.WindowContainerToken;
import android.window.sharedsurface.ISharedAnimationProvider;
import android.window.sharedsurface.SharedAnimationFilter;
import android.window.sharedsurface.SharedAnimationParams;

/**
 * Provide a shared surface provider information for a transition.
 * @hide
 */
@JavaDerive(toString=true, equals=true)
parcelable SharedSurfaceProviderInfo {
    ISharedAnimationProvider mISharedAnimationProvider;
    SharedAnimationFilter mFilter;
    SharedAnimationParams mSharedAnimationParams;
    WindowContainerToken mPivotToken;
    Point mOffsetToTarget;
}
