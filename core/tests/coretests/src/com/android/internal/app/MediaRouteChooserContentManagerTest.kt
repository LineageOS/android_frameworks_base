/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.internal.app

import android.companion.virtualdevice.flags.Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.hardware.devicestate.DeviceStateManager
import android.hardware.devicestate.feature.flags.Flags as deviceStateFlags
import android.media.MediaRouter
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import android.testing.TestableLooper.RunWithLooper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import com.android.internal.R
import com.android.media.flags.Flags
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWithLooper(setAsMainLooper = true)
@RunWith(AndroidJUnit4::class)
class MediaRouteChooserContentManagerTest {
    @get:Rule val setFlagsRule = SetFlagsRule()

    private val context: Context = getInstrumentation().context

    @Test
    fun bindViews_showProgressBarWhenEmptyTrue_progressBarVisible() {
        val delegate =
            mock<MediaRouteChooserContentManager.Delegate> {
                on { showProgressBarWhenEmpty() } doReturn true
            }
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        assertThat(containerView.findViewById<View>(R.id.media_route_progress_bar).visibility)
            .isEqualTo(View.VISIBLE)
    }

    @Test
    fun bindViews_showProgressBarWhenEmptyFalse_progressBarNotVisible() {
        val delegate =
            mock<MediaRouteChooserContentManager.Delegate> {
                on { showProgressBarWhenEmpty() } doReturn false
            }
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)
        val emptyView = containerView.findViewById<View>(android.R.id.empty)
        val emptyViewLayout = emptyView.layoutParams as? LinearLayout.LayoutParams

