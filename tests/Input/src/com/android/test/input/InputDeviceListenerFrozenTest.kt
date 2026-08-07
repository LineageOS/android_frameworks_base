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

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.BinderProxy
import android.os.IBinder
import android.os.SystemClock
import android.platform.test.annotations.DisabledOnRavenwood
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.provider.DeviceConfig
import androidx.test.platform.app.InstrumentationRegistry
import com.android.compatibility.common.util.AdoptShellPermissionsRule
import com.android.compatibility.common.util.DeviceConfigStateChangerRule
import com.android.compatibility.common.util.PollingCheck
import com.android.compatibility.common.util.SystemUtil
import com.android.cts.input.UinputDeviceRule
import com.android.cts.input.UinputKeyboard
import com.android.cts.input.UinputMouse
import com.android.hardware.input.Flags.FLAG_FREEZER_AWARE_INPUT_MANAGER
import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * Integration test for verifying that InputDeviceListener callbacks are delayed for frozen apps.
 */
@DisabledOnRavenwood(reason = "ActivityManager.getService is not supported on Ravenwood")
class InputDeviceListenerFrozenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.context

    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @get:Rule
    val adoptShellPermissionsRule =
        AdoptShellPermissionsRule(
            instrumentation.uiAutomation,
            android.Manifest.permission.DUMP,
            android.Manifest.permission.WRITE_ALLOWLISTED_DEVICE_CONFIG,
        )

    @get:Rule val uinputDeviceRule = UinputDeviceRule()

    companion object {
        // Constants corresponding to the keys in
        // frameworks/base/services/core/java/com/android/server/am/BroadcastConstants.java
        private const val KEY_FREEZE_DEBOUNCE_TIMEOUT = "freeze_debounce_timeout"
        private const val FREEZER_TIMEOUT_MS = "1000"
        private const val EVENT_DELIVERY_TIMEOUT_MS = 10_000L
        private const val EVENT_ABSENCE_TIMEOUT_MS = 300L
    }

    @get:Rule
    val freezerTimeoutRule =
        DeviceConfigStateChangerRule(
            context,
            DeviceConfig.NAMESPACE_ACTIVITY_MANAGER_NATIVE_BOOT,
            KEY_FREEZE_DEBOUNCE_TIMEOUT,
            FREEZER_TIMEOUT_MS,
        )

    @Test
    @RequiresFlagsEnabled(FLAG_FREEZER_AWARE_INPUT_MANAGER)
    fun testInputDeviceListener_singleEventDeliveredOnUnfreeze() {
        // Skip test if device does not support freezer callbacks
        assumeTrue(
            ActivityManager.getService().isAppFreezerEnabled &&
                BinderProxy.isFrozenStateChangeCallbackSupported()
        )

        val connected = CompletableFuture<IRemoteInputDeviceListener>()
        val serviceConnection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    connected.complete(IRemoteInputDeviceListener.Stub.asInterface(service))
                }

                override fun onServiceDisconnected(name: ComponentName) {}
            }

        val intent = Intent(context, RemoteInputDeviceListenerService::class.java)
        assertThat(context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE))
            .isTrue()

        val remoteService = connected.get(10, TimeUnit.SECONDS)
        val remotePid = remoteService.pid
        val activityManager = context.getSystemService(ActivityManager::class.java)!!

        var keyboard: UinputKeyboard? = null
        var mouse: UinputMouse? = null

        val frozenProcess =
            FrozenProcess("com.android.test.input:remote", remotePid, activityManager)

        try {
            frozenProcess.use {
                // Trigger multiple device additions while frozen
                keyboard = uinputDeviceRule.createKeyboard(instrumentation)
                mouse = uinputDeviceRule.createMouse(instrumentation)
            }

            // Verify EXACTLY 1 merged event payload was received after unfreezing
            val event1 = remoteService.getEventPayload(EVENT_DELIVERY_TIMEOUT_MS)
            assertThat(event1).isNotNull()
            assertThat(event1!!.asList()).containsAtLeast(keyboard!!.deviceId, mouse!!.deviceId)

            // Verify no more events received
            assertThat(remoteService.getEventPayload(EVENT_ABSENCE_TIMEOUT_MS)).isNull()
        } finally {
            // Explicitly close the keyboard and mouse, and consume their events
            keyboard?.close()
            assertThat(remoteService.getEventPayload(EVENT_DELIVERY_TIMEOUT_MS)).isNotNull()
            mouse?.close()
            assertThat(remoteService.getEventPayload(EVENT_DELIVERY_TIMEOUT_MS)).isNotNull()

            context.unbindService(serviceConnection)
        }
    }

    @Test
    @RequiresFlagsDisabled(FLAG_FREEZER_AWARE_INPUT_MANAGER)
    fun testInputDeviceListener_notFreezeAware_multipleEventsDeliveredOnUnfreeze() {
        // Skip test if device does not support freezer callbacks
        assumeTrue(
            ActivityManager.getService().isAppFreezerEnabled &&
                BinderProxy.isFrozenStateChangeCallbackSupported()
        )

        val connected = CompletableFuture<IRemoteInputDeviceListener>()
        val serviceConnection =
            object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) {
                    connected.complete(IRemoteInputDeviceListener.Stub.asInterface(service))
                }

                override fun onServiceDisconnected(name: ComponentName) {}
            }

        val intent = Intent(context, RemoteInputDeviceListenerService::class.java)
        assertThat(context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE))
            .isTrue()

        val remoteService = connected.get(10, TimeUnit.SECONDS)
        val remotePid = remoteService.pid
        val activityManager = context.getSystemService(ActivityManager::class.java)!!

        var keyboard: UinputKeyboard? = null
        var mouse: UinputMouse? = null

        val frozenProcess =
            FrozenProcess("com.android.test.input:remote", remotePid, activityManager)

        try {
            frozenProcess.use {
                // Trigger multiple device additions while frozen
                keyboard = uinputDeviceRule.createKeyboard(instrumentation)
                mouse = uinputDeviceRule.createMouse(instrumentation)
            }

            // Verify received separate events after unfreezing
            val event1 = remoteService.getEventPayload(EVENT_DELIVERY_TIMEOUT_MS)
            assertThat(event1).isNotNull()
            assertThat(event1!!.asList()).contains(keyboard!!.deviceId)

            val event2 = remoteService.getEventPayload(EVENT_DELIVERY_TIMEOUT_MS)
            assertThat(event2).isNotNull()
            assertThat(event2!!.asList()).contains(mouse!!.deviceId)
        } finally {
            // Explicitly close the keyboard and mouse, and consume their events
            keyboard?.close()
            assertThat(remoteService.getEventPayload(EVENT_DELIVERY_TIMEOUT_MS)).isNotNull()
            mouse?.close()
            assertThat(remoteService.getEventPayload(EVENT_DELIVERY_TIMEOUT_MS)).isNotNull()

            context.unbindService(serviceConnection)
        }
    }

    private class FrozenProcess(
        val processName: String,
        val remotePid: Int,
        val activityManager: ActivityManager,
    ) : AutoCloseable {

        init {
            SystemUtil.runShellCommand("am freeze $processName")

            PollingCheck.check("Process did not freeze", 5000) {
                // isProcessFrozen requires android.permission.DUMP
                SystemUtil.runWithShellPermissionIdentity<Boolean> {
                    activityManager.isProcessFrozen(remotePid)
                }
            }

            // Give some time for the asynchronous onFrozenStateChanged callback to propagate to
            // IMS.
            SystemClock.sleep(500)
        }

        override fun close() {
            SystemUtil.runShellCommand("am unfreeze $processName")
        }
    }
}
