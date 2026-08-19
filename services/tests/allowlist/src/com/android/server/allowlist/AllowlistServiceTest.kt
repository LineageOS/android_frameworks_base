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

package com.android.server.allowlist

import android.Manifest
import android.app.appfunctions.flags.Flags
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Binder
import android.os.Bundle
import android.os.RemoteCallback
import android.os.UserHandle
import android.os.allowlist.AllowlistManager
import android.os.allowlist.AllowlistManagerInternal
import android.os.allowlist.AllowlistRequest
import android.os.allowlist.IAllowlistProviderService
import android.os.allowlist.IOnAllowlistChangedListener
import android.os.test.FakePermissionEnforcer
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.internal.util.test.LocalServiceKeeperRule
import com.android.server.LocalServices
import com.android.server.appbinding.AppBindingService
import com.android.server.appbinding.AppServiceConnection
import com.android.server.appbinding.finders.AllowlistProviderServiceFinder
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.junit.MockitoJUnit

@RunWith(AndroidJUnit4::class)
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
class AllowlistServiceTest {

    @get:Rule
    val checkFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @get:Rule
    val mockitoRule = MockitoJUnit.rule()

    @get:Rule
    val localServiceKeeperRule = LocalServiceKeeperRule()

    private val fakePermissionEnforcer = FakePermissionEnforcer()

    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var mockResources: Resources
    @Mock private lateinit var mockAppBindingService: AppBindingService

    private lateinit var service: AllowlistService

    private lateinit var internalService: AllowlistManagerInternal
    @Mock private lateinit var mockProviderService: IAllowlistProviderService
    @Mock private lateinit var mockConnection: AppServiceConnection
    @Mock private lateinit var mockListener: IOnAllowlistChangedListener
    @Mock private lateinit var mockListenerBinder: android.os.IBinder
    @Mock private lateinit var mockListener2: IOnAllowlistChangedListener
    @Mock private lateinit var mockListenerBinder2: android.os.IBinder

    @Before
    fun setUp() {
        localServiceKeeperRule.overrideLocalService(
            AppBindingService::class.java,
            mockAppBindingService,
        )

        fakePermissionEnforcer.grant(Manifest.permission.QUERY_ALLOWLIST)
        doReturn(fakePermissionEnforcer)
            .`when`(mockContext).getSystemService(Context.PERMISSION_ENFORCER_SERVICE)
        doReturn(PackageManager.PERMISSION_GRANTED)
            .`when`(mockContext).checkCallingOrSelfPermission(anyString())
        doReturn(mockResources).`when`(mockContext).resources
        doReturn("com.google.android.gms")
            .`when`(mockResources).getString(com.android.internal.R.string.config_allowlistProviderServicePackage)

        doReturn(mockListenerBinder).`when`(mockListener).asBinder()
        doReturn(mockListener).`when`(mockListenerBinder).queryLocalInterface(anyString())
        doReturn(mockListenerBinder2).`when`(mockListener2).asBinder()
        doReturn(mockListener2).`when`(mockListenerBinder2).queryLocalInterface(anyString())
        doReturn("com.google.android.gms").`when`(mockConnection).packageName
        doReturn(mockProviderService).`when`(mockConnection).serviceBinder

        service = AllowlistService(mockContext)
        internalService = service.internalService
        LocalServices.addService(AllowlistManagerInternal::class.java, internalService)
        assertNotNull(service.binderService)
    }

    @After
    fun tearDown() {
        LocalServices.removeServiceForTest(AllowlistManagerInternal::class.java)
    }

