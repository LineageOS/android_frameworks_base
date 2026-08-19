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

package com.android.server.accessibility

import android.Manifest
import android.content.Context
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.ResultReceiver
import android.os.ShellCallback
import android.os.ShellCommand
import android.view.MotionEvent
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.FileDescriptor
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.stub
import org.mockito.kotlin.whenever

/**
 * Unit tests for [InjectEventShellCommand].
 */
class InjectEventShellCommandTest {

    @Mock private lateinit var service: AccessibilityManagerService
    @Mock private lateinit var context: Context

    private lateinit var testShellCommand: TestShellCommand

    private class CapturedEvent(
        val actionMasked: Int,
        val pointerCount: Int,
        val x0: Float,
        val y0: Float,
        val x1: Float = 0f,
        val y1: Float = 0f,
        val pressures: List<Float>,
        val sizes: List<Float>,
        val displayId: Int = 0
    )
    private val capturedEvents = mutableListOf<CapturedEvent>()

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)
        doReturn(true).whenever(service).canInjectInputEvents()
        service.stub {
            on { injectInputEventToInputFilter(any()) } doAnswer { invocation ->
                val event = invocation.getArgument<MotionEvent>(0)
                val pressures = (0 until event.pointerCount).map { event.getPressure(it) }
                val sizes = (0 until event.pointerCount).map { event.getSize(it) }
                capturedEvents.add(
                    CapturedEvent(
                        actionMasked = event.actionMasked,
                        pointerCount = event.pointerCount,
                        x0 = event.getX(0),
                        y0 = event.getY(0),
                        x1 = if (event.pointerCount > 1) event.getX(1) else 0f,
                        y1 = if (event.pointerCount > 1) event.getY(1) else 0f,
                        pressures = pressures,
                        sizes = sizes,
                        displayId = event.displayId
                    )
                )
                null
            }
        }
        val command = object : InjectEventShellCommand(service, context) {
            override fun isDebuggableBuild(): Boolean = true
        }
        testShellCommand = TestShellCommand(command)
        cancelAllActivePointers()
        capturedEvents.clear()
    }

    @After
    fun tearDown() {
        cancelAllActivePointers()
        capturedEvents.clear()
    }

    private fun cancelAllActivePointers() {
        if (!InjectEventShellCommand.getActivePointerIds().isEmpty()) {
            testShellCommand.exec("cancel")
        }
    }

    @Test
    fun testInjectEvent_whenNoInputFilterActive_returnsErrorAndDoesNotInject() {
        doReturn(false).whenever(service).canInjectInputEvents()
        val result = testShellCommand.exec("down", "100", "100", "0", "500", "500")

        assertThat(result).isEqualTo(-1)
        verify(service, never()).injectInputEventToInputFilter(any())
    }

    @Test
    fun testPermissionEnforced() {
        context.stub {
            on {
                enforceCallingPermission(eq(Manifest.permission.MANAGE_ACCESSIBILITY), any())
            } doThrow SecurityException("Permission denied")
        }

        val result = testShellCommand.exec("down", "100", "100", "0", "100", "200")

        assertThat(result).isEqualTo(-1)
        verify(context, times(1)).enforceCallingPermission(
            eq(Manifest.permission.MANAGE_ACCESSIBILITY),
            any()
        )
    }

    @Test
    fun testNonDebuggableBuild_returnsError() {
        val prodCommand = object : InjectEventShellCommand(service, context) {
            override fun isDebuggableBuild(): Boolean = false
        }
        val prodShell = TestShellCommand(prodCommand)

        val result = prodShell.exec("down", "100", "100", "0", "100", "200")

        assertThat(result).isEqualTo(-1)
        verify(service, never()).injectInputEventToInputFilter(any())
    }

    @Test
    fun testBatch_executesMultipleCommands() {
        val result = testShellCommand.exec(
            "batch",
            "down 100 100 0 100 200 : sleep 10 : move 100 110 0 150 250 : sleep 10 : up 100 120 0"
        )

        assertThat(result).isEqualTo(0)
        verify(service, times(3)).injectInputEventToInputFilter(any())
        val actions = capturedEvents.map { it.actionMasked }
        assertThat(actions).containsExactly(
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP
        ).inOrder()
    }

    @Test
    fun testBatch_multiLineDelimiters_executesSuccessfully() {
        val result = testShellCommand.exec(
            "batch",
            "down 100 100 0 100 200;\nsleep 10\r\nmove 100 110 0 150 250; up 100 120 0"
        )
        assertThat(result).isEqualTo(0)
        verify(service, times(3)).injectInputEventToInputFilter(any())
    }

    @Test
    fun testBatch_withFileOption_executesCommandsFromFile() {
        val tempFile = File.createTempFile("test_gesture", ".txt")
        try {
            tempFile.writeText(
                """
                down 100 100 0 100 200
                move 100 110 0 150 250
                up 100 120 0
                """.trimIndent()
            )
            val result = testShellCommand.exec("batch", "-f", tempFile.absolutePath)
            assertThat(result).isEqualTo(0)
            verify(service, times(3)).injectInputEventToInputFilter(any())
            val actions = capturedEvents.map { it.actionMasked }
            assertThat(actions).containsExactly(
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE,
                MotionEvent.ACTION_UP
            ).inOrder()
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testBatch_withMissingFilePath_returnsError() {
        val result = testShellCommand.exec("batch", "-f")
        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun testBatch_withNonExistentFile_returnsError() {
        val result = testShellCommand.exec("batch", "-f", "/non/existent/path/gesture.txt")
        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun testBatch_withFileOptionAndInlineCommands_returnsError() {
        val result = testShellCommand.exec(
            "batch", "-f", "/path/to/gesture.txt", "down", "100", "100", "0", "100", "200"
        )
        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun testBatch_withLongFileOptionAndComments_executesCommandsAndSkipsComments() {
        val tempFile = File.createTempFile("test_gesture_comments", ".txt")
        try {
            tempFile.writeText(
                """
                # Swipe gesture script
                down 100 100 0 100 200
                // Move down: step 2; ignore colons and semicolons
                move 100 110 0 100 300
                # Lift finger
                up 100 120 0
                """.trimIndent()
            )
            val result = testShellCommand.exec("batch", "--file", tempFile.absolutePath)
            assertThat(result).isEqualTo(0)
            verify(service, times(3)).injectInputEventToInputFilter(any())
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testBatch_withAbortedCommand_cancelsActivePointers() {
        val result = testShellCommand.exec(
            "batch",
            "down 100 100 0 100 200 : invalidcmd 123"
        )
        assertThat(result).isEqualTo(-1)
        val actions = capturedEvents.map { it.actionMasked }
        assertThat(actions).containsExactly(
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_CANCEL
        ).inOrder()
        assertThat(InjectEventShellCommand.getActivePointerIds()).isEmpty()
    }

    @Test
    fun testBatch_multiPointerMove_executesSimultaneously() {
        val result = testShellCommand.exec(
            "batch",
            "down 100 100 0 100 100 : down 100 100 1 200 200 : move 100 110 0 150 150 1 250 250 :" +
                " up 100 120 0 : up 100 120 1"
        )

        assertThat(result).isEqualTo(0)
        verify(service, times(5)).injectInputEventToInputFilter(any())
        val moveEvent = capturedEvents[2]
        assertThat(moveEvent.actionMasked).isEqualTo(MotionEvent.ACTION_MOVE)
        assertThat(moveEvent.pointerCount).isEqualTo(2)
        assertThat(moveEvent.x0).isEqualTo(150.0f)
        assertThat(moveEvent.y0).isEqualTo(150.0f)
        assertThat(moveEvent.x1).isEqualTo(250.0f)
        assertThat(moveEvent.y1).isEqualTo(250.0f)
    }

    @Test
    fun testBatch_unknownSubcommand_returnsError() {
        val result = testShellCommand.exec(
            "batch",
            "down 100 100 0 100 200 : invalidcmd 123 : up 100 120 0"
        )
        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun testDownMoveUp_pointerLifecycle() {
        assertThat(testShellCommand.exec("down", "100", "100", "0", "100", "200")).isEqualTo(0)
        assertThat(InjectEventShellCommand.getActivePointerIds()).containsExactly(0)
        assertThat(testShellCommand.exec("move", "100", "110", "0", "150", "250")).isEqualTo(0)
        assertThat(InjectEventShellCommand.getActivePointerIds()).containsExactly(0)
        assertThat(testShellCommand.exec("get-state")).isEqualTo(0)
        assertThat(testShellCommand.exec("up", "100", "120", "0")).isEqualTo(0)
        assertThat(InjectEventShellCommand.getActivePointerIds()).isEmpty()

        verify(service, times(3)).injectInputEventToInputFilter(any())
        val actions = capturedEvents.map { it.actionMasked }
        assertThat(actions).containsExactly(
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP
        ).inOrder()
    }

    @Test
    fun testDuplicateDown_propagatesEventToInputFilter() {
        assertThat(testShellCommand.exec("down", "100", "100", "0", "100", "200")).isEqualTo(0)
        assertThat(testShellCommand.exec("down", "100", "110", "0", "100", "200")).isEqualTo(0)
        verify(service, times(2)).injectInputEventToInputFilter(any())
    }

    @Test
    fun testOrphanedUp_propagatesEventToInputFilter() {
        assertThat(testShellCommand.exec("up", "100", "100", "99")).isEqualTo(0)
        verify(service, times(1)).injectInputEventToInputFilter(any())
    }

    @Test
    fun testMove_incompleteTriplet_returnsError() {
        testShellCommand.exec("down", "100", "100", "0", "100", "200")
        assertThat(testShellCommand.exec("move", "100", "110", "0", "100")).isEqualTo(-1)
    }

    @Test
    fun testOrphanedMove_propagatesEventToInputFilter() {
        assertThat(testShellCommand.exec("move", "100", "100", "0", "100", "200")).isEqualTo(0)
        verify(service, times(1)).injectInputEventToInputFilter(any())
    }

    @Test
    fun testBatch_malformedCommand_returnsError() {
        assertThat(testShellCommand.exec("batch", "down 100 100 0 100")).isEqualTo(-1)
    }

    @Test
    fun testDisplayFlag_injectsOnTargetDisplay() {
        val result = testShellCommand.exec("-d", "2", "down", "100", "100", "0", "100", "200")

        assertThat(result).isEqualTo(0)
        verify(service, times(1)).injectInputEventToInputFilter(any())
        assertThat(capturedEvents.all { it.displayId == 2 }).isTrue()
    }

    @Test
    fun testGetState_outputsPointerDetails() {
        testShellCommand.exec("down", "100", "100", "0", "10.0", "20.0")
        testShellCommand.exec("down", "200", "200", "1", "30.0", "40.0")
        val result = testShellCommand.exec("get-state")

        assertThat(result).isEqualTo(0)
        verify(service, times(2)).injectInputEventToInputFilter(any())
    }

    @Test
    fun testCancel_cancelsActivePointers() {
        testShellCommand.exec("down", "100", "100", "0", "100", "200")
        assertThat(InjectEventShellCommand.getActivePointerIds()).containsExactly(0)
        val result = testShellCommand.exec("cancel")

        assertThat(result).isEqualTo(0)
        assertThat(InjectEventShellCommand.getActivePointerIds()).isEmpty()
        verify(service, times(2)).injectInputEventToInputFilter(any())
        assertThat(capturedEvents[1].actionMasked).isEqualTo(MotionEvent.ACTION_CANCEL)
    }

    @Test
    fun testMultiPointerEvent_injectsValidPressureAndSize() {
        testShellCommand.exec("down", "100", "100", "0", "100", "200")
        testShellCommand.exec("down", "100", "100", "1", "150", "250")
        assertThat(InjectEventShellCommand.getActivePointerIds()).containsExactly(0, 1)

        verify(service, times(2)).injectInputEventToInputFilter(any())
        val event = capturedEvents.last()
        assertThat(event.pointerCount).isEqualTo(2)
        for (i in 0 until event.pointerCount) {
            assertThat(event.pressures[i]).isEqualTo(1.0f)
            assertThat(event.sizes[i]).isEqualTo(1.0f)
        }
    }

    @Test
    fun testUnknownSubcommand_returnsError() {
        val result = testShellCommand.exec("unknown-subcommand")

        assertThat(result).isEqualTo(-1)
    }

    @Test
    fun testHelp_returnsZero() {
        val result = testShellCommand.exec("help")

        assertThat(result).isEqualTo(0)
    }

    @Test
    fun testSleep_executesSuccessfully() {
        assertThat(testShellCommand.exec("sleep", "10")).isEqualTo(0)
        assertThat(testShellCommand.exec("sleep", "0")).isEqualTo(-1)
        assertThat(testShellCommand.exec("sleep", "-5")).isEqualTo(-1)
    }

    private class TestShellCommand(
        private val command: InjectEventShellCommand
    ) : ShellCommand() {

        override fun onCommand(cmd: String?): Int {
            return command.onCommand(this)
        }

        override fun onHelp() {
            command.onHelp(outPrintWriter)
        }

        private val shellCallback = object : ShellCallback() {
            override fun onOpenFile(
                path: String?,
                seLinuxContext: String?,
                mode: String?
            ): ParcelFileDescriptor? {
                if (path == null) return null
                return try {
                    ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
                } catch (_: Exception) {
                    null
                }
            }
        }

        fun exec(vararg args: String): Int {
            return initForMockExec(arrayOf("inject-event", *args))
        }

        private fun initForMockExec(args: Array<out String>): Int {
            return exec(
                Binder(),
                FileDescriptor.`in`,
                FileDescriptor.out,
                FileDescriptor.err,
                args,
                shellCallback,
                ResultReceiver(null)
            )
        }
    }
}
