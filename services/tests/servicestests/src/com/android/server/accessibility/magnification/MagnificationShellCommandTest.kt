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

package com.android.server.accessibility.magnification

import android.app.ActivityManager
import android.content.Context
import android.os.Binder
import android.os.ShellCommand
import android.provider.Settings
import android.test.mock.MockContentResolver
import android.view.Display
import android.view.accessibility.MagnificationAnimationCallback
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.internal.util.test.FakeSettingsProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.nullable
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

/**
 * Tests for [MagnificationShellCommand].
 */
@RunWith(AndroidJUnit4::class)
class MagnificationShellCommandTest {

    private val magnificationController: MagnificationController = mock()
    private val fullScreenMagnificationController: FullScreenMagnificationController = mock()
    private val magnificationConnectionManager: MagnificationConnectionManager = mock()
    private val context: Context = mock()
    private var mockContentResolver = MockContentResolver()

    private lateinit var testShellCommand: TestShellCommand

    @Before
    fun setUp() {
        FakeSettingsProvider.clearSettingsProvider()
        mockContentResolver.addProvider(Settings.AUTHORITY, FakeSettingsProvider())
        context.stub {
            on { contentResolver } doReturn mockContentResolver
        }

        fullScreenMagnificationController.stub {
            on {
                setScaleAndCenter(
                    /* displayId= */ anyInt(), /* scale= */ anyFloat(),
                    /* centerX= */ anyFloat(), /* centerY= */ anyFloat(),
                    /* animate= */ anyBoolean(), /* id= */ anyInt()
                )
            } doReturn true
        }

        magnificationController.stub {
            on { fullScreenMagnificationController } doReturn fullScreenMagnificationController
            on { magnificationConnectionManager } doReturn magnificationConnectionManager
            on { isWindowMagnificationSupported } doReturn true
        }

        magnificationConnectionManager.stub {
            on { isConnected } doReturn true
        }

        val command = MagnificationShellCommand(magnificationController, context)
        testShellCommand = TestShellCommand(command)
    }

    @After
    fun tearDown() {
        FakeSettingsProvider.clearSettingsProvider()
    }

    @Test
    fun testHelpSubcommand_completesSuccessfully() {
        val result = testShellCommand.exec("help")
        assertThat(result).isEqualTo(0)
    }

    @Test
    fun testHelpOption_completesSuccessfully() {
        assertThat(testShellCommand.exec("--help")).isEqualTo(0)
        assertThat(testShellCommand.exec("-h")).isEqualTo(0)
        assertThat(testShellCommand.exec("-d", "-h")).isEqualTo(0)
        assertThat(testShellCommand.exec("-m", "--help")).isEqualTo(0)
        assertThat(testShellCommand.exec("-u", "-h")).isEqualTo(0)
        assertThat(testShellCommand.exec("set-scale", "-h")).isEqualTo(0)
    }

