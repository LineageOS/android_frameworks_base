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

package com.android.systemui.cursorposition.data.repository

import android.content.Context
import android.hardware.input.InputManager
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.InputDevice.SOURCE_MOUSE
import android.view.InputDevice.SOURCE_TOUCHPAD
import android.view.MotionEvent
import com.android.app.displaylib.PerDisplayInstanceProviderWithTeardown
import com.android.hardware.input.Flags
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.cursorposition.data.model.CursorPosition
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.shared.system.InputChannelCompat
import com.android.systemui.shared.system.InputChannelCompat.InputEventReceiver
import com.android.systemui.shared.system.InputMonitorCompat
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn

/** Repository for cursor position in single display. */
interface SingleDisplayCursorPositionRepository {
    /** Flow of [CursorPosition] for the display. */
    val cursorPositions: Flow<CursorPosition>

    /** Destroys the repository. */
    fun destroy()
}

/**
 * Implementation of [SingleDisplayCursorPositionRepository].
 *
 * @param displayId the display id
 * @param mainCoroutineContext the main coroutine context (must have a Looper)
 * @param listenerBuilder the builder for [InputChannelCompat.InputEventListener]
 * @param inputMonitorBuilder the builder for [InputMonitorCompat]
 */
class SingleDisplayCursorPositionRepositoryImpl
@AssistedInject
constructor(
    @Assisted displayId: Int,
    @Assisted private val context: Context,
    @Main private val mainCoroutineContext: CoroutineContext,
    private val inputManager: InputManager,
    @Assisted
    private val listenerBuilder: InputEventListenerBuilder = defaultInputEventListenerBuilder,
    @Assisted private val inputMonitorBuilder: InputMonitorBuilder = defaultInputMonitorBuilder,
) : SingleDisplayCursorPositionRepository {

    private var scope: ProducerScope<CursorPosition>? = null

    private fun createInputMonitorCallbackFlow(
        displayId: Int,
        context: Context,
    ): Flow<CursorPosition> =
        conflatedCallbackFlow {
                val inputMonitor: InputMonitorCompat =
                    inputMonitorBuilder.build(TAG, displayId, context)
                val inputReceiver: InputEventReceiver =
                    inputMonitor.getInputReceiver(
                        Looper.myLooper(),
                        Choreographer.getInstance(),
                        listenerBuilder.build(this),
                    )
                scope = this
                inputManager.getCursorPosition(displayId)?.let {
                    trySendWithFailureLogging(
                        CursorPosition(
                            x = it.x,
                            y = it.y,
                            displayId = displayId,
                            source = SOURCE_MOUSE,
                        ),
                        TAG,
                    )
                }
                awaitClose {
                    inputMonitor.dispose()
                    inputReceiver.dispose()
                }
            }
            // Need to use main thread - otherwise processing of input events might be waiting for
            // other tasks to finish and cause ANR
            .flowOn(mainCoroutineContext)
            .catch { exception ->
                Log.e(TAG, "Error creating input monitor for display $displayId", exception)
            }

    override val cursorPositions: Flow<CursorPosition> =
        createInputMonitorCallbackFlow(displayId, context)

    override fun destroy() {
        scope?.close()
    }

    @AssistedFactory
    interface Factory {
        /**
         * Creates a new instance of [SingleDisplayCursorPositionRepositoryImpl] for a given
         * [displayId].
         */
        fun create(
            displayId: Int,
            @Assisted context: Context,
            listenerBuilder: InputEventListenerBuilder = defaultInputEventListenerBuilder,
            inputMonitorBuilder: InputMonitorBuilder = defaultInputMonitorBuilder,
        ): SingleDisplayCursorPositionRepositoryImpl
    }

    companion object {
        private const val TAG = "CursorPositionPerDisplayRepositoryImpl"

        private val defaultInputMonitorBuilder = InputMonitorBuilder { name, displayId, context ->
            InputMonitorCompat(name, displayId, context)
        }

        val defaultInputEventListenerBuilder = InputEventListenerBuilder { channel ->
            InputChannelCompat.InputEventListener { event ->
                if (
                    event is MotionEvent &&
                        (event.source == SOURCE_MOUSE || event.source == SOURCE_TOUCHPAD)
                ) {
                    val cursorEvent =
                        if (Flags.enableContextualCursorDesktopEntrypoints()) {
                            val eventSource =
                                if (event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER) {
                                    SOURCE_TOUCHPAD
                                } else {
                                    SOURCE_MOUSE
                                }
                            CursorPosition(
                                event.x,
                                event.y,
                                event.displayId,
                                eventSource,
                                event.actionMasked,
                            )
                        } else {
                            CursorPosition(event.x, event.y, event.displayId)
                        }
                    channel.trySendWithFailureLogging(cursorEvent, TAG)
                }
            }
        }
    }
}

fun interface InputEventListenerBuilder {
    fun build(channel: SendChannel<CursorPosition>): InputChannelCompat.InputEventListener
}

fun interface InputMonitorBuilder {
    fun build(name: String, displayId: Int, context: Context): InputMonitorCompat
}

@SysUISingleton
class SingleDisplayCursorPositionRepositoryFactory
@Inject
constructor(
    @Application private val applicationContext: Context,
    private val factory: SingleDisplayCursorPositionRepositoryImpl.Factory,
) : PerDisplayInstanceProviderWithTeardown<SingleDisplayCursorPositionRepository> {
    override fun createInstance(displayId: Int): SingleDisplayCursorPositionRepository {
        // Use the application context for the specific display repository.
        return factory.create(displayId, applicationContext)
    }

    override fun destroyInstance(instance: SingleDisplayCursorPositionRepository) {
        instance.destroy()
    }
}
