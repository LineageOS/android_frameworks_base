/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.systemui.statusbar.lockscreen

import android.app.WallpaperManager
import android.app.smartspace.SmartspaceAction
import android.app.smartspace.SmartspaceManager
import android.app.smartspace.SmartspaceSession
import android.app.smartspace.SmartspaceSession.OnTargetsAvailableListener
import android.app.smartspace.SmartspaceTarget
import android.content.ComponentName
import android.content.Context
import android.content.pm.UserInfo
import android.database.ContentObserver
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.provider.Settings
import android.testing.TestableLooper.RunWithLooper
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.colorextraction.ColorExtractor.OnColorsChangedListener
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.colorextraction.SysuiColorExtractor
import com.android.systemui.dump.DumpManager
import com.android.systemui.flags.FeatureFlags
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.BcSmartspaceConfigPlugin
import com.android.systemui.plugins.BcSmartspaceDataPlugin
import com.android.systemui.plugins.BcSmartspaceDataPlugin.SmartspaceTargetListener
import com.android.systemui.plugins.BcSmartspaceDataPlugin.SmartspaceView
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.keyguard.data.model.WeatherData
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.plugins.statusbar.StatusBarStateController.StateListener
import com.android.systemui.settings.UserTracker
import com.android.systemui.smartspace.ui.viewmodel.SmartspaceViewModel
import com.android.systemui.smartspace.viewmodel.smartspaceViewModelFactory
import com.android.systemui.statusbar.phone.KeyguardBypassController
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.ConfigurationController.ConfigurationListener
import com.android.systemui.statusbar.policy.DeviceProvisionedController
import com.android.systemui.statusbar.policy.DeviceProvisionedController.DeviceProvisionedListener
import com.android.systemui.testKosmos
import com.android.systemui.util.concurrency.FakeExecution
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.mockito.any
import com.android.systemui.util.mockito.argThat
import com.android.systemui.util.mockito.capture
import com.android.systemui.util.settings.SecureSettings
import com.android.systemui.util.time.FakeSystemClock
import java.util.Optional
import java.util.concurrent.Executor
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.Mock
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.spy
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock

@SmallTest
@RunWithLooper(setAsMainLooper = true)
@RunWith(AndroidJUnit4::class)
class LockscreenSmartspaceControllerTest : SysuiTestCase() {
    companion object {
        const val SMARTSPACE_TIME_TOO_EARLY = 1000L
        const val SMARTSPACE_TIME_JUST_RIGHT = 4000L
        const val SMARTSPACE_TIME_TOO_LATE = 9000L
        const val SMARTSPACE_CREATION_TIME = 1234L
        const val SMARTSPACE_EXPIRY_TIME = 5678L
    }

    @Mock private lateinit var featureFlags: FeatureFlags
    @Mock private lateinit var smartspaceManager: SmartspaceManager
    @Mock private lateinit var smartspaceSession: SmartspaceSession
    @Mock private lateinit var activityStarter: ActivityStarter
    @Mock private lateinit var falsingManager: FalsingManager

    @Mock private lateinit var secureSettings: SecureSettings

    @Mock private lateinit var userTracker: UserTracker

    @Mock private lateinit var sysuiColorExtractor: SysuiColorExtractor

    @Mock private lateinit var configurationController: ConfigurationController

    @Mock private lateinit var statusBarStateController: StatusBarStateController

    @Mock private lateinit var keyguardBypassController: KeyguardBypassController

    @Mock private lateinit var keyguardUpdateMonitor: KeyguardUpdateMonitor

    @Mock private lateinit var deviceProvisionedController: DeviceProvisionedController

    @Mock private lateinit var bgExecutor: Executor

    @Mock private lateinit var handler: Handler

    @Mock private lateinit var bgHandler: Handler

    @Mock private lateinit var datePlugin: BcSmartspaceDataPlugin

    @Mock private lateinit var weatherPlugin: BcSmartspaceDataPlugin

    @Mock private lateinit var plugin: BcSmartspaceDataPlugin

    @Mock private lateinit var configPlugin: BcSmartspaceConfigPlugin

    @Mock private lateinit var dumpManager: DumpManager

    @Mock private lateinit var controllerListener: SmartspaceTargetListener

    @Captor private lateinit var sessionListenerCaptor: ArgumentCaptor<OnTargetsAvailableListener>

    @Captor private lateinit var userTrackerCaptor: ArgumentCaptor<UserTracker.Callback>

    @Captor private lateinit var settingsObserverCaptor: ArgumentCaptor<ContentObserver>

    @Captor
    private lateinit var onColorsChangedListenerCaptor: ArgumentCaptor<OnColorsChangedListener>

    @Captor private lateinit var configChangeListenerCaptor: ArgumentCaptor<ConfigurationListener>

    @Captor private lateinit var statusBarStateListenerCaptor: ArgumentCaptor<StateListener>

    @Captor
    private lateinit var bypassStateChangedListenerCaptor:
        ArgumentCaptor<KeyguardBypassController.OnBypassStateChangedListener>

    @Captor private lateinit var deviceProvisionedCaptor: ArgumentCaptor<DeviceProvisionedListener>

    private lateinit var sessionListener: OnTargetsAvailableListener
    private lateinit var userListener: UserTracker.Callback
    private lateinit var settingsObserver: ContentObserver
    private lateinit var onColorsChangedListener: OnColorsChangedListener
    private lateinit var configChangeListener: ConfigurationListener
    private lateinit var statusBarStateListener: StateListener
    private lateinit var bypassStateChangeListener:
        KeyguardBypassController.OnBypassStateChangedListener
    private lateinit var deviceProvisionedListener: DeviceProvisionedListener

    private lateinit var dateSmartspaceView: SmartspaceView
    private lateinit var weatherSmartspaceView: SmartspaceView
    private lateinit var smartspaceView: SmartspaceView
    private lateinit var smartspaceViewModelFactory: SmartspaceViewModel.Factory

    private val clock = FakeSystemClock()
    private val executor = FakeExecutor(clock)
    private val execution = FakeExecution()

