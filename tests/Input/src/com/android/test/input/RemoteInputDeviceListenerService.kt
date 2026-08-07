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

package com.android.test.input

import android.app.Service
import android.content.Context
import android.content.Intent
import android.hardware.input.IInputDevicesChangedListener
import android.hardware.input.IInputManager
import android.os.IBinder
import android.os.Process
import android.os.ServiceManager
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A remote service that registers an IInputDevicesChangedListener directly and records when it
 * receives callbacks.
 */
class RemoteInputDeviceListenerService : Service() {

    companion object {
        val receivedPayloads = LinkedBlockingQueue<IntArray>()

        // Track registration across service recreations in the same process.
        var isRegistered = false
    }

    private val listener =
        object : IInputDevicesChangedListener.Stub() {
            override fun onInputDevicesChanged(deviceIdAndGeneration: IntArray) {
                receivedPayloads.offer(deviceIdAndGeneration)
            }
        }

    override fun onCreate() {
        super.onCreate()
        if (!isRegistered) {
            val im =
                IInputManager.Stub.asInterface(ServiceManager.getService(Context.INPUT_SERVICE))
            im.registerInputDevicesChangedListener(listener)
            isRegistered = true
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        return object : IRemoteInputDeviceListener.Stub() {

            override fun getEventPayload(timeoutMillis: Long): IntArray? {
                return receivedPayloads.poll(timeoutMillis, TimeUnit.MILLISECONDS)
            }

            override fun getPid(): Int {
                return Process.myPid()
            }
        }
    }
}
