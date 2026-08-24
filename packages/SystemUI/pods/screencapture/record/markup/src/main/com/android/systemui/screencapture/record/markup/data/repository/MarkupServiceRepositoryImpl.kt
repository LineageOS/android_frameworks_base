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

package com.android.systemui.screencapture.record.markup.data.repository

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.UserHandle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.screencapture.common.ScreenCaptureScope
import com.android.systemui.screencapture.record.markup.IMarkupService
import com.android.systemui.screencapture.record.markup.MarkupServiceComponentName
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@ScreenCaptureScope
class MarkupServiceRepositoryImpl
@Inject
constructor(
    private val context: Context,
    @param:Background private val bgContext: CoroutineContext,
) : ExclusiveActivatable(), MarkupServiceRepository {

    private var service by mutableStateOf<IMarkupService?>(null)

    override val isAvailable: Flow<Boolean> = snapshotFlow { service != null }

    override suspend fun onActivated() {
        coroutineScope { launch { bindService() } }
    }

    override suspend fun show(displayId: Int, windowType: Int) {
        withContext(bgContext) { service?.show(displayId, windowType) }
    }

    override suspend fun hide() {
        withContext(bgContext) { service?.hide() }
    }

    override suspend fun setColor(color: Int) {
        withContext(bgContext) { service?.setColor(color) }
    }

    private suspend fun bindService(): Nothing {
        val connection = SimpleServiceConnection { service = it }
        try {
            withContext(bgContext) {
                context.bindServiceAsUser(
                    Intent().setComponent(MarkupServiceComponentName),
                    connection,
                    Context.BIND_AUTO_CREATE,
                    UserHandle.CURRENT,
                )
            }
            awaitCancellation()
        } finally {
            withContext(NonCancellable + bgContext) { context.unbindService(connection) }
        }
    }

    private class SimpleServiceConnection(
        private val receiver: (service: IMarkupService?) -> Unit
    ) : ServiceConnection {

        override fun onServiceConnected(componentName: ComponentName?, binder: IBinder?) {
            receiver(binder?.let { IMarkupService.Stub.asInterface(it) })
        }

        override fun onServiceDisconnected(componentName: ComponentName?): Unit = receiver(null)

        override fun onBindingDied(componentName: ComponentName?): Unit = receiver(null)

        override fun onNullBinding(componentName: ComponentName?): Unit = receiver(null)
    }
}
