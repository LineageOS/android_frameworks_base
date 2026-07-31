/**
 * Copyright (c) 2026, The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.customization.clock;

import android.app.customization.clock.ClockDescription;
import android.app.customization.clock.ClockInstance;
import android.app.customization.clock.IClockManagerCallback;
import android.content.ComponentName;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.util.List;

/** @hide */
interface IClockManagerService {
    /**
     * Set the clock assets for the current user.
     *
     * On success, 'extras' will be non-null and contain:
     *   EXTRA_SET_CLOCK_ID : string ID that the new clock will have
     *
     * The completion callback's "onClockChanged()" method is invoked when the
     * new clock content is ready to display.
     *
     * Returns a map of asset name to ParcelFileDescriptor.
     *
     * @hide
     */
    @EnforcePermission("WRITE_SECURE_SETTINGS")
    Map<String, ParcelFileDescriptor> setClockWithAssets(in ClockDescription description,
            out Bundle extras, IClockManagerCallback completion, int userId);

    /**
     * Return the instance information about the current clock.
     *
     * @hide
     */
    @RequiresNoPermission
    ClockInstance getClockInstance(int userId);

    /**
     * Return the clock description for the given user's clock.
     *
     * @hide
     */
    @RequiresNoPermission
    ClockDescription getClockDescription(int userId);

    /**
     * Return a file descriptor for the file that contains the clock description for the given
     * user's clock.
     *
     * @hide
     */
    @RequiresNoPermission
    ParcelFileDescriptor getClockDescriptionFile(int userId);

    /**
     * Register a listener to be notified when the user changes the system clock.
     *
     * @hide
     */
    @RequiresNoPermission
    void registerClockChangedListener(IClockManagerCallback listener, int userId);

    /**
     * Unregister a listener to be notified when the user changes the system clock.
     *
     * @hide
     */
    @RequiresNoPermission
    void unregisterClockChangedListener(IClockManagerCallback listener, int userId);
}