    @Test
    fun testUnknownSubcommand_returnsError() {
        val result = testShellCommand.exec("unknown-subcommand")
        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun testInvalidDisplayId_returnsError() {
        assertThat(testShellCommand.exec("--display", "-1", "get-scale")).isEqualTo(-1)
    }

    @Test
    fun testInvalidMode_returnsError() {
        assertThat(testShellCommand.exec("--mode", "invalid", "get-scale")).isEqualTo(-1)
    }

    @Test
    fun testInvalidUserId_returnsError() {
        assertThat(testShellCommand.exec("--user", "invalid", "set-triple-tap-enabled", "true")).isEqualTo(-1)
    }

    @Test
    fun testSetTripleTapEnabled_enabled_updatesSettings() {
        testShellCommand.exec("set-triple-tap-enabled", "true")

        val userId = ActivityManager.getCurrentUser()
        val enabled = Settings.Secure.getIntForUser(
                mockContentResolver,
                Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_ENABLED,
                -1,
                userId
        )
        val capability = Settings.Secure.getIntForUser(
                mockContentResolver,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY,
                -1,
                userId
        )
        assertThat(enabled).isEqualTo(1)
        assertThat(capability).isEqualTo(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL)
    }

    @Test
    fun testSetTripleTapEnabled_withUserOption_updatesSettingsForUser() {
        val targetUser = 10
        testShellCommand.exec("--user", targetUser.toString(), "set-triple-tap-enabled", "true")

        val enabled = Settings.Secure.getIntForUser(
                mockContentResolver,
                Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_ENABLED,
                -1,
                targetUser
        )
        val capability = Settings.Secure.getIntForUser(
                mockContentResolver,
                Settings.Secure.ACCESSIBILITY_MAGNIFICATION_CAPABILITY,
                -1,
                targetUser
        )
        assertThat(enabled).isEqualTo(1)
        assertThat(capability).isEqualTo(Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_ALL)
    }

    @Test
    fun testSetTripleTapEnabled_disabled_updatesSettings() {
        testShellCommand.exec("set-triple-tap-enabled", "false")

        val userId = ActivityManager.getCurrentUser()
        val enabled = Settings.Secure.getIntForUser(
            mockContentResolver,
            Settings.Secure.ACCESSIBILITY_DISPLAY_MAGNIFICATION_ENABLED,
            -1,
            userId
        )
        assertThat(enabled).isEqualTo(0)
    }

    @Test
    fun testSetTripleTapEnabled_invalidBoolean_returnsError() {
        val result = testShellCommand.exec("set-triple-tap-enabled", "invalid")
        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun testSetScale_fullscreen_invokesController() {
        setupActiveMode(MODE_FULLSCREEN)

        // by default use fullscreen mode when no mode argument
        testShellCommand.exec("set-scale", TEST_FULLSCREEN_SCALE.toString())

        verify(fullScreenMagnificationController).setScaleAndCenter(
                /* displayId= */ eq(Display.DEFAULT_DISPLAY), /* scale= */ eq(TEST_FULLSCREEN_SCALE),
                /* centerX= */ eq(Float.NaN), /* centerY= */ eq(Float.NaN),
                /* animate= */ eq(false), /* id= */ eq(0)
        )
    }

    @Test
    fun testSetScale_window_invokesController() {
        setupActiveMode(MODE_WINDOW)
        magnificationConnectionManager.stub {
            on {
                enableWindowMagnification(
                    /* displayId= */ anyInt(), /* scale= */ anyFloat(),
                    /* centerX= */ anyFloat(), /* centerY= */ anyFloat(),
                    /* animationCallback= */ nullable(MagnificationAnimationCallback::class.java),
                    /* id= */ anyInt()
                )
            } doReturn true
        }

        testShellCommand.exec("--mode", "window", "set-scale", TEST_WINDOW_SCALE.toString())

        verify(magnificationConnectionManager).enableWindowMagnification(
                /* displayId= */ eq(Display.DEFAULT_DISPLAY), /* scale= */ eq(TEST_WINDOW_SCALE),
                /* centerX= */ eq(Float.NaN), /* centerY= */ eq(Float.NaN),
                /* animationCallback= */ nullable(MagnificationAnimationCallback::class.java),
                /* id= */ eq(0)
        )
    }

    @Test
    fun testSetScale_disconnected_returnsError() {
        magnificationConnectionManager.stub {
            on { isConnected } doReturn false
        }

        val result = testShellCommand.exec("set-scale", "2.0")

        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun testSetScale_invalidScale_returnsError() {
        assertThat(testShellCommand.exec("set-scale", "-2.0")).isEqualTo(-1)
        assertThat(testShellCommand.exec("set-scale", "0.5")).isEqualTo(-1)
    }

    @Test
    fun testSetScale_infinity_returnsError() {
        setupActiveMode(MODE_FULLSCREEN)
        assertThat(testShellCommand.exec("set-scale", "Infinity")).isEqualTo(-1)
    }

    @Test
    fun testGetScale_fullscreen_queriesController() {
        setupActiveMode(MODE_FULLSCREEN)

        testShellCommand.exec("get-scale")

        verify(fullScreenMagnificationController).getScale(Display.DEFAULT_DISPLAY)
    }

    @Test
    fun testGetScale_window_queriesController() {
        setupActiveMode(MODE_WINDOW)

        testShellCommand.exec("get-scale")

        verify(magnificationConnectionManager).getScale(Display.DEFAULT_DISPLAY)
    }

    @Test
    fun testMove_fullscreen_invokesControllerWithExpectedCenter() {
        setupActiveMode(MODE_FULLSCREEN)

        testShellCommand.exec("move", "10.0", "-20.0")

        verify(fullScreenMagnificationController).setScaleAndCenter(
                /* displayId= */ eq(Display.DEFAULT_DISPLAY),
                /* scale= */ eq(Float.NaN),
                /* centerX= */ eq(TEST_FULLSCREEN_CENTER_X + 10.0f),
                /* centerY= */ eq(TEST_FULLSCREEN_CENTER_Y - 20.0f),
                /* animate= */ eq(false),
                /* id= */ eq(0)
        )
    }

    @Test
    fun testMove_window_invokesControllerWithExpectedCenter() {
        setupActiveMode(MODE_WINDOW)

        testShellCommand.exec("-m", "window", "move", "10.0", "-20.0")

        verify(magnificationConnectionManager).enableWindowMagnification(
                /* displayId= */ eq(Display.DEFAULT_DISPLAY),
                /* scale= */ eq(Float.NaN),
                /* centerX= */ eq(TEST_WINDOW_CENTER_X + 10.0f),
                /* centerY= */ eq(TEST_WINDOW_CENTER_Y - 20.0f),
                /* animationCallback= */ nullable(MagnificationAnimationCallback::class.java),
                /* id= */ eq(0)
        )
    }

    @Test
    fun testMove_inactiveMode_doesNotInvokeController() {
        setupInactiveMode(MODE_FULLSCREEN)

        val result = testShellCommand.exec("move", "10.0", "-20.0")

        assertThat(result).isEqualTo(-1)
        verify(fullScreenMagnificationController, never()).setScaleAndCenter(
                /* displayId= */ anyInt(), /* scale= */ anyFloat(),
                /* centerX= */ anyFloat(), /* centerY= */ anyFloat(),
                /* animate= */ anyBoolean(), /* id= */ anyInt()
        )
    }

    @Test
    fun testMove_whenInactive_returnsError() {
        setupInactiveMode(MODE_FULLSCREEN)
        assertThat(testShellCommand.exec("move", "10", "20")).isEqualTo(-1)
    }

    @Test
    fun testMove_nanOffsets_returnsError() {
        setupActiveMode(MODE_FULLSCREEN)
        assertThat(testShellCommand.exec("move", "NaN", "20")).isEqualTo(-1)
    }

    @Test
    fun testGetCenter_fullscreen_queriesController() {
        setupActiveMode(MODE_FULLSCREEN)

        testShellCommand.exec("get-center")

        verify(fullScreenMagnificationController).getCenterX(Display.DEFAULT_DISPLAY)
        verify(fullScreenMagnificationController).getCenterY(Display.DEFAULT_DISPLAY)
    }

    @Test
    fun testGetCenter_window_queriesController() {
        setupActiveMode(MODE_WINDOW)

        testShellCommand.exec("-m", "window", "get-center")

        verify(magnificationConnectionManager).getCenterX(Display.DEFAULT_DISPLAY)
        verify(magnificationConnectionManager).getCenterY(Display.DEFAULT_DISPLAY)
    }

    @Test
    fun testReset_fullscreen_invokesController() {
        setupActiveMode(MODE_FULLSCREEN)

        testShellCommand.exec("reset")

        verify(fullScreenMagnificationController).reset(
                /* displayId= */ Display.DEFAULT_DISPLAY, /* animate= */ false
        )
    }

    @Test
    fun testReset_window_invokesController() {
        setupActiveMode(MODE_WINDOW)

        testShellCommand.exec("-m", "window", "reset")

        verify(magnificationConnectionManager).disableWindowMagnification(
                /* displayId= */ Display.DEFAULT_DISPLAY, /* clear= */ false
        )
    }

    @Test
    fun testTrailingArguments_returnsError() {
        setupActiveMode(MODE_WINDOW)
        assertThat(testShellCommand.exec("-m", "window", "set-scale", "2.0", "extra")).isEqualTo(-1)
        assertThat(testShellCommand.exec("-m", "window", "get-scale", "extra")).isEqualTo(-1)
        assertThat(testShellCommand.exec("-m", "window", "move", "10", "20", "extra")).isEqualTo(-1)
        assertThat(testShellCommand.exec("-m", "window", "get-center", "extra")).isEqualTo(-1)
        assertThat(testShellCommand.exec("-m", "window", "reset", "extra")).isEqualTo(-1)
    }

    private fun setupInactiveMode(mode: Int) {
        magnificationController.stub {
            on { getLastMagnificationActivatedMode(/* displayId= */ anyInt()) } doReturn mode
            on { isActivated(/* displayId= */ anyInt(), /* mode= */ eq(mode)) } doReturn false
        }
        setupMagnificationScaleAndCenter(mode, 1.0f, Float.NaN, Float.NaN)
    }

    private fun setupActiveMode(mode: Int) {
        setupInactiveMode(mode)

        magnificationController.stub {
            on { isActivated(/* displayId= */ anyInt(), /* mode= */ eq(mode)) } doReturn true
        }
        when (mode) {
            MODE_FULLSCREEN -> {
                setupMagnificationScaleAndCenter(
                    MODE_FULLSCREEN,
                    scale = TEST_FULLSCREEN_SCALE,
                    centerX = TEST_FULLSCREEN_CENTER_X,
                    centerY = TEST_FULLSCREEN_CENTER_Y
                )
                fullScreenMagnificationController.stub {
                    on { isRegistered(/* displayId= */ anyInt()) } doReturn true
                    on {
                        reset(/* displayId= */ anyInt(), /* animate= */ anyBoolean())
                    } doReturn true
                }
            }
            MODE_WINDOW -> {
                setupMagnificationScaleAndCenter(
                    MODE_WINDOW,
                    scale = TEST_WINDOW_SCALE,
                    centerX = TEST_WINDOW_CENTER_X,
                    centerY = TEST_WINDOW_CENTER_Y
                )
                magnificationConnectionManager.stub {
                    on {
                        disableWindowMagnification(
                            /* displayId= */ anyInt(), /* clear= */ anyBoolean()
                        )
                    } doReturn true
                }
            }
        }
    }

    private fun setupMagnificationScaleAndCenter(
        mode: Int,
        scale: Float,
        centerX: Float,
        centerY: Float
    ) {
        when (mode) {
            MODE_FULLSCREEN -> {
                fullScreenMagnificationController.stub {
                    on { getCenterX(/* displayId= */ anyInt()) } doReturn centerX
                    on { getCenterY(/* displayId= */ anyInt()) } doReturn centerY
                    on { getScale(/* displayId= */ anyInt()) } doReturn scale
                }
            }
            MODE_WINDOW -> {
                magnificationConnectionManager.stub {
                    on { getCenterX(/* displayId= */ anyInt()) } doReturn centerX
                    on { getCenterY(/* displayId= */ anyInt()) } doReturn centerY
                    on { getScale(/* displayId= */ anyInt()) } doReturn scale
                }
            }
        }
    }

    private class TestShellCommand(
            private val command: MagnificationShellCommand
    ) : ShellCommand() {

        override fun onCommand(cmd: String?): Int {
            return command.onCommand(this)
        }

        override fun onHelp() {
            command.onHelp(outPrintWriter)
        }

        fun exec(vararg args: String): Int {
            return initForMockExec(arrayOf("mag", *args))
        }

        private fun initForMockExec(args: Array<out String>): Int {
            return exec(Binder(), java.io.FileDescriptor.`in`, java.io.FileDescriptor.out,
                    java.io.FileDescriptor.err, args, null,
                    android.os.ResultReceiver(null))
        }
    }

    companion object {
        private const val MODE_FULLSCREEN =
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_FULLSCREEN
        private const val MODE_WINDOW =
            Settings.Secure.ACCESSIBILITY_MAGNIFICATION_MODE_WINDOW

        private const val TEST_FULLSCREEN_SCALE = 2.5f
        private const val TEST_FULLSCREEN_CENTER_X = 150.0f
        private const val TEST_FULLSCREEN_CENTER_Y = 250.0f

        private const val TEST_WINDOW_SCALE = 1.8f
        private const val TEST_WINDOW_CENTER_X = 200.0f
        private const val TEST_WINDOW_CENTER_Y = 100.0f
    }
}
