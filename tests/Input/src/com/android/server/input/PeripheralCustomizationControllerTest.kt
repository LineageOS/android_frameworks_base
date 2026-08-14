/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.input

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.input.AidlAppAction
import android.hardware.input.AidlCustomizationAction
import android.hardware.input.AidlCustomizationTrigger
import android.hardware.input.AidlPeripheralCustomizationData
import android.hardware.input.AidlSimpleAction
import android.hardware.input.AidlUriAction
import android.hardware.input.AppCustomizationAction
import android.hardware.input.ButtonCustomizationTrigger
import android.hardware.input.CustomizationTrigger
import android.hardware.input.InputDeviceIdentifier
import android.hardware.input.InputManager
import android.hardware.input.KeyCustomizationTrigger
import android.hardware.input.SimpleCustomizationAction
import android.hardware.input.UriCustomizationAction
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.TestLooperManager
import android.os.UserHandle
import android.os.UserManager
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.annotations.Presubmit
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableContext
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.android.server.LocalServices
import com.android.server.input.data.PeripheralCustomizationRecord
import com.android.server.input.data.TestDataStore
import com.android.server.testutils.TestUtils
import com.android.server.uri.UriGrantsManagerInternal
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.reset
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.Mockito.`when`
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.verifyNoInteractions

/** Build/Install/Run: atest PeripheralCustomizationControllerTest */
@Presubmit
@RunWith(MockitoJUnitRunner::class)
@EnableFlags(com.android.hardware.input.Flags.FLAG_SUPPORT_POEM_INPUT_CUSTOMIZATION)
class PeripheralCustomizationControllerTest {
    companion object {
        private const val TEST_VENDOR_ID = 0x1234
        private const val TEST_PRODUCT_ID = 0x5678
        private const val TEST_DEVICE_ID_1 = 1
        private const val TEST_DEVICE_ID_2 = 2
        private const val TEST_CALLING_PID = 67890
        private const val UNKNOWN_VENDOR_ID = 0x9999
        private const val UNKNOWN_PRODUCT_ID = 0x9999
        private const val USER_ID = 10
        private const val SECOND_USER_ID = 20
        private val TEST_CALLING_UID = UserHandle.getUid(USER_ID, 12345)
        private val SECOND_USER_CALLING_UID = UserHandle.getUid(SECOND_USER_ID, 12345)
        private const val TEST_PKG_NAME = "customization.test.app"
    }

    private var mCapturedReceiver: BroadcastReceiver? = null
    private var mHasActivityPermission = true

    @JvmField @Rule val rule = SetFlagsRule()

    @get:Rule
    val mContext =
        object : TestableContext(ApplicationProvider.getApplicationContext()) {
            override fun registerReceiverAsUser(
                receiver: BroadcastReceiver?,
                user: UserHandle?,
                filter: IntentFilter?,
                broadcastPermission: String?,
                scheduler: Handler?,
            ): Intent? {
                mCapturedReceiver = receiver
                return null
            }

            override fun createContextAsUser(user: UserHandle, flags: Int): Context {
                return this
            }

            override fun getPackageManager(): PackageManager {
                return mPackageManager
            }

            override fun checkPermission(permission: String, pid: Int, uid: Int): Int {
                return if (mHasActivityPermission) {
                    PackageManager.PERMISSION_GRANTED
                } else {
                    PackageManager.PERMISSION_DENIED
                }
            }
        }

    @Mock private lateinit var mInputDeviceRemapper: InputDeviceRemapper
    @Mock private lateinit var mInputManager: InputManager
    @Mock private lateinit var mUserManager: UserManager
    @Mock private lateinit var mInputDevice1: InputDevice
    @Mock private lateinit var mInputDevice2: InputDevice
    @Mock private lateinit var mPackageManager: PackageManager
    @Mock private lateinit var mNative: NativeInputManagerService
    @Mock private lateinit var mKeyGestureController: KeyGestureController
    @Mock private lateinit var mUgmInternal: UriGrantsManagerInternal

    private lateinit var testDataStore: TestDataStore
    private lateinit var mainLooperManager: TestLooperManager
    private lateinit var mPeripheralCustomizationController: PeripheralCustomizationController

