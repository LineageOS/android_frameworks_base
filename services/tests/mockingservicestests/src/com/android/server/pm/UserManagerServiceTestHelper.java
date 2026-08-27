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

package com.android.server.pm;

import android.content.Context;
import android.content.pm.UserInfo;

/**
 * Test-only helper in package {@code com.android.server.pm} to provide access to package-private
 * {@link UserManagerService} methods for tests located in other packages (such as
 * {@code com.android.server.am}).
 */
public final class UserManagerServiceTestHelper {
    private UserManagerServiceTestHelper() {}

    /** Creates a test instance of {@link UserManagerService}. */
    public static UserManagerService createUserManagerService(Context context) {
        return new UserManagerService(context);
    }

    /** Retrieves the {@link UserManagerInternal} instance from {@link UserManagerService}. */
    public static UserManagerInternal getInternal(UserManagerService ums) {
        return ums.getInternalForInjectorOnly();
    }

    /** Registers user info into the {@link UserManagerService} internal user maps. */
    public static void putUserInfo(UserManagerService ums, UserInfo userInfo) {
        ums.putUserInfo(userInfo);
    }

    /** Removes user info from the {@link UserManagerService} internal user maps. */
    public static void removeUserInfo(UserManagerService ums, int userId) {
        ums.removeUserInfo(userId);
    }
}
