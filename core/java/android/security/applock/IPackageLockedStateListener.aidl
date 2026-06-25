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

package android.security.applock;

/**
 * Listener for changes in the App Lock locked state of packages.
 *
 * @hide
 */
oneway interface IPackageLockedStateListener {
    /**
     * Callback for when the App Lock locked state of a package changes
     *
     * @param packageName the package whose App Lock locked state has changed.
     * @param userId      the user Id whose App Lock locked state has changed.
     * @param locked      the new locked state of App Lock for the package.
     */
    void onPackageLockedStateChanged(String packageName, int userId, boolean locked);
}