    @Before
    @Throws(Exception::class)
    fun setUp() {
        LocalServices.removeServiceForTest(UriGrantsManagerInternal::class.java)
        LocalServices.addService(UriGrantsManagerInternal::class.java, mUgmInternal)

        mContext.addMockSystemService(Context.INPUT_SERVICE, mInputManager)
        testDataStore = TestDataStore()
        mContext.addMockSystemService(Context.USER_SERVICE, mUserManager)
        `when`(mUserManager.isUserUnlocked(USER_ID)).thenReturn(true)
        mContext.setMockPackageManager(mPackageManager)

        `when`(mPackageManager.getPackagesForUid(anyInt())).thenReturn(arrayOf(TEST_PKG_NAME))
        `when`(mPackageManager.getNameForUid(anyInt())).thenReturn(TEST_PKG_NAME)
        val activityInfo =
            ActivityInfo().apply {
                exported = true
                applicationInfo = ApplicationInfo().apply { uid = TEST_CALLING_UID }
            }
        `when`(mPackageManager.getActivityInfo(any(), any<PackageManager.ComponentInfoFlags>()))
            .thenReturn(activityInfo)

        mainLooperManager =
            InstrumentationRegistry.getInstrumentation()
                .acquireLooperManager(Looper.getMainLooper())

        mPeripheralCustomizationController =
            PeripheralCustomizationController(
                mContext,
                mInputDeviceRemapper,
                Looper.getMainLooper(),
                testDataStore.getDataStore(),
                mNative,
                mKeyGestureController,
            )
        mPeripheralCustomizationController.systemRunning()
        mPeripheralCustomizationController.setCurrentUserId(USER_ID)

        `when`(mInputDevice1.vendorId).thenReturn(TEST_VENDOR_ID)
        `when`(mInputDevice1.productId).thenReturn(TEST_PRODUCT_ID)
        `when`(mInputDevice1.id).thenReturn(TEST_DEVICE_ID_1)
        `when`(mInputDevice1.sources).thenReturn(InputDevice.SOURCE_KEYBOARD)
        `when`(mInputDevice1.identifier)
            .thenReturn(InputDeviceIdentifier("descriptor1", TEST_VENDOR_ID, TEST_PRODUCT_ID))

        `when`(mInputManager.inputDeviceIds).thenReturn(intArrayOf(TEST_DEVICE_ID_1))
        `when`(mInputManager.getInputDevice(TEST_DEVICE_ID_1)).thenReturn(mInputDevice1)

        // Configure default mock return rules for positive validation paths
        `when`(
                mUgmInternal.checkUriPermission(
                    any(),
                    eq(TEST_CALLING_UID),
                    eq(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    eq(true),
                )
            )
            .thenReturn(true)
    }

    @After
    fun tearDown() {
        try {
            if (::mPeripheralCustomizationController.isInitialized) {
                mPeripheralCustomizationController.removeAllPeripheralCustomizations(
                    USER_ID,
                    TEST_VENDOR_ID,
                    TEST_PRODUCT_ID,
                    TEST_CALLING_UID,
                )
            }
            mHasActivityPermission = true
            LocalServices.removeServiceForTest(UriGrantsManagerInternal::class.java)
            reset(mInputManager, mInputDeviceRemapper)
            testDataStore.clear()
        } finally {
            if (::mainLooperManager.isInitialized) {
                mainLooperManager.release()
            }
        }
    }

    @Test
    fun testAddPeripheralCustomization_keyToSimpleCustomizationAction() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F1),
                eq(KeyEvent.KEYCODE_VOLUME_MUTE),
            )
    }

    @Test
    fun testAddPeripheralCustomization_multipleDevicesWithSameVidPid() {
        `when`(mInputDevice2.vendorId).thenReturn(TEST_VENDOR_ID)
        `when`(mInputDevice2.productId).thenReturn(TEST_PRODUCT_ID)
        `when`(mInputDevice2.id).thenReturn(TEST_DEVICE_ID_2)
        `when`(mInputDevice2.sources).thenReturn(InputDevice.SOURCE_KEYBOARD)
        `when`(mInputDevice2.identifier)
            .thenReturn(InputDeviceIdentifier("descriptor2", TEST_VENDOR_ID, TEST_PRODUCT_ID))

        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F2))).thenReturn(booleanArrayOf(true))
        `when`(mInputDevice2.hasKeys(eq(KeyEvent.KEYCODE_F2))).thenReturn(booleanArrayOf(true))
        `when`(mInputManager.inputDeviceIds)
            .thenReturn(intArrayOf(TEST_DEVICE_ID_1, TEST_DEVICE_ID_2))
        `when`(mInputManager.getInputDevice(TEST_DEVICE_ID_1)).thenReturn(mInputDevice1)
        `when`(mInputManager.getInputDevice(TEST_DEVICE_ID_2)).thenReturn(mInputDevice2)

        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F2)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_UP
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val identifier1 = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier1),
                eq(KeyEvent.KEYCODE_F2),
                eq(KeyEvent.KEYCODE_VOLUME_UP),
            )
        val identifier2 = mInputDevice2.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier2),
                eq(KeyEvent.KEYCODE_F2),
                eq(KeyEvent.KEYCODE_VOLUME_UP),
            )
    }

    @Test
    fun testAddPeripheralCustomization_deviceNotConnected_throwsException() {
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        assertThrows(IllegalStateException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = UNKNOWN_VENDOR_ID
                    productId = UNKNOWN_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action =
                        AidlCustomizationAction.simpleAction(
                            AidlSimpleAction().apply {
                                actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                            }
                        )
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testAddPeripheralCustomization_unsupportedKeyTrigger_throwsException() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_A))).thenReturn(booleanArrayOf(true))
        val invalidTrigger = AidlCustomizationTrigger()
        invalidTrigger.mType = CustomizationTrigger.TRIGGER_TYPE_KEY
        invalidTrigger.mCode = KeyEvent.KEYCODE_A

        val customizationData =
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = invalidTrigger
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                        }
                    )
            }

        assertThrows(IllegalArgumentException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                customizationData,
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testAddPeripheralCustomization_keyNotPresentOnDevice_throwsException() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(false))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        assertThrows(IllegalArgumentException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action =
                        AidlCustomizationAction.simpleAction(
                            AidlSimpleAction().apply {
                                actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                            }
                        )
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testIsKeyAllowedForCustomization_returnsTrueForAllowedKey() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val isAllowed =
            mPeripheralCustomizationController.isKeyAllowedForCustomization(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1,
            )
        assertTrue(isAllowed)
    }

    @Test
    fun testIsKeyAllowedForCustomization_returnsFalseForDisallowedKey() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_A))).thenReturn(booleanArrayOf(true))
        val isAllowed =
            mPeripheralCustomizationController.isKeyAllowedForCustomization(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                KeyEvent.KEYCODE_A,
            )
        assertFalse(isAllowed)
    }

    @Test
    fun testIsKeyAllowedForCustomization_returnsFalseForAllowedKeyNotOnDevice() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(false))
        val isAllowed =
            mPeripheralCustomizationController.isKeyAllowedForCustomization(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1,
            )
        assertFalse(isAllowed)
    }

    @Test
    fun testIsKeyAllowedForCustomization_deviceNotConnected_throwsException() {
        assertThrows(IllegalStateException::class.java) {
            mPeripheralCustomizationController.isKeyAllowedForCustomization(
                UNKNOWN_VENDOR_ID,
                UNKNOWN_PRODUCT_ID,
                KeyEvent.KEYCODE_F1,
            )
        }
    }

    @Test
    fun testRemovePeripheralCustomization() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        mPeripheralCustomizationController.removePeripheralCustomization(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            trigger.getAidlTrigger(),
        )

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .removePeripheralKeyRemapping(eq(USER_ID), eq(identifier), eq(KeyEvent.KEYCODE_F1))
    }

    @Test
    fun testRemoveAllPeripheralCustomizations() {
        mPeripheralCustomizationController.removeAllPeripheralCustomizations(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            TEST_CALLING_UID,
        )
        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper).clearAllPeripheralKeyRemappings(eq(USER_ID), eq(identifier))
    }

    @Test
    fun testAddPeripheralCustomization_keyToAppAction() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val appAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.MAIN"
            }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.appAction(appAction)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )
        assertNotNull(result)
        assertEquals(trigger.getAidlTrigger(), result?.trigger)
        assertNotNull(result?.action)
        assertEquals(component, result?.action?.appAction?.component)
        assertEquals(TEST_PKG_NAME, result?.action?.appAction?.oemPackageName)
        assertEquals(TEST_CALLING_UID, result?.action?.appAction?.oemUid)

        val expectedAction =
            AppCustomizationAction(
                AidlAppAction().apply {
                    this.component = component
                    this.action = "android.intent.action.MAIN"
                    this.oemPackageName = TEST_PKG_NAME
                    this.oemUid = TEST_CALLING_UID
                }
            )
        verify(mKeyGestureController)
            .registerPeripheralCustomization(
                eq(USER_ID),
                eq(TEST_DEVICE_ID_1),
                eq(trigger),
                eq(expectedAction),
            )
    }

    @Test
    fun testRemovePeripheralCustomization_appAction() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val appAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.MAIN"
            }

        // Add first
        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.appAction(appAction)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        // Verify added
        assertNotNull(
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )
        )

        // Remove
        mPeripheralCustomizationController.removePeripheralCustomization(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            trigger.getAidlTrigger(),
        )

        // Verify removed
        assertNull(
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )
        )
    }

    @Test
    fun testRemoveAllPeripheralCustomizations_appAction() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val appAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.MAIN"
            }

        // Add first
        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.appAction(appAction)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        // Verify added
        assertNotNull(
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )
        )

        // Remove all
        mPeripheralCustomizationController.removeAllPeripheralCustomizations(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            TEST_CALLING_UID,
        )

        // Verify removed
        assertNull(
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )
        )
    }

    @Test
    fun testAddPeripheralCustomization_backgroundUser_failsSilently() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            SECOND_USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                        }
                    )
            },
            SECOND_USER_CALLING_UID,
            TEST_CALLING_PID,
        )

        verifyNoInteractions(mInputDeviceRemapper)
    }

    @Test
    fun testRemovePeripheralCustomization_backgroundUser_failsSilently() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        // Ensure there is at least one customization for the device.
        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F1),
                eq(KeyEvent.KEYCODE_VOLUME_MUTE),
            )

        mPeripheralCustomizationController.removePeripheralCustomization(
            SECOND_USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            trigger.getAidlTrigger(),
        )

        verifyNoMoreInteractions(mInputDeviceRemapper)
    }

    @Test
    fun testRemoveAllPeripheralCustomizations_backgroundUser_failsSilently() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        // Ensure there is at least one customization for the device.
        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F1),
                eq(KeyEvent.KEYCODE_VOLUME_MUTE),
            )

        mPeripheralCustomizationController.removeAllPeripheralCustomizations(
            SECOND_USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            SECOND_USER_CALLING_UID,
        )

        verifyNoMoreInteractions(mInputDeviceRemapper)
    }

    @Test
    fun testGetPeripheralCustomization_backgroundUser_returnsNull() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                SECOND_USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNull(result)
    }

    @Test
    fun testGetAllPeripheralCustomizations_backgroundUser_returnsEmptyList() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val results =
            mPeripheralCustomizationController.getAllPeripheralCustomizations(
                SECOND_USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
            )

        assertThat(results).isEmpty()
    }

    @Test
    fun testGetPeripheralCustomization_returnsCorrectAction() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_VOLUME_MUTE
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNotNull("Customization should not be null after being added", result)
        assertEquals(trigger.getAidlTrigger(), result?.trigger)
        assertNotNull(result?.action)
        assertEquals(
            SimpleCustomizationAction.TYPE_VOLUME_MUTE,
            result?.action?.simpleAction?.actionType,
        )
    }

    @Test
    fun testGetPeripheralCustomization_unmappedKey_returnsNull() {
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNull(result)
    }

    @Test
    fun testGetAllPeripheralCustomizations_returnsAllAddedActions() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F2))).thenReturn(booleanArrayOf(true))

        val trigger1 = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val action1 = SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_MUTE)

        val trigger2 = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F2)
        val action2 = SimpleCustomizationAction(SimpleCustomizationAction.TYPE_SCREEN_CAPTURE)

        val data1 =
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                trigger = trigger1.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(action1.getAidl())
            }

        val data2 =
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                trigger = trigger2.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(action2.getAidl())
            }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            data1,
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            data2,
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        val results =
            mPeripheralCustomizationController.getAllPeripheralCustomizations(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
            )

        assertThat(results).containsExactly(data1, data2)
    }

    @Test
    fun testGetAllPeripheralCustomizations_noCustomizationsAdded_returnsEmptyList() {
        val results =
            mPeripheralCustomizationController.getAllPeripheralCustomizations(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
            )

        assertThat(results).isEmpty()
    }

    @Test
    fun testAddPeripheralCustomization_keyToSimpleCustomizationAction_persistsData() {
        `when`(mInputDevice1.hasKeys(KeyEvent.KEYCODE_F1)).thenReturn(booleanArrayOf(true))
        val localTrigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val localAction = SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_MUTE)
        val identifier = mInputDevice1.identifier

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                trigger = localTrigger.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(localAction.getAidl())
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                USER_ID,
                identifier,
                KeyEvent.KEYCODE_F1,
                KeyEvent.KEYCODE_VOLUME_MUTE,
            )

        TestUtils.flushLoopers(mainLooperManager)

        val savedData =
            testDataStore.loadPeripheralCustomizations(USER_ID, TEST_VENDOR_ID, TEST_PRODUCT_ID)
        assertThat(savedData).hasSize(1)
        val capturedRecord = savedData[0]
        assertThat(capturedRecord.vendorId()).isEqualTo(TEST_VENDOR_ID)
        assertThat(capturedRecord.productId()).isEqualTo(TEST_PRODUCT_ID)
        assertThat(capturedRecord.keyRemappingMap())
            .containsExactly(
                KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1),
                SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_MUTE),
            )
    }

    @Test
    fun testRemovePeripheralCustomization_persistsUpdatedData() {
        `when`(mInputDevice1.hasKeys(KeyEvent.KEYCODE_F1)).thenReturn(booleanArrayOf(true))
        val localTrigger1 = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        `when`(mInputDevice1.hasKeys(KeyEvent.KEYCODE_F2)).thenReturn(booleanArrayOf(true))
        val localTrigger2 = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F2)

        val identifier = mInputDevice1.identifier

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                trigger = localTrigger1.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_MUTE)
                            .getAidl()
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                trigger = localTrigger2.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_DOWN)
                            .getAidl()
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        TestUtils.flushLoopers(mainLooperManager)

        mPeripheralCustomizationController.removePeripheralCustomization(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            localTrigger1.getAidlTrigger(),
        )
        TestUtils.flushLoopers(mainLooperManager)
        verify(mInputDeviceRemapper)
            .removePeripheralKeyRemapping(eq(USER_ID), eq(identifier), eq(KeyEvent.KEYCODE_F1))

        val savedData =
            testDataStore.loadPeripheralCustomizations(USER_ID, TEST_VENDOR_ID, TEST_PRODUCT_ID)
        assertThat(savedData).hasSize(1)

        val capturedRecord = savedData[0]
        assertThat(capturedRecord.vendorId()).isEqualTo(TEST_VENDOR_ID)
        assertThat(capturedRecord.productId()).isEqualTo(TEST_PRODUCT_ID)

        val remappingMap = capturedRecord.keyRemappingMap()
        assertThat(remappingMap)
            .containsExactly(
                KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F2),
                SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_DOWN),
            )
    }

    @Test
    fun testRemovePeripheralCustomization_persistsEmptyData() {
        `when`(mInputDevice1.hasKeys(KeyEvent.KEYCODE_F1)).thenReturn(booleanArrayOf(true))
        val localTrigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val identifier = mInputDevice1.identifier

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                trigger = localTrigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_MUTE)
                            .getAidl()
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        TestUtils.flushLoopers(mainLooperManager)

        mPeripheralCustomizationController.removePeripheralCustomization(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            localTrigger.getAidlTrigger(),
        )
        TestUtils.flushLoopers(mainLooperManager)
        verify(mInputDeviceRemapper)
            .removePeripheralKeyRemapping(eq(USER_ID), eq(identifier), eq(KeyEvent.KEYCODE_F1))

        val savedData =
            testDataStore.loadPeripheralCustomizations(USER_ID, TEST_VENDOR_ID, TEST_PRODUCT_ID)
        assertThat(savedData).isEmpty()
    }

    @Test
    fun testRemoveAllPeripheralCustomizations_persistsEmptyData() {
        val identifier = mInputDevice1.identifier
        mPeripheralCustomizationController.removeAllPeripheralCustomizations(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            TEST_CALLING_UID,
        )
        TestUtils.flushLoopers(mainLooperManager)
        verify(mInputDeviceRemapper).clearAllPeripheralKeyRemappings(eq(USER_ID), eq(identifier))

        val savedData =
            testDataStore.loadPeripheralCustomizations(USER_ID, TEST_VENDOR_ID, TEST_PRODUCT_ID)
        assertThat(savedData).isEmpty()
    }

    @Test
    fun testOnInputDeviceAdded_loadsAndAppliesCustomizations() {
        val identifier = mInputDevice1.identifier
        val loadedRecord =
            PeripheralCustomizationRecord(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                TEST_PKG_NAME,
                mapOf(
                    KeyCustomizationTrigger(KeyEvent.KEYCODE_F1) to
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_UP),
                    KeyCustomizationTrigger(KeyEvent.KEYCODE_F2) to
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_DOWN),
                ),
            )

        testDataStore.savePeripheralCustomizations(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            listOf(loadedRecord),
        )

        mPeripheralCustomizationController.onInputDeviceAdded(TEST_DEVICE_ID_1)
        TestUtils.flushLoopers(mainLooperManager)

        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F1),
                eq(KeyEvent.KEYCODE_VOLUME_UP),
            )

        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F2),
                eq(KeyEvent.KEYCODE_VOLUME_DOWN),
            )
    }

    @Test
    fun testOnInputDeviceAdded_loadsAndAppliesUriCustomizationActionCustomizations() {
        val identifier = mInputDevice1.identifier
        val testUri = Uri.parse("https://www.google.com")
        val uriAction = UriCustomizationAction(UriCustomizationAction.TYPE_OPEN_URL, testUri)
        val loadedRecord =
            PeripheralCustomizationRecord(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                TEST_PKG_NAME,
                mapOf(KeyCustomizationTrigger(KeyEvent.KEYCODE_F1) to uriAction),
            )

        testDataStore.savePeripheralCustomizations(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            listOf(loadedRecord),
        )

        mPeripheralCustomizationController.onInputDeviceAdded(TEST_DEVICE_ID_1)
        TestUtils.flushLoopers(mainLooperManager)

        verify(mKeyGestureController)
            .registerPeripheralCustomization(
                eq(USER_ID),
                eq(TEST_DEVICE_ID_1),
                eq(KeyCustomizationTrigger(KeyEvent.KEYCODE_F1)),
                eq(uriAction),
            )
    }

    @Test
    fun testOnInputDeviceAdded_loadsAndAppliesAppActionCustomizations() {
        val identifier = mInputDevice1.identifier
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val appAction =
            AppCustomizationAction(
                AidlAppAction().apply {
                    this.component = component
                    this.action = "android.intent.action.MAIN"
                    this.oemPackageName = TEST_PKG_NAME
                    this.oemUid = TEST_CALLING_UID
                }
            )
        val loadedRecord =
            PeripheralCustomizationRecord(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                TEST_PKG_NAME,
                mapOf(KeyCustomizationTrigger(KeyEvent.KEYCODE_F1) to appAction),
            )

        testDataStore.savePeripheralCustomizations(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            listOf(loadedRecord),
        )

        mPeripheralCustomizationController.onInputDeviceAdded(TEST_DEVICE_ID_1)
        TestUtils.flushLoopers(mainLooperManager)

        verify(mKeyGestureController)
            .registerPeripheralCustomization(
                eq(USER_ID),
                eq(TEST_DEVICE_ID_1),
                eq(KeyCustomizationTrigger(KeyEvent.KEYCODE_F1)),
                eq(appAction),
            )
    }

    @Test
    fun testOnInputDeviceAdded_noDataToLoad() {
        mPeripheralCustomizationController.onInputDeviceAdded(TEST_DEVICE_ID_1)
        TestUtils.flushLoopers(mainLooperManager)

        verify(mInputDeviceRemapper, never())
            .remapPeripheralKey(eq(USER_ID), any<InputDeviceIdentifier>(), any<Int>(), any<Int>())
    }

    @Test
    fun testRemoveCustomizationsOnAppUninstall() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val data =
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        SimpleCustomizationAction(SimpleCustomizationAction.TYPE_VOLUME_MUTE)
                            .getAidl()
                    )
            }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            data,
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        assertThat(
                mPeripheralCustomizationController.getAllPeripheralCustomizations(
                    USER_ID,
                    TEST_VENDOR_ID,
                    TEST_PRODUCT_ID,
                )
            )
            .hasSize(1)

        val intentFilterAction = Intent.ACTION_PACKAGE_REMOVED
        val targetIntent =
            Intent(intentFilterAction).apply {
                setData(Uri.parse("package:$TEST_PKG_NAME"))
                putExtra(Intent.EXTRA_REPLACING, false)
                putExtra(Intent.EXTRA_UID, UserHandle.getUid(USER_ID, 0))
            }
        assertThat(mCapturedReceiver).isNotNull()
        mCapturedReceiver!!.onReceive(mContext, targetIntent)

        assertThat(
                mPeripheralCustomizationController.getAllPeripheralCustomizations(
                    USER_ID,
                    TEST_VENDOR_ID,
                    TEST_PRODUCT_ID,
                )
            )
            .isEmpty()
        verify(mKeyGestureController)
            .unregisterPeripheralCustomizations(eq(USER_ID), eq(TEST_DEVICE_ID_1))
    }

    @Test
    fun testIsButtonAllowedForCustomization_returnsTrueForAllowedButton() {
        `when`(mInputDevice1.supportsSource(eq(InputDevice.SOURCE_MOUSE))).thenReturn(true)
        `when`(mInputDevice1.supportedButtons).thenReturn(MotionEvent.BUTTON_TERTIARY)

        val isAllowed =
            mPeripheralCustomizationController.isButtonAllowedForCustomization(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_TERTIARY,
            )

        assertTrue(isAllowed)
    }

    @Test
    fun testIsButtonAllowedForCustomization_returnsFalseForDisallowedButton() {
        `when`(mInputDevice1.supportsSource(eq(InputDevice.SOURCE_MOUSE))).thenReturn(true)
        `when`(mInputDevice1.supportedButtons).thenReturn(MotionEvent.BUTTON_PRIMARY)

        val isAllowed =
            mPeripheralCustomizationController.isButtonAllowedForCustomization(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                MotionEvent.BUTTON_PRIMARY,
            )

        assertFalse(isAllowed)
    }

    @Test
    fun testIsButtonAllowedForCustomization_returnsFalseForAllowedButtonNotOnMouse() {
        `when`(mInputDevice1.supportsSource(eq(InputDevice.SOURCE_MOUSE))).thenReturn(false)
        val isAllowed =
            mPeripheralCustomizationController.isButtonAllowedForCustomization(
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_FORWARD,
            )

        assertFalse(isAllowed)
    }

    @Test
    fun testIsButtonAllowedForCustomization_deviceNotConnected_throwsException() {
        assertThrows(IllegalStateException::class.java) {
            mPeripheralCustomizationController.isButtonAllowedForCustomization(
                UNKNOWN_VENDOR_ID,
                UNKNOWN_PRODUCT_ID,
                ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_TERTIARY,
            )
        }
    }

    @Test
    fun testAddAppActionCustomization_noActivityPermission_throwsException() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val appAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.MAIN"
            }

        val activityInfo =
            ActivityInfo().apply {
                exported = true
                permission = "android.permission.BIND_JOB_SERVICE"
                applicationInfo = ApplicationInfo().apply { uid = TEST_CALLING_UID }
            }
        `when`(mPackageManager.getActivityInfo(any(), any<PackageManager.ComponentInfoFlags>()))
            .thenReturn(activityInfo)

        mHasActivityPermission = false

        assertThrows(SecurityException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action = AidlCustomizationAction.appAction(appAction)
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testAddAppActionCustomization_noUriPermission_throwsException() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val appAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.VIEW"
                this.data = Uri.parse("content://com.example.provider/private_data")
            }

        `when`(
                mUgmInternal.checkUriPermission(
                    any(),
                    eq(TEST_CALLING_UID),
                    eq(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    eq(true),
                )
            )
            .thenReturn(false)

        assertThrows(SecurityException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action = AidlCustomizationAction.appAction(appAction)
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testAddAppActionCustomization_invalidAction_throwsException() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val component = ComponentName("com.example.app", "com.example.app.MainActivity")
        val appAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.SEND" // Unsupported action!
            }

        assertThrows(IllegalArgumentException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action = AidlCustomizationAction.appAction(appAction)
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testAddAppActionCustomization_invalidComponent_throwsException() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val component = ComponentName("com.example.app", "com.example.app.InvalidActivity")
        val appAction =
            AidlAppAction().apply {
                this.component = component
                this.action = "android.intent.action.MAIN"
            }

        // Mock package manager to throw NameNotFoundException for invalid component
        `when`(
                mPackageManager.getActivityInfo(
                    eq(component),
                    any<PackageManager.ComponentInfoFlags>(),
                )
            )
            .thenThrow(PackageManager.NameNotFoundException())

        assertThrows(IllegalArgumentException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action = AidlCustomizationAction.appAction(appAction)
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testAddPeripheralCustomization_button() {
        `when`(mInputDevice1.supportsSource(eq(InputDevice.SOURCE_MOUSE))).thenReturn(true)
        `when`(mInputDevice1.supportedButtons).thenReturn(MotionEvent.BUTTON_TERTIARY)
        val trigger =
            ButtonCustomizationTrigger(ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_TERTIARY)
        val aidlSimpleAction =
            AidlSimpleAction().apply { actionType = SimpleCustomizationAction.TYPE_BACK }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(aidlSimpleAction)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNotNull(result)
        assertEquals(trigger.getAidlTrigger(), result?.trigger)
        assertEquals(AidlCustomizationAction.simpleAction(aidlSimpleAction), result?.action)
        verifyNoInteractions(mInputDeviceRemapper)
        verify(mKeyGestureController)
            .registerPeripheralCustomization(
                eq(USER_ID),
                eq(TEST_DEVICE_ID_1),
                eq(trigger),
                eq(SimpleCustomizationAction(SimpleCustomizationAction.TYPE_BACK)),
            )
        verify(mNative)
            .requestPolicyInterceptionForButtons(
                eq(TEST_DEVICE_ID_1),
                eq(MotionEvent.BUTTON_TERTIARY),
            )
    }

    @Test
    fun testGetPeripheralCustomization_button() {
        `when`(mInputDevice1.supportsSource(eq(InputDevice.SOURCE_MOUSE))).thenReturn(true)
        `when`(mInputDevice1.supportedButtons).thenReturn(MotionEvent.BUTTON_FORWARD)
        val trigger =
            ButtonCustomizationTrigger(ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_FORWARD)
        val aidlSimpleAction =
            AidlSimpleAction().apply { actionType = SimpleCustomizationAction.TYPE_VOLUME_UP }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(aidlSimpleAction)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNotNull(result)
        assertEquals(
            SimpleCustomizationAction.TYPE_VOLUME_UP,
            result?.action?.simpleAction?.actionType,
        )
    }

    @Test
    fun testGetAllPeripheralCustomizations_returnsMultipleButtons() {
        `when`(mInputDevice1.supportsSource(eq(InputDevice.SOURCE_MOUSE))).thenReturn(true)
        `when`(mInputDevice1.supportedButtons)
            .thenReturn(MotionEvent.BUTTON_TERTIARY or MotionEvent.BUTTON_FORWARD)
        val triggerTertiary =
            ButtonCustomizationTrigger(ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_TERTIARY)
        val triggerForward =
            ButtonCustomizationTrigger(ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_FORWARD)
        val aidlSimpleAction1 =
            AidlSimpleAction().apply { actionType = SimpleCustomizationAction.TYPE_BACK }
        val aidlSimpleAction2 =
            AidlSimpleAction().apply { actionType = SimpleCustomizationAction.TYPE_VOLUME_DOWN }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = triggerTertiary.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(aidlSimpleAction1)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = triggerForward.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(aidlSimpleAction2)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        val results =
            mPeripheralCustomizationController.getAllPeripheralCustomizations(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
            )

        assertNotNull(results)
        assertEquals(2, results.size)
        val triggersInResult = results.map { it.trigger }
        assertTrue(triggersInResult.contains(triggerTertiary.getAidlTrigger()))
        assertTrue(triggersInResult.contains(triggerForward.getAidlTrigger()))
    }

    @Test
    fun testRemovePeripheralCustomization_button() {
        `when`(mInputDevice1.supportsSource(eq(InputDevice.SOURCE_MOUSE))).thenReturn(true)
        `when`(mInputDevice1.supportedButtons).thenReturn(MotionEvent.BUTTON_TERTIARY)
        val trigger =
            ButtonCustomizationTrigger(ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_TERTIARY)
        val aidlSimpleAction =
            AidlSimpleAction().apply { actionType = SimpleCustomizationAction.TYPE_BACK }
        val data =
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(aidlSimpleAction)
            }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            data,
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        mPeripheralCustomizationController.removePeripheralCustomization(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            trigger.getAidlTrigger(),
        )

        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNull("Customization should be removed", result)
        verifyNoInteractions(mInputDeviceRemapper)
        verify(mKeyGestureController)
            .unregisterPeripheralCustomization(eq(USER_ID), eq(TEST_DEVICE_ID_1), eq(trigger))
        verify(mNative)
            .requestPolicyInterceptionForButtons(
                eq(TEST_DEVICE_ID_1),
                eq(MotionEvent.BUTTON_TERTIARY),
            )
        verify(mNative).requestPolicyInterceptionForButtons(eq(TEST_DEVICE_ID_1), eq(0))
    }

    @Test
    fun testRemoveAllPeripheralCustomizations_clearsAllButtons() {
        `when`(mInputDevice1.supportsSource(eq(InputDevice.SOURCE_MOUSE))).thenReturn(true)
        `when`(mInputDevice1.supportedButtons)
            .thenReturn(MotionEvent.BUTTON_TERTIARY or MotionEvent.BUTTON_FORWARD)
        val triggerTertiary =
            ButtonCustomizationTrigger(ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_TERTIARY)
        val triggerForward =
            ButtonCustomizationTrigger(ButtonCustomizationTrigger.CUSTOMIZABLE_BUTTON_FORWARD)
        val aidlSimpleAction1 =
            AidlSimpleAction().apply { actionType = SimpleCustomizationAction.TYPE_BACK }
        val aidlSimpleAction2 =
            AidlSimpleAction().apply { actionType = SimpleCustomizationAction.TYPE_BACK }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = triggerTertiary.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(aidlSimpleAction1)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = triggerForward.getAidlTrigger()
                action = AidlCustomizationAction.simpleAction(aidlSimpleAction2)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )
        mPeripheralCustomizationController.removeAllPeripheralCustomizations(
            USER_ID,
            TEST_VENDOR_ID,
            TEST_PRODUCT_ID,
            TEST_CALLING_UID,
        )

        val results =
            mPeripheralCustomizationController.getAllPeripheralCustomizations(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
            )

        assertNotNull(results)
        assertTrue("All customizations should be cleared", results.isEmpty())
        verify(mKeyGestureController)
            .unregisterPeripheralCustomizations(eq(USER_ID), eq(TEST_DEVICE_ID_1))
        verify(mNative).requestPolicyInterceptionForButtons(eq(TEST_DEVICE_ID_1), eq(0))
    }

    @Test
    fun testAddPeripheralCustomization_uriCustomizationAction() {
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))

        val testUri = Uri.parse("https://www.google.com")
        val uriAction =
            AidlUriAction().apply {
                actionType = UriCustomizationAction.TYPE_OPEN_URL
                uri = testUri
            }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.uriAction(uriAction)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNotNull(result)
        val resultAction = result?.action?.uriAction
        assertEquals(UriCustomizationAction.TYPE_OPEN_URL, resultAction?.actionType)
        assertEquals(testUri, resultAction?.uri)
        assertEquals(TEST_PKG_NAME, resultAction?.oemPackageName)
        assertEquals(TEST_CALLING_UID, resultAction?.oemUid)
    }

    @Test
    fun testAddUriCustomizationAction_noUriPermission_throwsException() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        val uriAction =
            AidlUriAction().apply {
                actionType = UriCustomizationAction.TYPE_OPEN_FOLDER
                uri = Uri.parse("content://com.example.provider/Documents")
            }

        `when`(
                mUgmInternal.checkUriPermission(
                    any(),
                    eq(TEST_CALLING_UID),
                    eq(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION),
                    eq(true),
                )
            )
            .thenReturn(false)

        assertThrows(SecurityException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action = AidlCustomizationAction.uriAction(uriAction)
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testAddUriCustomizationAction_fileUri_throwsSecurityException() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        val uriAction =
            AidlUriAction().apply {
                actionType = UriCustomizationAction.TYPE_OPEN_FOLDER
                uri = Uri.parse("file:///sdcard/Documents")
            }

        assertThrows(SecurityException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action = AidlCustomizationAction.uriAction(uriAction)
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }
    }

    @Test
    fun testAddUriCustomizationAction_httpUri_bypassesValidation() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val testUri = Uri.parse("http://www.google.com")
        val uriAction =
            AidlUriAction().apply {
                actionType = UriCustomizationAction.TYPE_OPEN_URL
                uri = testUri
            }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.uriAction(uriAction)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNotNull(result)
        verifyNoInteractions(mUgmInternal)
    }

    @Test
    fun testAddUriCustomizationAction_httpsUri_bypassesValidation() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)
        val testUri = Uri.parse("https://www.google.com")
        val uriAction =
            AidlUriAction().apply {
                actionType = UriCustomizationAction.TYPE_OPEN_URL
                uri = testUri
            }

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action = AidlCustomizationAction.uriAction(uriAction)
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val result =
            mPeripheralCustomizationController.getPeripheralCustomization(
                USER_ID,
                TEST_VENDOR_ID,
                TEST_PRODUCT_ID,
                trigger.getAidlTrigger(),
            )

        assertNotNull(result)
        verifyNoInteractions(mUgmInternal)
    }

    @Test
    @EnableFlags(
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_API_V2,
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_IMPL_V2,
    )
    fun testAddPeripheralCustomization_keyToCopy() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_COPY
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F1),
                eq(KeyEvent.KEYCODE_COPY),
            )
    }

    @Test
    @EnableFlags(
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_API_V2,
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_IMPL_V2,
    )
    fun testAddPeripheralCustomization_keyToPaste() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_PASTE
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F1),
                eq(KeyEvent.KEYCODE_PASTE),
            )
    }

    @Test
    @EnableFlags(
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_API_V2,
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_IMPL_V2,
    )
    fun testAddPeripheralCustomization_keyToCut() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply { actionType = SimpleCustomizationAction.TYPE_CUT }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F1),
                eq(KeyEvent.KEYCODE_CUT),
            )
    }

    @Test
    @EnableFlags(
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_API_V2,
        com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_IMPL_V2,
    )
    fun testAddPeripheralCustomization_keyToSwitchInputLanguage() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        mPeripheralCustomizationController.addPeripheralCustomization(
            USER_ID,
            AidlPeripheralCustomizationData().apply {
                vendorId = TEST_VENDOR_ID
                productId = TEST_PRODUCT_ID
                this.trigger = trigger.getAidlTrigger()
                action =
                    AidlCustomizationAction.simpleAction(
                        AidlSimpleAction().apply {
                            actionType = SimpleCustomizationAction.TYPE_SWITCH_INPUT_LANGUAGE
                        }
                    )
            },
            TEST_CALLING_UID,
            TEST_CALLING_PID,
        )

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper)
            .remapPeripheralKey(
                eq(USER_ID),
                eq(identifier),
                eq(KeyEvent.KEYCODE_F1),
                eq(KeyEvent.KEYCODE_LANGUAGE_SWITCH),
            )
    }

    @Test
    @DisableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_API_V2)
    fun testAddPeripheralCustomization_keyToCopy_flagDisabled() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        assertThrows(IllegalArgumentException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action =
                        AidlCustomizationAction.simpleAction(
                            AidlSimpleAction().apply {
                                actionType = SimpleCustomizationAction.TYPE_COPY
                            }
                        )
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper, never())
            .remapPeripheralKey(eq(USER_ID), eq(identifier), eq(KeyEvent.KEYCODE_F1), anyInt())
        verifyNoInteractions(mKeyGestureController)
    }

    @Test
    @EnableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_API_V2)
    @DisableFlags(com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION_IMPL_V2)
    fun testAddPeripheralCustomization_keyToCopy_implFlagDisabled() {
        `when`(mInputDevice1.hasKeys(eq(KeyEvent.KEYCODE_F1))).thenReturn(booleanArrayOf(true))
        val trigger = KeyCustomizationTrigger(KeyCustomizationTrigger.CUSTOMIZABLE_KEYCODE_F1)

        assertThrows(IllegalArgumentException::class.java) {
            mPeripheralCustomizationController.addPeripheralCustomization(
                USER_ID,
                AidlPeripheralCustomizationData().apply {
                    vendorId = TEST_VENDOR_ID
                    productId = TEST_PRODUCT_ID
                    this.trigger = trigger.getAidlTrigger()
                    action =
                        AidlCustomizationAction.simpleAction(
                            AidlSimpleAction().apply {
                                actionType = SimpleCustomizationAction.TYPE_COPY
                            }
                        )
                },
                TEST_CALLING_UID,
                TEST_CALLING_PID,
            )
        }

        val identifier = mInputDevice1.identifier
        verify(mInputDeviceRemapper, never())
            .remapPeripheralKey(eq(USER_ID), eq(identifier), eq(KeyEvent.KEYCODE_F1), anyInt())
        verifyNoInteractions(mKeyGestureController)
    }
}
