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

package com.android.wm.shell.splitscreen

import android.graphics.Point
import android.graphics.Rect
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.TransitionInfo
import android.window.TransitionInfo.FLAG_IS_WALLPAPER
import android.window.WindowContainerToken
import androidx.test.filters.SmallTest
import com.android.wm.shell.shared.split.SplitScreenConstants.FLAG_IS_DIVIDER_BAR
import java.util.function.Consumer
import org.hamcrest.CoreMatchers.equalTo
import org.hamcrest.MatcherAssert.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify

/**
 * Tests for [SplitTransitionAnimations].
 *
 * Usage: atest WMShellUnitTests:SplitTransitionAnimationTests
 */
@SmallTest
@RunWith(JUnit4::class)
class SplitTransitionAnimationTests {
    private lateinit var splitTransitionAnimations: SplitTransitionAnimations

    @Before
    fun setUp() {
        splitTransitionAnimations = SplitTransitionAnimations()
    }

    @Test
    fun testCalculateExitBounds() {
        // Screen: 200x200
        val leftStage = Rect(0, 0, 90, 200)
        val rightStage = Rect(110, 0, 200, 200)
        val topStage = Rect(0, 0, 200, 90)
        val bottomStage = Rect(0, 110, 200, 200)
        val fullScreen = Rect(0, 0, 200, 200)

        data class Scenario(val closing: Rect, val expanding: Rect, val expected: Rect)

        val scenarios =
            listOf(
                Scenario(leftStage, rightStage, Rect(-20, 0, -20, 200)),
                Scenario(rightStage, leftStage, Rect(220, 0, 220, 200)),
                Scenario(topStage, bottomStage, Rect(0, -20, 200, -20)),
                Scenario(bottomStage, topStage, Rect(0, 220, 200, 220)),
            )

        scenarios.forEach { scenario ->
            val result =
                splitTransitionAnimations.calculateExitBounds(
                    scenario.closing,
                    scenario.expanding,
                    fullScreen,
                )

            assertThat(result, equalTo(scenario.expected))
        }
    }

    @Test
    fun testSetupEnterWithPureRotation() {
        val startT = mock(SurfaceControl.Transaction::class.java)
        val mainRoot = mock(WindowContainerToken::class.java)
        val sideRoot = mock(WindowContainerToken::class.java)
        val rootLeash = mock(SurfaceControl::class.java)
        val info = TransitionInfo(WindowManager.TRANSIT_CHANGE, 0).apply {
                addRoot(TransitionInfo.Root(0, rootLeash, 0, 0))
            }
        var fadeLeash: SurfaceControl? = null
        val fadeConsumer = Consumer<SurfaceControl> { leash -> fadeLeash = leash }

        val mainChildOffset = Point(10, 20)
        val mainChildBounds = Rect(0, 0, 100, 200)
        val mainChildLeash = mock(SurfaceControl::class.java)

        val sideChildOffset = Point(30, 40)
        val sideChildBounds = Rect(0, 0, 300, 400)
        val sideChildLeash = mock(SurfaceControl::class.java)

        val snapshotLeash = mock(SurfaceControl::class.java)
        val dividerLeash = mock(SurfaceControl::class.java)
        val wallpaperLeash = mock(SurfaceControl::class.java)

        arrayOf(
                createChange(token = mainRoot),
                createChange(token = sideRoot),
                createChange(
                    leash = mainChildLeash,
                    parent = mainRoot,
                    offset = mainChildOffset,
                    bounds = mainChildBounds,
                ),
                createChange(
                    leash = sideChildLeash,
                    parent = sideRoot,
                    offset = sideChildOffset,
                    bounds = sideChildBounds,
                ),
                createChange(
                    token = null,
                    mode = WindowManager.TRANSIT_CHANGE,
                    flags = TransitionInfo.FLAG_IS_DISPLAY,
                    snapshot = snapshotLeash,
                ),
                createChange(
                    leash = dividerLeash,
                    mode = WindowManager.TRANSIT_TO_FRONT,
                    flags = FLAG_IS_DIVIDER_BAR,
                ),
                createChange(
                    leash = wallpaperLeash,
                    mode = WindowManager.TRANSIT_TO_BACK,
                    flags = FLAG_IS_WALLPAPER,
                ),
            )
            .forEach(info::addChange)

        info.changes.forEach { change ->
            splitTransitionAnimations.setupEnterWithPureRotation(
                change,
                startT,
                info,
                mainRoot,
                sideRoot,
                fadeConsumer,
            )
        }
        verify(startT)
            .setPosition(mainChildLeash, mainChildOffset.x.toFloat(), mainChildOffset.y.toFloat())
        verify(startT)
            .setWindowCrop(mainChildLeash, mainChildBounds.width(), mainChildBounds.height())
        verify(startT).show(mainChildLeash)
        verify(startT).setAlpha(mainChildLeash, 1.0f)
        verify(startT)
            .setPosition(sideChildLeash, sideChildOffset.x.toFloat(), sideChildOffset.y.toFloat())
        verify(startT)
            .setWindowCrop(sideChildLeash, sideChildBounds.width(), sideChildBounds.height())
        verify(startT).show(sideChildLeash)
        verify(startT).setAlpha(sideChildLeash, 1.0f)
        verify(startT).reparent(snapshotLeash, rootLeash)
        verify(startT).setLayer(snapshotLeash, info.changes.size + 1)
        verify(startT).show(snapshotLeash)
        assertThat(fadeLeash, equalTo(snapshotLeash))
        verify(startT).setLayer(dividerLeash, info.changes.size)
        verify(startT).setAlpha(wallpaperLeash, 0f)
    }

    private fun createChange(
        token: WindowContainerToken? = mock(WindowContainerToken::class.java),
        leash: SurfaceControl = mock(SurfaceControl::class.java),
        parent: WindowContainerToken? = null,
        mode: Int = 0,
        flags: Int = 0,
        offset: Point? = null,
        bounds: Rect? = null,
        snapshot: SurfaceControl? = null,
    ): TransitionInfo.Change =
        TransitionInfo.Change(token, leash).apply {
            this.mode = mode
            this.flags = flags
            this.parent = parent
            offset?.let { setEndRelOffset(it.x, it.y) }
            bounds?.let { setEndAbsBounds(it) }
            snapshot?.let { setSnapshot(it, 0f) }
        }
}
