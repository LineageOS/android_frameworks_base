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

package com.android.server.wm;

import android.annotation.Hide;

/**
 * A record of layer info reported by SecureLayerListener
 */
@Hide
public class AdbSecureLayer {
    /** The task id that owns the layer */
    public int mTaskId;

    /** The UID of the app that owns the layer */
    public int mOwnerUid;

    /** Whether content is secure, e.g. bank apps */
    public boolean mIsSecure;

    /** Whether content is protected, e.g. DRM video players */
    public boolean mIsProtected;

    public AdbSecureLayer(int taskId, int ownerUid, boolean isSecure, boolean isProtected) {
        mTaskId = taskId;
        mOwnerUid = ownerUid;
        mIsSecure = isSecure;
        mIsProtected = isProtected;
    }

    @Override
    public String toString() {
        return "AdbSecureLayer{" + "mTaskId=" + mTaskId + ", mOwnerUid=" + mOwnerUid
                + ", mIsSecure=" + mIsSecure + ", mIsProtected=" + mIsProtected + '}';
    }
}
