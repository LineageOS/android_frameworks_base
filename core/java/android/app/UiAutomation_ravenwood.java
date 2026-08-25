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
package android.app;

import static android.platform.test.ravenwood.RavenwoodExperimentalApiChecker.onExperimentalApiCalledAutoDetectMethod;

import android.annotation.Nullable;
import android.content.res.Configuration;
import android.os.ParcelFileDescriptor;
import android.platform.test.ravenwood.RavenwoodDeviceState;
import android.platform.test.ravenwood.RavenwoodShellCommandHandler;
import android.util.Log;
import android.view.Surface;

import java.util.Collections;
import java.util.Set;

public class UiAutomation_ravenwood {
    private static final String TAG = "UiAutomation_ravenwood";
    private static Set<String> sAdoptedPermissions = Collections.emptySet();

    /** Redirection target */
    static boolean setRotation(UiAutomation self, int rotation) {
        onExperimentalApiCalledAutoDetectMethod();

        // There's no screen auto-rotation on Ravenwood, so we just ignore freeze / unfreeze.
        if (rotation == UiAutomation.ROTATION_FREEZE_CURRENT) {
            Log.i(TAG, "UiAutomation.setRotation(ROTATION_FREEZE_CURRENT) is no-op on Ravenwood");
            return true;
        }
        if (rotation == UiAutomation.ROTATION_UNFREEZE) {
            Log.i(TAG, "UiAutomation.setRotation(ROTATION_UNFREEZE) is no-op on Ravenwood");
            return true;
        }

        RavenwoodDeviceState.getInstance().setRotation(rotation);

        ResourcesManager rm = ResourcesManager.getInstance();
        Configuration config = new Configuration(rm.getConfiguration());

        boolean isLandscape = (rotation == Surface.ROTATION_90
                || rotation == Surface.ROTATION_270);
        config.orientation = isLandscape ? Configuration.ORIENTATION_LANDSCAPE
                : Configuration.ORIENTATION_PORTRAIT;

        rm.applyConfigurationToResources(config, null);

        return true;
    }

    public static void reset() {
        sAdoptedPermissions = Collections.emptySet();
    }

    public static void adoptShellPermissionIdentity(UiAutomation self) {
        sAdoptedPermissions = UiAutomation.ALL_PERMISSIONS;
    }

    public static void adoptShellPermissionIdentity(UiAutomation self,
            @Nullable String... permissions) {
        if (permissions == null) {
            sAdoptedPermissions = UiAutomation.ALL_PERMISSIONS;
        } else {
            sAdoptedPermissions = Set.of(permissions);
        }
    }

    public static void dropShellPermissionIdentity(UiAutomation self) {
        sAdoptedPermissions = Collections.emptySet();
    }

    public static Set<String> getAdoptedShellPermissions(UiAutomation self) {
        return sAdoptedPermissions;
    }

    /** Redirection target */
    static ParcelFileDescriptor executeShellCommand(UiAutomation self, String command) {
        onExperimentalApiCalledAutoDetectMethod();
        return RavenwoodShellCommandHandler.getInstance().executeShellCommand(self, command);
    }
}
