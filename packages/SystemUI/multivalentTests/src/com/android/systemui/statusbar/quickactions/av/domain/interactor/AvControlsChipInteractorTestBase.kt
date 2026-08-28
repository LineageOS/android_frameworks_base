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

package com.android.systemui.statusbar.quickactions.av.domain.interactor

import android.content.packageManager
import android.content.pm.ApplicationInfo
import android.os.UserHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.notifications.content.icon.appIconProvider
import com.android.systemui.privacy.PrivacyApplication
import com.android.systemui.privacy.PrivacyItem
import com.android.systemui.privacy.PrivacyType
import com.android.systemui.statusbar.quickactions.av.shared.model.AvControlsChipModel
import com.android.systemui.statusbar.quickactions.av.shared.model.ScreenShareInfo
import com.android.systemui.statusbar.quickactions.av.shared.model.Sensor
import com.android.systemui.statusbar.quickactions.av.shared.model.SensorAccess
import com.android.systemui.statusbar.quickactions.av.shared.model.SensorActivityModel
import com.android.systemui.testKosmos
import org.junit.Before
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
abstract class AvControlsChipInteractorTestBase() : SysuiTestCase() {
    protected val kosmos = testKosmos().useUnconfinedTestDispatcher()
    protected val Kosmos.underTest by Kosmos.Fixture { avControlsChipInteractor }

    @Before
    fun setUp() {
        whenever(kosmos.packageManager.getApplicationInfoAsUser(anyString(), anyInt(), anyInt()))
            .thenAnswer { invocation ->
                val pkg = invocation.getArgument<String>(0)
                ApplicationInfo().apply { nonLocalizedLabel = pkg }
            }
    }

    protected val cameraItem =
        PrivacyItem(PrivacyType.TYPE_CAMERA, PrivacyApplication("fakepackage", 0))
    protected val microphoneItem =
        PrivacyItem(PrivacyType.TYPE_MICROPHONE, PrivacyApplication("fakepackage", 0))

    protected fun sensorAccess(sensor: Sensor) =
        SensorAccess(
            packageName = "fakepackage",
            appName = "fakepackage",
            sensor = sensor,
            icon =
                kosmos.appIconProvider.getOrFetchAppIcon(
                    packageName = "fakepackage",
                    userHandle = UserHandle.of(0),
                    instanceKey = "AvControlsChipInteractor",
                ),
        )

    protected fun cameraModel() =
        AvControlsChipModel(
            sensorActivityModel =
                SensorActivityModel.Active(SensorActivityModel.Active.Sensors.CAMERA),
            sensorAccessList = listOf(sensorAccess(Sensor.CAMERA)),
        )

    protected fun microphoneModel() =
        AvControlsChipModel(
            sensorActivityModel =
                SensorActivityModel.Active(SensorActivityModel.Active.Sensors.MICROPHONE),
            sensorAccessList = listOf(sensorAccess(Sensor.MICROPHONE)),
        )

    protected fun cameraAndMicrophoneModel() =
        AvControlsChipModel(
            sensorActivityModel =
                SensorActivityModel.Active(
                    SensorActivityModel.Active.Sensors.CAMERA_AND_MICROPHONE
                ),
            sensorAccessList = listOf(sensorAccess(Sensor.CAMERA), sensorAccess(Sensor.MICROPHONE)),
        )

    protected fun screenSharingModel() =
        AvControlsChipModel(
            sensorActivityModel = SensorActivityModel.Inactive,
            screenShareInfo =
                ScreenShareInfo(packageName = "some.package", appName = "some.package", icon = null),
        )

    protected fun cameraAndScreenSharingModel() =
        AvControlsChipModel(
            sensorActivityModel =
                SensorActivityModel.Active(SensorActivityModel.Active.Sensors.CAMERA),
            sensorAccessList = listOf(sensorAccess(Sensor.CAMERA)),
            screenShareInfo =
                ScreenShareInfo(packageName = "some.package", appName = "some.package", icon = null),
        )

    protected fun inactiveModel() =
        AvControlsChipModel(sensorActivityModel = SensorActivityModel.Inactive)

    protected fun Kosmos.lastModel(): AvControlsChipModel? =
        collectLastValue(underTest.model).invoke()
}
