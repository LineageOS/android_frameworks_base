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

/**
 * Holds information about supported gesture intents.
 *
 * <p>Note that the size of {@link #displayIds} and {@link #supportedActions} are always the same.
 *
 * @hide
 */
@JavaDerive(equals=true, toString=true)
parcelable AidlGestureIntentSupport {
    /**
     * An array of display IDs that support gesture intents.
     * The supported gesture intent actions can be found at the same index in the
     * {@link #supportedActions} array.
     */
    int[] displayIds;
    /**
     * An array of supported actions bitsets.
     * The integer value at index "i" is a bitmask of all supported gestures for the display with
     * ID {@link #displayIds[i]}.
     */
    int[] supportedActions;
}
