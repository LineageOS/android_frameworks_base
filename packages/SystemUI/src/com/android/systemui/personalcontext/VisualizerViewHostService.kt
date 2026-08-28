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

package com.android.systemui.personalcontext

import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.IBinder
import android.os.ParcelUuid
import android.service.personalcontext.PersonalContextManager
import android.service.personalcontext.embedded.IInsightVisualizer
import android.service.personalcontext.embedded.IRemoteViewsReceiver
import android.service.personalcontext.embedded.IVisualizationEventCallback
import android.service.personalcontext.embedded.IVisualizerViewHost
import android.service.personalcontext.embedded.InsightSurfaceClientInfo
import android.service.personalcontext.embedded.VisualizerViewAction
import android.service.personalcontext.hint.ContextHintWrapper
import android.service.personalcontext.insight.ContextInsight
import android.service.personalcontext.insight.interaction.InsightEvent
import android.util.Log
import android.view.Display
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.annotation.VisibleForTesting
import com.android.systemui.dagger.qualifiers.Main
import java.util.UUID
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * This service is used by the personal context framework to host SurfaceControlViewHosts for
 * showing visualizations to client apps that request them.
 *
 * All session state modifications in [activeSessions] and surface view operations are executed
 * strictly on the injected [@Main mainExecutor] UI thread to guarantee thread safety.
 *
 * This service directly reaches out to the visualizer via the [IInsightVisualizer] interface to
 * generate [RemoteViews].
 */
