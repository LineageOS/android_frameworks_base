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

package android.agenticon;

import android.annotation.Hide;
import android.graphics.drawable.Icon;

import java.util.function.Consumer;

/**
 * Interface for triggering permission checks for icons inside an element.
 */
@Hide
public interface IconUriPermissionCheckable {

    /**
     * Requests that the icons are checked for the correct permissions.
     *
     * <p>All the icons in this object should be passed to {@code iconCheck} to be tested for the
     * proper permissions. The {@link Consumer} should throw an exception if the permissions are
     * not satisfied
     * @param iconCheck a consumer that accepts a possible {@code null} {@link Icon} and checks
     *                  it for the correct permissions
     */
    void checkPermissionForIcons(Consumer<Icon> iconCheck);
}