    @Test
    fun testQueryAllowlist_dispatchesWithSystemUserId() {
        val request = AllowlistRequest(123, Bundle())
        val callback = RemoteCallback {}

        service.binderService.queryAllowlist(request, callback)

        verify(mockAppBindingService).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            any(),
            anyLong()
        )
    }

    @Test
    fun testAddListener_beforeConnected_waitsUntilOnConnected() {
        val request = AllowlistRequest(123, Bundle())

        service.binderService.addOnAllowlistChangedListener(request, mockListener)

        // Adding listener should attempt to dispatch to kick off connection
        verify(mockAppBindingService, times(1)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            any(),
            anyLong()
        )
        verify(mockListener, never()).onAllowlistChanged(any())

        // Provider connects
        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        verify(mockAppBindingService, times(2)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )

        consumerCaptor.value.accept(mockConnection)

        verify(mockProviderService).addRequestForAllowlistChange(eq(request), any())
        verify(mockListener).onAllowlistChanged(eq(request))
    }

    @Test
    fun testAddListener_afterConnected_dispatchesImmediately() {
        val request = AllowlistRequest(123, Bundle())

        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.binderService.addOnAllowlistChangedListener(request, mockListener)

        verify(mockAppBindingService).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )

        consumerCaptor.value.accept(mockConnection)
        verify(mockProviderService).addRequestForAllowlistChange(eq(request), any())
    }

    @Test
    fun testAddListener_multipleListenersForSameRequest_afterConnected_dispatchesEachTime() {
        val request = AllowlistRequest(123, Bundle())

        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>

        // Add first listener
        service.binderService.addOnAllowlistChangedListener(request, mockListener)

        verify(mockAppBindingService, times(1)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)
        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(request), any())

        // Add second listener for the same request: should dispatch again
        service.binderService.addOnAllowlistChangedListener(request, mockListener2)

        verify(mockAppBindingService, times(2)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)
        verify(mockProviderService, times(2)).addRequestForAllowlistChange(eq(request), any())

        // Remove first listener: request should not be removed from provider because mockListener2 is still listening
        service.binderService.removeOnAllowlistChangedListener(mockListener)
        verify(mockProviderService, never()).removeRequestForAllowlistChange(any())

        // Remove second listener: now request should be removed from provider
        service.binderService.removeOnAllowlistChangedListener(mockListener2)
        verify(mockAppBindingService, times(3)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)
        verify(mockProviderService, times(1)).removeRequestForAllowlistChange(eq(request))
    }

    @Test
    fun testAddListener_multipleListenersForSameRequest_beforeConnected_notifiesAllListenersOnConnected() {
        val request = AllowlistRequest(123, Bundle())

        // Add both listeners before connected
        service.binderService.addOnAllowlistChangedListener(request, mockListener)
        service.binderService.addOnAllowlistChangedListener(request, mockListener2)

        // Adding listeners before connected attempts to dispatch to kick off connection
        verify(mockAppBindingService, times(2)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            any(),
            anyLong()
        )
        verify(mockListener, never()).onAllowlistChanged(any())
        verify(mockListener2, never()).onAllowlistChanged(any())

        // Connect
        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        verify(mockAppBindingService, times(3)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)

        // Request is registered once with provider on connection
        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(request), any())
        // Both listeners receive the initial callback
        verify(mockListener, times(1)).onAllowlistChanged(eq(request))
        verify(mockListener2, times(1)).onAllowlistChanged(eq(request))
    }

    @Test
    fun testOnDisconnected_thenOnConnected_reRegistersAndNotifies() {
        val request = AllowlistRequest(123, Bundle())

        // Add listener when disconnected
        service.binderService.addOnAllowlistChangedListener(request, mockListener)

        // Connect
        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        verify(mockAppBindingService, times(2)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)
        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(request), any())
        verify(mockListener, times(1)).onAllowlistChanged(eq(request))

        // Disconnect
        service.onProviderServiceDisconnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        // Reconnect
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        verify(mockAppBindingService, times(3)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)

        // Listener re-registered and re-notified
        verify(mockProviderService, times(2)).addRequestForAllowlistChange(eq(request), any())
        verify(mockListener, times(2)).onAllowlistChanged(eq(request))
    }

    @Test
    fun testRemoveListener_whenConnected_removesFromProvider() {
        val request = AllowlistRequest(123, Bundle())

        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")
        service.binderService.addOnAllowlistChangedListener(request, mockListener)

        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.binderService.removeOnAllowlistChangedListener(mockListener)

        verify(mockAppBindingService, times(2)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)
        verify(mockProviderService).removeRequestForAllowlistChange(eq(request))
    }

    @Test
    fun testOnConnected_nonSystemUser_ignored() {
        val nonSystemUserId = 10
        val request = AllowlistRequest(123, Bundle())

        service.binderService.addOnAllowlistChangedListener(request, mockListener)

        // Non-system user connects
        service.onProviderServiceConnected(nonSystemUserId, "com.google.android.gms")

        // Should not trigger registration or notify listener for non-system user
        verify(mockAppBindingService, times(1)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            any(),
            anyLong()
        )
        verify(mockAppBindingService, never()).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(nonSystemUserId),
            any(),
            anyLong()
        )
        verify(mockListener, never()).onAllowlistChanged(any())
    }

    @Test
    fun testOnDisconnected_nonSystemUser_ignored() {
        val nonSystemUserId = 10
        val request = AllowlistRequest(123, Bundle())

        // Connect as system user
        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        // Disconnect as non-system user
        service.onProviderServiceDisconnected(nonSystemUserId, "com.google.android.gms")

        // Adding listener should still dispatch immediately because provider is still connected
        service.binderService.addOnAllowlistChangedListener(request, mockListener)

        verify(mockAppBindingService).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)
        verify(mockProviderService).addRequestForAllowlistChange(eq(request), any())
    }

    @Test
    fun testOnConnected_removesListenerBeforeEventDispatches_doesNotRegisterStaleRequest() {
        val request1 = AllowlistRequest(123, Bundle())
        val request2 = AllowlistRequest(456, Bundle())

        // Add listeners before connected
        service.binderService.addOnAllowlistChangedListener(request1, mockListener)
        service.binderService.addOnAllowlistChangedListener(request2, mockListener2)

        // Connect
        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        verify(mockAppBindingService, times(3)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )

        // Remove the listener for request1 before the async callback executes
        service.binderService.removeOnAllowlistChangedListener(mockListener)

        // Now execute the async callback
        consumerCaptor.value.accept(mockConnection)

        // The stale request1 should not be registered with the provider and listener should not be notified
        verify(mockProviderService, never()).addRequestForAllowlistChange(eq(request1), any())
        verify(mockListener, never()).onAllowlistChanged(any())

        // The active request2 should be registered and notified
        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(request2), any())
        verify(mockListener2, times(1)).onAllowlistChanged(eq(request2))
    }

    @Test
    fun testOnConnected_removesListenerDuringIpc_cleansUpProviderRegistration() {
        val request1 = AllowlistRequest(123, Bundle())
        val request2 = AllowlistRequest(456, Bundle())

        // Add listeners before connected
        service.binderService.addOnAllowlistChangedListener(request1, mockListener)
        service.binderService.addOnAllowlistChangedListener(request2, mockListener2)

        // Connect
        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        verify(mockAppBindingService, times(3)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )

        // Simulate listener removal occurring while addRequestForAllowlistChange is executing for request1
        doAnswer {
            service.binderService.removeOnAllowlistChangedListener(mockListener)
            null
        }.`when`(mockProviderService).addRequestForAllowlistChange(eq(request1), any())

        // Execute callback
        consumerCaptor.value.accept(mockConnection)

        // request1 addRequest was called, but since listener was removed during IPC, it compensated by removing request from provider
        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(request1), any())
        verify(mockProviderService, times(1)).removeRequestForAllowlistChange(eq(request1))
        verify(mockListener, never()).onAllowlistChanged(any())

        // request2 should be registered without removal
        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(request2), any())
        verify(mockProviderService, never()).removeRequestForAllowlistChange(eq(request2))
        verify(mockListener2, times(1)).onAllowlistChanged(eq(request2))
    }

    @Test
    fun testAddListener_removesListenerDuringIpc_cleansUpProviderRegistration() {
        val request1 = AllowlistRequest(123, Bundle())
        val request2 = AllowlistRequest(456, Bundle())

        // Provider is already connected
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.google.android.gms")

        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>

        // Simulate listener removal occurring while addRequestForAllowlistChange is executing for request1
        doAnswer {
            service.binderService.removeOnAllowlistChangedListener(mockListener)
            null
        }.`when`(mockProviderService).addRequestForAllowlistChange(eq(request1), any())

        service.binderService.addOnAllowlistChangedListener(request1, mockListener)

        verify(mockAppBindingService, times(1)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )

        consumerCaptor.value.accept(mockConnection)

        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(request1), any())
        verify(mockProviderService, times(1)).removeRequestForAllowlistChange(eq(request1))

        // Adding request2 should succeed without removal
        service.binderService.addOnAllowlistChangedListener(request2, mockListener2)
        verify(mockAppBindingService, times(3)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )
        consumerCaptor.value.accept(mockConnection)

        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(request2), any())
        verify(mockProviderService, never()).removeRequestForAllowlistChange(eq(request2))
    }

    @Test
    fun testOnProviderServiceConnected_withTestProvider_registersTestAllowlistRequestOnly() {
        val testRequest = AllowlistRequest(AllowlistManager.ALLOWLIST_ID_TEST, Bundle())
        val regularRequest = AllowlistRequest(123, Bundle())

        service.binderService.addOnAllowlistChangedListener(testRequest, mockListener2)
        service.binderService.addOnAllowlistChangedListener(regularRequest, mockListener)

        val consumerCaptor = ArgumentCaptor.forClass(java.util.function.Consumer::class.java)
            as ArgumentCaptor<java.util.function.Consumer<AppServiceConnection>>
        service.binderService.setTestAllowlistProvider("com.android.test.provider")
        service.onProviderServiceConnected(UserHandle.USER_SYSTEM, "com.android.test.provider")

        verify(mockAppBindingService, times(3)).dispatchAppServiceEvent(
            eq(AllowlistProviderServiceFinder::class.java),
            eq(UserHandle.USER_SYSTEM),
            consumerCaptor.capture(),
            anyLong()
        )

        `when`(mockConnection.packageName).thenReturn("com.android.test.provider")
        consumerCaptor.value.accept(mockConnection)

        verify(mockProviderService, times(1)).addRequestForAllowlistChange(eq(testRequest), any())
        verify(mockProviderService, never()).addRequestForAllowlistChange(eq(regularRequest), any())
    }

    @Test
    fun testGetServices_returnsSameInstance() {
        assertSame(service.binderService, service.binderService)
    }
}