class VisualizerViewHostService
@Inject
constructor(
    private val context: Context,
    private val personalContextManager: PersonalContextManager?,
    private val displayManager: DisplayManager,
    @Main private val mainExecutor: Executor,
    private val layoutEngine: VisualizerLayoutEngine,
) : Service() {

    internal data class ActiveSession(
        val scvh: SurfaceControlViewHost,
        var clientInfo: InsightSurfaceClientInfo,
        val visualizerBinder: IInsightVisualizer?,
        val eventCallback: IVisualizationEventCallback?,
        val windowContext: Context,
        var currentRemoteViews: RemoteViews? = null,
        var currentInteractionHandler: RemoteViews.InteractionHandler? = null,
        val understanderComponentId: UUID? = null,
        var understanderDeathRecipient: IBinder.DeathRecipient? = null,
        var clientDeathRecipient: IBinder.DeathRecipient? = null,
    )

    @VisibleForTesting internal val activeSessions = HashMap<UUID, ActiveSession>()

    @VisibleForTesting
    internal var scvhFactory: (Context, Display) -> SurfaceControlViewHost = { context, display ->
        SurfaceControlViewHost(context, display, null as IBinder?)
    }

    override fun onBind(intent: Intent?): IBinder? {
        if (personalContextManager == null) {
            // If personal context feature is disabled, nothing should connect to this service.
            return null
        }
        Log.d(TAG, "onBind: intent=$intent")
        return binder
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy: releasing ${activeSessions.size} active sessions")
        mainExecutor.execute {
            activeSessions.keys.toList().forEach { clientId ->
                removeAndCleanUpSession(
                    clientId,
                    reason = "Service onDestroy",
                    hostInitiated = true,
                )
            }
        }
    }

    private fun createVisualizerSessionInternal(
        clientId: UUID,
        understanderComponentId: UUID?,
        clientInfo: InsightSurfaceClientInfo,
        visualizerBinder: IInsightVisualizer?,
        systemServerCallback: IVisualizationEventCallback?,
    ) {
        // Track SCVH so we can release it in case something went wrong.
        var scvh: SurfaceControlViewHost? = null
        try {
            val display =
                displayManager.getDisplay(clientInfo.displayId)
                    ?: displayManager.getDisplay(Display.DEFAULT_DISPLAY)

            val windowContext =
                context.createWindowContext(
                    display,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    null,
                )

            scvh = scvhFactory(windowContext, display)
            val width = View.MeasureSpec.getSize(clientInfo.measureSpecWidth)
            val height = View.MeasureSpec.getSize(clientInfo.measureSpecHeight)

            // Using AppWidgetHostView allows lists to work in RemoteViews.
            val rootFrame =
                AppWidgetHostView(windowContext).apply {
                    layoutParams = FrameLayout.LayoutParams(width, height)
                    setBackgroundColor(clientInfo.backgroundColor.toArgb())
                }

            scvh.setView(rootFrame, width, height)
            // TODO(b/543472350): Implement IInsightSurfaceSession for client update functionality.
            clientInfo.client.onSurfaceCreated(scvh.surfacePackage, null)

            val understanderDeathRecipient = IBinder.DeathRecipient {
                Log.w(TAG, "Understander binder died for clientId=$clientId")
                mainExecutor.execute {
                    removeAndCleanUpSession(
                        clientId,
                        reason = "Understander binder died",
                        hostInitiated = true,
                    )
                }
            }
            try {
                visualizerBinder?.asBinder()?.linkToDeath(understanderDeathRecipient, 0)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to link understanderDeathRecipient for $clientId", e)
            }

            val clientDeathRecipient = IBinder.DeathRecipient {
                Log.w(TAG, "Client binder died for clientId=$clientId")
                mainExecutor.execute {
                    removeAndCleanUpSession(
                        clientId,
                        reason = "Client binder died",
                        hostInitiated = true,
                    )
                }
            }
            try {
                clientInfo.client?.asBinder()?.linkToDeath(clientDeathRecipient, 0)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to link clientDeathRecipient for $clientId", e)
            }

            activeSessions[clientId] =
                ActiveSession(
                    scvh = scvh,
                    clientInfo = clientInfo,
                    visualizerBinder = visualizerBinder,
                    eventCallback = systemServerCallback,
                    windowContext = windowContext,
                    understanderComponentId = understanderComponentId,
                    understanderDeathRecipient = understanderDeathRecipient,
                    clientDeathRecipient = clientDeathRecipient,
                )
            scvh = null

            Log.d(
                TAG,
                "createVisualizerSession: clientId=$clientId, hasBinder=${visualizerBinder != null}",
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed creating SCVH for clientId=$clientId", e)
            scvh?.release()
        }
    }

    private fun applyRemoteViewsToSession(
        clientId: UUID,
        session: ActiveSession,
        remoteViews: RemoteViews,
        interactionHandler: RemoteViews.InteractionHandler,
    ) {
        val rootView = session.scvh.view as? ViewGroup ?: return
        session.currentRemoteViews = remoteViews
        session.currentInteractionHandler = interactionHandler
        val inflatedView =
            try {
                remoteViews.apply(session.windowContext, rootView, interactionHandler)
            } catch (e: Exception) {
                Log.e(TAG, "Failed applying third-party RemoteViews for clientId=$clientId", e)
                removeAndCleanUpSession(
                    clientId,
                    reason = "RemoteViews apply failed: ${e.message}",
                    hostInitiated = true,
                )
                return
            }
        bindLongClickListeners(inflatedView, clientId, session)
        val layoutResult =
            layoutEngine.computeLayout(
                view = inflatedView,
                clientWidthSpec = session.clientInfo.measureSpecWidth,
                clientHeightSpec = session.clientInfo.measureSpecHeight,
            )

        val contentView =
            wrapContentView(
                context = session.windowContext,
                clientInfo = session.clientInfo,
                inflatedView = inflatedView,
                result = layoutResult,
            )
        rootView.removeAllViews()
        rootView.addView(contentView)

        // Measure and layout surface to calculated size.
        val finalWidthSpec =
            View.MeasureSpec.makeMeasureSpec(layoutResult.surfaceWidth, View.MeasureSpec.EXACTLY)
        val finalHeightSpec =
            View.MeasureSpec.makeMeasureSpec(layoutResult.surfaceHeight, View.MeasureSpec.EXACTLY)
        contentView.measure(finalWidthSpec, finalHeightSpec)

        val density = session.windowContext.resources.displayMetrics.density
        Log.d(
            TAG,
            "applyRemoteViewsToSession [clientId=$clientId]: resizing SCVH to (${pxToDp(density, layoutResult.surfaceWidth)}, ${pxToDp(density, layoutResult.surfaceHeight)})",
        )
        session.scvh.relayout(layoutResult.surfaceWidth, layoutResult.surfaceHeight)
        session.clientInfo.onSizeChanged(layoutResult.surfaceWidth, layoutResult.surfaceHeight)
        session.clientInfo.client.onSurfaceUpdated(session.scvh.surfacePackage)
    }

    /**
     * Recursively bind long click listeners for actions specified with {@link
     * VisualizerViewAction}.
     *
     * <p>RemoteViews does not support long click actions by default, we add support for this by
     * binding the click listeners directly.
     */
    private fun bindLongClickListeners(view: View, clientId: UUID, session: ActiveSession) {
        // RemoteViews binds its actions using this tag.
        val pendingIntent =
            view.getTag(com.android.internal.R.id.pending_intent_tag) as? PendingIntent
        pendingIntent?.intent?.apply {
            if (!hasExtra(VisualizerViewAction.EXTRA_ON_LONG_CLICK_ACTION)) {
                return@apply
            }
            getParcelableExtra(
                    VisualizerViewAction.EXTRA_ON_LONG_CLICK_ACTION,
                    VisualizerViewAction::class.java,
                )
                ?.apply {
                    view.setOnLongClickListener { v ->
                        Log.d(TAG, "onLongClick triggered on view=${v.id}")
                        executeVisualizerAction(
                            clientId,
                            session.clientInfo,
                            session.understanderComponentId,
                            this,
                            actionType = "long click",
                        )
                        true
                    }
                }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                bindLongClickListeners(view.getChildAt(i), clientId, session)
            }
        }
    }

    /**
     * Wraps the inflated view in a container to support nested scrolling and horizontal scrolling
     * (if needed) based on the computed [result].
     */
    @VisibleForTesting
    internal fun wrapContentView(
        context: Context,
        clientInfo: InsightSurfaceClientInfo,
        inflatedView: View,
        result: VisualizerLayoutEngine.LayoutResult,
    ): View {
        val container: ViewGroup =
            if (result.needsHorizontalScroll) {
                EmbeddedHorizontalScrollView(context, clientInfo)
            } else {
                EmbeddedScrollLayout(context, clientInfo)
            }

        return container.apply {
            layoutParams =
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            addView(inflatedView, result.childLayoutParams)
        }
    }

    private fun pxToDp(density: Float, px: Int): String {
        if (px == Int.MAX_VALUE) return "UNBOUNDED"
        if (density <= 0f) return "${px}px"
        return "${(px / density).roundToInt()}dp"
    }

    private fun createInteractionHandler(
        clientId: UUID,
        clientInfo: InsightSurfaceClientInfo,
        understanderComponentId: UUID?,
    ): RemoteViews.InteractionHandler {
        return object : RemoteViews.InteractionHandler {
            override fun onInteraction(
                view: View,
                pendingIntent: PendingIntent,
                response: RemoteViews.RemoteResponse,
            ): Boolean {
                Log.d(
                    TAG,
                    "onInteraction triggered on view=${view.id}, hasIntent=${pendingIntent.intent != null}",
                )
                try {
                    val intent = pendingIntent.intent
                    if (
                        intent != null &&
                            intent.hasExtra(VisualizerViewAction.EXTRA_ON_CLICK_ACTION)
                    ) {
                        val action =
                            intent.getParcelableExtra(
                                VisualizerViewAction.EXTRA_ON_CLICK_ACTION,
                                VisualizerViewAction::class.java,
                            )
                        if (action != null) {
                            executeVisualizerAction(
                                clientId,
                                clientInfo,
                                understanderComponentId,
                                action,
                                actionType = "click",
                            )
                            return true
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to executeVisualizerAction", e)
                }
                // Ignore any default actions not registered with VisualizerViewAction.
                Log.d(TAG, "Ignoring non-VisualizerViewAction interaction on view ${view.id}")
                return true
            }
        }
    }

    private fun executeVisualizerAction(
        clientId: UUID,
        clientInfo: InsightSurfaceClientInfo,
        understanderComponentId: UUID?,
        action: VisualizerViewAction,
        actionType: String,
    ) {
        action.egressInsight?.apply {
            clientInfo.onReceiveInsight(
                reportInsightEvent(
                    this,
                    understanderComponentId,
                    actionType,
                    InsightEvent.EVENT_USER_EGRESS_REQUESTED,
                )
            )
        }
        action.attributionInsight?.apply {
            reportInsightEvent(
                this,
                understanderComponentId,
                actionType,
                InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED,
            )
        }
        action.feedbackRequest?.let { feedbackRequest ->
            Log.d(TAG, "Feedback action clicked, notifying systemServerCallback")
            val session = activeSessions[clientId]
            try {
                session?.eventCallback?.onFeedbackRequested(ParcelUuid(clientId))
            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Error notifying systemServerCallback " + "onFeedbackRequested for $clientId",
                    e,
                )
            }
        }
        if (action.shouldCloseSessionOnTriggered()) {
            Log.d(TAG, "$actionType: Dismiss action triggered, closing session $clientId")
            mainExecutor.execute {
                removeAndCleanUpSession(
                    clientId,
                    reason = "User $actionType dismiss action",
                    hostInitiated = true,
                )
            }
        }
    }

    /**
     * Reports an insight event for the given insight and returns a version of the insight with
     * publisher info attached, if [understanderComponentId] was provided.
     */
    private fun reportInsightEvent(
        insight: ContextInsight,
        understanderComponentId: UUID?,
        actionType: String,
        @InsightEvent.EventType eventType: Int,
    ): ContextInsight {
        val stampedInsight =
            if (understanderComponentId != null) {
                insight.attachPublisherInfo(understanderComponentId)
            } else {
                insight
            }
        Log.d(TAG, "$actionType: $eventType event triggered, reporting directly")
        personalContextManager?.reportInsightEvent(stampedInsight, eventType)
        return stampedInsight
    }

    private fun sendHintsInternal(clientId: UUID, hints: List<ContextHintWrapper>) {
        val session = activeSessions[clientId]
        val visualizerBinder = session?.visualizerBinder
        if (session != null && visualizerBinder != null) {
            val interactionHandler =
                createInteractionHandler(
                    clientId,
                    session.clientInfo,
                    session.understanderComponentId,
                )
            val receiver =
                object : IRemoteViewsReceiver.Stub() {
                    override fun onReceiveRemoteViews(remoteViews: RemoteViews?) {
                        mainExecutor.execute {
                            try {
                                if (remoteViews != null) {
                                    Log.d(
                                        TAG,
                                        "onReceiveRemoteViews: updating SCVH rootFrame for clientId=$clientId",
                                    )
                                    applyRemoteViewsToSession(
                                        clientId,
                                        session,
                                        remoteViews,
                                        interactionHandler,
                                    )
                                } else {
                                    Log.w(
                                        TAG,
                                        "onReceiveRemoteViews: remoteViews is null, closing session for clientId=$clientId",
                                    )
                                    removeAndCleanUpSession(
                                        clientId,
                                        reason = "Visualizer returned null RemoteViews",
                                        hostInitiated = true,
                                    )
                                }
                            } catch (e: Exception) {
                                Log.e(
                                    TAG,
                                    "Error applying RemoteViews on sendHints for clientId=$clientId",
                                    e,
                                )
                            }
                        }
                    }
                }
            try {
                visualizerBinder.createRemoteViewsForHints(hints, session.clientInfo, receiver)
            } catch (e: Exception) {
                Log.e(TAG, "Error requesting RemoteViews from client", e)
                removeAndCleanUpSession(
                    clientId,
                    reason = "Requesting RemoteViews failed: ${e.message}",
                    hostInitiated = true,
                )
            }
        }
    }

    private fun updateClientInfoInternal(clientId: UUID, clientInfo: InsightSurfaceClientInfo) {
        val session = activeSessions[clientId] ?: return
        session.clientInfo = clientInfo
        val remoteViews = session.currentRemoteViews
        val handler = session.currentInteractionHandler
        if (remoteViews != null && handler != null) {
            Log.d(TAG, "updateClientInfo: re-applying existing RemoteViews for clientId=$clientId")
            try {
                applyRemoteViewsToSession(clientId, session, remoteViews, handler)
            } catch (e: Exception) {
                Log.e(TAG, "Error re-applying RemoteViews on updateClientInfo for $clientId", e)
            }
        }
    }

    private fun closeSessionInternal(clientId: UUID) {
        removeAndCleanUpSession(
            clientId,
            reason = "closeSession by SystemServer",
            hostInitiated = false, // already initiated by system server
        )
    }

    private fun removeAndCleanUpSession(
        clientId: UUID,
        reason: String,
        hostInitiated: Boolean = true,
    ) {
        val session = activeSessions.remove(clientId) ?: return
        Log.d(TAG, "removeAndCleanUpSession ($reason): clientId=$clientId")

        try {
            session.understanderDeathRecipient?.let { recipient ->
                session.visualizerBinder?.asBinder()?.unlinkToDeath(recipient, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error unlinking understanderDeathRecipient for $clientId", e)
        }
        try {
            session.clientDeathRecipient?.let { recipient ->
                session.clientInfo.client.asBinder()?.unlinkToDeath(recipient, 0)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error unlinking clientDeathRecipient for $clientId", e)
        }
        session.understanderDeathRecipient = null
        session.clientDeathRecipient = null

        if (hostInitiated) {
            // Notify the client the surface will be released so it can clean up.
            session.scvh.surfacePackage?.let { session.clientInfo.onSurfaceReleased(it) }
            // Notify system_server we are closing the session.
            try {
                session.eventCallback?.onSessionClosedByHost(ParcelUuid(clientId))
            } catch (e: Exception) {
                Log.e(
                    TAG,
                    "Error notifying systemServerCallback onSessionClosedByHost for $clientId",
                    e,
                )
            }
        }

        // Release the SCVH.
        try {
            session.scvh.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing SCVH for $clientId", e)
        }
    }

    private val binder =
        object : IVisualizerViewHost.Stub() {
            override fun createVisualizerSession(
                clientId: ParcelUuid?,
                understanderComponentId: ParcelUuid?,
                clientInfo: InsightSurfaceClientInfo?,
                visualizerBinder: IInsightVisualizer?,
                systemServerCallback: IVisualizationEventCallback?,
            ) {
                if (clientId == null || clientInfo == null) {
                    return
                }
                mainExecutor.execute {
                    createVisualizerSessionInternal(
                        clientId.uuid,
                        understanderComponentId?.uuid,
                        clientInfo,
                        visualizerBinder,
                        systemServerCallback,
                    )
                }
            }

            override fun sendHints(clientId: ParcelUuid?, hints: List<ContextHintWrapper>?) {
                if (clientId == null || hints == null) {
                    return
                }
                Log.d(TAG, "sendHints: clientId=${clientId.uuid}, count=${hints.size}")
                mainExecutor.execute { sendHintsInternal(clientId.uuid, hints) }
            }

            override fun closeSession(clientId: ParcelUuid?) {
                if (clientId == null) {
                    return
                }
                mainExecutor.execute { closeSessionInternal(clientId.uuid) }
            }

            override fun updateClientInfo(
                clientId: ParcelUuid?,
                clientInfo: InsightSurfaceClientInfo?,
            ) {
                if (clientId == null || clientInfo == null) {
                    return
                }
                Log.d(TAG, "updateClientInfo: clientId=${clientId.uuid}")
                mainExecutor.execute { updateClientInfoInternal(clientId.uuid, clientInfo) }
            }
        }

    companion object {
        const val TAG = "VisualizerViewHostSvc"
    }
}
