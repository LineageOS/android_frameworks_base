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

package com.android.systemui.locationbutton

import android.app.permissionui.ILocationButtonClient
import android.app.permissionui.ILocationButtonService
import android.app.permissionui.LocationButtonRequest
import android.app.permissionui.LocationButtonSessionResponse
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.ParcelableException
import android.os.Process
import android.os.RemoteException
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.TestableLooper
import android.view.WindowManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.util.LatencyTracker
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.locationbutton.domain.interactor.locationButtonInteractor
import com.android.systemui.locationbutton.ui.viewmodel.locationButtonViewModelFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.junit.MockitoJUnit
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class LocationButtonRenderServiceTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    @get:Rule val mockitoRule = MockitoJUnit.rule()

    @Mock private lateinit var latencyTracker: LatencyTracker
    @Mock private lateinit var client: ILocationButtonClient
    @Mock private lateinit var clientBinder: IBinder
    @Mock private lateinit var windowManager: WindowManager
    @Mock private lateinit var packageManager: PackageManager

    private val hostToken: IBinder = Binder()
    private lateinit var underTest: LocationButtonRenderService

    @Before
    fun setUp() {
        mContext.addMockSystemService(WindowManager::class.java, windowManager)
        mContext.setMockPackageManager(packageManager)
        whenever(client.asBinder()).thenReturn(clientBinder)

        val packageInfo =
            PackageInfo().apply {
                packageName = mContext.packageName
                reqFeatures = emptyArray()
            }
        whenever(packageManager.getPackageInfo(any<String>(), any<Int>())).thenReturn(packageInfo)
        whenever(
                packageManager.getPackageInfo(any<String>(), any<PackageManager.PackageInfoFlags>())
            )
            .thenReturn(packageInfo)

        underTest =
            LocationButtonRenderService(
                kosmos.locationButtonInteractor,
                kosmos.locationButtonViewModelFactory,
                latencyTracker,
                kosmos.fakeExecutor,
            )
        underTest.attachBaseContext(mContext)
    }

    @Test
    @DisableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun onBind_flagDisabled_returnsNull() {
        assertThat(underTest.onBind(Intent())).isNull()
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun onBind_flagEnabled_returnsBinder() {
        val binder = underTest.onBind(Intent())
        assertThat(binder).isNotNull()
        assertThat(binder).isInstanceOf(ILocationButtonService.Stub::class.java)
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun openSession_invalidPackageName_returnsSecurityException() {
        binder.openSession(
            "com.invalid.package",
            hostToken,
            context.displayId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            client,
        )

        val exceptionCaptor = argumentCaptor<ParcelableException>()
        verify(client).onSessionError(exceptionCaptor.capture())
        assertThat(exceptionCaptor.firstValue.cause).isInstanceOf(SecurityException::class.java)
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun openSession_validPackageName_createsSessionAndNotifiesClient() {
        assumeFalse(isRobolectricTest())
        setupValidPackage()

        binder.openSession(
            TEST_PACKAGE,
            hostToken,
            context.displayId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            client,
        )
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.activeLocationButtonSessions).hasSize(1)

        val responseCaptor = argumentCaptor<LocationButtonSessionResponse>()
        verify(client).onSessionOpened(responseCaptor.capture())
        val response = responseCaptor.firstValue
        assertThat(response).isNotNull()
        assertThat(response.surfacePackage).isNotNull()
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun multipleSessions_closeOne_keepsRepositoryState_closeLast_clearsRepositoryState() {
        assumeFalse(isRobolectricTest())
        setupValidPackage()

        binder.openSession(
            TEST_PACKAGE,
            hostToken,
            context.displayId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            client,
        )
        kosmos.fakeExecutor.runAllReady()
        assertThat(underTest.activeLocationButtonSessions).hasSize(1)
        val session1 = underTest.activeLocationButtonSessions[0]

        val client2 = mock<ILocationButtonClient>()
        whenever(client2.asBinder()).thenReturn(mock())
        binder.openSession(
            TEST_PACKAGE,
            hostToken,
            context.displayId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            client2,
        )
        kosmos.fakeExecutor.runAllReady()
        assertThat(underTest.activeLocationButtonSessions).hasSize(2)
        val session2 = underTest.activeLocationButtonSessions[1]

        session1.close()
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.activeLocationButtonSessions).containsExactly(session2)
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID_2)).isNotNull()

        session2.close()
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.activeLocationButtonSessions).isEmpty()
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID_2)).isNull()
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun onDestroy_clearsRepositoryState() {
        val sessionId = SESSION_ID_1
        kosmos.locationButtonInteractor.setButtonState(
            sessionId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            1.0f,
        )
        assertThat(kosmos.locationButtonInteractor.getButtonState(sessionId)).isNotNull()

        underTest.activeLocationButtonSessions.add(mock())
        underTest.onDestroy()
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(sessionId)).isNull()
        assertThat(underTest.activeLocationButtonSessions).isEmpty()
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun openSession_clientThrowsRemoteException_closesSessionAndClearsState() {
        assumeFalse(isRobolectricTest())
        setupValidPackage()
        whenever(client.onSessionOpened(any())).thenThrow(RemoteException())

        binder.openSession(
            TEST_PACKAGE,
            hostToken,
            context.displayId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            client,
        )
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.activeLocationButtonSessions).isEmpty()
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID_1)).isNull()
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun openSession_sessionInactiveImmediately_cancelsLatencyTrackerAndReturns() {
        assumeFalse(isRobolectricTest())
        setupValidPackage()
        whenever(clientBinder.linkToDeath(any(), any())).thenThrow(RemoteException())

        binder.openSession(
            TEST_PACKAGE,
            hostToken,
            context.displayId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            client,
        )
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.activeLocationButtonSessions).isEmpty()
        verify(latencyTracker).onActionCancel(LatencyTracker.ACTION_LOCATION_BUTTON_OPEN_SESSION)
        verify(client, never()).onSessionOpened(any())
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun openSession_validPackageName_recordsLatencyTrackerStartAndEnd() {
        assumeFalse(isRobolectricTest())
        setupValidPackage()

        binder.openSession(
            TEST_PACKAGE,
            hostToken,
            context.displayId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            client,
        )
        kosmos.fakeExecutor.runAllReady()

        verify(latencyTracker).onActionStart(LatencyTracker.ACTION_LOCATION_BUTTON_OPEN_SESSION)
        verify(latencyTracker).onActionEnd(LatencyTracker.ACTION_LOCATION_BUTTON_OPEN_SESSION)
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_LOCATION_BUTTON_ENABLED)
    fun openSession_packageNotFound_returnsSecurityException() {
        val packageName = "com.nonexistent.package"
        whenever(
                packageManager.getPackageUidAsUser(
                    packageName,
                    UserHandle.getUserId(Process.myUid()),
                )
            )
            .thenThrow(PackageManager.NameNotFoundException())

        binder.openSession(
            packageName,
            hostToken,
            context.displayId,
            LocationButtonRequest.Builder(dpToPx(200), dpToPx(80), context.resources.configuration)
                .build(),
            client,
        )

        val exceptionCaptor = argumentCaptor<ParcelableException>()
        verify(client).onSessionError(exceptionCaptor.capture())
        assertThat(exceptionCaptor.firstValue.cause).isInstanceOf(SecurityException::class.java)
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }

    private fun setupValidPackage(packageName: String = TEST_PACKAGE) {
        val callingUid = Process.myUid()
        whenever(packageManager.getPackageUidAsUser(packageName, UserHandle.getUserId(callingUid)))
            .thenReturn(callingUid)
    }

    private val binder: ILocationButtonService
        get() = ILocationButtonService.Stub.asInterface(underTest.onBind(Intent()))

    companion object {
        private const val TEST_PACKAGE = "com.valid.package"
        private const val SESSION_ID_1 = 1
        private const val SESSION_ID_2 = 2
    }
}
