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

package android.service.personalcontext.embedded;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.personalcontext.hint.ContextHint;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.understander.ContextUnderstanderService;
import android.service.personalcontext.understander.UnderstandRequest;
import android.service.personalcontext.understander.UnderstandResult;
import android.widget.RemoteViews;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * Interface representing an active interactive visualization session with a client application.
 *
 * <p>When a client app requests a visualization for the first time, {@link
 * ContextUnderstanderService#onUnderstand(UnderstandRequest)} will include an embedded destination
 * ({@link PersonalContextManager#DESTINATION_EMBEDDED}). In response, the understander may return
 * an instance of this class in {@link UnderstandResult.Builder#setVisualizerSession} if it wants to
 * generate visualizations for this client.
 *
 * <p>If a {@link InsightVisualizerSession} is not returned, the client session will be terminated.
 *
 * <p>Once the session is established, additional hints from the client app will route directly to
 * {@link #createRemoteViewsForHints} and bypass {@link ContextUnderstanderService#onUnderstand}.
 *
 * <p>This session is live from the time it was created until {@link #close} is called, after which
 * no more visualizations will be requested.
 *
 * <p>All calls on this session will be executed on the {@link Executor} configured via {@link
 * ContextUnderstanderService#setExecutor}, or on the main looper by default.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public interface InsightVisualizerSession extends AutoCloseable {

    @Hide
    @IntDef(
            prefix = {"CLOSE_REASON_"},
            value = {
                CLOSE_REASON_UNKNOWN,
                CLOSE_REASON_USER_BUTTON_PRESS,
                CLOSE_REASON_CLIENT_DISCONNECTED,
                CLOSE_REASON_VISUALIZER_DECISION,
                CLOSE_REASON_ERROR,
            })
    @Retention(RetentionPolicy.SOURCE)
    @interface CloseReason {}

    /** Close reason when the session end reason is unknown. */
    int CLOSE_REASON_UNKNOWN = 0;

    /**
     * Close reason when the user triggers a close action attached to a button in the visualization.
     */
    int CLOSE_REASON_USER_BUTTON_PRESS = 1;

    /** Close reason when the client application releases or disconnects from the visualization. */
    int CLOSE_REASON_CLIENT_DISCONNECTED = 2;

    /**
     * Close reason when the visualizer or understander decides to end the visualization session.
     */
    int CLOSE_REASON_VISUALIZER_DECISION = 3;

    /** Close reason when an unrecoverable rendering, IPC, or system error occurs. */
    int CLOSE_REASON_ERROR = 4;

    /**
     * Requests a {@link RemoteViews} visualization for the given set of hints and configuration.
     *
     * <p>This method is invoked upon initial connection, and will be called again when additional
     * hints arrive or client configuration changes. This method will not be called multiple times
     * concurrently for a given session.
     *
     * <p>The returned {@link RemoteViews} will be embedded in a {@link
     * android.view.SurfaceControlViewHost} for display in the client app. The client app provides
     * the maximum available space using {@link InsightVisualizerClientConfig#getMaximumHeight()}
     * and {@link InsightVisualizerClientConfig#getMaximumWidth()}. The visualizer cannot use more
     * than the available height or the visualization will be cut off. If the visualizer uses more
     * than the available width, the resulting visualization will scroll horizontally in the
     * available width.
     *
     * <p>The returned {@link RemoteViews} will be displayed in the client app until the client ends
     * the session and {@link #close} is received, or until another call is made to this method.
     *
     * <p>{@link android.content.res.Configuration} changes, such as theme or font size, are
     * automatically applied to the {@link RemoteViews}. Nested scrolling events will be
     * automatically passed to the client app by the framework.
     *
     * <p>To trigger personal context functionality like egressing insights when individual views in
     * the visualization are clicked, the visualizer can attach actions to views using {@link
     * VisualizerViewAction#attach} or by calling {@link RemoteViews#setOnClickPendingIntent} with
     * the intent from {@link VisualizerViewAction#createIntent}. Any intents directly attached with
     * {@link RemoteViews#setOnClickPendingIntent} will not be run on click.
     *
     * <p>Any extra configuration in {@link InsightVisualizerClientConfig#getExtras()} is meant
     * only for theming info and can safely be ignored in terms of semantics.
     *
     * <p>If the visualizer is unable to generate a visualization for the given hints and
     * configuration, returning null will end the session.
     *
     * @param hints the set of hints to generate a visualization for
     * @param config the client surface configuration and sizing constraints
     * @return the {@link RemoteViews} containing the visualization, or null if a visualization
     *     cannot be generated
     */
    @Nullable
    RemoteViews createRemoteViewsForHints(
            @NonNull Set<ContextHint> hints, @NonNull InsightVisualizerClientConfig config);

    /**
     * Ends the visualization session permanently. The visualization will no longer be shown in the
     * client app and no more {@link #createRemoteViewsForHints} calls will be made after this call.
     *
     * <p>Calling this method after the session is closed has no effect.
     *
     * @param reason the reason why this visualization session was closed.
     */
    default void close(@CloseReason int reason) {
        close();
    }

    /**
     * Ends the visualization session permanently. The visualization will no longer be shown in the
     * client app and no more {@link #createRemoteViewsForHints} calls will be made after this call.
     *
     * <p>Calling this method after the session is closed has no effect.
     */
    @Override
    void close();
}