        assertThat(containerView.findViewById<View>(R.id.media_route_progress_bar).visibility)
            .isEqualTo(View.GONE)
        assertThat(emptyView.visibility).isEqualTo(View.VISIBLE)
        assertThat(emptyViewLayout?.gravity).isEqualTo(Gravity.CENTER)
    }

    @Test
    fun onFilterRoute_routeDefault_returnsFalse() {
        val delegate: MediaRouteChooserContentManager.Delegate = mock()
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        val route: MediaRouter.RouteInfo =
            mock<MediaRouter.RouteInfo> { on { isDefault } doReturn true }

        assertThat(contentManager.onFilterRoute(route)).isEqualTo(false)
    }

    @Test
    fun onFilterRoute_routeNotEnabled_returnsFalse() {
        val delegate: MediaRouteChooserContentManager.Delegate = mock()
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        val route: MediaRouter.RouteInfo =
            mock<MediaRouter.RouteInfo> { on { isEnabled } doReturn false }

        assertThat(contentManager.onFilterRoute(route)).isEqualTo(false)
    }

    @Test
    fun onFilterRoute_routeNotMatch_returnsFalse() {
        val delegate: MediaRouteChooserContentManager.Delegate = mock()
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        val route: MediaRouter.RouteInfo =
            mock<MediaRouter.RouteInfo> { on { matchesTypes(anyInt()) } doReturn false }

        assertThat(contentManager.onFilterRoute(route)).isEqualTo(false)
    }

    @Test
    fun onFilterRoute_returnsTrue() {
        val delegate: MediaRouteChooserContentManager.Delegate = mock()
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        val route: MediaRouter.RouteInfo =
            mock<MediaRouter.RouteInfo> {
                on { isDefault } doReturn false
                on { isEnabled } doReturn true
                on { matchesTypes(anyInt()) } doReturn true
            }

        assertThat(contentManager.onFilterRoute(route)).isEqualTo(true)
    }

    @Test
    fun onAttachedToWindow() {
        val delegate: MediaRouteChooserContentManager.Delegate = mock()
        val mediaRouter: MediaRouter = mock()
        val layoutInflater: LayoutInflater = mock()
        val resources: Resources =
            mock<Resources> {
                on { getString(R.string.config_shareCastPackage) } doReturn SHARE_CAST_PACKAGE_NAME
                on { getString(R.string.config_shareCastRouteId) } doReturn SHARE_CAST_ID
            }
        val context: Context =
            mock<Context> {
                on { getSystemServiceName(MediaRouter::class.java) } doReturn
                    Context.MEDIA_ROUTER_SERVICE
                on { getSystemService(MediaRouter::class.java) } doReturn mediaRouter
                on { getSystemService(Context.LAYOUT_INFLATER_SERVICE) } doReturn layoutInflater
                on { getResources() } doReturn resources
            }
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        contentManager.bindViews(inflateMediaRouteChooserDialog())
        contentManager.routeTypes = MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY

        contentManager.onAttachedToWindow()

        verify(mediaRouter)
            .addCallback(
                eq(MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY),
                any(),
                eq(MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN),
            )
    }

    @Test
    fun onDetachedFromWindow() {
        val delegate: MediaRouteChooserContentManager.Delegate = mock()
        val layoutInflater: LayoutInflater = mock()
        val mediaRouter: MediaRouter = mock()
        val resources: Resources =
            mock<Resources> {
                on { getString(R.string.config_shareCastPackage) } doReturn SHARE_CAST_PACKAGE_NAME
                on { getString(R.string.config_shareCastRouteId) } doReturn SHARE_CAST_ID
            }
        val context: Context =
            mock<Context> {
                on { getSystemServiceName(MediaRouter::class.java) } doReturn
                    Context.MEDIA_ROUTER_SERVICE
                on { getSystemService(MediaRouter::class.java) } doReturn mediaRouter
                on { getSystemService(Context.LAYOUT_INFLATER_SERVICE) } doReturn layoutInflater
                on { getResources() } doReturn resources
            }
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        contentManager.bindViews(inflateMediaRouteChooserDialog())

        contentManager.onDetachedFromWindow()

        verify(mediaRouter).removeCallback(any())
    }

    @Test
    fun setRouteTypes() {
        val delegate: MediaRouteChooserContentManager.Delegate = mock()
        val mediaRouter: MediaRouter = mock()
        val layoutInflater: LayoutInflater = mock()
        val resources: Resources =
            mock<Resources> {
                on { getString(R.string.config_shareCastPackage) } doReturn SHARE_CAST_PACKAGE_NAME
                on { getString(R.string.config_shareCastRouteId) } doReturn SHARE_CAST_ID
            }
        val context: Context =
            mock<Context> {
                on { getSystemServiceName(MediaRouter::class.java) } doReturn
                    Context.MEDIA_ROUTER_SERVICE
                on { getSystemService(MediaRouter::class.java) } doReturn mediaRouter
                on { getSystemService(Context.LAYOUT_INFLATER_SERVICE) } doReturn layoutInflater
                on { getResources() } doReturn resources
            }
        val contentManager = MediaRouteChooserContentManager(context, delegate)
        contentManager.bindViews(inflateMediaRouteChooserDialog())
        contentManager.onAttachedToWindow()

        contentManager.routeTypes = MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY

        assertThat(contentManager.routeTypes).isEqualTo(MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY)
        verify(mediaRouter)
            .addCallback(
                eq(MediaRouter.ROUTE_TYPE_REMOTE_DISPLAY),
                any(),
                eq(MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN),
            )
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    fun onAttachedToWindow_shareCastFlagIsEnabledRouteIdMatchConfig_shareCastButtonEnabled() {
        val contentManager =
            setupContentManager(shareCastRouteIdCorrectFormat = true, shareCastConfigReady = true)
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(0)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.VISIBLE)
        assertThat(shareCast.isEnabled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    fun onAttachedToWindow_shareCastConfigNotReady_shareCastButtonNotVisible() {
        val contentManager =
            setupContentManager(shareCastRouteIdCorrectFormat = false, shareCastConfigReady = false)
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(1)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    fun onAttachedToWindow_shareCastConfigReadyButRouteIdNotMatch_shareCastButtonDisabled() {
        val contentManager =
            setupContentManager(shareCastRouteIdCorrectFormat = false, shareCastConfigReady = true)
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(1)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.VISIBLE)
        assertThat(shareCast.isEnabled).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    fun onAttachedToWindow_shareCastConfigReadyButRouteNotIncluded_shareCastButtonDisabled() {
        val contentManager = setupContentManager(shareCastConfigReady = true)
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(1)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.VISIBLE)
        assertThat(shareCast.isEnabled).isFalse()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    fun onAttachedToWindow_showShareCastButtonFalse_shareCastButtonNotVisible() {
        val contentManager =
            setupContentManager(
                shareCastRouteIdCorrectFormat = true,
                shareCastConfigReady = true,
                showShareCastButton = false,
            )
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(0)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.GONE)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    fun onAttachedToWindow_shareCastConfigReadyButShareCastFlagIsDisabled_shareCastButtonNotVisible() {
        val contentManager = setupContentManager(shareCastConfigReady = true)
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(1)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    fun onAttachedToWindow_isTablet_shareCastButtonNotVisible() {
        val contentManager =
            setupContentManager(
                shareCastRouteIdCorrectFormat = true,
                shareCastConfigReady = true,
                isLargeScreen = true,
            )
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(0)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    fun onAttachedToWindow_isDesktop_shareCastButtonNotVisible() {
        val contentManager =
            setupContentManager(
                shareCastRouteIdCorrectFormat = true,
                shareCastConfigReady = true,
                isDesktop = true,
            )
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(0)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    @EnableFlags(Flags.FLAG_ALLOW_SHARE_CAST_FOLDABLE_PHONE_IN_MEDIA_CHOOSER_DIALOG)
    @DisableFlags(deviceStateFlags.FLAG_DEVICE_STATE_PROPERTY_MIGRATION)
    fun onAttachedToWindow_isFoldableAndAllowShareCastFoldablePhone_shareCastButtonEnabled() {
        val contentManager =
            setupContentManager(
                shareCastRouteIdCorrectFormat = true,
                shareCastConfigReady = true,
                isFoldable = true,
            )
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(0)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.VISIBLE)
        assertThat(shareCast.isEnabled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    @DisableFlags(Flags.FLAG_ALLOW_SHARE_CAST_FOLDABLE_PHONE_IN_MEDIA_CHOOSER_DIALOG)
    @DisableFlags(deviceStateFlags.FLAG_DEVICE_STATE_PROPERTY_MIGRATION)
    fun onAttachedToWindow_isFoldableAndNotAllowShareCastFoldablePhone_shareCastButtonNotVisible() {
        val contentManager =
            setupContentManager(
                shareCastRouteIdCorrectFormat = true,
                shareCastConfigReady = true,
                isFoldable = true,
            )
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(0)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.GONE)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    @EnableFlags(Flags.FLAG_ALLOW_SHARE_CAST_FOLDABLE_PHONE_IN_MEDIA_CHOOSER_DIALOG)
    @DisableFlags(deviceStateFlags.FLAG_DEVICE_STATE_PROPERTY_MIGRATION)
    fun onAttachedToWindow_isUnfoldedFoldableAndAllowShareCastFoldablePhone_shareCastButtonEnabled() {
        val contentManager =
            setupContentManager(
                shareCastRouteIdCorrectFormat = true,
                shareCastConfigReady = true,
                isFoldable = true,
                isLargeScreen = true,
            )
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(0)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.VISIBLE)
        assertThat(shareCast.isEnabled).isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_SHARE_CAST_IN_MEDIA_CHOOSER_DIALOG)
    @DisableFlags(Flags.FLAG_ALLOW_SHARE_CAST_FOLDABLE_PHONE_IN_MEDIA_CHOOSER_DIALOG)
    @DisableFlags(deviceStateFlags.FLAG_DEVICE_STATE_PROPERTY_MIGRATION)
    fun onAttachedToWindow_isUnfoldedFoldableAndNotAllowShareCastFoldablePhone_shareCastButtonNotVisible() {
        val contentManager =
            setupContentManager(
                shareCastRouteIdCorrectFormat = true,
                shareCastConfigReady = true,
                isFoldable = true,
                isLargeScreen = true,
            )
        val containerView = inflateMediaRouteChooserDialog()
        contentManager.bindViews(containerView)

        contentManager.onAttachedToWindow()

        val mediaRouteList = containerView.findViewById<View>(R.id.media_route_list) as ListView
        assertThat(mediaRouteList.adapter.getCount()).isEqualTo(0)
        val shareCast = containerView.findViewById<View>(R.id.media_route_cast_to_others_button)
        assertThat(shareCast.visibility).isEqualTo(View.GONE)
    }

    private fun inflateMediaRouteChooserDialog(): View {
        val layoutId =
            if (android.companion.virtualdevice.flags.Flags.supportSingleAppMirroring()) {
                R.layout.media_route_chooser_dialog_with_consent
            } else {
                R.layout.media_route_chooser_dialog
            }
        val view = LayoutInflater.from(context).inflate(layoutId, null, false)
        view.findViewById<View>(R.id.media_route_cast_to_others_button)?.stateListAnimator = null
        return view
    }

    @Test
    @EnableFlags(FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    fun inflateMediaRouteChooserDialog_withFlagEnabled_inflatesConsentContainerAndText() {
        val containerView = inflateMediaRouteChooserDialog()
        val consentContainer = containerView.findViewById<View>(R.id.media_route_consent_container)
        val consentText = containerView.findViewById<TextView>(R.id.media_route_consent_text)

        assertThat(consentContainer).isNotNull()
        assertThat(consentText).isNotNull()
        assertThat(consentText.text.toString())
            .isEqualTo(context.getString(R.string.media_route_chooser_consent_description))
    }

    private fun setupContentManager(
        shareCastRouteIdCorrectFormat: Boolean = false,
        shareCastConfigReady: Boolean = false,
        showShareCastButton: Boolean = true,
        isLargeScreen: Boolean = false,
        isDesktop: Boolean = false,
        isFoldable: Boolean = false,
    ): MediaRouteChooserContentManager {
        val configuration = Configuration()
        configuration.smallestScreenWidthDp =
            if (isLargeScreen) SMALLEST_TABLET_SCREEN_WIDTH
            else Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED
        val routeId = if (shareCastRouteIdCorrectFormat) SHARE_CAST_ROUTE_ID else INCORRECT_ROUTE_ID
        val delegate: MediaRouteChooserContentManager.Delegate = mock {
            on { showShareCastButton() } doReturn showShareCastButton
        }
        val layoutInflater = LayoutInflater.from(context)
        val route: MediaRouter.RouteInfo =
            mock<MediaRouter.RouteInfo> {
                on { isDefault } doReturn false
                on { isEnabled } doReturn true
                on { matchesTypes(anyInt()) } doReturn true
                on { getName() } doReturn SHARE_CAST_ROUTE_NAME
                on { getRouteId() } doReturn routeId
            }
        val mediaRouter: MediaRouter =
            mock<MediaRouter> {
                on { getRouteCount() } doReturn 1
                on { getRouteAt(anyInt()) } doReturn route
            }
        val resources: Resources =
            mock<Resources> {
                on { getString(R.string.config_shareCastPackage) } doReturn
                    if (shareCastConfigReady) SHARE_CAST_PACKAGE_NAME else ""
                on { getString(R.string.config_shareCastRouteId) } doReturn
                    if (shareCastConfigReady) SHARE_CAST_ID else ""
                on { getConfiguration() } doReturn configuration
                on { getIntArray(R.array.config_foldedDeviceStates) } doReturn
                    if (isFoldable) intArrayOf(1) else intArrayOf()
            }
        val packageManager: PackageManager =
            mock<PackageManager> {
                on { hasSystemFeature(PackageManager.FEATURE_PC) } doReturn
                    if (isDesktop) true else false
            }
        val mockContext: Context =
            mock<Context> {
                on { getSystemServiceName(MediaRouter::class.java) } doReturn
                    Context.MEDIA_ROUTER_SERVICE
                on { getSystemService(MediaRouter::class.java) } doReturn mediaRouter
                on { getSystemService(Context.LAYOUT_INFLATER_SERVICE) } doReturn layoutInflater
                on { getResources() } doReturn resources
                on { getPackageManager() } doReturn packageManager
                on { getSystemService(Context.DEVICE_STATE_SERVICE) } doReturn DeviceStateManager()
            }
        val contentManager = MediaRouteChooserContentManager(mockContext, delegate)
        return contentManager
    }

    private companion object {
        const val SHARE_CAST_ID = "Share-Cast-Route-Id"
        const val SHARE_CAST_PACKAGE_NAME = "com.google.gms"
        const val SHARE_CAST_ROUTE_ID = SHARE_CAST_PACKAGE_NAME + ":" + SHARE_CAST_ID
        const val INCORRECT_ROUTE_ID = ":" + SHARE_CAST_ROUTE_ID
        const val SHARE_CAST_ROUTE_NAME = "<Share Cast>"
        const val SMALLEST_TABLET_SCREEN_WIDTH = 600
    }
}
