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
package android.view;

import android.view.ImeFocusController.InputMethodManagerDelegate;
import android.view.WindowManager.LayoutParams;
import android.view.inputmethod.InputMethodManager;

public class ImeFocusController_ravenwood {
    static int onProcessImeInputStage(ImeFocusController instance, Object token, InputEvent event,
            LayoutParams windowAttribute,
            InputMethodManager.FinishedInputEventCallback callback) {
        return InputMethodManager.DISPATCH_NOT_HANDLED;
    }

    static InputMethodManagerDelegate getImmDelegateInner(ImeFocusController instance) {
        return new InputMethodManagerDelegate() {
                @Override
                public void onPreWindowGainedFocus(ViewRootImpl viewRootImpl) {
                }

                @Override
                public void onPostWindowGainedFocus(
                        View viewForWindowFocus, LayoutParams windowAttribute) {
                }

                @Override
                public void onWindowLostFocus(ViewRootImpl viewRootImpl) {
                }

                @Override
                public void onViewFocusChanged(View view, boolean hasFocus) {
                }

                @Override
                public void onScheduledCheckFocus(ViewRootImpl viewRootImpl) {
                }

                @Override
                public void onViewDetachedFromWindow(View view, ViewRootImpl viewRootImpl) {
                }

                @Override
                public void onWindowDismissed(ViewRootImpl viewRootImpl) {
                }
            };
    }
}
