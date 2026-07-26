/*
 * Copyright 2026 The Android Open Source Project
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

package android.view.gesture;

import android.os.IBinder;

/**
 * Parameters for a gesture intent subscription.
 *
 * @hide
 */
@JavaDerive(equals=true, toString=true)
parcelable AidlGestureIntentSubscriptionParams {
    /** The window token associated with the subscription. */
    IBinder windowToken;
    /** A bitset of gesture actions this subscription is interested in. */
    int actionsBitSet;
    /** The ID of the display that hosts the subscription. */
    int displayId;
}
