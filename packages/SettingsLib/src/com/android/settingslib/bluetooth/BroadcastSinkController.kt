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

package com.android.settingslib.bluetooth

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothLeBroadcastAssistant
import android.bluetooth.BluetoothLeBroadcastMetadata
import android.bluetooth.BluetoothLeBroadcastReceiveState
import android.bluetooth.BluetoothLeBroadcastSink
import android.bluetooth.BluetoothLeBroadcastSinkSettings
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.audiopolicy.AudioMix
import android.media.audiopolicy.AudioMixingRule
import android.media.audiopolicy.AudioPolicy
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import android.view.accessibility.CaptioningManager
import com.android.internal.annotations.VisibleForTesting
import com.android.settingslib.bluetooth.LocalBluetoothLeBroadcastAssistant.LocalBluetoothLeBroadcastSourceState
import java.util.concurrent.CopyOnWriteArraySet

/** Controller to manage Bluetooth LE Audio Broadcast Sink profile and sync streams. */
open class BroadcastSinkController
@JvmOverloads
constructor(
    private val context: Context,
    private val profileManager: LocalBluetoothProfileManager? =
        LocalBluetoothManager.getInstance(context, null)?.profileManager,
    private val backgroundHandler: Handler? = null,
) {

    private val lock = Any()

    interface Callback {
        /** Called when the LE Audio Broadcast Sink profile is connected. */
        fun onSinkProfileConnected()

        /** Called when the LE Audio Broadcast Sink profile is disconnected. */
        fun onSinkProfileDisconnected()

        /** Called when a broadcast source search has started. */
        fun onSearchStarted() {}

        /** Called when a broadcast source search has stopped. */
        fun onSearchStopped(reason: Int) {}

        /** Called when a broadcast source is found during search. */
        fun onSourceFound(metadata: BluetoothLeBroadcastMetadata) {}

        /** Called when a broadcast source is lost. */
        fun onSourceLost(broadcastId: Int) {}

        /** Called when the local device successfully syncs to a source stream. */
        fun onSourceStreamSynced(broadcastId: Int)

        /** Called when the local device fails to sync to a source stream. */
        fun onSourceStreamSyncFailed(broadcastId: Int, reason: Int)

        /** Called when the local device unsyncs from a source stream. */
        fun onSourceStreamUnsynced(broadcastId: Int)

        /** Called when the local device fails to unsync from a source stream. */
        fun onSourceStreamUnsyncFailed(broadcastId: Int, reason: Int) {}
    }

    private val callbacks = CopyOnWriteArraySet<Callback>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val reconcileRunnable = Runnable { reconcileLocalSinkState() }

    private fun postReconcile() {
        mainHandler.removeCallbacks(reconcileRunnable)
        mainHandler.post(reconcileRunnable)
    }

    private val backgroundThread =
        takeIf { backgroundHandler == null }
            ?.let { HandlerThread("BroadcastSinkControllerBackground").apply { start() } }
    private val activeBackgroundHandler = backgroundHandler ?: Handler(backgroundThread!!.looper)

    private fun postBinderCallToBackground(task: () -> Unit) {
        if (Looper.myLooper() == activeBackgroundHandler.looper) {
            task()
        } else {
            activeBackgroundHandler.post(task)
        }
    }

    private data class TargetSession(
        val broadcastId: Int,
        val broadcastCode: ByteArray?,
        val selectedChannels: Long,
        val silenceAudio: Boolean = false,
        val retryCount: Int = 0,
    )

    @Volatile private var targetSession: TargetSession? = null

    private var isSinkCallbackRegistered = false
    private var isAssistantCallbackRegistered = false
    private var isMonitoring = false

    private var isSearching = false
    private var targetSourceFound = false
    private var isSearchTimingOut = false

    val isLocalSinkSynced: Boolean
        get() = synchronized(lock) { syncedBroadcastId != null }

    private var syncedBroadcastId: Int? = null
    private var isSyncInProgress = false
    private var syncingBroadcastId: Int? = null

    private var isRetryScheduled = false

    private var audioPolicy: AudioPolicy? = null
    private var audioRecord: AudioRecord? = null
    private var audioRecordReadThread: Thread? = null
    private var useAudioPolicyForCurrentSync = false

    private val bluetoothCallback =
        object : BluetoothCallback {
            override fun onProfileConnectionStateChanged(
                cachedDevice: CachedBluetoothDevice,
                state: Int,
                bluetoothProfile: Int,
            ) {
                if (
                    bluetoothProfile == BluetoothProfile.LE_AUDIO_BROADCAST_ASSISTANT &&
                        state == BluetoothAdapter.STATE_DISCONNECTED
                ) {
                    Log.d(
                        TAG,
                        "onProfileConnectionStateChanged: " +
                            "BASS disconnected for ${cachedDevice.device}",
                    )
                    postReconcile()
                }
            }
        }

    private val searchTimeoutRunnable = Runnable {
        Log.w(TAG, "Search timeout reached, stopping search")
        val targetId = synchronized(lock) { targetSession?.broadcastId }
        if (targetId != null) {
            synchronized(lock) {
                isSearching = false
                isSearchTimingOut = true
            }
            stopSearchingInBackground()
            scheduleRetry(targetId, BluetoothStatusCodes.ERROR_TIMEOUT)
        }
    }

    private val retryReconcileRunnable = Runnable {
        Log.d(TAG, "retryReconcileRunnable: Retrying local sink sync...")
        synchronized(lock) { isRetryScheduled = false }
        reconcileLocalSinkState()
    }

    private fun scheduleRetry(broadcastId: Int, reason: Int) {
        synchronized(lock) {
            if (isRetryScheduled) {
                Log.d(TAG, "scheduleRetry: Retry already scheduled, ignoring request.")
                return
            }
            val currentTarget = targetSession
            if (currentTarget == null) {
                Log.d(TAG, "scheduleRetry: No target session, skipping retry schedule.")
                return
            }
            if (currentTarget.broadcastId != broadcastId) {
                Log.d(TAG, "scheduleRetry: Target session ID mismatch, skipping retry.")
                return
            }
            if (currentTarget.retryCount >= MAX_RETRY_LIMIT) {
                Log.w(TAG, "scheduleRetry: Max retry limit reached, failing sync.")
                mainHandler.post { handleSyncFailureAndNotify(broadcastId, reason) }
                return
            }
            targetSession = currentTarget.copy(retryCount = currentTarget.retryCount + 1)
            isRetryScheduled = true
            Log.d(
                TAG,
                "scheduleRetry: Scheduling retry in 5s (retryCount=${targetSession?.retryCount})",
            )
            mainHandler.postDelayed(retryReconcileRunnable, RETRY_DELAY_MS)
        }
    }

    private fun clearTargetSession() {
        synchronized(lock) { clearTargetSessionLocked() }
    }

    private fun clearTargetSessionLocked() {
        Log.d(
            TAG,
            "clearTargetSessionLocked: targetSession cleared (was ${targetSession?.broadcastId})",
        )
        targetSession = null
        isSearching = false
        targetSourceFound = false
        isSearchTimingOut = false
        isRetryScheduled = false
        isSyncInProgress = false
        syncingBroadcastId = null
        mainHandler.removeCallbacks(searchTimeoutRunnable)
        mainHandler.removeCallbacks(retryReconcileRunnable)
        mainHandler.removeCallbacks(reconcileRunnable)
    }

    private val captioningManager: CaptioningManager? =
        context.getSystemService(CaptioningManager::class.java)

    private val captioningListener =
        object : CaptioningManager.CaptioningChangeListener() {
            override fun onSystemAudioCaptioningChanged(enabled: Boolean) {
                Log.d(TAG, "onSystemAudioCaptioningChanged: enabled=$enabled")
                postReconcile()
            }
        }

    private val assistantCallback =
        object : BluetoothLeBroadcastAssistant.Callback {
            override fun onSourceAdded(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onSearchStarted(reason: Int) {}

            override fun onSearchStartFailed(reason: Int) {}

            override fun onSearchStopped(reason: Int) {}

            override fun onSearchStopFailed(reason: Int) {}

            override fun onSourceFound(source: BluetoothLeBroadcastMetadata) {}

            override fun onSourceAddFailed(
                sink: BluetoothDevice,
                source: BluetoothLeBroadcastMetadata,
                reason: Int,
            ) {}

            override fun onSourceModified(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onSourceModifyFailed(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onSourceRemoved(sink: BluetoothDevice, sourceId: Int, reason: Int) {
                Log.d(TAG, "assistantCallback onSourceRemoved: device=$sink, sourceId=$sourceId")
                postReconcile()
            }

            override fun onSourceRemoveFailed(sink: BluetoothDevice, sourceId: Int, reason: Int) {}

            override fun onReceiveStateChanged(
                sink: BluetoothDevice,
                sourceId: Int,
                state: BluetoothLeBroadcastReceiveState,
            ) {
                Log.d(
                    TAG,
                    "assistantCallback onReceiveStateChanged: device=$sink, " +
                        "paSyncState=${state.paSyncState}, bisSyncState=${state.bisSyncState}",
                )
                postReconcile()
            }
        }

    private val localLeBroadcastSink: LocalBluetoothLeBroadcastSink?
        get() = profileManager?.leAudioBroadcastSinkProfile

    private val serviceListener =
        object : LocalBluetoothProfileManager.ServiceListener {
            override fun onServiceConnected() {
                Log.d(TAG, "onServiceConnected: profile manager connected")
                val sink = localLeBroadcastSink
                if (sink != null && sink.isProfileReady) {
                    var registeredNow = false
                    synchronized(lock) {
                        if (!isSinkCallbackRegistered) {
                            sink.registerCallback(context.mainExecutor, sinkCallback)
                            isSinkCallbackRegistered = true
                            registeredNow = true
                        }
                    }
                    if (registeredNow) {
                        Log.d(TAG, "Sink profile ready, registered callback")
                        mainHandler.post { callbacks.forEach { it.onSinkProfileConnected() } }
                    }
                }
                if (synchronized(lock) { isMonitoring }) {
                    registerAssistantCallback()
                }
            }

            override fun onServiceDisconnected() {
                Log.d(TAG, "onServiceDisconnected")
                val sink = localLeBroadcastSink
                var sinkDisconnected = false
                synchronized(lock) {
                    if (isSinkCallbackRegistered && (sink == null || !sink.isProfileReady)) {
                        sink?.unregisterCallback(sinkCallback)
                        isSinkCallbackRegistered = false
                        sinkDisconnected = true
                    }
                    syncedBroadcastId = null
                    clearTargetSessionLocked()
                }

                unregisterAssistantCallback()
                unregisterAudioPolicy()

                if (sinkDisconnected) {
                    mainHandler.post { callbacks.forEach { it.onSinkProfileDisconnected() } }
                }
            }
        }

    private fun registerAssistantCallback() {
        val assistant = profileManager?.leAudioBroadcastAssistantProfile
        if (assistant != null && assistant.isProfileReady) {
            var registeredNow = false
            synchronized(lock) {
                if (!isAssistantCallbackRegistered) {
                    assistant.registerServiceCallBack(context.mainExecutor, assistantCallback)
                    isAssistantCallbackRegistered = true
                    registeredNow = true
                }
            }
            if (registeredNow) {
                Log.d(TAG, "registerAssistantCallback: registered assistant callback")
                postReconcile()
            }
        }
    }

    private fun unregisterAssistantCallback() {
        val assistant = profileManager?.leAudioBroadcastAssistantProfile
        synchronized(lock) {
            if (isAssistantCallbackRegistered) {
                try {
                    assistant?.unregisterServiceCallBack(assistantCallback)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to unregister assistant callback", e)
                }
                isAssistantCallbackRegistered = false
                Log.d(TAG, "unregisterAssistantCallback: unregistered assistant callback")
            }
        }
    }

    private val sinkCallback =
        object : BluetoothLeBroadcastSink.Callback {
            override fun onSearchStarted() {
                Log.d(TAG, "onSearchStarted")
                mainHandler.post { callbacks.forEach { it.onSearchStarted() } }
            }

            override fun onSearchStopped(reason: Int) {
                Log.d(TAG, "onSearchStopped: reason=$reason")
                synchronized(lock) {
                    if (targetSourceFound) {
                        targetSourceFound = false
                    } else if (isSearchTimingOut) {
                        isSearchTimingOut = false
                    } else {
                        clearTargetSessionLocked()
                    }
                }
                mainHandler.post { callbacks.forEach { it.onSearchStopped(reason) } }
            }

            override fun onSourceFound(metadata: BluetoothLeBroadcastMetadata) {
                Log.d(TAG, "onSourceFound: broadcastId=${metadata.broadcastId}")
                var code: ByteArray? = null
                var selectedChannels: Long = 0
                var silenceAudio = false
                val shouldSyncTarget =
                    synchronized(lock) {
                        val session = targetSession
                        // It is possible that during BIG sync, PA sync is also done automatically.
                        // To prevent onSourceFound from triggering another sync, we need to verify
                        // that this was triggered by our active search (i.e. isSearching is true).
                        if (
                            isSearching &&
                                session != null &&
                                metadata.broadcastId == session.broadcastId
                        ) {
                            targetSourceFound = true
                            code = session.broadcastCode ?: metadata.broadcastCode
                            selectedChannels = session.selectedChannels
                            silenceAudio = session.silenceAudio
                            true
                        } else {
                            false
                        }
                    }

                if (!shouldSyncTarget) {
                    mainHandler.post { callbacks.forEach { it.onSourceFound(metadata) } }
                    return
                }

                Log.d(TAG, "onSourceFound: found target broadcast, stopping search and syncing")
                stopSearchingInBackground()
                synchronized(lock) { isSearching = false }
                mainHandler.removeCallbacks(searchTimeoutRunnable)

                syncSourceStreamInternal(
                    metadata.broadcastId,
                    code,
                    selectedChannels,
                    silenceAudio = silenceAudio,
                    fallbackToSearchOnFailure = false,
                )
            }

            override fun onSourceLost(broadcastId: Int) {
                Log.d(TAG, "onSourceLost: broadcastId=$broadcastId")
                mainHandler.post { callbacks.forEach { it.onSourceLost(broadcastId) } }
            }

            override fun onSourceStreamSynced(broadcastId: Int, reason: Int) {
                Log.d(TAG, "onSourceStreamSynced: broadcastId=$broadcastId, reason=$reason")
                mainHandler.post {
                    if (
                        !synchronized(lock) {
                            isSyncInProgress && syncingBroadcastId == broadcastId
                        }
                    ) {
                        Log.d(TAG, "onSourceStreamSynced: Sync not initiated by us, ignoring.")
                        return@post
                    }
                    val streamingId = getStreamingBroadcastId()
                    val stillNeedSync = isLiveCaptionEnabled() && streamingId == broadcastId
                    if (!stillNeedSync) {
                        Log.w(
                            TAG,
                            "onSourceStreamSynced: Sync completed but no longer needed or" +
                                " ID mismatch. Unsyncing. streamingId=$streamingId",
                        )
                        synchronized(lock) {
                            isSyncInProgress = false
                            syncingBroadcastId = null
                        }
                        executeLocalSinkUnsync(broadcastId)
                        return@post
                    }
                    synchronized(lock) {
                        syncedBroadcastId = broadcastId
                        isSyncInProgress = false
                        syncingBroadcastId = null
                        isRetryScheduled = false
                    }
                    mainHandler.removeCallbacks(retryReconcileRunnable)
                    callbacks.forEach { it.onSourceStreamSynced(broadcastId) }
                }
            }

            override fun onSourceStreamSyncFailed(broadcastId: Int, reason: Int) {
                Log.e(TAG, "onSourceStreamSyncFailed: broadcastId=$broadcastId, reason=$reason")
                mainHandler.post {
                    if (
                        !synchronized(lock) {
                            isSyncInProgress && syncingBroadcastId == broadcastId
                        }
                    ) {
                        Log.d(TAG, "onSourceStreamSyncFailed: Sync not initiated by us, ignoring.")
                        return@post
                    }
                    synchronized(lock) {
                        syncedBroadcastId = null
                        isSyncInProgress = false
                        syncingBroadcastId = null
                    }
                    val streamingId = getStreamingBroadcastId()
                    val isLiveCaptionEnabled = isLiveCaptionEnabled()
                    if (isLiveCaptionEnabled && streamingId == broadcastId) {
                        Log.e(TAG, "onSourceStreamSyncFailed: Headsets streaming target, retry...")
                        unregisterAudioPolicyIfNeeded()
                        scheduleRetry(broadcastId, reason)
                    } else if (isLiveCaptionEnabled && streamingId != null) {
                        Log.d(
                            TAG,
                            "onSourceStreamSyncFailed: target changed, reconciling immediately.",
                        )
                        unregisterAudioPolicyIfNeeded()
                        postReconcile()
                    } else {
                        Log.d(TAG, "onSourceStreamSyncFailed: Sync failed, cleanup session.")
                        handleSyncFailureAndNotify(broadcastId, reason)
                    }
                }
            }

            override fun onSourceStreamUnsynced(broadcastId: Int, reason: Int) {
                Log.d(TAG, "onSourceStreamUnsynced: broadcastId=$broadcastId, reason=$reason")
                mainHandler.post {
                    synchronized(lock) { syncedBroadcastId = null }
                    unregisterAudioPolicyIfNeeded()
                    callbacks.forEach { it.onSourceStreamUnsynced(broadcastId) }
                    postReconcile()
                }
            }

            override fun onSourceStreamUnsyncFailed(broadcastId: Int, reason: Int) {
                Log.e(TAG, "onSourceStreamUnsyncFailed: broadcastId=$broadcastId, reason=$reason")
                mainHandler.post {
                    callbacks.forEach { it.onSourceStreamUnsyncFailed(broadcastId, reason) }
                }
            }

            override fun onSourceMetadataChanged(
                broadcastId: Int,
                metadata: BluetoothLeBroadcastMetadata,
            ) {
                Log.d(TAG, "onSourceMetadataChanged: broadcastId=$broadcastId")
            }
        }

    init {
        profileManager?.addServiceListener(serviceListener)
        val sink = localLeBroadcastSink
        if (sink != null && sink.isProfileReady) {
            synchronized(lock) {
                if (!isSinkCallbackRegistered) {
                    sink.registerCallback(context.mainExecutor, sinkCallback)
                    isSinkCallbackRegistered = true
                }
            }
        }
    }

    /** Starts monitoring system captioning and assistant state. */
    open fun startMonitoring() {
        Log.d(TAG, "startMonitoring()")
        synchronized(lock) {
            if (isMonitoring) return
            isMonitoring = true
            captioningManager?.addCaptioningChangeListener(captioningListener)
            registerAssistantCallback()
            LocalBluetoothManager.getInstance(context, null)
                ?.eventManager
                ?.registerCallback(bluetoothCallback)
        }
    }

    /** Stops monitoring system captioning and assistant state. */
    open fun stopMonitoring() {
        Log.d(TAG, "stopMonitoring()")
        synchronized(lock) {
            if (!isMonitoring) return
            isMonitoring = false
            captioningManager?.removeCaptioningChangeListener(captioningListener)
            unregisterAssistantCallback()
            LocalBluetoothManager.getInstance(context, null)
                ?.eventManager
                ?.unregisterCallback(bluetoothCallback)
            clearTargetSessionLocked()
        }
    }

    /** Closes the profile proxy callback registrations. */
    open fun close() {
        stopMonitoring()
        profileManager?.removeServiceListener(serviceListener)
        val sink = localLeBroadcastSink
        synchronized(lock) {
            if (isSinkCallbackRegistered) {
                sink?.unregisterCallback(sinkCallback)
                isSinkCallbackRegistered = false
            }
        }
        unregisterAudioPolicy()
        backgroundThread?.quitSafely()
    }

    /** Registers a callback to be notified of sink events. */
    open fun registerCallback(callback: Callback) {
        callbacks.add(callback)
    }

    /** Unregisters the registered callback. */
    open fun unregisterCallback(callback: Callback) {
        callbacks.remove(callback)
    }

    /** Reconcile whether to sync or unsync the local broadcast sink. */
    open fun reconcileLocalSinkState() {
        if (!synchronized(lock) { isMonitoring }) {
            Log.d(TAG, "reconcileLocalSinkState: Monitoring is inactive, ignoring.")
            return
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            postReconcile()
            return
        }

        mainHandler.removeCallbacks(reconcileRunnable)
        synchronized(lock) { isRetryScheduled = false }
        mainHandler.removeCallbacks(retryReconcileRunnable)

        val captionEnabled = isLiveCaptionEnabled()
        val streamingId = getStreamingBroadcastId()
        val isStreaming = streamingId != null
        val shouldEvaluateSync = captionEnabled && isStreaming

        Log.d(
            TAG,
            "reconcileLocalSinkState: captionEnabled=$captionEnabled, " +
                "isStreaming=$isStreaming (id=$streamingId), shouldEvaluateSync=$shouldEvaluateSync",
        )

        if (!shouldEvaluateSync) {
            var needStopSearch = false
            synchronized(lock) {
                if (isSearching) {
                    isSearching = false
                    needStopSearch = true
                }
                if (targetSession != null) {
                    clearTargetSessionLocked()
                }
            }
            if (needStopSearch) {
                stopSearchingInBackground()
            }
            val syncedId = synchronized(lock) { if (isLocalSinkSynced) syncedBroadcastId else null }
            if (syncedId != null) {
                Log.d(TAG, "reconcileLocalSinkState(): Unsync needed, immediate unsync.")
                executeLocalSinkUnsync(syncedId)
            }
            return
        }

        synchronized(lock) {
            if (
                isLocalSinkSynced &&
                    syncedBroadcastId == streamingId &&
                    targetSession?.broadcastId == streamingId
            ) {
                Log.d(TAG, "reconcileLocalSinkState: Already synced to $streamingId, ignoring.")
                return
            }
        }

        val oldSyncedId =
            synchronized(lock) {
                syncedBroadcastId?.takeIf { isLocalSinkSynced && it != streamingId }
            }
        if (oldSyncedId != null) {
            Log.d(
                TAG,
                "reconcileLocalSinkState: synced to $oldSyncedId but streaming is $streamingId, " +
                    "unsyncing first before syncing to $streamingId",
            )
            synchronized(lock) {
                targetSession =
                    TargetSession(
                        broadcastId = streamingId,
                        broadcastCode = null,
                        selectedChannels = BIS_INDEX_DEFAULT,
                        silenceAudio = true,
                    )
            }
            executeLocalSinkUnsync(oldSyncedId)
            return
        }

        synchronized(lock) {
            if (targetSession?.broadcastId != streamingId) {
                if (targetSession == null) {
                    targetSession =
                        TargetSession(
                            broadcastId = streamingId,
                            broadcastCode = null,
                            selectedChannels = BIS_INDEX_DEFAULT,
                            silenceAudio = true,
                        )
                } else {
                    Log.d(
                        TAG,
                        "reconcileLocalSinkState: targetSession ${targetSession?.broadcastId} " +
                            "is a pending manual request, waiting for headset...",
                    )
                    return
                }
            }
        }
        var shouldExecuteSync = false
        synchronized(lock) {
            // Finding the target source will turn off the searching state (isSearching becomes
            // false).
            // So we must verify we are not currently searching to avoid restarting sync while a
            // search is active.
            if (!isLocalSinkSynced && !isSearching && !isSyncInProgress) {
                shouldExecuteSync = true
            }
        }
        if (shouldExecuteSync) {
            Log.d(TAG, "reconcileLocalSinkState(): Start syncing local sink...")
            executeLocalSinkSync()
        }
    }

    private fun executeLocalSinkSync() {
        val session = synchronized(lock) { targetSession }
        if (session == null) {
            Log.w(TAG, "executeLocalSinkSync: no active targetSession to sync")
            return
        }
        val broadcastId = session.broadcastId
        var broadcastCode = session.broadcastCode
        var selectedChannels = session.selectedChannels
        val silenceAudio = session.silenceAudio

        val deviceAndState =
            takeIf { broadcastCode == null || selectedChannels == BIS_INDEX_DEFAULT }
                ?.let { getDeviceAndReceiveState(broadcastId) }

        if (deviceAndState != null) {
            val device = deviceAndState.first
            val state = deviceAndState.second
            val bisSync = state.bisSyncState?.firstOrNull() ?: BIS_INDEX_NONE
            if (
                selectedChannels == BIS_INDEX_DEFAULT &&
                    bisSync > BIS_INDEX_NONE &&
                    bisSync != INVALID_BIS_INDEX_MASK
            ) {
                selectedChannels = bisSync
            }
            if (broadcastCode == null) {
                val assistant = profileManager?.leAudioBroadcastAssistantProfile
                if (assistant != null) {
                    val metadata = assistant.getSourceMetadata(device, state.sourceId)
                    if (metadata != null) {
                        broadcastCode = metadata.broadcastCode
                    }
                }
            }
        }

        var sessionValid = false
        synchronized(lock) {
            if (targetSession?.broadcastId == broadcastId) {
                targetSession =
                    TargetSession(
                        broadcastId,
                        broadcastCode,
                        selectedChannels,
                        silenceAudio,
                        targetSession?.retryCount ?: 0,
                    )
                sessionValid = true
            }
        }
        if (!sessionValid) {
            Log.w(
                TAG,
                "executeLocalSinkSync: targetSession changed or cleared during resolution," +
                    " aborting sync",
            )
            return
        }

        syncSourceStreamInternal(
            broadcastId,
            broadcastCode,
            selectedChannels,
            silenceAudio = silenceAudio,
            fallbackToSearchOnFailure = true,
        )
    }

    private fun executeLocalSinkUnsync(broadcastId: Int) {
        Log.d(TAG, "executeLocalSinkUnsync: unsyncing broadcastId=$broadcastId")
        synchronized(lock) {
            if (targetSession?.broadcastId == broadcastId) {
                clearTargetSessionLocked()
            }
        }
        executeLocalSinkUnsyncInBackground(broadcastId)
    }

    private fun executeLocalSinkUnsyncInBackground(broadcastId: Int) {
        val sink = localLeBroadcastSink
        if (sink == null || !sink.isProfileReady) {
            Log.w(TAG, "executeLocalSinkUnsyncInBackground: BroadcastSink profile not connected")
            return
        }
        postBinderCallToBackground {
            val result = sink.unsyncSourceStream(broadcastId)
            if (result == BluetoothStatusCodes.ERROR_ALREADY_IN_TARGET_STATE) {
                Log.d(
                    TAG,
                    "executeLocalSinkUnsyncInBackground: Already unsynced for broadcastId=$broadcastId",
                )
            } else if (result != BluetoothStatusCodes.SUCCESS) {
                Log.w(
                    TAG,
                    "executeLocalSinkUnsyncInBackground: unsyncSourceStream failed immediately, result=$result",
                )
            }
        }
    }

    private fun startSearchingInBackground() {
        val sink = localLeBroadcastSink
        if (sink == null || !sink.isProfileReady) {
            Log.w(TAG, "startSearchingInBackground: BroadcastSink profile not connected")
            return
        }
        postBinderCallToBackground {
            val result = sink.startSearchingForSources(emptyList(), null)
            mainHandler.post {
                if (result != BluetoothStatusCodes.SUCCESS) {
                    handleSearchStartFailed(result)
                } else {
                    mainHandler.removeCallbacks(searchTimeoutRunnable)
                    mainHandler.postDelayed(searchTimeoutRunnable, SEARCH_TIMEOUT_MS)
                }
            }
        }
    }

    private fun stopSearchingInBackground() {
        val sink = localLeBroadcastSink
        if (sink == null || !sink.isProfileReady) {
            Log.w(TAG, "stopSearchingInBackground: BroadcastSink profile not connected")
            return
        }
        postBinderCallToBackground {
            val result = sink.stopSearchingForSources()
            if (result != BluetoothStatusCodes.SUCCESS) {
                Log.w(TAG, "stopSearchingForSources failed, result=$result")
            }
        }
    }

    private fun getStreamingBroadcastId(): Int? {
        val assistant = profileManager?.leAudioBroadcastAssistantProfile ?: return null
        val broadcastProfile = profileManager?.leAudioBroadcastProfile
        val localBroadcastId = broadcastProfile?.latestBroadcastId ?: -1

        val devices = assistant.connectedDevices ?: return null
        for (device in devices) {
            val streamingId =
                getStreamingBroadcastId(assistant.getAllSources(device), localBroadcastId)
            if (streamingId != null) return streamingId
        }
        return null
    }

    private fun getStreamingBroadcastId(
        sources: List<BluetoothLeBroadcastReceiveState>?,
        localBroadcastId: Int,
    ): Int? {
        if (sources == null) return null
        for (source in sources) {
            val localState = LocalBluetoothLeBroadcastAssistant.getLocalSourceState(source)
            if (localState == LocalBluetoothLeBroadcastSourceState.STREAMING) {
                val broadcastId = source.broadcastId
                if (broadcastId == localBroadcastId && localBroadcastId != -1) {
                    Log.d(TAG, "getStreamingBroadcastId: Ignoring local broadcast $broadcastId")
                    continue
                }
                return broadcastId
            }
        }
        return null
    }

    private fun getDeviceAndReceiveState(
        broadcastId: Int
    ): Pair<BluetoothDevice, BluetoothLeBroadcastReceiveState>? {
        val assistant = profileManager?.leAudioBroadcastAssistantProfile ?: return null
        val devices = assistant.connectedDevices ?: return null
        return devices.firstNotNullOfOrNull { device ->
            assistant
                .getAllSources(device)
                ?.firstOrNull { it.broadcastId == broadcastId }
                ?.let { state -> Pair(device, state) }
        }
    }

    private fun isAnyDeviceStreaming(): Boolean {
        return getStreamingBroadcastId() != null
    }

    private fun isLiveCaptionEnabled(): Boolean {
        return captioningManager?.isSystemAudioCaptioningEnabled == true
    }

    private fun handleSearchStartFailed(reason: Int) {
        Log.e(TAG, "handleSearchStartFailed: reason=$reason")
        val targetId =
            synchronized(lock) {
                isSearching = false
                isSyncInProgress = false
                targetSession?.broadcastId
            }
        mainHandler.removeCallbacks(searchTimeoutRunnable)
        targetId?.let { scheduleRetry(it, reason) }
    }

    private fun startSearchFallback(broadcastId: Int, reason: Int) {
        val sink = localLeBroadcastSink
        if (sink == null) {
            Log.w(TAG, "startSearchFallback: sink is null")
            callbacks.forEach { it.onSourceStreamSyncFailed(broadcastId, reason) }
            return
        }
        var shouldStartSearch = false
        synchronized(lock) {
            if (!isSearching) {
                isSearching = true
                shouldStartSearch = true
            }
        }
        if (shouldStartSearch) {
            startSearchingInBackground()
        } else if (synchronized(lock) { targetSession == null }) {
            callbacks.forEach { it.onSourceStreamSyncFailed(broadcastId, reason) }
        }
    }

    private fun handleSyncFailureAndNotify(broadcastId: Int, result: Int) {
        synchronized(lock) { clearTargetSessionLocked() }
        unregisterAudioPolicyIfNeeded()
        callbacks.forEach { it.onSourceStreamSyncFailed(broadcastId, result) }
    }

    private fun handleSyncResult(
        broadcastId: Int,
        result: Int,
        fallbackToSearchOnFailure: Boolean,
    ) {
        if (result == BluetoothStatusCodes.SUCCESS) {
            return
        }
        if (result == BluetoothStatusCodes.ERROR_ALREADY_IN_TARGET_STATE) {
            Log.d(TAG, "handleSyncResult: Already synced to broadcastId=$broadcastId")
            synchronized(lock) {
                syncedBroadcastId = broadcastId
                isSyncInProgress = false
                syncingBroadcastId = null
            }
            callbacks.forEach { it.onSourceStreamSynced(broadcastId) }
            return
        }
        if (result == BluetoothStatusCodes.ERROR_LE_BROADCAST_DUPLICATE_SYNC_STREAM_REQUEST) {
            Log.d(TAG, "handleSyncResult: Duplicate sync request in progress")
            return
        }

        if (
            result == BluetoothStatusCodes.ERROR_LE_BROADCAST_INVALID_BROADCAST_ID ||
                fallbackToSearchOnFailure
        ) {
            Log.d(
                TAG,
                "handleSyncResult: syncSourceStream returned error $result, " +
                    "fallbackToSearchOnFailure=$fallbackToSearchOnFailure, " +
                    "starting fallback search",
            )

            synchronized(lock) {
                isSyncInProgress = false
                syncingBroadcastId = null
            }
            unregisterAudioPolicyIfNeeded()
            startSearchFallback(broadcastId, result)
            return
        }

        if (isRetriableError(result)) {
            val errorMsg =
                if (result == BluetoothStatusCodes.ERROR_ANOTHER_ACTIVE_REQUEST) {
                    "Another active request in progress"
                } else {
                    "Retriable error $result"
                }
            Log.w(TAG, "handleSyncResult: $errorMsg, cleaning up and retrying in 5s...")
            synchronized(lock) {
                isSyncInProgress = false
                syncingBroadcastId = null
            }
            unregisterAudioPolicyIfNeeded()
            scheduleRetry(broadcastId, result)
            return
        }

        handleSyncFailureAndNotify(broadcastId, result)
    }

    private fun isRetriableError(result: Int): Boolean {
        return result == BluetoothStatusCodes.ERROR_ANOTHER_ACTIVE_REQUEST ||
            result == BluetoothStatusCodes.ERROR_UNKNOWN
    }

    private fun setupAudioSilencing(silenceAudio: Boolean): Boolean {
        if (Looper.myLooper() != activeBackgroundHandler.looper) {
            Log.e(TAG, "setupAudioSilencing must be called on the background thread")
            return false
        }
        if (!silenceAudio) {
            var shouldUnregister = false
            synchronized(lock) {
                if (useAudioPolicyForCurrentSync) {
                    shouldUnregister = true
                    useAudioPolicyForCurrentSync = false
                }
            }
            if (shouldUnregister) {
                unregisterAudioPolicy()
            }
            return true
        }
        synchronized(lock) { useAudioPolicyForCurrentSync = true }
        return registerAudioPolicy()
    }

    private fun syncSourceStreamInternal(
        broadcastId: Int,
        broadcastCode: ByteArray?,
        selectedChannels: Long,
        silenceAudio: Boolean,
        fallbackToSearchOnFailure: Boolean,
    ) {
        val sink = localLeBroadcastSink
        if (sink == null || !sink.isProfileReady) {
            Log.w(TAG, "syncSourceStreamInternal: BroadcastSink profile not connected")
            handleSyncFailureAndNotify(
                broadcastId,
                BluetoothStatusCodes.ERROR_PROFILE_SERVICE_NOT_BOUND,
            )
            return
        }

        synchronized(lock) {
            isSyncInProgress = true
            syncingBroadcastId = broadcastId
        }

        postBinderCallToBackground {
            var setupSuccess = false
            try {
                setupSuccess = setupAudioSilencing(silenceAudio)
            } catch (exception: Exception) {
                Log.e(TAG, "syncSourceStreamInternal: Error setting up audio silencing", exception)
            }

            if (!setupSuccess) {
                mainHandler.post {
                    val isOurSync =
                        synchronized(lock) { isSyncInProgress && syncingBroadcastId == broadcastId }
                    if (isOurSync) {
                        handleSyncFailureAndNotify(broadcastId, BluetoothStatusCodes.ERROR_UNKNOWN)
                    }
                }
            } else {
                val settings =
                    try {
                        BluetoothLeBroadcastSinkSettings.Builder()
                            .setBroadcastId(broadcastId)
                            .setBroadcastCode(broadcastCode)
                            .setSelectedChannels(selectedChannels)
                            .build()
                    } catch (exception: Exception) {
                        Log.e(TAG, "syncSourceStreamInternal: failed to build settings", exception)
                        null
                    }

                val result =
                    settings?.let {
                        try {
                            sink.syncSourceStream(it)
                        } catch (exception: Exception) {
                            Log.e(TAG, "syncSourceStreamInternal: failed direct sync", exception)
                            BluetoothStatusCodes.ERROR_UNKNOWN
                        }
                    } ?: BluetoothStatusCodes.ERROR_UNKNOWN

                mainHandler.post {
                    val isOurSync =
                        synchronized(lock) { isSyncInProgress && syncingBroadcastId == broadcastId }
                    if (isOurSync) {
                        handleSyncResult(broadcastId, result, fallbackToSearchOnFailure)
                    }
                }
            }
        }
    }

    private fun registerAudioPolicy(): Boolean {
        unregisterAudioPolicyInternal(keepSyncState = true)
        val audioManager = context.getSystemService(AudioManager::class.java)
        if (audioManager == null) {
            Log.e(TAG, "registerAudioPolicy(): AudioManager is null")
            return false
        }

        try {
            val bluetoothPackageName =
                try {
                    context.getString(com.android.internal.R.string.config_systemBluetoothStack)
                } catch (e: Exception) {
                    "com.android.bluetooth"
                }
            val packageInfo = context.packageManager.getPackageInfo(bluetoothPackageName, 0)
            val bluetoothUid =
                packageInfo?.applicationInfo?.uid
                    ?: throw PackageManager.NameNotFoundException(
                        "Bluetooth application info is null"
                    )
            Log.d(TAG, "registerAudioPolicy(): Found Bluetooth UID: $bluetoothUid")

            val rule =
                AudioMixingRule.Builder()
                    .addMixRule(AudioMixingRule.RULE_MATCH_UID, bluetoothUid)
                    .build()

            val mix =
                AudioMix.Builder(rule)
                    .setFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(16000)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setRouteFlags(AudioMix.ROUTE_FLAG_LOOP_BACK)
                    .build()

            val localPolicy = AudioPolicy.Builder(context).addMix(mix).build()

            val result = audioManager.registerAudioPolicy(localPolicy)
            if (result != AudioManager.SUCCESS) {
                Log.e(TAG, "registerAudioPolicy(): Failed to register policy, result=$result")
                return false
            }
            Log.d(TAG, "registerAudioPolicy(): Audio policy registered successfully")
            var setupCompleted = false
            var localRecord: AudioRecord? = null
            var shouldAbort = false
            try {
                localRecord = localPolicy.createAudioRecordSink(mix)
                if (localRecord == null) {
                    Log.e(TAG, "registerAudioPolicy(): Failed to create AudioRecord sink")
                    return false
                }

                localRecord.startRecording()

                val localThread =
                    Thread(
                        {
                            android.os.Process.setThreadPriority(
                                android.os.Process.THREAD_PRIORITY_URGENT_AUDIO
                            )
                            val buffer = ByteArray(1024)
                            Log.d(TAG, "registerAudioPolicy(): Start reading sink")
                            try {
                                while (!Thread.currentThread().isInterrupted) {
                                    val policyToCheck = synchronized(lock) { audioPolicy }
                                    if (policyToCheck != localPolicy) {
                                        break
                                    }
                                    val read = localRecord.read(buffer, 0, buffer.size)
                                    if (read < 0) {
                                        Log.e(TAG, "registerAudioPolicy(): Read error: $read")
                                        break
                                    }
                                }
                            } finally {
                                try {
                                    localRecord.release()
                                } catch (exception: Exception) {
                                    Log.w(TAG, "Error releasing localRecord in thread", exception)
                                }
                                synchronized(lock) {
                                    if (audioRecord == localRecord) {
                                        audioRecord = null
                                    }
                                }
                                Log.d(TAG, "registerAudioPolicy(): Read thread finished")
                            }
                        },
                        "AudioRecordReadThread",
                    )

                synchronized(lock) {
                    if (targetSession == null || !useAudioPolicyForCurrentSync) {
                        shouldAbort = true
                    } else {
                        audioPolicy = localPolicy
                        audioRecord = localRecord
                        audioRecordReadThread = localThread
                    }
                }

                if (shouldAbort) {
                    Log.w(
                        TAG,
                        "registerAudioPolicy(): Session cleared or sync disabled, aborting setup",
                    )
                    return false
                }

                localThread.start()
                setupCompleted = true
            } finally {
                if (!setupCompleted) {
                    Log.e(TAG, "registerAudioPolicy(): Failed to complete setup, cleaning up")
                    synchronized(lock) {
                        if (audioPolicy == localPolicy) {
                            audioPolicy = null
                        }
                        if (audioRecord != null && audioRecord == localRecord) {
                            audioRecord = null
                        }
                        if (
                            audioRecordReadThread != null && audioRecordReadThread?.isAlive == false
                        ) {
                            audioRecordReadThread = null
                        }
                    }
                    try {
                        if (
                            localRecord?.state == AudioRecord.STATE_INITIALIZED &&
                                localRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING
                        ) {
                            localRecord.stop()
                        }
                    } catch (exception: Exception) {
                        Log.w(TAG, "Failed to stop localRecord", exception)
                    }
                    try {
                        localRecord?.release()
                    } catch (exception: Exception) {
                        Log.w(TAG, "Failed to release localRecord", exception)
                    }
                    audioManager.unregisterAudioPolicy(localPolicy)
                }
            }
        } catch (exception: PackageManager.NameNotFoundException) {
            Log.e(TAG, "registerAudioPolicy(): Bluetooth package not found", exception)
            return false
        } catch (exception: Exception) {
            Log.e(TAG, "registerAudioPolicy(): Error registering audio policy", exception)
            return false
        }
        return true
    }

    // TODO: b/530103411 - Implement safe synchronous teardown for AudioRecordReadThread to prevent
    // crashes/deadlocks in AudioFlinger during rapid audio policy toggling.
    private fun unregisterAudioPolicy() {
        unregisterAudioPolicyInternal(keepSyncState = false)
    }

    private fun unregisterAudioPolicyInternal(keepSyncState: Boolean) {
        var localPolicy: AudioPolicy? = null
        var localRecord: AudioRecord? = null
        var localThread: Thread? = null
        synchronized(lock) {
            localPolicy = audioPolicy
            audioPolicy = null
            localRecord = audioRecord
            audioRecord = null
            localThread = audioRecordReadThread
            audioRecordReadThread = null
            if (!keepSyncState) {
                useAudioPolicyForCurrentSync = false
            }
        }

        localThread?.interrupt()

        if (localPolicy != null || localRecord != null) {
            postBinderCallToBackground {
                if (localPolicy != null) {
                    val audioManager = context.getSystemService(AudioManager::class.java)
                    audioManager?.unregisterAudioPolicy(localPolicy)
                    Log.d(TAG, "unregisterAudioPolicy(): Audio policy unregistered")
                }
                if (localRecord != null) {
                    try {
                        if (
                            localRecord.state == AudioRecord.STATE_INITIALIZED &&
                                localRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING
                        ) {
                            localRecord.stop()
                        }
                    } catch (exception: IllegalStateException) {
                        Log.d(TAG, "unregisterAudioPolicy(): AudioRecord was already released")
                    } catch (exception: Exception) {
                        Log.w(TAG, "unregisterAudioPolicy(): Error stopping audioRecord", exception)
                    }
                    try {
                        localRecord.release()
                    } catch (exception: Exception) {
                        Log.w(
                            TAG,
                            "unregisterAudioPolicy(): Error releasing audioRecord",
                            exception,
                        )
                    }
                }
            }
        }
    }

    private fun unregisterAudioPolicyIfNeeded() {
        val shouldUnregister =
            synchronized(lock) {
                useAudioPolicyForCurrentSync.also { useAudioPolicyForCurrentSync = false }
            }
        if (shouldUnregister) {
            unregisterAudioPolicy()
        }
    }

    companion object {
        private const val TAG = "BroadcastSinkController"
        @VisibleForTesting const val SEARCH_TIMEOUT_MS = 15000L
        private const val BIS_INDEX_NONE = 0L
        private const val BIS_INDEX_DEFAULT = 1L
        private const val INVALID_BIS_INDEX_MASK = 0xFFFFFFFFL
        private const val RETRY_DELAY_MS = 5000L
        private const val MAX_RETRY_LIMIT = 3
    }
}
