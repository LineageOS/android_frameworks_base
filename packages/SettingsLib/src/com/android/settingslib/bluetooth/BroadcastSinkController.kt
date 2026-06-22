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

import android.bluetooth.BluetoothLeBroadcastMetadata
import android.bluetooth.BluetoothLeBroadcastSink
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.CopyOnWriteArraySet

/** Controller to manage Bluetooth LE Audio Broadcast Sink profile and sync streams. */
open class BroadcastSinkController
@JvmOverloads
constructor(
    private val context: Context,
    private val profileManager: LocalBluetoothProfileManager? =
        LocalBluetoothManager.getInstance(context, null)?.profileManager,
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

    private data class TargetSession(
        val broadcastId: Int,
        val broadcastCode: ByteArray?,
        val selectedChannels: Long,
    )

    @Volatile private var targetSession: TargetSession? = null

    private var isCallbackRegistered = false
    private var targetSourceFound = false

    private fun clearTargetSession() {
        synchronized(lock) { clearTargetSessionLocked() }
    }

    private fun clearTargetSessionLocked() {
        targetSession = null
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
                        if (!isCallbackRegistered) {
                            sink.registerCallback(context.mainExecutor, sinkCallback)
                            isCallbackRegistered = true
                            registeredNow = true
                        }
                    }
                    if (registeredNow) {
                        Log.d(TAG, "Sink profile ready, registered callback")
                        mainHandler.post { callbacks.forEach { it.onSinkProfileConnected() } }
                    }
                }
            }

            override fun onServiceDisconnected() {
                Log.d(TAG, "onServiceDisconnected")
                val sink = localLeBroadcastSink
                synchronized(lock) {
                    if (isCallbackRegistered) {
                        sink?.unregisterCallback(sinkCallback)
                        isCallbackRegistered = false
                    }
                }
                mainHandler.post { callbacks.forEach { it.onSinkProfileDisconnected() } }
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
                    } else {
                        clearTargetSessionLocked()
                    }
                }
                mainHandler.post { callbacks.forEach { it.onSearchStopped(reason) } }
            }

            override fun onSourceFound(metadata: BluetoothLeBroadcastMetadata) {
                Log.d(TAG, "onSourceFound: broadcastId=${metadata.broadcastId}")
                val shouldSyncTarget =
                    synchronized(lock) {
                        val session = targetSession
                        if (session != null && metadata.broadcastId == session.broadcastId) {
                            targetSourceFound = true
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
                localLeBroadcastSink?.stopSearchingForSources()

                // TODO(b/523538521): start sync to the remote source.
            }

            override fun onSourceLost(broadcastId: Int) {
                Log.d(TAG, "onSourceLost: broadcastId=$broadcastId")
                mainHandler.post { callbacks.forEach { it.onSourceLost(broadcastId) } }
            }

            override fun onSourceStreamSynced(broadcastId: Int, reason: Int) {
                Log.d(TAG, "onSourceStreamSynced: broadcastId=$broadcastId, reason=$reason")
                mainHandler.post { callbacks.forEach { it.onSourceStreamSynced(broadcastId) } }
            }

            override fun onSourceStreamSyncFailed(broadcastId: Int, reason: Int) {
                Log.e(TAG, "onSourceStreamSyncFailed: broadcastId=$broadcastId, reason=$reason")
                mainHandler.post {
                    callbacks.forEach { it.onSourceStreamSyncFailed(broadcastId, reason) }
                }
            }

            override fun onSourceStreamUnsynced(broadcastId: Int, reason: Int) {
                Log.d(TAG, "onSourceStreamUnsynced: broadcastId=$broadcastId, reason=$reason")
                mainHandler.post { callbacks.forEach { it.onSourceStreamUnsynced(broadcastId) } }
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
                if (!isCallbackRegistered) {
                    sink.registerCallback(context.mainExecutor, sinkCallback)
                    isCallbackRegistered = true
                }
            }
        }
    }

    /** Closes the profile proxy callback registrations. */
    open fun close() {
        profileManager?.removeServiceListener(serviceListener)
        val sink = localLeBroadcastSink
        synchronized(lock) {
            if (isCallbackRegistered) {
                sink?.unregisterCallback(sinkCallback)
                isCallbackRegistered = false
            }
        }
        clearTargetSession()
    }

    /** Registers a callback to be notified of sink events. */
    open fun registerCallback(callback: Callback) {
        callbacks.add(callback)
    }

    /** Unregisters the registered callback. */
    open fun unregisterCallback(callback: Callback) {
        callbacks.remove(callback)
    }

    companion object {
        private const val TAG = "BroadcastSinkController"
    }
}
