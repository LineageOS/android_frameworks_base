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

import androidx.annotation.VisibleForTesting
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.CoreStartable
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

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
    @param:ComposeRoot private val composeRootJob: Job,
    private val sceneInteractor: Lazy<SceneInteractor>,
    private val dumpManager: DumpManager,
) : CoreStartable {

    override fun start() {
        dumpManager.registerNormalDumpable("CoroutineDumper", this)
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
}

@Module
interface CoroutineDumperModule {
    @Binds
    @IntoMap
    @ClassKey(CoroutineDumper::class)
    fun bindCoroutineDumper(dumper: CoroutineDumper): CoreStartable
}
