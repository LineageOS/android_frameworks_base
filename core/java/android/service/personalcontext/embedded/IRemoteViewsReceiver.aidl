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

package android.service.personalcontext.embedded;

import android.widget.RemoteViews;

/**
 * A callback by which an {@link IInsightVisualizer} delivers its generated RemoteViews to the
 * {@link IVisualizerViewHost} for rendering inside a SurfaceControlViewHost.
 * @hide
 */
interface IRemoteViewsReceiver {
    /**
     * Delivers generated {@link android.widget.RemoteViews} for rendering inside a surface session.
     *
     * @param remoteViews the generated remote view hierarchy, or {@code null} if generation failed.
     * @see InsightVisualizerBinder
     */
    oneway void onReceiveRemoteViews(in RemoteViews remoteViews);
}