    private val fakePrivateLockscreenSettingUri = Uri.Builder().appendPath("test").build()
    private val fakeNotifOnLockscreenSettingUri = Uri.Builder().appendPath("notif").build()
    private val fakeMediaControlsSettingUri = Uri.Builder().appendPath("media").build()

    private val userHandlePrimary: UserHandle = UserHandle(0)
    private val userHandleManaged: UserHandle = UserHandle(2)
    private val userHandleSecondary: UserHandle = UserHandle(3)
    private val userHandleSystem: UserHandle = UserHandle(4)

    @Mock private lateinit var userContextPrimary: Context
    @Mock private lateinit var userContextSecondary: Context
    @Mock private lateinit var userContextSystem: Context

    private lateinit var userInfoPrimary: UserInfo
    private lateinit var userInfoSecondary: UserInfo
    private lateinit var userList: List<UserInfo>

    private lateinit var controller: LockscreenSmartspaceController

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)

        `when`(secureSettings.getUriFor(PRIVATE_LOCKSCREEN_SETTING))
            .thenReturn(fakePrivateLockscreenSettingUri)
        `when`(secureSettings.getUriFor(NOTIF_ON_LOCKSCREEN_SETTING))
            .thenReturn(fakeNotifOnLockscreenSettingUri)
        `when`(secureSettings.getUriFor(Settings.Secure.MEDIA_CONTROLS_LOCK_SCREEN))
            .thenReturn(fakeMediaControlsSettingUri)
        `when`(smartspaceManager.createSmartspaceSession(any())).thenReturn(smartspaceSession)
        `when`(datePlugin.getView(any()))
            .thenReturn(createDateSmartspaceView(), createDateSmartspaceView())
        `when`(weatherPlugin.getView(any()))
            .thenReturn(createWeatherSmartspaceView(), createWeatherSmartspaceView())
        `when`(plugin.getView(any())).thenReturn(createSmartspaceView(), createSmartspaceView())
        `when`(statusBarStateController.dozeAmount).thenReturn(0.5f)
        `when`(deviceProvisionedController.isDeviceProvisioned).thenReturn(true)
        `when`(deviceProvisionedController.isCurrentUserSetup).thenReturn(true)

        `when`(userContextPrimary.getSystemService(SmartspaceManager::class.java))
            .thenReturn(smartspaceManager)

        userInfoPrimary =
            mockUserInfo(userHandlePrimary, isManagedProfile = false, isFullUser = true)
        userInfoSecondary =
            mockUserInfo(userHandlePrimary, isManagedProfile = false, isFullUser = true)
        userList =
            listOf(
                userInfoPrimary,
                mockUserInfo(userHandleManaged, isManagedProfile = true, isFullUser = false),
                userInfoSecondary,
            )

        setActiveUser(userHandlePrimary, userInfoPrimary, userContextPrimary, userList)
        setAllowPrivateNotifications(userHandlePrimary, true)
        setAllowPrivateNotifications(userHandleManaged, true)
        setAllowPrivateNotifications(userHandleSecondary, true)
        setShowNotifications(userHandlePrimary, true)
        setShowMediaControls(userHandlePrimary, true)

        smartspaceViewModelFactory = testKosmos().smartspaceViewModelFactory

        controller =
            LockscreenSmartspaceController(
                context,
                featureFlags,
                activityStarter,
                falsingManager,
                clock,
                secureSettings,
                userTracker,
                sysuiColorExtractor,
                configurationController,
                statusBarStateController,
                deviceProvisionedController,
                keyguardBypassController,
                keyguardUpdateMonitor,
                smartspaceViewModelFactory,
                dumpManager,
                execution,
                executor,
                bgExecutor,
                handler,
                bgHandler,
                Optional.of(datePlugin),
                Optional.of(weatherPlugin),
                Optional.of(plugin),
                Optional.of(configPlugin),
            )

        verify(deviceProvisionedController).addCallback(capture(deviceProvisionedCaptor))
        deviceProvisionedListener = deviceProvisionedCaptor.value
    }

    @Test
    fun testBuildAndConnectView_connectsOnlyAfterDeviceIsProvisioned() {
        // GIVEN an unprovisioned device and an attempt to connect
        `when`(deviceProvisionedController.isDeviceProvisioned).thenReturn(false)
        `when`(deviceProvisionedController.isCurrentUserSetup).thenReturn(false)

        // WHEN a connection attempt is made and view is attached
        val view = controller.buildAndConnectView(context)!!
        controller.stateChangeListener.onViewAttachedToWindow(view)

        // THEN no session is created
        verify(smartspaceManager, never()).createSmartspaceSession(any())

        // WHEN it does become provisioned
        `when`(deviceProvisionedController.isDeviceProvisioned).thenReturn(true)
        `when`(deviceProvisionedController.isCurrentUserSetup).thenReturn(true)
        deviceProvisionedListener.onUserSetupChanged()

        // THEN the session is created
        verify(smartspaceManager).createSmartspaceSession(any())
        // THEN an event notifier is registered
        verify(plugin).setEventDispatcher(any())
    }

    @Test
    fun testAddListener_registersListenersForPlugin() {
        // GIVEN a listener is added after a session is created
        connectSession()

        // WHEN a listener is registered
        controller.addListener(controllerListener)

        // THEN the listener is registered to the underlying plugin
        verify(plugin).registerListener(controllerListener)
        // The listener is registered only for the plugin, not the date, or weather plugin.
        verify(datePlugin, never()).registerListener(any())
        verify(weatherPlugin, never()).registerListener(any())
    }

    @Test
    fun testAddListener_earlyRegisteredListenersAreAttachedAfterConnected() {
        // GIVEN a listener that is registered before the session is created
        controller.addListener(controllerListener)

        // WHEN the session is created
        connectSession()

        // THEN the listener is subsequently registered
        verify(plugin).registerListener(controllerListener)
        // The listener is registered only for the plugin, not the date, or the weather plugin.
        verify(datePlugin, never()).registerListener(any())
        verify(weatherPlugin, never()).registerListener(any())
    }

    @Test
    @DisableFlags(Flags.FLAG_SCENE_CONTAINER)
    fun testDisconnect_emitsEmptyListAndRemovesNotifier() {
        // GIVEN a registered listener on an active session
        connectSession()
        clearInvocations(plugin)

        // WHEN the session is closed
        controller.stateChangeListener.onViewDetachedFromWindow(dateSmartspaceView as View)
        controller.stateChangeListener.onViewDetachedFromWindow(weatherSmartspaceView as View)
        controller.stateChangeListener.onViewDetachedFromWindow(smartspaceView as View)
        controller.disconnect()

        // THEN the listener receives an empty list of targets and unregisters the notifier
        verify(plugin).onTargetsAvailable(emptyList())
        verify(plugin).setEventDispatcher(null)
        verify(weatherPlugin).onTargetsAvailable(emptyList())
        verify(weatherPlugin).setEventDispatcher(null)
        verify(datePlugin).setEventDispatcher(null)
    }

    @Test
    @EnableFlags(Flags.FLAG_SCENE_CONTAINER)
    fun testDisconnect_doesNotEmitEmptyListAndRemovesNotifier() {
        // GIVEN a registered listener on an active session
        connectSession()
        clearInvocations(plugin)

        // WHEN the session is closed
        controller.stateChangeListener.onViewDetachedFromWindow(dateSmartspaceView as View)
        controller.stateChangeListener.onViewDetachedFromWindow(weatherSmartspaceView as View)
        controller.stateChangeListener.onViewDetachedFromWindow(smartspaceView as View)
        controller.disconnect()

        // THEN the listener receives an empty list of targets and unregisters the notifier
        verify(plugin, never()).onTargetsAvailable(emptyList())
        verify(plugin).setEventDispatcher(null)
        verify(weatherPlugin, never()).onTargetsAvailable(emptyList())
        verify(weatherPlugin).setEventDispatcher(null)
        verify(datePlugin).setEventDispatcher(null)
    }

    @Test
    fun testViewBuild_doesNotBindBeforeAttach() {
        // GIVEN a view is built but NOT attached
        val view = controller.buildAndConnectView(context)!!

        // Capture the listeners added to the view
        val listenerCaptor = ArgumentCaptor.forClass(View.OnAttachStateChangeListener::class.java)
        verify(view, atLeastOnce()).addOnAttachStateChangeListener(listenerCaptor.capture())

        val stateChangeListener = controller.stateChangeListener
        // Find if there is any listener other than the controller's own listener
        val repeatWhenAttachedListener = listenerCaptor.allValues.find { it != stateChangeListener }

        // THEN there should be no repeatWhenAttached listener (it has not been bound yet)
        assertNull("Should NOT have found repeatWhenAttached listener before attach", repeatWhenAttachedListener)
    }

    @Test
    fun testViewDetach_disposesHandles() {
        // GIVEN a view is built (it is already a spy in this test suite)
        val view = controller.buildAndConnectView(context)!!

        // Attach the view to trigger binding
        controller.stateChangeListener.onViewAttachedToWindow(view)

        // Capture the listeners added to the view (binder's listener is added on attach)
        val listenerCaptor = ArgumentCaptor.forClass(View.OnAttachStateChangeListener::class.java)
        verify(view, atLeastOnce()).addOnAttachStateChangeListener(listenerCaptor.capture())

        val stateChangeListener = controller.stateChangeListener
        // Find the listener added by the binder (repeatWhenAttached)
        val repeatWhenAttachedListener = listenerCaptor.allValues.find { it != stateChangeListener }

        assertNotNull("Should have found repeatWhenAttached listener", repeatWhenAttachedListener)
        // WHEN the view is detached
        controller.stateChangeListener.onViewDetachedFromWindow(view)
        // THEN the binder's listener should be removed (indicating dispose() was called)
        verify(view).removeOnAttachStateChangeListener(repeatWhenAttachedListener)
    }

    @Test
    fun testUserChange_reloadsSmartspace() {
        // GIVEN a connected smartspace session
        connectSession()

        // WHEN the active user changes
        userListener.onUserChanged(-1, context)

        // THEN we request a new smartspace update
        verify(smartspaceSession).requestSmartspaceUpdate()
    }

    @Test
    fun testSettingsChange_reloadsSmartspace() {
        // GIVEN a connected smartspace session
        connectSession()

        // WHEN the lockscreen privacy setting changes
        settingsObserver.onChange(true, null)

        // THEN we request a new smartspace update
        verify(smartspaceSession).requestSmartspaceUpdate()
    }

    @Test
    fun testLockscreenWallpaperColorChange_updatesBackgroundColor() {
        `when`(sysuiColorExtractor.getWallpaperColors(anyInt())).thenReturn(mock())

        // GIVEN a connected smartspace session
        connectSession()

        // WHEN the lock screen wallpaper changes
        onColorsChangedListener.onColorsChanged(sysuiColorExtractor, WallpaperManager.FLAG_LOCK)

        // THEN we update the new background color according to the lock screen wallpaper.
        verify(smartspaceView).setHighContrastBackgroundColor(anyInt())
    }

    @Test
    fun testHomeScreenWallpaperColorChange_doesNotUpdateBackgroundColor() {
        `when`(sysuiColorExtractor.getWallpaperColors(anyInt())).thenReturn(mock())

        // GIVEN a connected smartspace session
        connectSession()

        // WHEN the home screen wallpaper changes
        onColorsChangedListener.onColorsChanged(sysuiColorExtractor, WallpaperManager.FLAG_SYSTEM)

        // We don't update the background color for the home screen wallpaper.
        verify(smartspaceView, never()).setHighContrastBackgroundColor(anyInt())
    }

    @Test
    fun testThemeChange_updatesTextColor() {
        // GIVEN a connected smartspace session
        connectSession()

        // WHEN the theme changes
        configChangeListener.onThemeChanged()

        // We update the new text color to match the wallpaper color
        verify(dateSmartspaceView).setPrimaryTextColor(anyInt())
        verify(weatherSmartspaceView).setPrimaryTextColor(anyInt())
        verify(smartspaceView).setPrimaryTextColor(anyInt())
    }

    @Test
    fun onDensityOrFontScaleChanged_reloadsSmartspace() {
        connectSession()

        configChangeListener.onDensityOrFontScaleChanged()

        verify(smartspaceSession).requestSmartspaceUpdate()
    }

    @Test
    fun onLayoutDirectionChanged_reloadsSmartspace() {
        connectSession()

        configChangeListener.onLayoutDirectionChanged(true)

        verify(smartspaceSession).requestSmartspaceUpdate()
    }

    @Test
    fun testDozeAmountChange_updatesView() {
        // GIVEN a connected smartspace session
        connectSession()

        // WHEN the doze amount changes
        statusBarStateListener.onDozeAmountChanged(0.1f, 0.7f)

        // We pass that along to the view
        verify(dateSmartspaceView).setDozeAmount(0.7f)
        verify(weatherSmartspaceView).setDozeAmount(0.7f)
        verify(smartspaceView).setDozeAmount(0.7f)
    }

    @Test
    fun testKeyguardBypassEnabled_updatesView() {
        // GIVEN a connected smartspace session
        connectSession()
        `when`(keyguardBypassController.bypassEnabled).thenReturn(true)

        // WHEN the doze amount changes
        bypassStateChangeListener.onBypassStateChanged(true)

        // We pass that along to the view
        verify(smartspaceView).setKeyguardBypassEnabled(true)
    }

    @Test
    fun testSensitiveTargetsAreNotFilteredIfAllowed() {
        // GIVEN the active and managed users allow sensitive content
        connectSession()

        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeTarget(1, userHandlePrimary, isSensitive = true),
                makeTarget(2, userHandleManaged, isSensitive = true),
                makeTarget(3, userHandlePrimary, isSensitive = true),
            )
        sessionListener.onTargetsAvailable(targets)

        // THEN all sensitive content is still shown
        verify(plugin).onTargetsAvailable(eq(targets))
    }

    @Test
    fun testNonSensitiveTargetsAreNeverFiltered() {
        // GIVEN the active user doesn't allow sensitive lockscreen content
        setAllowPrivateNotifications(userHandlePrimary, false)
        connectSession()

        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeTarget(1, userHandlePrimary),
                makeTarget(2, userHandlePrimary),
                makeTarget(3, userHandlePrimary),
            )
        sessionListener.onTargetsAvailable(targets)

        // THEN all non-sensitive content is still shown
        verify(plugin).onTargetsAvailable(eq(targets))
    }

    @Test
    fun testAllTargetsAreFilteredInclWeatherWhenNotificationsAreDisabled() {
        // GIVEN the active user doesn't allow any notifications on lockscreen
        setShowNotifications(userHandlePrimary, false)
        connectSession()

        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeTarget(1, userHandlePrimary, isSensitive = true),
                makeTarget(2, userHandlePrimary),
                makeTarget(3, userHandleManaged),
                makeTarget(4, userHandlePrimary, featureType = SmartspaceTarget.FEATURE_WEATHER),
            )

        sessionListener.onTargetsAvailable(targets)

        // THEN all non-sensitive content is still shown
        verify(plugin).onTargetsAvailable(emptyList())
    }

    @Test
    fun testSensitiveTargetsAreFilteredOutForAppropriateUsers() {
        // GIVEN the active and managed users don't allow sensitive lockscreen content
        setAllowPrivateNotifications(userHandlePrimary, false)
        setAllowPrivateNotifications(userHandleManaged, false)
        connectSession()

        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeTarget(0, userHandlePrimary),
                makeTarget(1, userHandlePrimary, isSensitive = true),
                makeTarget(2, userHandleManaged, isSensitive = true),
                makeTarget(3, userHandleManaged),
                makeTarget(4, userHandlePrimary, isSensitive = true),
                makeTarget(5, userHandlePrimary),
                makeTarget(6, userHandleSecondary, isSensitive = true),
            )
        sessionListener.onTargetsAvailable(targets)

        // THEN only non-sensitive content from those accounts is shown
        verify(plugin).onTargetsAvailable(eq(listOf(targets[0], targets[3], targets[5])))
    }

    @Test
    fun testSessionListener_weatherTargetIsFilteredOut() {
        connectSession()

        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeTarget(1, userHandlePrimary, isSensitive = true),
                makeTarget(2, userHandlePrimary),
                makeTarget(3, userHandleManaged),
                makeTarget(4, userHandlePrimary, featureType = SmartspaceTarget.FEATURE_WEATHER),
            )

        sessionListener.onTargetsAvailable(targets)

        // THEN all non-sensitive content is still shown
        verify(plugin).onTargetsAvailable(eq(listOf(targets[0], targets[1], targets[2])))
        // No filtering is applied for the weather plugin
        verify(weatherPlugin).onTargetsAvailable(eq(targets))
        // No targets needed for the date plugin
        verify(datePlugin, never()).onTargetsAvailable(any())
    }

    @Test
    fun testSessionListener_ifWeatherExtraMissing_thenWeatherDataNotSent() {
        connectSession()
        clock.setCurrentTimeMillis(SMARTSPACE_TIME_JUST_RIGHT)
        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeTarget(1, userHandlePrimary, isSensitive = true),
                makeTarget(2, userHandlePrimary, featureType = SmartspaceTarget.FEATURE_WEATHER),
            )
        sessionListener.onTargetsAvailable(targets)
        verify(keyguardUpdateMonitor, times(0)).sendWeatherData(any())
    }

    @Test
    fun testSessionListener_ifWeatherExtraIsMissingValues_thenWeatherDataNotSent() {
        connectSession()

        clock.setCurrentTimeMillis(SMARTSPACE_TIME_JUST_RIGHT)
        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeTarget(1, userHandlePrimary, isSensitive = true),
                makeWeatherTargetWithExtras(
                    id = 2,
                    userHandle = userHandlePrimary,
                    description = null,
                    state = WeatherData.WeatherStateIcon.SUNNY.id,
                    temperature = "32",
                    useCelsius = null,
                ),
            )

        sessionListener.onTargetsAvailable(targets)

        verify(keyguardUpdateMonitor, times(0)).sendWeatherData(any())
    }

    @Test
    fun testSessionListener_ifTooEarly_thenWeatherDataNotSent() {
        connectSession()

        clock.setCurrentTimeMillis(SMARTSPACE_TIME_TOO_EARLY)
        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeWeatherTargetWithExtras(
                    id = 1,
                    userHandle = userHandleManaged,
                    description = "Sunny",
                    state = WeatherData.WeatherStateIcon.SUNNY.id,
                    temperature = "32",
                    useCelsius = false,
                )
            )
        sessionListener.onTargetsAvailable(targets)
        verify(keyguardUpdateMonitor, times(0)).sendWeatherData(any())
    }

    @Test
    fun testSessionListener_ifOnTime_thenWeatherDataSent() {
        connectSession()

        clock.setCurrentTimeMillis(SMARTSPACE_TIME_JUST_RIGHT)
        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeWeatherTargetWithExtras(
                    id = 1,
                    userHandle = userHandleManaged,
                    description = "Snow Showers",
                    state = WeatherData.WeatherStateIcon.SNOW_SHOWERS_SNOW.id,
                    temperature = "-1",
                    useCelsius = false,
                )
            )
        sessionListener.onTargetsAvailable(targets)
        verify(keyguardUpdateMonitor)
            .sendWeatherData(
                argThat { w ->
                    w.description == "Snow Showers" &&
                        w.state == WeatherData.WeatherStateIcon.SNOW_SHOWERS_SNOW &&
                        w.temperature == -1 &&
                        !w.useCelsius
                }
            )
    }

    @Test
    fun testSessionListener_ifTooLate_thenWeatherDataNotSent() {
        connectSession()

        clock.setCurrentTimeMillis(SMARTSPACE_TIME_TOO_LATE)
        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeWeatherTargetWithExtras(
                    id = 1,
                    userHandle = userHandleManaged,
                    description = "Sunny",
                    state = WeatherData.WeatherStateIcon.SUNNY.id,
                    temperature = "72",
                    useCelsius = false,
                )
            )
        sessionListener.onTargetsAvailable(targets)
        verify(keyguardUpdateMonitor, times(0)).sendWeatherData(any())
    }

    @Test
    fun testSessionListener_onlyFirstWeatherDataSent() {
        connectSession()

        clock.setCurrentTimeMillis(SMARTSPACE_TIME_JUST_RIGHT)
        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeWeatherTargetWithExtras(
                    id = 1,
                    userHandle = userHandleManaged,
                    description = "Sunny",
                    state = WeatherData.WeatherStateIcon.SUNNY.id,
                    temperature = "72",
                    useCelsius = false,
                ),
                makeWeatherTargetWithExtras(
                    id = 2,
                    userHandle = userHandleManaged,
                    description = "Showers",
                    state = WeatherData.WeatherStateIcon.SHOWERS_RAIN.id,
                    temperature = "62",
                    useCelsius = true,
                ),
            )
        sessionListener.onTargetsAvailable(targets)
        verify(keyguardUpdateMonitor)
            .sendWeatherData(
                argThat { w ->
                    w.description == "Sunny" &&
                        w.state == WeatherData.WeatherStateIcon.SUNNY &&
                        w.temperature == 72 &&
                        !w.useCelsius
                }
            )
    }

    @Test
    fun testSessionListener_weatherDataUpdates() {
        connectSession()

        clock.setCurrentTimeMillis(SMARTSPACE_TIME_JUST_RIGHT)
        // WHEN we receive a list of targets
        val targets =
            listOf(
                makeTarget(1, userHandlePrimary, isSensitive = true),
                makeTarget(2, userHandlePrimary),
                makeTarget(3, userHandleManaged),
                makeWeatherTargetWithExtras(
                    id = 4,
                    userHandle = userHandlePrimary,
                    description = "Flurries",
                    state = WeatherData.WeatherStateIcon.FLURRIES.id,
                    temperature = "0",
                    useCelsius = true,
                ),
            )

        sessionListener.onTargetsAvailable(targets)

        verify(keyguardUpdateMonitor)
            .sendWeatherData(
                argThat { w ->
                    w.description == "Flurries" &&
                        w.state == WeatherData.WeatherStateIcon.FLURRIES &&
                        w.temperature == 0 &&
                        w.useCelsius
                }
            )
    }

    @Test
    fun testSettingsAreReloaded() {
        // GIVEN a connected session where the privacy settings later flip to false
        connectSession()
        setAllowPrivateNotifications(userHandlePrimary, false)
        setAllowPrivateNotifications(userHandleManaged, false)
        settingsObserver.onChange(true, fakePrivateLockscreenSettingUri)

        // WHEN we receive a new list of targets
        val targets =
            listOf(
                makeTarget(1, userHandlePrimary, isSensitive = true),
                makeTarget(2, userHandleManaged, isSensitive = true),
                makeTarget(4, userHandlePrimary, isSensitive = true),
            )
        sessionListener.onTargetsAvailable(targets)

        // THEN we filter based on the new settings values
        verify(plugin).onTargetsAvailable(emptyList())
    }

    @Test
    fun testRecognizeSwitchToSecondaryUser() {
        // GIVEN an inactive secondary user that doesn't allow sensitive content
        setAllowPrivateNotifications(userHandleSecondary, false)
        setShowNotifications(userHandleSecondary, true)
        connectSession()

        // WHEN the secondary user becomes the active user
        // Note: it doesn't switch to the SmartspaceManager for userContextSecondary
        setActiveUser(userHandleSecondary, userInfoSecondary, userContextSecondary, userList)
        userListener.onUserChanged(userHandleSecondary.identifier, context)

        // WHEN we receive a new list of targets
        val targets =
            listOf(
                makeTarget(0, userHandlePrimary),
                makeTarget(1, userHandleSecondary),
                makeTarget(2, userHandleSecondary, isSensitive = true),
                makeTarget(3, userHandleManaged),
                makeTarget(4, userHandleSecondary),
                makeTarget(5, userHandleManaged),
                makeTarget(6, userHandlePrimary),
            )
        sessionListener.onTargetsAvailable(targets)

        // THEN only non-sensitive content from the secondary user is shown
        verify(plugin).onTargetsAvailable(listOf(targets[1], targets[4]))
    }

    @Test
    fun testSystemUserNoConnectThenPrimaryUserConnect() {
        // GIVEN the active user is the HSUM system user
        val userInfoSystem =
            mockUserInfo(userHandleSystem, isManagedProfile = false, isFullUser = false)
        val systemUserList = listOf(userInfoSystem)
        setActiveUser(userHandleSystem, userInfoSystem, userContextSystem, userList)

        // WHEN a view is attached
        val dateView = controller.buildAndConnectDateView(context, false)
        dateSmartspaceView = dateView as SmartspaceView
        controller.stateChangeListener.onViewAttachedToWindow(dateView)

        // THEN no smartspace session is established via the HSUM system user context
        verifyNoInteractions(userContextSystem)

        // WHEN we switch to the primary user and try to connect to a session
        setActiveUser(userHandlePrimary, userInfoPrimary, userContextPrimary, userList)
        connectSession()

        // THEN a session is created for the primary user
        verify(smartspaceManager).createSmartspaceSession(any())
    }

    @Test
    fun testUnregisterListenersOnCleanup() {
        // GIVEN a connected session
        connectSession()

        // WHEN we are told to cleanup
        controller.stateChangeListener.onViewDetachedFromWindow(dateSmartspaceView as View)
        controller.stateChangeListener.onViewDetachedFromWindow(weatherSmartspaceView as View)
        controller.stateChangeListener.onViewDetachedFromWindow(smartspaceView as View)
        controller.disconnect()

        // THEN we disconnect from the session and unregister any listeners
        verify(smartspaceSession).removeOnTargetsAvailableListener(sessionListener)
        verify(smartspaceSession).close()
        verify(userTracker).removeCallback(userListener)
        verify(secureSettings).unregisterContentObserverAsync(settingsObserver)
        verify(sysuiColorExtractor).removeOnColorsChangedListener(onColorsChangedListener)
        verify(configurationController).removeCallback(configChangeListener)
        verify(statusBarStateController).removeCallback(statusBarStateListener)
        verify(keyguardBypassController)
            .unregisterOnBypassStateChangedListener(bypassStateChangeListener)
    }

    @Test
    fun testMultipleViewsUseSameSession() {
        // GIVEN a connected session
        connectSession()
        clearInvocations(smartspaceManager)
        clearInvocations(plugin)

        // WHEN we're asked to connect a second time and add to a parent. If the same view
        // was created the ViewGroup will throw an exception
        val view = controller.buildAndConnectView(context)
        val smartspaceView2 = view as SmartspaceView

        // THEN the existing session is reused and views are registered
        verify(smartspaceManager, never()).createSmartspaceSession(any())
        verify(smartspaceView2).setUiSurface(BcSmartspaceDataPlugin.UI_SURFACE_LOCK_SCREEN_AOD)
        verify(smartspaceView2).setBgHandler(bgHandler)
        verify(smartspaceView2).setTimeChangedDelegate(any())
        verify(smartspaceView2).registerDataProvider(plugin)
        verify(smartspaceView2).registerConfigProvider(configPlugin)
    }

    @Test
    fun testViewGetInitializedWithBypassEnabledState() {
        // GIVEN keyguard bypass is enabled.
        `when`(keyguardBypassController.bypassEnabled).thenReturn(true)

        // WHEN the view is being built
        val view = controller.buildAndConnectView(context)
        smartspaceView = view as SmartspaceView

        // THEN the view is initialized with the keyguard bypass enabled state.
        verify(smartspaceView).setKeyguardBypassEnabled(true)
    }

    @Test
    @RunWithLooper(setAsMainLooper = false)
    fun testConnectAttemptBeforeInitializationShouldNotCreateSession() {
        // GIVEN an uninitalized smartspaceView
        // WHEN the device is provisioned
        `when`(deviceProvisionedController.isDeviceProvisioned).thenReturn(true)
        `when`(deviceProvisionedController.isCurrentUserSetup).thenReturn(true)
        deviceProvisionedListener.onDeviceProvisionedChanged()

        // THEN no calls to createSmartspaceSession should occur
        verify(smartspaceManager, never()).createSmartspaceSession(any())
        // THEN no listeners should be registered
        verify(sysuiColorExtractor, never()).addOnColorsChangedListener(any())
        verify(configurationController, never()).addCallback(any())
    }

    @Test
    fun testMediaTargetChanges_ViewAttached() {
        connectSession()

        val mediaComponent = ComponentName("testpackage", "media")
        val action =
            SmartspaceAction.Builder("deviceMediaTitle", "TITLE").setSubtitle("ARTIST").build()
        val target =
            SmartspaceTarget.Builder("deviceMedia", mediaComponent, userHandlePrimary)
                .setFeatureType(41) // MEDIA_CURRENT_PLAYING
                .setHeaderAction(action)
                .build()

        // controller should immediately send target to all attached views
        controller.setMediaTarget(target)
        verify(smartspaceView).setMediaTarget(target)
    }

    @Test
    fun testMediaTargetChanges_ViewDetached() {
        connectSession()
        controller.stateChangeListener.onViewDetachedFromWindow(smartspaceView as View)

        val mediaComponent = ComponentName("testpackage", "media")
        val action =
            SmartspaceAction.Builder("deviceMediaTitle", "TITLE").setSubtitle("ARTIST").build()
        val target =
            SmartspaceTarget.Builder("deviceMedia", mediaComponent, userHandlePrimary)
                .setFeatureType(41) // MEDIA_CURRENT_PLAYING
                .setHeaderAction(action)
                .build()

        // controller should only send target to view when it is next attached
        controller.setMediaTarget(target)
        verify(smartspaceView, never()).setMediaTarget(target)

        controller.stateChangeListener.onViewAttachedToWindow(smartspaceView as View)
        verify(smartspaceView).setMediaTarget(target)
    }

    @Test
    fun mediaTargetChanges_settingsDisabled_mediaTargetIsNull() {
        setShowMediaControls(userHandlePrimary, false)
        connectSession()

        val mediaComponent = ComponentName("testpackage", "media")
        val action =
            SmartspaceAction.Builder("deviceMediaTitle", "TITLE").setSubtitle("ARTIST").build()
        val target =
            SmartspaceTarget.Builder("deviceMedia", mediaComponent, userHandlePrimary)
                .setFeatureType(41) // MEDIA_CURRENT_PLAYING
                .setHeaderAction(action)
                .build()

        controller.setMediaTarget(target)
        verify(smartspaceView).setMediaTarget(null)
    }

    @Test
    fun mediaSettingChanges_mediaTargetIsUpdated() {
        connectSession()
        val mediaComponent = ComponentName("testpackage", "media")
        val target =
            SmartspaceTarget.Builder("deviceMedia", mediaComponent, userHandlePrimary)
                .setFeatureType(41) // MEDIA_CURRENT_PLAYING
                .build()
        controller.setMediaTarget(target)
        verify(smartspaceView).setMediaTarget(target)
        clearInvocations(smartspaceView)

        // Media controls setting changes to disabled
        setShowMediaControls(userHandlePrimary, false)
        settingsObserver.onChange(true, fakeMediaControlsSettingUri)

        verify(smartspaceView).setMediaTarget(null)

        // Media controls setting changes back to enabled
        setShowMediaControls(userHandlePrimary, true)
        settingsObserver.onChange(true, fakeMediaControlsSettingUri)

        verify(smartspaceView).setMediaTarget(target)
    }

    private fun connectSession() {
        val dateView = controller.buildAndConnectDateView(context, false)
        dateSmartspaceView = dateView as SmartspaceView
        controller.stateChangeListener.onViewAttachedToWindow(dateView)

        verify(dateSmartspaceView).setUiSurface(BcSmartspaceDataPlugin.UI_SURFACE_LOCK_SCREEN_AOD)
        verify(dateSmartspaceView).setTimeChangedDelegate(any())
        verify(dateSmartspaceView).setBgHandler(bgHandler)
        verify(dateSmartspaceView).registerDataProvider(datePlugin)

        verify(dateSmartspaceView).setPrimaryTextColor(anyInt())
        verify(dateSmartspaceView).setDozeAmount(0.5f)

        val weatherView = controller.buildAndConnectWeatherView(context, false)
        weatherSmartspaceView = weatherView as SmartspaceView
        controller.stateChangeListener.onViewAttachedToWindow(weatherView)

        verify(weatherSmartspaceView)
            .setUiSurface(BcSmartspaceDataPlugin.UI_SURFACE_LOCK_SCREEN_AOD)
        verify(weatherSmartspaceView).setTimeChangedDelegate(any())
        verify(weatherSmartspaceView).setBgHandler(bgHandler)
        verify(weatherSmartspaceView).registerDataProvider(weatherPlugin)

        verify(weatherSmartspaceView).setPrimaryTextColor(anyInt())
        verify(weatherSmartspaceView).setDozeAmount(0.5f)

        val view = controller.buildAndConnectView(context)
        smartspaceView = view as SmartspaceView
        controller.stateChangeListener.onViewAttachedToWindow(view)

        verify(smartspaceView).setUiSurface(BcSmartspaceDataPlugin.UI_SURFACE_LOCK_SCREEN_AOD)
        verify(smartspaceView).setTimeChangedDelegate(any())
        verify(smartspaceView).setBgHandler(bgHandler)
        verify(smartspaceView).registerDataProvider(plugin)
        verify(smartspaceView).registerConfigProvider(configPlugin)
        verify(smartspaceSession)
            .addOnTargetsAvailableListener(any(), capture(sessionListenerCaptor))
        sessionListener = sessionListenerCaptor.value

        verify(smartspaceManager).createSmartspaceSession(any())

        verify(userTracker).addCallback(capture(userTrackerCaptor), any())
        userListener = userTrackerCaptor.value

        verify(secureSettings)
            .registerContentObserverForUserAsync(
                eq(fakePrivateLockscreenSettingUri),
                eq(true),
                capture(settingsObserverCaptor),
                eq(UserHandle.USER_ALL),
            )
        settingsObserver = settingsObserverCaptor.value

        verify(sysuiColorExtractor)
            .addOnColorsChangedListener(onColorsChangedListenerCaptor.capture())
        onColorsChangedListener = onColorsChangedListenerCaptor.value

        verify(configurationController).addCallback(configChangeListenerCaptor.capture())
        configChangeListener = configChangeListenerCaptor.value

        verify(statusBarStateController).addCallback(statusBarStateListenerCaptor.capture())
        statusBarStateListener = statusBarStateListenerCaptor.value
        verify(keyguardBypassController)
            .registerOnBypassStateChangedListener(capture(bypassStateChangedListenerCaptor))
        bypassStateChangeListener = bypassStateChangedListenerCaptor.value

        verify(smartspaceSession).requestSmartspaceUpdate()
        clearInvocations(smartspaceSession)

        verify(smartspaceView).setPrimaryTextColor(anyInt())
        verify(smartspaceView).setDozeAmount(0.5f)

        clearInvocations(dateSmartspaceView)
        clearInvocations(weatherSmartspaceView)
        clearInvocations(smartspaceView)
    }

    private fun setActiveUser(
        userHandle: UserHandle,
        userInfo: UserInfo,
        userContext: Context,
        userList: List<UserInfo>,
    ) {
        `when`(userTracker.userId).thenReturn(userHandle.identifier)
        `when`(userTracker.userHandle).thenReturn(userHandle)
        `when`(userTracker.userInfo).thenReturn(userInfo)
        `when`(userTracker.userContext).thenReturn(userContext)
        `when`(userTracker.userProfiles).thenReturn(userList)
    }

    private fun mockUserInfo(
        userHandle: UserHandle,
        isFullUser: Boolean,
        isManagedProfile: Boolean,
    ): UserInfo {
        val userInfo = mock(UserInfo::class.java)
        `when`(userInfo.userHandle).thenReturn(userHandle)
        `when`(userInfo.isManagedProfile).thenReturn(isManagedProfile)
        `when`(userInfo.isFull).thenReturn(isFullUser)
        return userInfo
    }

    private fun makeTarget(
        id: Int,
        userHandle: UserHandle,
        isSensitive: Boolean = false,
        featureType: Int = 0,
    ): SmartspaceTarget {
        return SmartspaceTarget.Builder(
                "target$id",
                ComponentName("testpackage", "testclass$id"),
                userHandle,
            )
            .setSensitive(isSensitive)
            .setFeatureType(featureType)
            .build()
    }

    private fun makeWeatherTargetWithExtras(
        id: Int,
        userHandle: UserHandle,
        description: String?,
        state: Int?,
        temperature: String?,
        useCelsius: Boolean?,
    ): SmartspaceTarget {
        val mockWeatherBundle =
            mock(Bundle::class.java).apply {
                `when`(getString(WeatherData.DESCRIPTION_KEY)).thenReturn(description)
                if (state != null)
                    `when`(getInt(eq(WeatherData.STATE_KEY), any())).thenReturn(state)
                `when`(getString(WeatherData.TEMPERATURE_KEY)).thenReturn(temperature)
                `when`(containsKey(WeatherData.USE_CELSIUS_KEY)).thenReturn(useCelsius != null)
                if (useCelsius != null)
                    `when`(getBoolean(WeatherData.USE_CELSIUS_KEY)).thenReturn(useCelsius)
            }

        val mockBaseAction = mock(SmartspaceAction::class.java)
        `when`(mockBaseAction.extras).thenReturn(mockWeatherBundle)
        return SmartspaceTarget.Builder(
                "targetWithWeatherExtras$id",
                ComponentName("testpackage", "testclass$id"),
                userHandle,
            )
            .setSensitive(false)
            .setFeatureType(SmartspaceTarget.FEATURE_WEATHER)
            .setBaseAction(mockBaseAction)
            .setExpiryTimeMillis(SMARTSPACE_EXPIRY_TIME)
            .setCreationTimeMillis(SMARTSPACE_CREATION_TIME)
            .build()
    }

    private fun setAllowPrivateNotifications(user: UserHandle, value: Boolean) {
        `when`(
                secureSettings.getIntForUser(
                    eq(PRIVATE_LOCKSCREEN_SETTING),
                    anyInt(),
                    eq(user.identifier),
                )
            )
            .thenReturn(if (value) 1 else 0)
    }

    private fun setShowNotifications(user: UserHandle, value: Boolean) {
        `when`(
                secureSettings.getIntForUser(
                    eq(NOTIF_ON_LOCKSCREEN_SETTING),
                    anyInt(),
                    eq(user.identifier),
                )
            )
            .thenReturn(if (value) 1 else 0)
    }

    private fun setShowMediaControls(user: UserHandle, value: Boolean) {
        `when`(
                secureSettings.getBoolForUser(
                    eq(Settings.Secure.MEDIA_CONTROLS_LOCK_SCREEN),
                    anyBoolean(),
                    eq(user.identifier),
                )
            )
            .thenReturn(value)
    }

    // Separate function for the date view, which implements a specific subset of all functions.
    private fun createDateSmartspaceView(): SmartspaceView {
        return spy(
            object : View(context), SmartspaceView {
                override fun registerDataProvider(plugin: BcSmartspaceDataPlugin?) {}

                override fun setPrimaryTextColor(color: Int) {}

                override fun setUiSurface(uiSurface: String) {}

                override fun setBgHandler(bgHandler: Handler?) {}

                override fun setTimeChangedDelegate(
                    delegate: BcSmartspaceDataPlugin.TimeChangedDelegate?
                ) {}

                override fun setDozeAmount(amount: Float) {}

                override fun setFalsingManager(falsingManager: FalsingManager?) {}

                override fun setDnd(image: Drawable?, description: String?) {}

                override fun setNextAlarm(image: Drawable?, description: String?) {}
            }
        )
    }

    // Separate function for the weather view, which implements a specific subset of all functions.
    private fun createWeatherSmartspaceView(): SmartspaceView {
        return spy(
            object : View(context), SmartspaceView {
                override fun registerDataProvider(plugin: BcSmartspaceDataPlugin?) {}

                override fun setPrimaryTextColor(color: Int) {}

                override fun setUiSurface(uiSurface: String) {}

                override fun setBgHandler(bgHandler: Handler?) {}

                override fun setTimeChangedDelegate(
                    delegate: BcSmartspaceDataPlugin.TimeChangedDelegate?
                ) {}

                override fun setDozeAmount(amount: Float) {}

                override fun setFalsingManager(falsingManager: FalsingManager?) {}
            }
        )
    }

    private fun createSmartspaceView(): SmartspaceView {
        return spy(
            object : View(context), SmartspaceView {
                override fun registerDataProvider(plugin: BcSmartspaceDataPlugin?) {}

                override fun registerConfigProvider(plugin: BcSmartspaceConfigPlugin?) {}

                override fun setPrimaryTextColor(color: Int) {}

                // This is needed because `verify(smartspaceView, never())` doesn't work with the
                // interface default method.
                override fun setHighContrastBackgroundColor(wallpaperColorHints: Int) {}

                override fun setUiSurface(uiSurface: String) {}

                override fun setBgHandler(bgHandler: Handler?) {}

                override fun setTimeChangedDelegate(
                    delegate: BcSmartspaceDataPlugin.TimeChangedDelegate?
                ) {}

                override fun setDozeAmount(amount: Float) {}

                override fun setKeyguardBypassEnabled(enabled: Boolean) {}

                override fun setFalsingManager(falsingManager: FalsingManager?) {}

                override fun setDnd(image: Drawable?, description: String?) {}

                override fun setNextAlarm(image: Drawable?, description: String?) {}

                override fun setMediaTarget(target: SmartspaceTarget?) {}

                override fun getSelectedPage(): Int {
                    return -1
                }

                override fun getCurrentCardTopPadding(): Int {
                    return 0
                }

                override fun setHorizontalPaddings(horizontalPadding: Int) {}
            }
        )
    }
}

private const val PRIVATE_LOCKSCREEN_SETTING =
    Settings.Secure.LOCK_SCREEN_ALLOW_PRIVATE_NOTIFICATIONS
private const val NOTIF_ON_LOCKSCREEN_SETTING = Settings.Secure.LOCK_SCREEN_SHOW_NOTIFICATIONS
