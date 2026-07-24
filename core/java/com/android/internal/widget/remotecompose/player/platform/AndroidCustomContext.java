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

package com.android.internal.widget.remotecompose.player.platform;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.graphics.Canvas;

import com.android.internal.widget.remotecompose.core.CustomContext;
import com.android.internal.widget.remotecompose.core.RemoteContext;

/** Platform-specific support manager delegating Native Android View instantiations, */
public interface AndroidCustomContext extends CustomContext {

    /**
     * Sets the active Android Context for view instantiation.
     *
     * @param context the context to use
     */
    void setContext(@NonNull Context context);

    /**
     * Sets the active Android Canvas for custom view drawing.
     *
     * @param canvas the canvas to use
     */
    void setCanvas(@Nullable Canvas canvas);

    /** Sets the active RemoteContext. */
    void setRemoteContext(@Nullable RemoteContext remoteContext);
}
