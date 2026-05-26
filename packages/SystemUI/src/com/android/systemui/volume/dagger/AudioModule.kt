/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.volume.dagger

import android.content.ContentResolver
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import com.android.settingslib.bluetooth.LocalBluetoothManager
import com.android.settingslib.flags.Flags
import com.android.settingslib.notification.domain.interactor.NotificationsSoundPolicyInteractor
import com.android.settingslib.volume.data.repository.AudioRepository
import com.android.settingslib.volume.data.repository.AudioRepositoryImpl
import com.android.settingslib.volume.data.repository.AudioSharingRepository
import com.android.settingslib.volume.data.repository.AudioSharingRepositoryEmptyImpl
import com.android.settingslib.volume.data.repository.AudioSharingRepositoryImpl
import com.android.settingslib.volume.data.repository.AudioSystemRepository
import com.android.settingslib.volume.data.repository.AudioSystemRepositoryImpl
import com.android.settingslib.volume.domain.interactor.AudioModeInteractor
import com.android.settingslib.volume.domain.interactor.AudioVolumeInteractor
import com.android.settingslib.volume.shared.AudioManagerEventsReceiver
import com.android.settingslib.volume.shared.AudioManagerEventsReceiverImpl
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.volume.shared.VolumeLogger
import dagger.Module
import dagger.Provides
import java.util.concurrent.Executor
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope

/** Dagger module for audio code in the volume package */
@Module
interface AudioModule {

    companion object {

        @Provides
        @SysUISingleton
        fun provideAudioManagerIntentsReceiver(
            @Application context: Context,
            @Application coroutineScope: CoroutineScope,
            @Background coroutineContext: CoroutineContext,
            @Background backgroundHandler: Handler,
        ): AudioManagerEventsReceiver =
            AudioManagerEventsReceiverImpl(
                context,
                coroutineScope,
                coroutineContext,
                if (SceneContainerFlag.isEnabled) {
                    backgroundHandler
                } else {
                    null
                },
            )

        @Provides
        @SysUISingleton
        fun provideAudioRepository(
            intentsReceiver: AudioManagerEventsReceiver,
            audioManager: AudioManager,
            contentResolver: ContentResolver,
            @Background coroutineContext: CoroutineContext,
            @Background backgroundExecutor: Executor,
            @Application coroutineScope: CoroutineScope,
        ): AudioRepository =
            AudioRepositoryImpl(
                intentsReceiver,
                audioManager,
                contentResolver,
                backgroundExecutor,
                coroutineContext,
                coroutineScope,
            )

        @Provides
        @SysUISingleton
        fun provideAudioSharingRepository(
            contentResolver: ContentResolver,
            localBluetoothManager: LocalBluetoothManager?,
            @Application coroutineScope: CoroutineScope,
            @Background coroutineContext: CoroutineContext,
            volumeLogger: VolumeLogger,
        ): AudioSharingRepository =
            if (
                (Flags.enableLeAudioSharing() || Flags.audioSharingDeveloperOption()) &&
                    localBluetoothManager != null
            ) {
                AudioSharingRepositoryImpl(
                    contentResolver,
                    localBluetoothManager,
                    coroutineScope,
                    coroutineContext,
                    volumeLogger,
                )
            } else {
                AudioSharingRepositoryEmptyImpl()
            }

        @Provides
        @SysUISingleton
        fun provideAudioModeInteractor(repository: AudioRepository): AudioModeInteractor =
            AudioModeInteractor(repository)

        @Provides
        @SysUISingleton
        fun provideAudioVolumeInteractor(
            audioRepository: AudioRepository,
            notificationsSoundPolicyInteractor: NotificationsSoundPolicyInteractor,
            volumeLogger: VolumeLogger,
        ): AudioVolumeInteractor =
            AudioVolumeInteractor(audioRepository, notificationsSoundPolicyInteractor, volumeLogger)

        @Provides
        @SysUISingleton
        fun provideAudioSystemRepository(@Application context: Context): AudioSystemRepository =
            AudioSystemRepositoryImpl(context)
    }
}
