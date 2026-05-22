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

package android.hardware.input;

import android.net.Uri;

/**
 * @hide
 */
@JavaDerive(equals=true, toString=true)
parcelable AidlUriSystemAction {
    int actionType;
    Uri uri;
    // oemPackagename and oemUid are actually populated on the serverside. We should
    // only use the aidl for transport and security.
    // TODO(b/516873984): REfactor oemPackageName and oemUid out of AidlUriSystemAction.
    @nullable String oemPackageName;
    int oemUid;
}
