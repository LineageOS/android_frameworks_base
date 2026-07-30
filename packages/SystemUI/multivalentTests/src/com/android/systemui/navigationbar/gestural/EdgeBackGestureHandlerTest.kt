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

package com.android.systemui.navigationbar.gestural

import android.content.ComponentName
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Handler
import android.testing.TestableLooper
import android.view.IWindowManager
import android.view.ViewConfiguration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.LauncherProxyService
import com.android.systemui.SysuiTestCase
import com.android.systemui.model.SysUiState
import com.android.systemui.navigationbar.NavigationModeController
import com.android.systemui.navigationbar.gestural.domain.GestureInteractor
import com.android.systemui.navigationbar.gestural.domain.TaskInfo
import com.android.systemui.navigationbar.gestural.domain.TaskMatcher
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.settings.UserTracker
import com.android.systemui.topui.TopUiController
import com.android.systemui.util.concurrency.UiThreadContext
import com.android.systemui.util.kotlin.JavaAdapter
import com.android.wm.shell.shared.desktopmode.DesktopState
import com.google.common.truth.Truth.assertThat
import java.util.Optional
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
@SmallTest
class EdgeBackGestureHandlerTest : SysuiTestCase() {

    @Test
    fun testConfigBackGestureBlockingActivities_registersBlockedMatchers() {
        mContext.orCreateTestableResources.addOverride(
            com.android.systemui.res.R.array.config_back_gesture_blocking_activities,
            arrayOf(
                "com.example.test1/.TestActivity1",
                "invalid_component_string",
                "com.example.test2/.TestActivity2",
            ),
        )

        val gestureInteractor = mock<GestureInteractor>()
        val navigationModeController = mock<NavigationModeController>()

        whenever(navigationModeController.currentUserContext).thenReturn(mContext)

        EdgeBackGestureHandler(
            mContext,
            mock<LauncherProxyService>(),
            mock<SysUiState>(),
            mock<UiThreadContext>(),
            { r -> r.run() },
            Handler(TestableLooper.get(this).looper),
            mock<UserTracker>(),
            navigationModeController,
            mock<ViewConfiguration>(),
            mock<IWindowManager>(),
            mock<InputManager>(),
            Optional.empty(),
            Optional.empty(),
            mock<FalsingManager>(),
            { null },
            { null },
            mock<TopUiController>(),
            gestureInteractor,
            mock<JavaAdapter>(),
            mock<DisplayManager>(),
            mock<DisplayBackGestureHandlerImpl.Factory>(),
            mock<DesktopState>(),
        )

        val captor = argumentCaptor<TaskMatcher>()
        verify(gestureInteractor, times(2))
            .addGestureBlockedMatcher(captor.capture(), eq(GestureInteractor.Scope.Local))

        assertThat(captor.allValues).hasSize(2)

        val taskInfo1 =
            TaskInfo(ComponentName.unflattenFromString("com.example.test1/.TestActivity1")!!, 0)
        assertThat(captor.allValues[0].matches(taskInfo1)).isTrue()

        val taskInfo2 =
            TaskInfo(ComponentName.unflattenFromString("com.example.test2/.TestActivity2")!!, 0)
        assertThat(captor.allValues[1].matches(taskInfo2)).isTrue()
    }
}
