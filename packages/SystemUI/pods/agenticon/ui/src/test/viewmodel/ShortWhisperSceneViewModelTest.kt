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

@file:Suppress("FunctionName")

package com.android.systemui.agenticon.ui.viewmodel

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.hardware.HardwareBuffer
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.set
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.agenticon.domain.interactor.agentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeAgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.fakeShortWhisperSceneInteractor
import com.android.systemui.agenticon.domain.interactor.shortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.model.AgentIconStl
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.shared.model.WhisperDismissReason
import com.android.systemui.agenticon.ui.R as AgentIconR
import com.android.systemui.agenticon.ui.model.WhisperBackground
import com.android.systemui.classifier.fakeFalsingManager
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.plugins.activityStarter
import com.android.systemui.res.R
import com.android.systemui.testKosmosNew
import com.android.systemui.wallpaper.fakeWallpaperColorsWrapper
import com.android.systemui.wallpaper.wallpaperColorsWrapper
import com.google.common.truth.Truth.assertThat
import org.junit.Assume
import org.junit.Before
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
@SuppressLint("VisibleForTests")
class ShortWhisperSceneViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmosNew()

    private val Kosmos.underTest by Kosmos.Fixture { shortWhisperSceneViewModelImpl }

    private val clickIntent by lazy {
        PendingIntent.getActivity(
            context,
            0,
            Intent("test_whisper_action"),
            PendingIntent.FLAG_IMMUTABLE,
        )
    }

    @Before
    fun setUp() {
        kosmos.shortWhisperSceneInteractor = kosmos.fakeShortWhisperSceneInteractor
    }

    @Test
    fun launchAgentClickAction_withBounds_launchesClickActionWithSourceBounds() = kosmos.runTest {
        val bounds = Rect(15, 25, 35, 45)
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.PendingIntent(clickIntent)

        underTest.launchAgentClickAction(bounds)

        val fillInIntentCaptor = argumentCaptor<Intent>()
        verify(activityStarter)
            .postStartActivityDismissingKeyguard(eq(clickIntent), fillInIntentCaptor.capture())
        assertThat(fillInIntentCaptor.firstValue.sourceBounds).isEqualTo(bounds)
    }

    @Test
    fun launchAgentClickAction_withoutBounds_launchesClickAction() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.PendingIntent(clickIntent)

        underTest.launchAgentClickAction()

        verify(activityStarter)
            .postStartActivityDismissingKeyguard(eq(clickIntent), eq<Intent?>(null))
    }

    @Test
    fun launchAgentClickAction_pendingIntent_dismissesWhisper() = kosmos.runTest {
        kosmos.agentIconInteractor = kosmos.fakeAgentIconInteractor
        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.PendingIntent(clickIntent)

        underTest.launchAgentClickAction()

        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.Icon)
    }

    // Currently, whispers should only show when the device is unlocked and falsing isn't relevant.
    // But, add a test in case that spec changes in the future.
    @Test
    fun launchAgentClickAction_pendingIntent_falsingOn_doesNotDismissWhisper() = kosmos.runTest {
        kosmos.agentIconInteractor = kosmos.fakeAgentIconInteractor
        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.PendingIntent(clickIntent)
        fakeFalsingManager.setFalseTap(true)

        underTest.launchAgentClickAction()

        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.ShortWhisper)
    }

    @Test
    fun launchAgentClickAction_callback_dismissesWhisper() = kosmos.runTest {
        kosmos.agentIconInteractor = kosmos.fakeAgentIconInteractor
        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.Callback {}

        underTest.launchAgentClickAction()

        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun dismiss_dismissesWhisper() = kosmos.runTest {
        kosmos.agentIconInteractor = kosmos.fakeAgentIconInteractor
        fakeAgentIconInteractor.stlState.snapTo(AgentIconStl.Scenes.ShortWhisper)

        underTest.dismiss(reason = WhisperDismissReason.USER_SWIPE)

        assertThat(fakeAgentIconInteractor.stlState.currentScene)
            .isEqualTo(AgentIconStl.Scenes.Icon)
    }

    @Test
    fun loadBackground_nullBackground_returnsDefault() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.background = null

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isEqualTo(WhisperBackground.Default)
    }

    @Test
    fun loadBackground_invalidPackage_returnsDefault() = kosmos.runTest {
        val icon = Icon.createWithResource(context, android.R.drawable.ic_menu_add)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Test Background",
                appPackageName = "",
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isEqualTo(WhisperBackground.Default)
    }

    /** Regression test for b/540820485. */
    @Test
    fun loadBackground_png_returnsCustom() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = Icon.createWithResource(context, R.drawable.dessert_honeycomb),
                contentDescription = "PNG Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isInstanceOf(WhisperBackground.Custom::class.java)
    }

    /** Regression test for b/540820485. */
    @Test
    fun loadBackground_wallpaperColorsException_drawable_returnsDefault() = kosmos.runTest {
        kosmos.wallpaperColorsWrapper = fakeWallpaperColorsWrapper
        kosmos.fakeWallpaperColorsWrapper.exceptionToThrow = RuntimeException("Test Exception")

        val icon = Icon.createWithResource(context, R.drawable.ic_lock)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Test Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isEqualTo(WhisperBackground.Default)
    }

    /** Regression test for b/540820485. */
    @Test
    fun loadBackground_wallpaperColorsException_bitmap_returnsDefault() = kosmos.runTest {
        kosmos.wallpaperColorsWrapper = fakeWallpaperColorsWrapper
        fakeWallpaperColorsWrapper.exceptionToThrow = RuntimeException("Test Exception")

        val icon = Icon.createWithResource(context, R.drawable.dessert_honeycomb)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Test Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isEqualTo(WhisperBackground.Default)
    }

    @Test
    fun loadBackground_bitmap_whiteBackground_returnsCustomWithBlackText() = kosmos.runTest {
        val bitmap = createSolidBitmap(AndroidColor.WHITE)
        val icon = Icon.createWithBitmap(bitmap)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Light Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isInstanceOf(WhisperBackground.Custom::class.java)
        val custom = result as WhisperBackground.Custom
        assertThat(custom.textColor).isEqualTo(Color.Black)
        assertThat(custom.backgroundDrawable).isNotNull()
        assertThat(custom.primaryWallpaperColor).isEqualTo(Color.White)
    }

    @Test
    fun loadBackground_bitmap_blackBackground_returnsCustomWithWhiteText() = kosmos.runTest {
        val bitmap = createSolidBitmap(AndroidColor.BLACK)
        val icon = Icon.createWithBitmap(bitmap)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Dark Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isInstanceOf(WhisperBackground.Custom::class.java)
        val custom = result as WhisperBackground.Custom
        assertThat(custom.textColor).isEqualTo(Color.White)
        assertThat(custom.backgroundDrawable).isNotNull()
        assertThat(custom.primaryWallpaperColor).isEqualTo(Color.Black)
    }

    @Test
    fun loadBackground_bitmap_lightBlueBackground_returnsCustomWithBlackText() = kosmos.runTest {
        val lightBlue = AndroidColor.rgb(200, 230, 255)
        val bitmap = createSolidBitmap(lightBlue)
        val icon = Icon.createWithBitmap(bitmap)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Light Blue Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isInstanceOf(WhisperBackground.Custom::class.java)
        val custom = result as WhisperBackground.Custom
        assertThat(custom.textColor).isEqualTo(Color.Black)
        assertThat(custom.backgroundDrawable).isNotNull()
        assertThat(custom.primaryWallpaperColor).isEqualTo(Color(lightBlue))
    }

    @Test
    fun loadBackground_bitmap_darkBlueBackground_returnsCustomWithWhiteText() = kosmos.runTest {
        val darkBlue = AndroidColor.rgb(60, 70, 130)
        val bitmap = createSolidBitmap(darkBlue)
        val icon = Icon.createWithBitmap(bitmap)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Dark Blue Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isInstanceOf(WhisperBackground.Custom::class.java)
        val custom = result as WhisperBackground.Custom
        assertThat(custom.textColor).isEqualTo(Color.White)
        assertThat(custom.backgroundDrawable).isNotNull()
        assertThat(custom.primaryWallpaperColor).isEqualTo(Color(darkBlue))
    }

    /** Regression test for b/546074830. */
    @Test
    fun loadBackground_bitmap_lightAccentColor_returnsCustomWithBlackText() = kosmos.runTest {
        val lightPink = AndroidColor.rgb(0xff, 0xb8, 0xd5)
        val bitmap = createSolidBitmap(lightPink)
        val icon = Icon.createWithBitmap(bitmap)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Light Pink Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isInstanceOf(WhisperBackground.Custom::class.java)
        val custom = result as WhisperBackground.Custom
        assertThat(custom.textColor).isEqualTo(Color.Black)
        assertThat(custom.backgroundDrawable).isNotNull()
        assertThat(custom.primaryWallpaperColor).isEqualTo(Color(lightPink))
    }

    /** Regression test for b/546074830. */
    @Test
    fun loadBackground_bitmap_darkAccentColor_returnsCustomWithWhiteText() = kosmos.runTest {
        val darkPink = AndroidColor.rgb(0x71, 0x45, 0x59)
        val bitmap = createSolidBitmap(darkPink)
        val icon = Icon.createWithBitmap(bitmap)
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Dark Pink Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isInstanceOf(WhisperBackground.Custom::class.java)
        val custom = result as WhisperBackground.Custom
        assertThat(custom.textColor).isEqualTo(Color.White)
        assertThat(custom.backgroundDrawable).isNotNull()
        assertThat(custom.primaryWallpaperColor).isEqualTo(Color(darkPink))
    }

    @Test
    @Ignore("b/550262189")
    fun loadBackground_resource_lightBackground_returnsCustomWithBlackText() = kosmos.runTest {
        // This drawable has a hard-coded color background (as opposed to being based on dynamic
        // theme)
        val icon =
            Icon.createWithResource(
                context,
                R.drawable.accessibility_window_magnification_drag_handle_background,
            )
        fakeShortWhisperSceneInteractor.background =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Resource Background",
                appPackageName = context.packageName,
                userId = context.userId,
            )

        val result = underTest.loadBackground(context, DIMENSIONS)

        assertThat(result).isInstanceOf(WhisperBackground.Custom::class.java)
        val custom = result as WhisperBackground.Custom
        assertThat(custom.backgroundDrawable).isNotNull()
        assertThat(custom.textColor).isEqualTo(Color.White)
    }

    @Test
    fun hasClickAction_correctValue() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.Callback({})
        assertThat(underTest.hasClickAction).isTrue()

        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.PendingIntent(clickIntent)
        assertThat(underTest.hasClickAction).isTrue()

        fakeShortWhisperSceneInteractor.clickAction = null
        assertThat(underTest.hasClickAction).isFalse()
    }

    // Currently, whispers should only show when the device is unlocked and falsing isn't relevant.
    // But, add a test in case that spec changes in the future.
    @Test
    fun onClick_falsingOn_clickNotProcessed() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.clickAction = EventClickAction.PendingIntent(clickIntent)

        fakeFalsingManager.setFalseTap(true)

        underTest.launchAgentClickAction(null)

        verify(activityStarter, never())
            .postStartActivityDismissingKeyguard(eq(clickIntent), eq<Intent?>(null))
    }

    @Test
    fun loadIconDrawable_black_isTintableTrue() = kosmos.runTest {
        val loadedDrawable =
            underTest.loadIconDrawable(
                context,
                createUntrustedIcon(createSolidBitmap(AndroidColor.BLACK)),
                DIMENSIONS,
            )

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isTrue()
    }

    @Test
    fun loadIconDrawable_transparent_isTintableTrue() = kosmos.runTest {
        val loadedDrawable =
            underTest.loadIconDrawable(
                context,
                createUntrustedIcon(createSolidBitmap(AndroidColor.TRANSPARENT)),
                DIMENSIONS,
            )

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isTrue()
    }

    @Test
    fun loadIconDrawable_whiteOrTransparent_isTintableTrue() = kosmos.runTest {
        val bitmap = createBitmap(DEFAULT_BITMAP_SIZE, DEFAULT_BITMAP_SIZE)
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                bitmap[x, y] =
                    if (y < bitmap.height / 2) AndroidColor.TRANSPARENT else AndroidColor.WHITE
            }
        }

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isTrue()
    }

    @Test
    fun loadIconDrawable_gray_isTintableTrue() = kosmos.runTest {
        val loadedDrawable =
            underTest.loadIconDrawable(
                context,
                createUntrustedIcon(createSolidBitmap(AndroidColor.GRAY)),
                DIMENSIONS,
            )

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isTrue()
    }

    @Test
    fun loadIconDrawable_hardwareConfig_small_noCrash() = kosmos.runTest {
        val hardwareBuffer =
            HardwareBuffer.create(
                /* width= */ ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE - 10,
                /* height= */ ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE - 10,
                /* format= */ HardwareBuffer.RGBA_8888,
                /* layers= */ 1,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE,
            )
        val bitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, null)

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap!!), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        // No need to assert isTintable, just need to make sure the method didn't crash and
        // something was returned.
    }

    @Test
    fun loadIconDrawable_hardwareConfig_big_noCrash() = kosmos.runTest {
        val hardwareBuffer =
            HardwareBuffer.create(
                /* width= */ ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE + 10,
                /* height= */ ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE + 10,
                /* format= */ HardwareBuffer.RGBA_8888,
                /* layers= */ 1,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE,
            )
        val bitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, null)

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap!!), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        // No need to assert isTintable, just need to make sure the method didn't crash and
        // something was returned.
    }

    @Test
    fun loadIconDrawable_recycledBitmap_small_noCrash() = kosmos.runTest {
        val bitmap =
            createSolidBitmap(
                AndroidColor.BLACK,
                width = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE - 10,
                height = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE - 10,
            )
        val icon = Icon.createWithBitmap(bitmap)
        val untrustedIcon =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Test Icon",
                appPackageName = context.packageName,
                userId = context.userId,
            )
        icon.bitmap.recycle()

        val loadedDrawable = underTest.loadIconDrawable(context, untrustedIcon, DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        // No need to assert isTintable, just need to make sure the method didn't crash and
        // something was returned.
    }

    @Test
    fun loadIconDrawable_recycledBitmap_big_noCrash() = kosmos.runTest {
        val bitmap =
            createSolidBitmap(
                AndroidColor.BLACK,
                width = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE + 10,
                height = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE + 10,
            )
        val icon = Icon.createWithBitmap(bitmap)
        val untrustedIcon =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Test Icon",
                appPackageName = context.packageName,
                userId = context.userId,
            )
        icon.bitmap.recycle()

        val loadedDrawable = underTest.loadIconDrawable(context, untrustedIcon, DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        // No need to assert isTintable, just need to make sure the method didn't crash and
        // something was returned.
    }

    @Test
    fun loadIconDrawable_alpha8Config_isTintableTrue() = kosmos.runTest {
        val bitmap =
            createBitmap(DEFAULT_BITMAP_SIZE, DEFAULT_BITMAP_SIZE, config = Bitmap.Config.ALPHA_8)
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                // Even if we set color here, the ALPHA_8 config should remove it and leave just
                // alpha
                bitmap[x, y] = AndroidColor.argb(x % 255, x % 255, y % 255, y % 255)
            }
        }

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isTrue()
    }

    @Test
    fun loadIconDrawable_singleColorNonGrayscale_isTintableFalse() = kosmos.runTest {
        val loadedDrawable =
            underTest.loadIconDrawable(
                context,
                createUntrustedIcon(createSolidBitmap(AndroidColor.RED)),
                DIMENSIONS,
            )

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isFalse()
    }

    // Verifies that non-square bitmaps are correctly scaled down and all pixels are still analyzed
    @Test
    fun loadIconDrawable_portraitShape_multiColorInBottomHalf_isTintableFalse() = kosmos.runTest {
        // Robolectric tests don't correctly implement the scaling of a bitmap to a canvas, which is
        // required for this test to work.
        Assume.assumeFalse(isRobolectricTest())

        val width = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE + 30
        val height = width * 3
        val bitmap = createBitmap(width, height)
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap[x, y] = if (y > height * 2 / 3) AndroidColor.BLACK else AndroidColor.WHITE
            }
        }

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isFalse()
    }

    // Verifies that non-square bitmaps are correctly scaled down and all pixels are still analyzed
    @Test
    fun loadIconDrawable_landscapeShape_multiColorInBottomHalf_isTintableFalse() = kosmos.runTest {
        // Robolectric tests don't correctly implement the scaling of a bitmap to a canvas, which is
        // required for this test to work.
        Assume.assumeFalse(isRobolectricTest())

        val height = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE + 30
        val width = height * 3
        val bitmap = createBitmap(width, height)
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap[x, y] = if (x > width * 2 / 3) AndroidColor.BLACK else AndroidColor.WHITE
            }
        }

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isFalse()
    }

    @Test
    fun loadIconDrawable_multiColorGrayscale_isTintableFalse() = kosmos.runTest {
        // Robolectric tests don't correctly implement the scaling of a bitmap to a canvas, which is
        // required for this test to work.
        Assume.assumeFalse(isRobolectricTest())

        val bitmap = createBitmap(DEFAULT_BITMAP_SIZE, DEFAULT_BITMAP_SIZE)
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                bitmap[x, y] = if (y < bitmap.height / 2) AndroidColor.BLACK else AndroidColor.WHITE
            }
        }

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isFalse()
    }

    @Test
    fun loadIconDrawable_multiColorNonGrayscale_isTintableFalse() = kosmos.runTest {
        val bitmap = createBitmap(DEFAULT_BITMAP_SIZE, DEFAULT_BITMAP_SIZE)
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                bitmap[x, y] = if (y < bitmap.height / 2) AndroidColor.RED else AndroidColor.BLUE
            }
        }

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isFalse()
    }

    @Test
    fun loadIconDrawable_smallBitmap_isTintableTrue() = kosmos.runTest {
        val width = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE - 1
        val height = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE - 2
        val bitmap = createBitmap(width, height)
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap[x, y] = if (y < height / 2) AndroidColor.DKGRAY else AndroidColor.TRANSPARENT
            }
        }

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isTrue()
    }

    @Test
    fun loadIconDrawable_smallBitmap_isTintableFalse() = kosmos.runTest {
        val width = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE - 1
        val height = ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE - 2
        val bitmap = createBitmap(width, height)
        for (x in 0 until width) {
            for (y in 0 until height) {
                bitmap[x, y] = if (y < height / 2) AndroidColor.DKGRAY else AndroidColor.LTGRAY
            }
        }

        val loadedDrawable =
            underTest.loadIconDrawable(context, createUntrustedIcon(bitmap), DIMENSIONS)

        assertThat(loadedDrawable).isNotNull()
        assertThat(loadedDrawable?.isTintable).isFalse()
    }

    @Test
    fun loadIconDrawable_emptyPackageName_returnsNull() = kosmos.runTest {
        val icon = Icon.createWithResource(context, R.drawable.ic_lock)
        val untrustedIcon =
            UntrustedIconModel(
                icon = icon,
                contentDescription = "Test Icon",
                appPackageName = "",
                userId = context.userId,
            )

        val result = underTest.loadIconDrawable(context, untrustedIcon, DIMENSIONS)

        assertThat(result).isNull()
    }

    @Test
    fun contentDescription_whenCustomDescriptionSet_returnsCustom() = kosmos.runTest {
        val custom = "Custom description"
        fakeShortWhisperSceneInteractor.contentDescription = custom
        fakeShortWhisperSceneInteractor.appName = "App"
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = "Text")

        assertThat(underTest.contentDescription).isEqualTo(custom)
    }

    @Test
    fun contentDescription_whenMainContentTextPresent_returnsFormattedWithText() = kosmos.runTest {
        val appName = "MyCoolApp"
        val text = "Task is running"
        fakeShortWhisperSceneInteractor.contentDescription = null
        fakeShortWhisperSceneInteractor.appName = appName
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = text)

        val expected =
            context.getString(AgentIconR.string.whisper_text_content_description, appName, text)
        assertThat(underTest.contentDescription).isEqualTo(expected)
    }

    @Test
    fun contentDescription_whenIconOnly_returnsFormattedIconOnly() = kosmos.runTest {
        val appName = "MyCoolApp"
        fakeShortWhisperSceneInteractor.contentDescription = null
        fakeShortWhisperSceneInteractor.appName = appName
        fakeShortWhisperSceneInteractor.mainContent = null

        val expected =
            context.getString(AgentIconR.string.whisper_icon_only_content_description, appName)
        assertThat(underTest.contentDescription).isEqualTo(expected)
    }

    @Test
    fun contentDescription_whenMainContentAndAppNameNull_returnsNull() = kosmos.runTest {
        fakeShortWhisperSceneInteractor.contentDescription = null
        fakeShortWhisperSceneInteractor.appName = null
        fakeShortWhisperSceneInteractor.mainContent = null

        assertThat(underTest.contentDescription).isNull()
    }

    @Test
    fun contentDescription_whenAppNameNull_returnsMainContent() = kosmos.runTest {
        val text = "Task is running"
        fakeShortWhisperSceneInteractor.contentDescription = null
        fakeShortWhisperSceneInteractor.appName = null
        fakeShortWhisperSceneInteractor.mainContent = EventMainContentModel(text = text)

        assertThat(underTest.contentDescription).isEqualTo(text)
    }

    private fun createUntrustedIcon(bitmap: Bitmap): UntrustedIconModel {
        return UntrustedIconModel(
            icon = Icon.createWithBitmap(bitmap),
            contentDescription = "Test Icon",
            appPackageName = context.packageName,
            userId = context.userId,
        )
    }

    private fun createSolidBitmap(
        color: Int,
        width: Int = DEFAULT_BITMAP_SIZE,
        height: Int = DEFAULT_BITMAP_SIZE,
    ): Bitmap {
        val bitmap = createBitmap(width, height)
        bitmap.eraseColor(color)
        return bitmap
    }

    companion object {
        private val DIMENSIONS = ImageLoaderDimensions()
        // By default, create bitmaps with size > maximum
        private const val DEFAULT_BITMAP_SIZE =
            ShortWhisperSceneViewModelImpl.MAXIMUM_SMALL_BITMAP_SIZE + 20
    }
}
