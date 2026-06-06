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

package com.android.systemui.coroutine

import android.os.SystemProperties
import android.os.Trace
import androidx.annotation.VisibleForTesting
import com.android.app.tracing.TrackGroupUtils.trackGroup
import com.android.app.tracing.traceSection
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dump.DumpManager
import com.android.systemui.dump.util.asIndenting
import com.android.systemui.dump.util.printSection
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.util.kotlin.ComposeRoot
import dagger.Binds
import dagger.Lazy
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import java.io.PrintWriter
import javax.inject.Inject
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Dumps coroutine and scene related state that's useful for debugging.
 *
 * To use this from adb:
 * ```bash
 * $ adb shell dumpsys activity service com.android.systemui/.SystemUIService CoroutineDumper
 * ```
 */
@SysUISingleton
class CoroutineDumper
@Inject
constructor(
    @param:Application private val applicationScope: CoroutineScope,
    @param:Background private val bgScope: CoroutineScope,
    @param:ComposeRoot private val composeRootJob: Job,
    private val sceneInteractor: Lazy<SceneInteractor>,
    private val dumpManager: DumpManager,
) : CoreStartable {

    override fun start() {
        dumpManager.registerNormalDumpable("CoroutineDumper", this)
        startPeriodicDump()
    }

    private fun startPeriodicDump() {
        val dumpInterval = MutableStateFlow(0L)

        val propertiesChangedRunnable = Runnable {
            bgScope.launch {
                traceSection("CoroutineDumper#readSysProp") {
                    dumpInterval.value = SystemProperties.getLong(SYS_PROP_DUMP_INTERVAL, 0L)
                }
            }
        }
        SystemProperties.addChangeCallback(propertiesChangedRunnable)
        propertiesChangedRunnable.run()

        bgScope.launch { dumpInterval.collectLatest { interval -> runPeriodicDump(interval) } }
    }

    private suspend fun runPeriodicDump(interval: Long) {
        if (interval <= 0) return
        while (coroutineContext.isActive) {
            dumpToTrace()
            delay(interval)
        }
    }

    private fun dumpToTrace() {
        if (!Trace.isTagEnabled(Trace.TRACE_TAG_APP)) return
        traceSection("CoroutineDumper#dumpToTrace") {
            val rootJob = applicationScope.coroutineContext[Job]
            if (rootJob != null) {
                Trace.setCounter(
                    trackGroup(TRACK_GROUP_NAME, "AppScope"),
                    countJobs(rootJob).toLong(),
                )
            }
            Trace.setCounter(
                trackGroup(TRACK_GROUP_NAME, "Compose"),
                countJobs(composeRootJob).toLong(),
            )
        }
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        with(pw.asIndenting()) {
            printSection("Coroutine Dumper") {
                val rootJob = applicationScope.coroutineContext[Job]
                if (rootJob != null) {
                    val count = countJobs(rootJob)
                    println("Total number of application scope jobs: $count")
                } else {
                    println("No root job found on application scope.")
                }

                val composeCount = countJobs(composeRootJob)
                println("Total number of compose coroutine jobs: $composeCount")
            }

            if (SceneContainerFlag.isEnabled) {
                printSection("Scene Framework State") {
                    val interactor = sceneInteractor.get()
                    when (val transitionState = interactor.transitionState) {
                        is TransitionState.Idle -> {
                            val overlays = transitionState.currentOverlays
                            val overlaysString =
                                if (overlays.isNotEmpty()) {
                                    " (${overlays.joinToString(", ") { it.debugName }})"
                                } else {
                                    ""
                                }

                            println(
                                "Idle on ${transitionState.currentScene.debugName}$overlaysString"
                            )
                        }
                        is TransitionState.Transition -> {
                            println(
                                "Transitioning ${transitionState.fromContent.debugName} →" +
                                    " ${transitionState.toContent.debugName}"
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Returns the number of coroutine [Job]s in the tree rooted at the given [rootJob], the number
     * will include the root job.
     *
     * Note: It is safe to call this method and traverse [Job.children] from a background thread or
     * scope. The underlying coroutine library implementation (specifically JobSupport) uses a
     * concurrent lock-free linked list to manage child jobs, which makes concurrent iteration safe
     * and guarantees a consistent snapshot of the children at each step of the traversal.
     */
    @VisibleForTesting
    fun countJobs(rootJob: Job): Int {
        var count = 0
        val queue = ArrayDeque<Job>()
        queue.add(rootJob)
        while (queue.isNotEmpty()) {
            val job = queue.removeFirst()
            count++
            for (child in job.children) {
                queue.add(child)
            }
        }
        return count
    }

    companion object {
        private const val SYS_PROP_DUMP_INTERVAL = "debug.sysui.coroutine_dump_interval_ms"
        private const val TRACK_GROUP_NAME = "coroutine jobs"
    }
}

@Module
interface CoroutineDumperModule {
    @Binds
    @IntoMap
    @ClassKey(CoroutineDumper::class)
    fun bindCoroutineDumper(dumper: CoroutineDumper): CoreStartable
}
