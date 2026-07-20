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

package android.app;

import static android.permission.flags.Flags.FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.SystemApi;

/**
 * Listener for changes to app interaction access for an interactor.
 */
@FlaggedApi(FLAG_APP_INTERACTION_ACCESS_CONTROL_ENABLED)
@SystemApi
public interface OnAppInteractionAccessChangedListener {
    /**
     * Called when the app interaction access for an interactor UID changes.
     *
     * @param interactorUid The interactor UID
     */
    void onAppInteractionAccessChanged(int interactorUid);
}
