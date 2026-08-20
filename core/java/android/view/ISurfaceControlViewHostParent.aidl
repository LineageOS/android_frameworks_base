/*
** Copyright 2023, The Android Open Source Project
**
** Licensed under the Apache License, Version 2.0 (the "License");
** you may not use this file except in compliance with the License.
** You may obtain a copy of the License at
**
**     http://www.apache.org/licenses/LICENSE-2.0
**
** Unless required by applicable law or agreed to in writing, software
** distributed under the License is distributed on an "AS IS" BASIS,
** WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
** See the License for the specific language governing permissions and
** limitations under the License.
*/

package android.view;

import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.WindowManager;

/**
 * API from embedded content in SurfaceControlViewHost to parent containing the embedded.
 * @hide
 */
oneway interface ISurfaceControlViewHostParent {
    void updateParams(in WindowManager.LayoutParams[] childAttrs);
    // To forward the back key event from embedded to host app.
    void forwardBackKeyToParent(in KeyEvent keyEvent);
    // To transfer the focus from embedded to host app.
    void transferFocusToParent(int direction);
    /**
     * Request that the parent host view position itself to make the specified rectangle visible on
     * screen.
     *
     * @param rectangle The rectangle in the child's coordinate space (local to the embedded window).
     * @param source The source of the request (e.g., text cursor, focus change).
     */
    void requestRectangleOnScreen(in Rect rectangle, int source);

    // Notify the parent container whether this embedded window requires transparency verification,
    // and whether input should be securely dispatched to this embedded window if verified.
    void setTransparencyVerificationRequired(boolean required, boolean dispatchInput);
}
