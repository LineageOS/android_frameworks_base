/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.view.selectiontoolbar;

import android.graphics.Rect;
import android.graphics.Region;
import android.os.ParcelableException;
import android.view.SurfaceControlViewHost;
import android.view.selectiontoolbar.SelectionToolbarSessionResponse;
import android.view.selectiontoolbar.WidgetInfo;

/**
 * @hide
 */
oneway interface ISelectionToolbarClient {
    void onSessionOpened(in SelectionToolbarSessionResponse response);
    void onSessionError(in ParcelableException e);
    void onUpdated(in SurfaceControlViewHost.SurfacePackage surfacePackage, in Rect contentRect, in Region touchableRegion);
    void onVisibilityChanged(boolean visible);
    void onMenuItemClicked(int itemIndex);
}
