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
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothLeBroadcastSink
import android.bluetooth.BluetoothLeBroadcastSinkSettings
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothProfile.ServiceListener
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.util.Log
import com.android.settingslib.R
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

/**
 * LocalBluetoothLeBroadcastSink provides an interface between the Settings app and the
 * functionality of the local [BluetoothLeBroadcastSink]. Use the
 * [BluetoothLeBroadcastSink.Callback] to get the result callback.
 */
open class LocalBluetoothLeBroadcastSink(
    context: Context,
    private val profileManager: LocalBluetoothProfileManager,
) : LocalBluetoothProfile {

    private var service: BluetoothLeBroadcastSink? = null
    private var isProfileReady = false

    private val cachedCallbackExecutorMap =
        ConcurrentHashMap<BluetoothLeBroadcastSink.Callback, Executor>()

    private val serviceListener =
        object : ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                Log.d(TAG, "Bluetooth service connected")
                val newService = proxy as BluetoothLeBroadcastSink
                val serviceChanged = service !== newService
                service = newService
                if (!isProfileReady || serviceChanged) {
                    isProfileReady = true
                    cachedCallbackExecutorMap.forEach { (callback, executor) ->
                        try {
                            newService.registerCallback(executor, callback)
                        } catch (exception: IllegalArgumentException) {
                            Log.w(TAG, "Callback already registered on connection", exception)
                        }
                    }
                }
                profileManager.callServiceConnectedListeners()
            }

            override fun onServiceDisconnected(profile: Int) {
                Log.d(TAG, "Bluetooth service disconnected")
                if (isProfileReady) {
                    isProfileReady = false
                    profileManager.callServiceDisconnectedListeners()
                    service = null
                    cachedCallbackExecutorMap.clear()
                }
            }
        }

    init {
        BluetoothAdapter.getDefaultAdapter()
            ?.getProfileProxy(context, serviceListener, BluetoothProfile.LE_AUDIO_BROADCAST_SINK)
    }

    /**
     * Register a callback to be notified of sink events.
     *
     * @param executor Executor object for callback
     * @param callback Callback object to be registered
     */
    open fun registerCallback(executor: Executor, callback: BluetoothLeBroadcastSink.Callback) {
        val isNew = cachedCallbackExecutorMap.putIfAbsent(callback, executor) == null
        if (isNew) {
            try {
                service?.registerCallback(executor, callback)
            } catch (exception: IllegalArgumentException) {
                Log.w(TAG, "Callback already registered", exception)
            }
        }
    }

    /**
     * Unregister a previously registered callback.
     *
     * @param callback Callback object to be unregistered
     */
    open fun unregisterCallback(callback: BluetoothLeBroadcastSink.Callback) {
        val removed = cachedCallbackExecutorMap.remove(callback) != null
        if (removed) {
            try {
                service?.unregisterCallback(callback)
            } catch (exception: IllegalArgumentException) {
                Log.w(TAG, "Callback not registered on unregister", exception)
            }
        }
    }

    /**
     * Start searching for nearby broadcast sources.
     *
     * @param filters Scan filters
     * @param settings Scan settings
     */
    open fun startSearchingForSources(filters: List<ScanFilter>, settings: ScanSettings?): Int {
        val sinkService = service
        if (sinkService == null) {
            Log.w(TAG, "startSearchingForSources failed, service is null")
            return BluetoothStatusCodes.ERROR_PROFILE_SERVICE_NOT_BOUND
        }
        return if (settings == null) {
            sinkService.startSearchingForSources(filters)
        } else {
            sinkService.startSearchingForSources(filters, settings)
        }
    }

    /** Stop searching for nearby broadcast sources. */
    open fun stopSearchingForSources(): Int {
        val sinkService = service
        if (sinkService == null) {
            Log.w(TAG, "stopSearchingForSources failed, service is null")
            return BluetoothStatusCodes.ERROR_PROFILE_SERVICE_NOT_BOUND
        }
        return sinkService.stopSearchingForSources()
    }

    /**
     * Sync to the broadcast stream with the given settings.
     *
     * @param settings Sync settings
     */
    open fun syncSourceStream(settings: BluetoothLeBroadcastSinkSettings): Int {
        val sinkService = service
        if (sinkService == null) {
            Log.w(TAG, "syncSourceStream failed, service is null")
            return BluetoothStatusCodes.ERROR_PROFILE_SERVICE_NOT_BOUND
        }
        return sinkService.syncSourceStream(settings)
    }

    /**
     * Unsync from the broadcast stream with the given broadcastId.
     *
     * @param broadcastId Broadcast ID to unsync
     */
    open fun unsyncSourceStream(broadcastId: Int): Int {
        val sinkService = service
        if (sinkService == null) {
            Log.w(TAG, "unsyncSourceStream failed, service is null")
            return BluetoothStatusCodes.ERROR_PROFILE_SERVICE_NOT_BOUND
        }
        return sinkService.unsyncSourceStream(broadcastId)
    }

    override fun isProfileReady(): Boolean {
        return isProfileReady
    }

    override fun getProfileId(): Int {
        return BluetoothProfile.LE_AUDIO_BROADCAST_SINK
    }

    override fun accessProfileEnabled(): Boolean {
        return false
    }

    override fun isAutoConnectable(): Boolean {
        return true
    }

    /**
     * Gets the connection status of the profile for the device.
     *
     * Note: "Connected" in the context of LE Broadcast semantically denotes that the local sink is
     * successfully synchronized to the remote broadcast stream (BIS), rather than representing a
     * physical ACL connection.
     */
    override fun getConnectionStatus(device: BluetoothDevice): Int {
        val sinkService = service ?: return BluetoothProfile.STATE_DISCONNECTED
        return sinkService.getConnectionState(device)
    }

    /**
     * Gets the list of connected devices.
     *
     * Note: "Connected" in the context of LE Broadcast semantically denotes that the local sink is
     * successfully synchronized to the remote broadcast stream (BIS), rather than representing a
     * physical ACL connection.
     */
    fun getConnectedDevices(): List<BluetoothDevice> {
        val sinkService = service ?: return emptyList()
        return sinkService.connectedDevices
    }

    override fun isEnabled(device: BluetoothDevice): Boolean {
        val sinkService = service ?: return false
        return sinkService.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED
    }

    override fun getConnectionPolicy(device: BluetoothDevice): Int {
        return BluetoothProfile.CONNECTION_POLICY_FORBIDDEN
    }

    override fun setEnabled(device: BluetoothDevice, enabled: Boolean): Boolean {
        return false
    }

    override fun getOrdinal(): Int {
        return ORDINAL
    }

    override fun getNameResource(device: BluetoothDevice): Int {
        return R.string.summary_empty
    }

    override fun getSummaryResourceForDevice(device: BluetoothDevice): Int {
        val state = getConnectionStatus(device)
        return BluetoothUtils.getConnectionStateSummary(state)
    }

    override fun getDrawableResource(btClass: BluetoothClass?): Int {
        return 0
    }

    override fun toString(): String {
        return NAME
    }

    protected fun finalize() {
        Log.d(TAG, "finalize()")
        val sinkService = service
        if (sinkService != null) {
            try {
                BluetoothAdapter.getDefaultAdapter()
                    ?.closeProfileProxy(BluetoothProfile.LE_AUDIO_BROADCAST_SINK, sinkService)
                service = null
            } catch (throwable: Throwable) {
                Log.w(TAG, "Error cleaning up LeAudioSink proxy", throwable)
            }
        }
    }

    companion object {
        private const val TAG = "LocalBluetoothLeBroadcastSink"
        private val DEBUG = BluetoothUtils.D
        const val NAME = "LE_AUDIO_BROADCAST_SINK"
        private const val ORDINAL = 1
    }
}
