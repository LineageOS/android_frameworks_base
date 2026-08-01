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

import android.os.ParcelUuid;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.embedded.IVisualizationEventCallback;
import android.service.personalcontext.hint.ContextHintWrapper;
import java.util.List;

/**
 * An interface implemented by a persistent service responsible for hosting SurfaceControlViewHosts
 * for embedded visualizations.
 *
 * @see com.android.server.personalcontext.embedded.SurfaceEmbeddedInsightRenderer
 * @hide
 */
interface IVisualizerViewHost {
    oneway void createVisualizerSession(
        in ParcelUuid clientId,
        in ParcelUuid understanderComponentId,
        in InsightSurfaceClientInfo clientInfo,
        in IInsightVisualizer visualizerBinder,
        in IVisualizationEventCallback visualizationEventCallback);

    oneway void sendHints(in ParcelUuid clientId, in List<ContextHintWrapper> hints);

    oneway void closeSession(in ParcelUuid clientId);

    oneway void updateClientInfo(in ParcelUuid clientId, in InsightSurfaceClientInfo clientInfo);
}
