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

import android.app.personalcontext.understander.FeedbackRequest;
import android.os.ParcelUuid;

/**
 * A callback interface by which {@link IVisualizerViewHost}, the SurfaceViewControlHost hosting
 * service, communicates back to {@link
 * com.android.server.personalcontext.PersonalContextManagerService} for lifecycle synchronization.
 * @hide
 */
interface IVisualizationEventCallback {
    /**
     * Notifies system server that the visualizer view host has closed or terminated the session.
     *
     * @param clientId unique identifier of the session closed by the host.
     * @see com.android.server.personalcontext.embedded.SurfaceEmbeddedInsightRenderer
     */
    @RequiresNoPermission
    oneway void onSessionClosedByHost(in ParcelUuid clientId);

    /**
     * Notifies system server to launch the feedback confirmation activity and send the feedback intent.
     *
     * @param clientId unique identifier of the session requesting feedback.
     * @param feedbackRequest optional feedback request parameters.
     * @see com.android.server.personalcontext.embedded.SurfaceEmbeddedInsightRenderer
     */
    @RequiresNoPermission
    oneway void onFeedbackRequested(in ParcelUuid clientId, in FeedbackRequest feedbackRequest);
}
