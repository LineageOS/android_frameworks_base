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

import android.service.personalcontext.embedded.IRemoteViewsReceiver;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.hint.ContextHintWrapper;
import java.util.List;

/**
 * An interface implemented by an {@link InsightVisualizerSession}. The {@link IVisualizerViewHost}
 * receives this interface and calls it to generate visualizations and notify the session of
 * disconnects.
 * @hide
 */
interface IInsightVisualizer {
    /**
     * Requests generation of a {@link android.widget.RemoteViews} visualization for the given
     * hints.
     *
     * @param hints to generate a visualization for.
     * @param clientInfo client configuration and sizing information.
     * @param receiver callback receiver to which the generated RemoteViews will be delivered.
     * @see InsightVisualizerSession#createRemoteViewsForHints
     */
    oneway void createRemoteViewsForHints(
        in List<ContextHintWrapper> hints,
        in InsightSurfaceClientInfo clientInfo,
        in IRemoteViewsReceiver receiver);

    /**
     * Notifies the visualizer session that the client application has disconnected or unbound.
     *
     * @see InsightVisualizerSession#close
     */
    oneway void onClientDisconnected();
}
