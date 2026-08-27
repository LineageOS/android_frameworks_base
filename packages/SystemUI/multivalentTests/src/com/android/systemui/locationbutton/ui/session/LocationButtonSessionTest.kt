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
package com.android.systemui.locationbutton.ui.session

import android.Manifest
import android.app.PendingIntent
import android.app.permissionui.ILocationButtonClient
import android.app.permissionui.LocationButtonRequest
import android.app.permissionui.LocationButtonSession.TEXT_TYPE_PRECISE_LOCATION
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Binder
import android.os.IBinder
import android.os.ParcelableException
import android.os.RemoteException
import android.os.UserHandle
import android.testing.TestableLooper
import android.view.WindowManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.locationbutton.domain.interactor.locationButtonInteractor
import com.android.systemui.locationbutton.ui.viewmodel.locationButtonViewModelFactory
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import java.util.function.Consumer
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
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class LocationButtonSessionTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    @get:Rule val mockitoRule = MockitoJUnit.rule()

    @Mock private lateinit var client: ILocationButtonClient
    @Mock private lateinit var clientBinder: IBinder
    @Mock private lateinit var windowManager: WindowManager
    @Mock private lateinit var packageManager: PackageManager

    private val hostToken: IBinder = Binder()
    private lateinit var underTest: LocationButtonSession

    @Before
    fun setUp() {
        whenever(packageManager.getPackageInfo(any<String>(), any<Int>())).thenReturn(PackageInfo())
        whenever(
                packageManager.getPackageInfo(any<String>(), any<PackageManager.PackageInfoFlags>())
            )
            .thenReturn(PackageInfo())
        mContext.addMockSystemService(WindowManager::class.java, windowManager)
        mContext.setMockPackageManager(packageManager)
        whenever(client.asBinder()).thenReturn(clientBinder)
    }

    @Test
    fun init_validParams_createsSessionAndLinksToDeath() {
        underTest = createSession()
        assertThat(underTest.isActive).isTrue()
        verify(clientBinder).linkToDeath(underTest, 0)
        verify(windowManager).registerTrustedPresentationListener(any(), any(), any(), any())
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)).isNotNull()
    }

    @Test
    fun close_activeSession_releasesAndClearsState() {
        underTest = createSession()
        var listenerCalled = false
        underTest.setOnLocationButtonSessionCloseListener { listenerCalled = true }

        underTest.close()
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.isActive).isFalse()
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)).isNull()
        verify(clientBinder).unlinkToDeath(underTest, 0)
        verify(windowManager).unregisterTrustedPresentationListener(any())
        assertThat(listenerCalled).isTrue()
    }

    @Test
    fun close_calledMultipleTimes_isIdempotent() {
        underTest = createSession()
        var listenerCallCount = 0
        underTest.setOnLocationButtonSessionCloseListener { listenerCallCount++ }

        underTest.close()
        underTest.close()
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.isActive).isFalse()
        assertThat(listenerCallCount).isEqualTo(1)
    }

    @Test
    fun binderDied_callsClose() {
        underTest = createSession()
        var listenerCalled = false
        underTest.setOnLocationButtonSessionCloseListener { listenerCalled = true }

        underTest.binderDied()
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.isActive).isFalse()
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)).isNull()
        assertThat(listenerCalled).isTrue()
    }

    @Test
    fun surfacePackage_returnsNonNull() {
        underTest = createSession()
        assertThat(underTest.surfacePackage).isNotNull()
    }

    @Test
    fun setCornerRadius_sessionClosed_notifiesErrorAndDoesNotUpdateState() {
        underTest = createSession()
        underTest.close()
        kosmos.fakeExecutor.runAllReady()

        underTest.setCornerRadius(15f)
        kosmos.fakeExecutor.runAllReady()

        val exceptionCaptor = argumentCaptor<ParcelableException>()
        verify(client).onSessionError(exceptionCaptor.capture())
        assertThat(exceptionCaptor.firstValue.cause).isInstanceOf(IllegalStateException::class.java)
        assertThat(exceptionCaptor.firstValue.cause?.message)
            .contains("Attempted to use a session that has already been closed.")
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)).isNull()
    }

    @Test
    fun ensureActiveSession_clientThrowsRemoteException_handlesGracefully() {
        underTest = createSession()
        underTest.close()
        kosmos.fakeExecutor.runAllReady()

        whenever(client.onSessionError(any())).thenThrow(RemoteException())
        underTest.setCornerRadius(15f)
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.isActive).isFalse()
    }

    @Test
    fun setCornerRadius_updatesInteractor() {
        underTest = createSession()
        val targetRadius = 25f
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.cornerRadius)
            .isNotEqualTo(targetRadius)

        underTest.setCornerRadius(targetRadius)
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.cornerRadius)
            .isEqualTo(targetRadius)
    }

    @Test
    fun setPressedCornerRadius_updatesInteractor() {
        underTest = createSession()
        val targetRadius = 10f
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.pressedCornerRadius)
            .isNotEqualTo(targetRadius)

        underTest.setPressedCornerRadius(targetRadius)
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.pressedCornerRadius)
            .isEqualTo(targetRadius)
    }

    @Test
    fun setBackgroundColor_forcesOpaqueAlpha() {
        underTest = createSession()
        val opaqueRed = Color.Red
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.backgroundColor)
            .isNotEqualTo(opaqueRed)

        val transparentRed = Color.Red.copy(alpha = 0.5f).toArgb()
        underTest.setBackgroundColor(transparentRed)
        kosmos.fakeExecutor.runAllReady()

        val model = requireNotNull(kosmos.locationButtonInteractor.getButtonState(SESSION_ID))
        assertThat(model.backgroundColor).isEqualTo(opaqueRed)
    }

    @Test
    fun setTextColor_updatesInteractor() {
        underTest = createSession()
        val targetColor = Color.Black
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.textColor)
            .isNotEqualTo(targetColor)

        underTest.setTextColor(targetColor.toArgb())
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.textColor)
            .isEqualTo(targetColor)
    }

    @Test
    fun setIconTint_updatesInteractor() {
        underTest = createSession()
        val targetColor = Color.Black
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.iconTint)
            .isNotEqualTo(targetColor)

        underTest.setIconTint(targetColor.toArgb())
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.iconTint)
            .isEqualTo(targetColor)
    }

    @Test
    fun setTextType_updatesInteractor() {
        underTest = createSession()
        val targetTextType = TEXT_TYPE_PRECISE_LOCATION
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.textType)
            .isNotEqualTo(targetTextType)

        underTest.setTextType(targetTextType)
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.textType)
            .isEqualTo(targetTextType)
    }

    @Test
    fun resize_updatesInteractor() {
        underTest = createSession()
        val targetWidth = dpToPx(200)
        val targetHeight = dpToPx(80)
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.width)
            .isNotEqualTo(targetWidth)
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.height)
            .isNotEqualTo(targetHeight)

        underTest.resize(targetWidth, targetHeight)
        kosmos.fakeExecutor.runAllReady()

        val model = requireNotNull(kosmos.locationButtonInteractor.getButtonState(SESSION_ID))
        assertThat(model.width).isEqualTo(targetWidth)
        assertThat(model.height).isEqualTo(targetHeight)
    }

    @Test
    fun setPadding_updatesInteractor() {
        underTest = createSession()
        val targetPadding = dpToPx(6)
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.paddingLeft)
            .isNotEqualTo(targetPadding)

        underTest.setPadding(targetPadding, targetPadding, targetPadding, targetPadding)
        kosmos.fakeExecutor.runAllReady()

        val model = requireNotNull(kosmos.locationButtonInteractor.getButtonState(SESSION_ID))
        assertThat(model.paddingLeft).isEqualTo(targetPadding)
        assertThat(model.paddingTop).isEqualTo(targetPadding)
        assertThat(model.paddingRight).isEqualTo(targetPadding)
        assertThat(model.paddingBottom).isEqualTo(targetPadding)
    }

    @Test
    fun setStrokeColor_updatesInteractor() {
        underTest = createSession()
        val targetColor = Color.Yellow
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.strokeColor)
            .isNotEqualTo(targetColor)

        underTest.setStrokeColor(targetColor.toArgb())
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.strokeColor)
            .isEqualTo(targetColor)
    }

    @Test
    fun setStrokeWidth_updatesInteractor() {
        underTest = createSession()
        val targetWidth = dpToPx(2)
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.strokeWidth)
            .isNotEqualTo(targetWidth)

        underTest.setStrokeWidth(targetWidth)
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.strokeWidth)
            .isEqualTo(targetWidth)
    }

    @Test
    fun changeConfiguration_updatesInteractor() {
        underTest = createSession()
        val newConfig = Configuration().apply { orientation = Configuration.ORIENTATION_LANDSCAPE }
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.configuration)
            .isNotEqualTo(newConfig)

        underTest.changeConfiguration(newConfig)
        kosmos.fakeExecutor.runAllReady()

        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)?.configuration)
            .isEqualTo(newConfig)
    }

    @Test
    fun handleLocationButtonClick_untrustedUiState_doesNothing() {
        val (session, trustedListener) = createSessionAndGetTrustedListener()
        underTest = session
        trustedListener.accept(false)

        underTest.handleLocationButtonClickForTesting()
        kosmos.fakeExecutor.runAllReady()

        verify(client, never()).onRequestPermissions(any())
        verify(client, never()).onPermissionsResult(any())
    }

    @Test
    fun handleLocationButtonClick_trustedAndPermissionAlreadyGranted_notifiesPermissionGranted() {
        mContext
            .getTestablePermissions()
            .setPermission(
                Manifest.permission.ACCESS_FINE_LOCATION,
                PackageManager.PERMISSION_GRANTED,
            )
        val (session, trustedListener) = createSessionAndGetTrustedListener()
        underTest = session
        trustedListener.accept(true)

        underTest.handleLocationButtonClickForTesting()
        kosmos.fakeExecutor.runAllReady()

        verify(client).onPermissionsResult(true)
        verify(client, never()).onRequestPermissions(any())
    }

    @Test
    fun handleLocationButtonClick_trustedPermissionGranted_clientThrowsRemoteException_closesSession() {
        mContext
            .getTestablePermissions()
            .setPermission(
                Manifest.permission.ACCESS_FINE_LOCATION,
                PackageManager.PERMISSION_GRANTED,
            )
        whenever(client.onPermissionsResult(any())).thenThrow(RemoteException())
        val (session, trustedListener) = createSessionAndGetTrustedListener()
        underTest = session
        trustedListener.accept(true)

        underTest.handleLocationButtonClickForTesting()
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.isActive).isFalse()
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)).isNull()
    }

    @Test
    fun handleLocationButtonClick_trustedAndPermissionNotGranted_requestsPermissions() {
        mContext
            .getTestablePermissions()
            .setPermission(
                Manifest.permission.ACCESS_FINE_LOCATION,
                PackageManager.PERMISSION_DENIED,
            )
        whenever(packageManager.permissionControllerPackageName)
            .thenReturn("com.android.permissioncontroller")
        mContext.prepareCreateContextAsUser(UserHandle.getUserHandleForUid(PACKAGE_UID), mContext)
        val (session, trustedListener) = createSessionAndGetTrustedListener()
        underTest = session
        trustedListener.accept(true)

        underTest.handleLocationButtonClickForTesting()
        kosmos.fakeExecutor.runAllReady()

        val pendingIntentCaptor = argumentCaptor<PendingIntent>()
        verify(client).onRequestPermissions(pendingIntentCaptor.capture())
        assertThat(pendingIntentCaptor.firstValue).isNotNull()
    }

    @Test
    fun handleLocationButtonClick_trustedRequestPermissions_clientThrowsRemoteException_closesSession() {
        mContext
            .getTestablePermissions()
            .setPermission(
                Manifest.permission.ACCESS_FINE_LOCATION,
                PackageManager.PERMISSION_DENIED,
            )
        whenever(packageManager.permissionControllerPackageName)
            .thenReturn("com.android.permissioncontroller")
        mContext.prepareCreateContextAsUser(UserHandle.getUserHandleForUid(PACKAGE_UID), mContext)
        whenever(client.onRequestPermissions(any())).thenThrow(RemoteException())
        val (session, trustedListener) = createSessionAndGetTrustedListener()
        underTest = session
        trustedListener.accept(true)

        underTest.handleLocationButtonClickForTesting()
        kosmos.fakeExecutor.runAllReady()

        assertThat(underTest.isActive).isFalse()
        assertThat(kosmos.locationButtonInteractor.getButtonState(SESSION_ID)).isNull()
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * mContext.resources.displayMetrics.density).toInt()
    }

    private fun createSession(
        client: ILocationButtonClient = this.client,
        request: LocationButtonRequest =
            LocationButtonRequest.Builder(dpToPx(100), dpToPx(50), Configuration()).build(),
    ): LocationButtonSession {
        return LocationButtonSession(
            context = mContext,
            hostToken = hostToken,
            displayId = mContext.displayId,
            packageName = TEST_PACKAGE,
            packageUid = PACKAGE_UID,
            request = request,
            locationButtonClient = client,
            executor = kosmos.fakeExecutor,
            interactor = kosmos.locationButtonInteractor,
            viewModelFactory = kosmos.locationButtonViewModelFactory,
            sessionId = SESSION_ID,
        )
    }

    private fun createSessionAndGetTrustedListener(
        client: ILocationButtonClient = this.client,
        request: LocationButtonRequest =
            LocationButtonRequest.Builder(dpToPx(100), dpToPx(50), Configuration()).build(),
    ): Pair<LocationButtonSession, Consumer<Boolean>> {
        val session = createSession(client, request)
        val listenerCaptor = argumentCaptor<Consumer<Boolean>>()
        verify(windowManager)
            .registerTrustedPresentationListener(any(), any(), any(), listenerCaptor.capture())
        return Pair(session, listenerCaptor.firstValue)
    }

    companion object {
        private const val TEST_PACKAGE = "com.test.package"
        private const val PACKAGE_UID = 12345
        private const val SESSION_ID = 123
    }
}
