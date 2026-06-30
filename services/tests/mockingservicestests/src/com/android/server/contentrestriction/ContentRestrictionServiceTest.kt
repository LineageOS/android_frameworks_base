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

package com.android.server.contentrestriction

import android.app.contentsafety.ClassifiableContent
import android.app.contentsafety.ContentClassificationResult
import android.app.contentsafety.IContentSafetyCallback
import android.app.role.OnRoleHoldersChangedListener
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.LocusId
import android.content.pm.UserInfo
import android.net.Uri
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.os.UserHandle
import android.service.contentsafety.IContentSafetyAppService
import android.util.ArraySet
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn
import com.android.internal.os.BackgroundThread
import com.android.modules.utils.testing.ExtendedMockitoRule
import com.android.server.LocalServices
import com.android.server.appbinding.AppBindingService
import com.android.server.appbinding.AppServiceConnection
import com.android.server.appbinding.finders.ContentSafetyAppServiceFinder
import com.android.server.pm.UserManagerInternal
import com.android.server.testutils.mock
import com.android.server.testutils.whenever
import java.io.File
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference
import java.util.function.Consumer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Captor
import org.mockito.Mock
import org.mockito.Mockito.any
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.eq
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.MockitoAnnotations

/**
 * Unit tests for [ContentRestrictionService].
 *
 * Build/Install/Run: atest
 * FrameworksMockingServicesTests:com.android.server.contentrestriction.ContentRestrictionServiceTest
 */
// TODO(b/469111708): Add the test directories to the `PREUPLOAD.cfg`.
@RunWith(AndroidJUnit4::class)
class ContentRestrictionServiceTest {

    private var userId: Int = 0
    private var callingUid: Int = 0
    private val callingPackageName = "com.test.app"
    private val filterAppPackage = "com.example.filterapp"
    private val mockUri = Uri.parse("content://mock")

    @get:Rule
    val extendedMockitoRule =
        ExtendedMockitoRule.Builder(this).mockStatic(BackgroundThread::class.java).build()

    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var mockPackageManager: android.content.pm.PackageManager
    @Mock private lateinit var mockAppBindingService: AppBindingService
    @Mock private lateinit var mockRoleManager: RoleManager
    @Mock private lateinit var mockUserManagerInternal: UserManagerInternal
    @Mock private lateinit var mockLocusId: LocusId
    @Mock private lateinit var mockInjector: ContentRestrictionService.Injector
    private lateinit var mockData: ParcelFileDescriptor

    @Captor private lateinit var consumerCaptor: ArgumentCaptor<Consumer<AppServiceConnection>>

    private lateinit var context: Context
    private lateinit var service: ContentRestrictionService
    private lateinit var roleListener: OnRoleHoldersChangedListener
    private lateinit var userLifecycleListener: UserManagerInternal.UserLifecycleListener

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        val tempFile = File.createTempFile("test_pfd", null)
        tempFile.deleteOnExit()
        val realPfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
        mockData = org.mockito.Mockito.spy(realPfd)

        userId = UserHandle.getCallingUserId()
        context = ApplicationProvider.getApplicationContext()
        callingUid = Binder.getCallingUid()

        LocalServices.removeServiceForTest(AppBindingService::class.java)
        LocalServices.removeServiceForTest(UserManagerInternal::class.java)
        LocalServices.removeServiceForTest(ContentRestrictionManagerInternal::class.java)

        LocalServices.addService(AppBindingService::class.java, mockAppBindingService)
        LocalServices.addService(UserManagerInternal::class.java, mockUserManagerInternal)

        val mockExecutor = Executor { task -> task.run() }
        doReturn(mockExecutor).`when` { BackgroundThread.getExecutor() }

        whenever(mockContext.packageManager).thenReturn(mockPackageManager)
        whenever(mockPackageManager.getNameForUid(anyInt())).thenReturn(callingPackageName)
        whenever(mockContext.userId).thenReturn(userId)
        whenever(mockContext.resources).thenReturn(context.resources)
        whenever(mockContext.mainExecutor).thenReturn(context.mainExecutor)
        whenever(mockInjector.callingUid).thenReturn(android.os.Process.SYSTEM_UID)

        service =
            ContentRestrictionService(
                mockContext,
                mockAppBindingService,
                mockRoleManager,
                mockUserManagerInternal,
                mockInjector,
            )

        LocalServices.addService(ContentRestrictionManagerInternal::class.java, service.mInternal)

        val listenerCaptor = ArgumentCaptor.forClass(OnRoleHoldersChangedListener::class.java)
        verify(mockRoleManager)
            .addOnRoleHoldersChangedListenerAsUser(
                any(),
                listenerCaptor.capture(),
                eq(UserHandle.ALL),
            )
        roleListener = listenerCaptor.value

        val userLifecycleListenerCaptor =
            ArgumentCaptor.forClass(UserManagerInternal.UserLifecycleListener::class.java)
        verify(mockUserManagerInternal)
            .addUserLifecycleListener(userLifecycleListenerCaptor.capture())
        userLifecycleListener = userLifecycleListenerCaptor.value

        assertFalse(service.isContentRestrictionEnabledForUser(userId))
    }

    @After
    fun tearDown() {
        LocalServices.removeServiceForTest(ContentRestrictionManagerInternal::class.java)
    }

    @Test
    fun testIsContentRestrictionEnabled_whenEnabled_returnsTrue() {
        setServiceEnabled(true)
        assertTrue(service.isContentRestrictionEnabledForUser(userId))
    }

    @Test
    @Throws(RemoteException::class)
    fun testRequestClassification_serviceDisabled_returnsUnclassified() {
        setServiceEnabled(false)

        val callback = mock<IContentSafetyCallback>()
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()

        service.requestClassification(userId, content, callback)

        val captor = ArgumentCaptor.forClass(ContentClassificationResult::class.java)
        verify(callback).onResult(captor.capture())
        assertEquals(ContentClassificationResult.TYPE_UNCLASSIFIED, captor.value.type)
        verify(mockAppBindingService, never()).dispatchAppServiceEvent(any(), anyInt(), any())
    }

    @Test
    @Throws(RemoteException::class)
    fun testRequestClassification_serviceEnabled_bindsAndCallsApp() {
        setServiceEnabled(true)

        val callback = mock<IContentSafetyCallback>()
        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(mockData).build()
        val receivedContent = AtomicReference<ClassifiableContent>()
        val connection = createMockConnection(filterAppPackage, true, receivedContent)

        service.requestClassification(userId, content, callback)
        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(connection)

        val capturedContent = receivedContent.get()
        assertNotNull(capturedContent)
        assertEquals(callingPackageName, capturedContent.originatingPackageName)
    }

    @Test
    @Throws(RemoteException::class)
    fun testRequestClassification_remoteException_failsOpen() {
        setServiceEnabled(true)

        val callback = mock<IContentSafetyCallback>()
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val connection =
            createMockExceptionConnection(filterAppPackage, RemoteException("Test Exception"))

        service.requestClassification(userId, content, callback)
        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(connection)

        val captor = ArgumentCaptor.forClass(ContentClassificationResult::class.java)
        verify(callback).onResult(captor.capture())
        assertEquals(ContentClassificationResult.TYPE_UNCLASSIFIED, captor.value.type)
    }

    @Test
    @Throws(RemoteException::class)
    fun testRequestClassification_serviceEnabled_nullBinder_failsOpen() {
        setServiceEnabled(true)

        val callback = mock<IContentSafetyCallback>()
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val connection = createMockNullBinderConnection(filterAppPackage)

        service.requestClassification(userId, content, callback)
        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(connection)

        val captor = ArgumentCaptor.forClass(ContentClassificationResult::class.java)
        verify(callback).onResult(captor.capture())
        assertEquals(ContentClassificationResult.TYPE_UNCLASSIFIED, captor.value.type)
    }

    @Test
    fun onUserRemoved_removesSettings() {
        setServiceEnabled(true)
        val userInfo = UserInfo(userId, "test_user", 0)
        userLifecycleListener.onUserRemoved(userInfo)
        assertFalse(service.isContentRestrictionEnabledForUser(userId))
    }

    @Test
    @Throws(RemoteException::class)
    fun testRequestClassification_multipleApps_allAllow_returnsTrue() {
        val packages = listOf("app1", "app2")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(userId, packages, "test_source")

        val callback = mock<IContentSafetyCallback>()
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()

        val conn1 = createMockConnection("app1", true)
        val conn2 = createMockConnection("app2", true)

        service.requestClassification(userId, content, callback)

        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(conn1)
        consumerCaptor.value.accept(conn2)

        val captor = ArgumentCaptor.forClass(ContentClassificationResult::class.java)
        verify(callback).onResult(captor.capture())
        assertEquals(ContentClassificationResult.TYPE_ALLOWED, captor.value.type)
    }

    @Test
    @Throws(RemoteException::class, IOException::class)
    fun testRequestClassification_multipleApps_withPipe_multiplexesSuccessfully() {
        val packages = listOf("app1", "app2")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(userId, packages, "test_source")

        val pipe = ParcelFileDescriptor.createPipe()
        val readPfd = pipe[0]
        val writePfd = pipe[1]

        ParcelFileDescriptor.AutoCloseOutputStream(writePfd).use { os ->
            os.write("Hello, World!".toByteArray(Charsets.UTF_8))
        }

        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(readPfd).build()
        val callback = mock<IContentSafetyCallback>()

        val receivedContent1 = AtomicReference<ClassifiableContent>()
        val receivedContent2 = AtomicReference<ClassifiableContent>()
        val receivedText1 = AtomicReference<String>()
        val receivedText2 = AtomicReference<String>()
        val conn1 = createMockConnection("app1", true, receivedContent1, receivedText1)
        val conn2 = createMockConnection("app2", true, receivedContent2, receivedText2)

        service.requestClassification(userId, content, callback)

        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(conn1)
        consumerCaptor.value.accept(conn2)

        val pfd1 = receivedContent1.get()?.data
        val pfd2 = receivedContent2.get()?.data

        assertNotNull(pfd1)
        assertNotNull(pfd2)
        assertTrue(pfd1 !== readPfd)
        assertTrue(pfd2 !== readPfd)
        assertTrue(pfd1 !== pfd2)

        assertEquals("Hello, World!", receivedText1.get())
        assertEquals("Hello, World!", receivedText2.get())
    }

    @Test
    @Throws(RemoteException::class, IOException::class)
    fun testRequestClassification_multipleApps_withSocket_multiplexesSuccessfully() {
        val packages = listOf("app1", "app2")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(userId, packages, "test_source")

        val socketPair = ParcelFileDescriptor.createSocketPair()
        val socketA = socketPair[0]
        val socketB = socketPair[1]

        ParcelFileDescriptor.AutoCloseOutputStream(socketB).use { os ->
            os.write("Socket Data!".toByteArray(Charsets.UTF_8))
        }

        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(socketA).build()
        val callback = mock<IContentSafetyCallback>()

        val receivedContent1 = AtomicReference<ClassifiableContent>()
        val receivedContent2 = AtomicReference<ClassifiableContent>()
        val receivedText1 = AtomicReference<String>()
        val receivedText2 = AtomicReference<String>()
        val conn1 = createMockConnection("app1", true, receivedContent1, receivedText1)
        val conn2 = createMockConnection("app2", true, receivedContent2, receivedText2)

        service.requestClassification(userId, content, callback)

        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(conn1)
        consumerCaptor.value.accept(conn2)

        val pfd1 = receivedContent1.get()?.data
        val pfd2 = receivedContent2.get()?.data

        assertNotNull(pfd1)
        assertNotNull(pfd2)
        assertTrue(pfd1 !== socketA)
        assertTrue(pfd2 !== socketA)
        assertTrue(pfd1 !== pfd2)

        assertEquals("Socket Data!", receivedText1.get())
        assertEquals("Socket Data!", receivedText2.get())
    }

    @Test
    @Throws(RemoteException::class)
    fun testRequestClassification_multipleApps_oneBlocks_returnsFalse() {
        val packages = listOf("app1", "app2")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(userId, packages, "test_source")

        val callback = mock<IContentSafetyCallback>()
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()

        val conn1 = createMockConnection("app1", true)
        val conn2 = createMockConnection("app2", false)

        service.requestClassification(userId, content, callback)

        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(conn1)
        consumerCaptor.value.accept(conn2)

        val captor = ArgumentCaptor.forClass(ContentClassificationResult::class.java)
        verify(callback).onResult(captor.capture())
        assertEquals(ContentClassificationResult.TYPE_BLOCKED, captor.value.type)
    }

    @Test
    fun testRequestClassification_invalidContentId_closesFdAndThrows() {
        val content = mock<ClassifiableContent>()
        whenever(content.id).thenReturn(null)
        whenever(content.data).thenReturn(mockData)
        doThrow(IllegalArgumentException("LocusId cannot be null")).whenever(content).validate()

        val callback = mock<IContentSafetyCallback>()

        try {
            service.requestClassification(userId, content, callback)
            org.junit.Assert.fail("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // expected
        }

        verify(mockData).close()
    }

    @Test
    fun testRequestClassification_invalidContentMimeType_closesFdAndThrows() {
        val content = mock<ClassifiableContent>()
        whenever(content.id).thenReturn(mockLocusId)
        whenever(content.mimeType).thenReturn(null)
        whenever(content.data).thenReturn(mockData)
        doThrow(IllegalArgumentException("MIME type cannot be null")).whenever(content).validate()

        val callback = mock<IContentSafetyCallback>()

        try {
            service.requestClassification(userId, content, callback)
            org.junit.Assert.fail("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // expected
        }

        verify(mockData).close()
    }

    @Test
    fun testRequestClassification_permissionDenied_closesFdAndThrows() {
        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(mockData).build()
        val callback = mock<IContentSafetyCallback>()

        whenever(
                mockContext.checkCallingOrSelfPermission("android.permission.INTERACT_ACROSS_USERS")
            )
            .thenReturn(android.content.pm.PackageManager.PERMISSION_DENIED)

        // Trigger different userId to force permission check
        val differentUserId = userId + 1

        try {
            service.requestClassification(differentUserId, content, callback)
            org.junit.Assert.fail("Expected SecurityException")
        } catch (e: SecurityException) {
            // expected
        }

        verify(mockData).close()
    }

    @Test
    fun testRequestClassification_nullCallback_closesFd() {
        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(mockData).build()

        service.requestClassification(userId, content, null)

        verify(mockData).close()
    }

    @Test
    fun testRequestClassification_serviceDisabled_closesFd() {
        setServiceEnabled(false)
        val callback = mock<IContentSafetyCallback>()
        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(mockData).build()

        service.requestClassification(userId, content, callback)

        verify(mockData).close()
    }

    @Test
    fun testRequestClassification_noRoleHolders_closesFd() {
        setServiceEnabled(true)
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(emptyList())

        val callback = mock<IContentSafetyCallback>()
        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(mockData).build()

        service.requestClassification(userId, content, callback)

        verify(mockData).close()
    }

    @Test
    @Throws(RemoteException::class)
    fun testRequestClassification_asyncResolution_closesFd() {
        setServiceEnabled(true)

        val callback = mock<IContentSafetyCallback>()
        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(mockData).build()
        val connection = createMockConnection("com.example.filterapp", true)

        service.requestClassification(userId, content, callback)
        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(connection)

        verify(mockData).close()
    }

    @Test
    fun testRequestClassification_writableFd_closesFdAndThrows() {
        val content = mock<ClassifiableContent>()
        whenever(content.data).thenReturn(mockData)
        doThrow(IllegalArgumentException("ParcelFileDescriptor is not read-only"))
            .whenever(content)
            .validate()

        val callback = mock<IContentSafetyCallback>()

        try {
            service.requestClassification(userId, content, callback)
            org.junit.Assert.fail("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            // expected
            assertTrue(e.message!!.contains("ParcelFileDescriptor is not read-only"))
        }

        verify(mockData).close()
    }

    private fun createMockConnection(
        packageName: String,
        allowed: Boolean,
        receivedContent: AtomicReference<ClassifiableContent>? = null,
        receivedText: AtomicReference<String>? = null,
    ): AppServiceConnection {
        val connection = mock<AppServiceConnection>()
        val appServiceStub =
            object : IContentSafetyAppService.Stub() {
                override fun onClassifyContent(
                    content: ClassifiableContent,
                    callback: IContentSafetyCallback,
                ) {
                    receivedContent?.set(content)
                    val pfd = content.data
                    if (pfd != null && receivedText != null) {
                        try {
                            val text =
                                ParcelFileDescriptor.AutoCloseInputStream(pfd)
                                    .readBytes()
                                    .toString(Charsets.UTF_8)
                            receivedText.set(text)
                        } catch (e: Exception) {
                            // ignore
                        }
                    }
                    callback.onResult(
                        ContentClassificationResult(
                            content.id,
                            if (allowed) ContentClassificationResult.TYPE_ALLOWED
                            else ContentClassificationResult.TYPE_BLOCKED,
                        )
                    )
                }

                override fun onContentSafetyEnabled(enabled: Boolean) {}
            }
        whenever(connection.getServiceBinder()).thenReturn(appServiceStub)
        whenever(connection.getPackageName()).thenReturn(packageName)
        whenever(connection.isConnected()).thenReturn(true)
        return connection
    }

    private fun createMockExceptionConnection(
        packageName: String,
        exception: RemoteException,
    ): AppServiceConnection {
        val connection = mock<AppServiceConnection>()
        val appServiceStub =
            object : IContentSafetyAppService.Stub() {
                @Throws(RemoteException::class)
                override fun onClassifyContent(
                    content: ClassifiableContent,
                    callback: IContentSafetyCallback,
                ) {
                    throw exception
                }

                override fun onContentSafetyEnabled(enabled: Boolean) {}
            }
        whenever(connection.getServiceBinder()).thenReturn(appServiceStub)
        whenever(connection.getPackageName()).thenReturn(packageName)
        whenever(connection.isConnected()).thenReturn(true)
        return connection
    }

    private fun createMockNullBinderConnection(packageName: String): AppServiceConnection {
        val connection = mock<AppServiceConnection>()
        whenever(connection.getServiceBinder()).thenReturn(null)
        whenever(connection.getPackageName()).thenReturn(packageName)
        whenever(connection.isConnected()).thenReturn(true)
        return connection
    }

    private fun createMockErrorConnection(
        packageName: String,
        errorCode: Int,
        message: String,
    ): AppServiceConnection {
        val connection = mock<AppServiceConnection>()
        val appServiceStub =
            object : IContentSafetyAppService.Stub() {
                override fun onClassifyContent(
                    content: ClassifiableContent,
                    callback: IContentSafetyCallback,
                ) {
                    callback.onError(errorCode, message)
                }

                override fun onContentSafetyEnabled(enabled: Boolean) {}
            }
        whenever(connection.getServiceBinder()).thenReturn(appServiceStub)
        whenever(connection.getPackageName()).thenReturn(packageName)
        whenever(connection.isConnected()).thenReturn(true)
        return connection
    }

    private fun requestClassificationAndAccept(
        content: ClassifiableContent,
        connection: AppServiceConnection,
    ) {
        val callback = mock<IContentSafetyCallback>()
        service.requestClassification(userId, content, callback)
        verify(mockAppBindingService)
            .dispatchAppServiceEvent(any(), eq(userId), consumerCaptor.capture(), anyLong())
        consumerCaptor.value.accept(connection)
    }

    @Test
    @Throws(RemoteException::class)
    fun testCreateContentRestrictedIntent_afterBlock_doesNotLeakPackageExtra() {
        setServiceEnabled(true)
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val connection = createMockConnection(filterAppPackage, false)

        requestClassificationAndAccept(content, connection)

        val intent = service.createContentRestrictedIntent(mockLocusId)
        assertNotNull(intent)
        assertEquals("android", intent.component?.packageName)
        assertEquals(
            "com.android.internal.app.ContentSafetyDialogActivity",
            intent.component?.className,
        )

        val callerPackage = mockContext.packageManager.getNameForUid(Binder.getCallingUid())
        assertEquals(callerPackage, intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME))

        assertEquals(
            filterAppPackage,
            service.getClassifyingPackage(userId, callerPackage, mockLocusId),
        )
    }

    @Test
    @Throws(RemoteException::class)
    fun testCreateContentRestrictedIntent_afterRemoteError_doesNotLeakPackageExtra() {
        setServiceEnabled(true)
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val connection = createMockErrorConnection(filterAppPackage, 1, "error")

        requestClassificationAndAccept(content, connection)

        val intent = service.createContentRestrictedIntent(mockLocusId)
        assertNotNull(intent)

        val callerPackage = mockContext.packageManager.getNameForUid(Binder.getCallingUid())
        assertEquals(callerPackage, intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME))

        assertNull(service.getClassifyingPackage(userId, callerPackage, mockLocusId))
    }

    @Test
    @Throws(RemoteException::class)
    fun testCreateContentRestrictedIntent_mixedSources_deterministicTieBreak() {
        val dpcPackages = listOf("app2")
        val userPackages = listOf("app1")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(listOf("app1", "app2"))
        service.mInternal.setContentRestrictionPackages(userId, dpcPackages, "device_policy")
        service.mInternal.setContentRestrictionPackages(userId, userPackages, "supervision")

        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()

        val conn1 = createMockConnection("app1", false)
        val conn2 = createMockConnection("app2", false)

        val callback = mock<IContentSafetyCallback>()
        service.requestClassification(userId, content, callback)

        verify(mockAppBindingService)
            .dispatchAppServiceEvent(any(), eq(userId), consumerCaptor.capture(), anyLong())

        consumerCaptor.value.accept(conn1)
        consumerCaptor.value.accept(conn2)

        val intent = service.createContentRestrictedIntent(mockLocusId)
        assertNotNull(intent)

        val callerPackage = mockContext.packageManager.getNameForUid(Binder.getCallingUid())
        assertEquals(callerPackage, intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME))

        assertEquals("app1", service.getClassifyingPackage(userId, callerPackage, mockLocusId))
    }

    @Test
    @Throws(RemoteException::class)
    fun testCreateContentRestrictedIntent_sameSource_deterministicTieBreak() {
        val packages = listOf("app2", "app1")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(userId, packages, "device_policy")

        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()

        val conn1 = createMockConnection("app1", false)
        val conn2 = createMockConnection("app2", false)

        val callback = mock<IContentSafetyCallback>()
        service.requestClassification(userId, content, callback)

        verify(mockAppBindingService)
            .dispatchAppServiceEvent(any(), eq(userId), consumerCaptor.capture(), anyLong())

        consumerCaptor.value.accept(conn1)
        consumerCaptor.value.accept(conn2)

        val intent = service.createContentRestrictedIntent(mockLocusId)
        assertNotNull(intent)

        val callerPackage = mockContext.packageManager.getNameForUid(Binder.getCallingUid())
        assertEquals(callerPackage, intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME))

        assertEquals("app1", service.getClassifyingPackage(userId, callerPackage, mockLocusId))
    }

    @Test
    @Throws(RemoteException::class)
    fun testCreateContentRestrictedIntent_afterAllowReclassification_clearsCache() {
        setServiceEnabled(true)
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val callback = mock<IContentSafetyCallback>()

        val connectionBlock = createMockConnection(filterAppPackage, false)
        service.requestClassification(userId, content, callback)
        verify(mockAppBindingService)
            .dispatchAppServiceEvent(any(), eq(userId), consumerCaptor.capture(), anyLong())
        consumerCaptor.value.accept(connectionBlock)

        val callerPackage = mockContext.packageManager.getNameForUid(Binder.getCallingUid())
        assertEquals(
            filterAppPackage,
            service.getClassifyingPackage(userId, callerPackage, mockLocusId),
        )

        org.mockito.Mockito.clearInvocations(mockAppBindingService)

        val connectionAllow = createMockConnection(filterAppPackage, true)
        service.requestClassification(userId, content, callback)
        verify(mockAppBindingService)
            .dispatchAppServiceEvent(any(), eq(userId), consumerCaptor.capture(), anyLong())
        consumerCaptor.value.accept(connectionAllow)

        val intent = service.createContentRestrictedIntent(mockLocusId)
        assertNotNull(intent)
        assertEquals(callerPackage, intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME))

        assertNull(service.getClassifyingPackage(userId, callerPackage, mockLocusId))
    }

    @Test
    @Throws(RemoteException::class)
    fun testRequestClassification_duplicateCandidates_completesSafely() {
        val packages = listOf("app1")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(userId, packages, "device_policy")
        service.mInternal.setContentRestrictionPackages(userId, packages, "supervision")

        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val callback = mock<IContentSafetyCallback>()
        val connection = createMockConnection("app1", true)

        service.requestClassification(userId, content, callback)
        verify(mockAppBindingService)
            .dispatchAppServiceEvent(any(), eq(userId), consumerCaptor.capture(), anyLong())
        consumerCaptor.value.accept(connection)

        val captor = ArgumentCaptor.forClass(ContentClassificationResult::class.java)
        verify(callback).onResult(captor.capture())
        assertEquals(ContentClassificationResult.TYPE_ALLOWED, captor.value.type)
    }

    @Test
    @Throws(RemoteException::class)
    fun testGetClassifyingPackage_foreignCaller_throwsSecurityException() {
        setServiceEnabled(true)
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val connection = createMockConnection(filterAppPackage, false)

        requestClassificationAndAccept(content, connection)

        // Mock non-system caller UID to trigger SecurityException
        whenever(mockInjector.callingUid).thenReturn(12345)

        try {
            service.getClassifyingPackage(userId, "foreign_app", mockLocusId)
            org.junit.Assert.fail("Should have thrown SecurityException")
        } catch (e: SecurityException) {
            // Expected
        }
    }

    @Test
    @Throws(RemoteException::class)
    fun testOnUserRemoved_clearsUserCache() {
        setServiceEnabled(true)
        val content = ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val connection = createMockConnection(filterAppPackage, false)

        requestClassificationAndAccept(content, connection)

        val callerPackage = mockContext.packageManager.getNameForUid(Binder.getCallingUid())
        assertEquals(
            filterAppPackage,
            service.getClassifyingPackage(userId, callerPackage, mockLocusId),
        )

        // Trigger user lifecycle removal event
        val userInfo = UserInfo(userId, "test_user", 0)
        userLifecycleListener.onUserRemoved(userInfo)

        // Cache is now evicted, so getClassifyingPackage returns null
        assertNull(service.getClassifyingPackage(userId, callerPackage, mockLocusId))
    }

    @Test
    @Throws(RemoteException::class, IOException::class)
    fun testRequestClassification_rateLimiterExhausted_fallsBackToOriginalPfd() {
        val packages = listOf("app1", "app2")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(userId, packages, "test_source")

        // Exhaust the rate limiter by adding 100 dummy multiplexers
        val dummyContent =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setUri(mockUri).build()
        val dummyHolders = ArraySet<String>()
        for (i in 0 until 100) {
            service.addActiveMultiplexerForTesting(
                ContentRestrictionService.StreamMultiplexer(dummyContent, dummyHolders, service)
            )
        }

        val pipe = ParcelFileDescriptor.createPipe()
        val readPfd = pipe[0]

        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(readPfd).build()
        val callback = mock<IContentSafetyCallback>()

        val receivedContent1 = AtomicReference<ClassifiableContent>()
        val receivedContent2 = AtomicReference<ClassifiableContent>()
        val conn1 = createMockConnection("app1", true, receivedContent1, AtomicReference())
        val conn2 = createMockConnection("app2", true, receivedContent2, AtomicReference())

        service.requestClassification(userId, content, callback)

        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(conn1)
        consumerCaptor.value.accept(conn2)

        val pfd1 = receivedContent1.get()?.data
        val pfd2 = receivedContent2.get()?.data

        // When rate limiter is exhausted, we degrade gracefully and pass the original client PFD
        // directly.
        // So they should point to the exact same original PFD object (or be equivalent)
        assertEquals(readPfd, pfd1)
        assertEquals(readPfd, pfd2)

        service.clearActiveMultiplexersForTesting()
    }

    @Test
    @Throws(RemoteException::class, IOException::class)
    fun testRequestClassification_multipleApps_oneWriteFails_othersSucceed() {
        val packages = listOf("app1", "app2")
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(userId, packages, "test_source")

        val pipe = ParcelFileDescriptor.createPipe()
        val readPfd = pipe[0]
        val writePfd = pipe[1]

        ParcelFileDescriptor.AutoCloseOutputStream(writePfd).use { os ->
            os.write("Hello, World!".toByteArray(Charsets.UTF_8))
        }

        val content =
            ClassifiableContent.Builder(mockLocusId, "text/plain").setData(readPfd).build()
        val callback = mock<IContentSafetyCallback>()

        val receivedContent1 = AtomicReference<ClassifiableContent>()
        val receivedContent2 = AtomicReference<ClassifiableContent>()
        val receivedText2 = AtomicReference<String>()

        // Mock App 1: immediately closes its PFD (causes write failure in system server)
        val conn1 = mock<AppServiceConnection>()
        val appServiceStub1 =
            object : IContentSafetyAppService.Stub() {
                override fun onClassifyContent(
                    content: ClassifiableContent,
                    callback: IContentSafetyCallback,
                ) {
                    receivedContent1.set(content)
                    content.data?.close() // Crash/close stream
                    callback.onResult(
                        ContentClassificationResult(
                            content.id,
                            ContentClassificationResult.TYPE_ALLOWED,
                        )
                    )
                }

                override fun onContentSafetyEnabled(enabled: Boolean) {}
            }
        whenever(conn1.getServiceBinder()).thenReturn(appServiceStub1)
        whenever(conn1.getPackageName()).thenReturn("app1")
        whenever(conn1.isConnected()).thenReturn(true)

        // Mock App 2: normal app
        val conn2 = createMockConnection("app2", true, receivedContent2, receivedText2)

        service.requestClassification(userId, content, callback)

        verify(mockAppBindingService)
            .dispatchAppServiceEvent(
                eq(ContentSafetyAppServiceFinder::class.java),
                eq(userId),
                consumerCaptor.capture(),
                eq(ContentRestrictionService.CONNECTION_TIMEOUT_MS),
            )

        consumerCaptor.value.accept(conn1)
        consumerCaptor.value.accept(conn2)

        // Verify that App 2 still receives the full text successfully
        assertEquals("Hello, World!", receivedText2.get())

        // And verify that classification completes successfully
        verify(callback).onResult(any())
    }

    private fun setServiceEnabled(enabled: Boolean) {
        val packages = if (enabled) listOf(filterAppPackage) else emptyList()
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_CONTENT_SAFETY), any()))
            .thenReturn(packages)
        service.mInternal.setContentRestrictionPackages(
            userId,
            if (enabled) packages else null,
            "test_source",
        )
    }
}
