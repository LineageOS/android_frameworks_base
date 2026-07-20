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

package android.hardware.hid

import android.content.Context
import android.os.DeadObjectException
import android.os.IBinder
import android.os.OutcomeReceiver
import android.os.ServiceSpecificException
import android.platform.test.annotations.EnableFlags
import android.platform.test.flag.junit.SetFlagsRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.hardware.input.Flags
import org.junit.Rule
import androidx.test.filters.SmallTest
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicInteger
import kotlin.ExperimentalUnsignedTypes
import org.junit.Assert.assertThrows
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@SmallTest
@OptIn(ExperimentalUnsignedTypes::class)
@RunWith(AndroidJUnit4::class)
@EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
class HidDeviceTest {
    @get:Rule
    val setFlagsRule = SetFlagsRule()

    private lateinit var service: IHidManager
    private lateinit var binder: IBinder
    private lateinit var device: HidDevice
    private lateinit var info: HidDeviceInfo
    private lateinit var mockSessionFactory: HidFmqSessionFactory
    private lateinit var mockFmqSession: HidFmqSession
    private val immediateExecutor = Executor { it.run() }

    companion object {
        private const val TIMEOUT_MS = 2000L
    }

    @Before
    fun setUp() {
        service = mock(IHidManager::class.java)
        binder = mock(IBinder::class.java)
        `when`(service.asBinder()).thenReturn(binder)
        info = createSampleInfo()
        val context = mock(Context::class.java)
        `when`(context.opPackageName).thenReturn("com.example.app")

        mockSessionFactory = mock(HidFmqSessionFactory::class.java)
        mockFmqSession = mock(HidFmqSession::class.java)
        `when`(mockSessionFactory.create(any())).thenReturn(mockFmqSession)
        try {
            org.mockito.Mockito.doAnswer {
                try {
                    Thread.sleep(10000)
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.io.InterruptedIOException("Interrupted during mock sleep")
                }
                throw IOException("Timeout")
            }.`when`(mockFmqSession).readBlocking(org.mockito.Mockito.any())
        } catch (e: IOException) {
            // Ignore
        }

        device = HidDevice(context, info, service, mockSessionFactory)
    }

    @After
    fun tearDown() {
        device.close()
    }

    @Test
    fun testOpen_Success() {
        val error = performOpen()
        assertThat(error).isNull()
        verify(service).open(any(HidDeviceInfo::class.java), anyString(), any())
        assertThat(device.isOpen).isTrue()
    }

    @Test
    fun testOpen_NoPermission() {
        doThrow(SecurityException("Permission denied"))
            .`when`(service).open(any(HidDeviceInfo::class.java), anyString(), any())
        val error = performOpen()
        // Verify the error is propagated and state remains CLOSED.
        assertThat(error).isInstanceOf(SecurityException::class.java)
        assertThat(device.isOpen).isFalse()
    }

    @Test
    fun testOpen_Failure_ThrowsException() {
        doThrow(ServiceSpecificException(-1, "Hardware error"))
            .`when`(service).open(any(HidDeviceInfo::class.java), anyString(), any())

        val error = performOpen()

        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(IOException::class.java)
        assertThat(device.isOpen).isFalse()
    }

    @Test
    fun testClose_Success() {
        // Transition to OPENED state first.
        val error = performOpen()
        assertThat(error).isNull()

        device.close()

        verify(service).close(any(HidDeviceInfo::class.java))
        assertThat(device.isOpen).isFalse()
    }

    @Test
    fun testClose_WhenAlreadyClosed_ReturnsEarly() {
        assertThat(device.isOpen).isFalse()

        device.close()

        // Verify the service was never called because the device was already closed.
        verify(service, never()).close(any(HidDeviceInfo::class.java))
    }

    @Test
    fun testClose_DeadObjectException_TransitionsToClosed() {
        // Successfully open the device first.
        val error = performOpen()
        assertThat(error).isNull()
        assertThat(device.isOpen).isTrue()

        // Mock service to throw DeadObjectException.
        doThrow(DeadObjectException("Binder failure"))
            .`when`(service).close(any(HidDeviceInfo::class.java))

        // DeadObjectException should be rethrown as a RuntimeException.
        assertThrows(RuntimeException::class.java) { device.close() }

        // Verify that even on crash, the local state is updated to CLOSED for consistency.
        assertThat(device.isOpen).isFalse()
    }

    @Test
    fun testClose_SecurityException_TransitionsToClosed() {
        val error = performOpen()
        assertThat(error).isNull()
        assertThat(device.isOpen).isTrue()

        // Mock service to throw SecurityException (permission denied to close or revoked).
        doThrow(SecurityException("Permission denied"))
            .`when`(service).close(any(HidDeviceInfo::class.java))

        // SecurityException should propagate to the caller.
        assertThrows(SecurityException::class.java) { device.close() }

        // Verify local state correctly updates to CLOSED upon dynamic revocation.
        assertThat(device.isOpen).isFalse()
    }

    @Test
    fun testGetFeatureReport_Success() {
        // 1. Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val reportId = 0x03
        val mockAidlReport = AidlReport().apply {
            this.reportId = reportId
            this.data = byteArrayOf(0x0F)
        }

        // Mock the Hidservice returning data.
        `when`(service.getFeatureReport(any(HidDeviceInfo::class.java), eq(reportId)))
            .thenReturn(mockAidlReport)

        val latch = CountDownLatch(1)
        val receivedReportRef = AtomicReference<Report>()
        val unexpectedErrorRef = AtomicReference<Exception>()

        device.getFeatureReport(
            reportId, immediateExecutor, object : OutcomeReceiver<Report, Exception> {
                override fun onResult(result: Report) {
                    receivedReportRef.set(result)
                    latch.countDown()
                }

                override fun onError(error: Exception) {
                    unexpectedErrorRef.set(error)
                    latch.countDown()
                }
            })

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        val unexpectedError = unexpectedErrorRef.get()
        assertThat(unexpectedError).isNull()
        val receivedReport = receivedReportRef.get()
        assertThat(receivedReport).isNotNull()
        assertThat(receivedReport.reportId).isEqualTo(reportId)

        val buffer = receivedReport.data
        assertThat(buffer.get(0)).isEqualTo(0x0F)
    }

    @Test
    fun testGetFeatureReport_ServiceSpecificException() {
        // 1. Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val reportId = 0x03
        // Mock the service throwing a ServiceSpecificException.
        `when`(service.getFeatureReport(any(HidDeviceInfo::class.java), eq(reportId)))
            .thenThrow(ServiceSpecificException(-1, "Hardware error"))

        val latch = CountDownLatch(1)
        val errorRef = AtomicReference<Exception>()
        val unexpectedSuccessRef = AtomicReference(false)

        device.getFeatureReport(
            reportId, immediateExecutor, object : OutcomeReceiver<Report, Exception> {
                override fun onResult(result: Report) {
                    unexpectedSuccessRef.set(true)
                    latch.countDown()
                }

                override fun onError(error: Exception) {
                    errorRef.set(error)
                    latch.countDown()
                }
            })

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        assertThat(unexpectedSuccessRef.get()).isFalse()
        val error = errorRef.get()
        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(IOException::class.java)
        assertThat(error.cause).isInstanceOf(ServiceSpecificException::class.java)
    }

    @Test
    fun testGetFeatureReport_FailsWhenClosed() {
        val reportId = 0x03
        assertThat(device.isOpen).isFalse()

        assertThrows(IllegalStateException::class.java) {
            device.getFeatureReport(reportId, immediateExecutor,
                object : OutcomeReceiver<Report, Exception> {
                    override fun onResult(result: Report) {}
                    override fun onError(e: Exception) {}
                })
        }
    }

    @Test
    fun testGetFeatureReport_SecurityException() {
        // 1. Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val reportId = 0x03
        // Mock the service throwing a SecurityException (e.g., permission denied or revoked).
        `when`(service.getFeatureReport(any(HidDeviceInfo::class.java), eq(reportId)))
            .thenThrow(SecurityException("Permission denied"))

        val latch = CountDownLatch(1)
        val errorRef = AtomicReference<Exception>()
        val unexpectedSuccessRef = AtomicReference(false)

        device.getFeatureReport(
            reportId, immediateExecutor, object : OutcomeReceiver<Report, Exception> {
                override fun onResult(result: Report) {
                    unexpectedSuccessRef.set(true)
                    latch.countDown()
                }

                override fun onError(error: Exception) {
                    errorRef.set(error)
                    latch.countDown()
                }
            })

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        assertThat(unexpectedSuccessRef.get()).isFalse()
        val error = errorRef.get()
        assertThat(error).isNotNull()
        // Verify the SecurityException is propagated as-is via the callback.
        assertThat(error).isInstanceOf(SecurityException::class.java)
        assertThat(device.isOpen).isFalse()
    }

    @Test
    fun testSendFeatureReport_Success() {
        // Open the device first.
        val error = performOpen()
        assertThat(error).isNull()
        assertThat(device.isOpen).isTrue()

        val latch = CountDownLatch(1)
        val reportId = 0x01
        val payload = byteArrayOf(0x0A, 0x0B)
        val report = Report(reportId, ByteBuffer.wrap(payload))
        val reportCaptor = ArgumentCaptor.forClass(AidlReport::class.java)

        val unexpectedErrorRef = AtomicReference<Exception>()

        device.sendFeatureReport(report, immediateExecutor,
            object : OutcomeReceiver<Void?, Exception> {
                override fun onResult(result: Void?) {
                    latch.countDown()
                }

                override fun onError(e: Exception) {
                    unexpectedErrorRef.set(e)
                    latch.countDown()
                }
            })

        assertThat(latch.await(1, TimeUnit.SECONDS)).isTrue()

        val unexpectedError = unexpectedErrorRef.get()
        assertThat(unexpectedError).isNull()

        // Verify the service received the correct AIDL AidlReport.
        verify(service).sendFeatureReport(eq(info), reportCaptor.capture())
        assertThat(reportCaptor.value.reportId).isEqualTo(reportId)
        assertThat(reportCaptor.value.data).isEqualTo(payload)
    }

    @Test
    fun testSendFeatureReport_ServiceSpecificException() {
        // Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val latch = CountDownLatch(1)
        val report = Report(0x01, ByteBuffer.wrap(byteArrayOf(0x00)))

        doThrow(ServiceSpecificException(-1, "Hardware error"))
            .`when`(service).sendFeatureReport(any(), any())

        val capturedError = AtomicReference<Exception>()
        val unexpectedSuccessRef = AtomicReference(false)
        device.sendFeatureReport(report, immediateExecutor,
            object : OutcomeReceiver<Void?, Exception> {
                override fun onResult(result: Void?) {
                    unexpectedSuccessRef.set(true)
                    latch.countDown()
                }

                override fun onError(e: Exception) {
                    capturedError.set(e)
                    latch.countDown()
                }
            })

        assertThat(latch.await(1, TimeUnit.SECONDS)).isTrue()
        assertThat(unexpectedSuccessRef.get()).isFalse()
        val error = capturedError.get()
        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(IOException::class.java)
        assertThat(error.cause).isInstanceOf(ServiceSpecificException::class.java)
    }

    @Test
    fun testSendFeatureReport_FailsWhenClosed() {
        assertThat(device.isOpen).isFalse()
        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))

        assertThrows(IllegalStateException::class.java) {
            device.sendFeatureReport(report, immediateExecutor,
                object : OutcomeReceiver<Void?, Exception> {
                    override fun onResult(result: Void?) {}
                    override fun onError(e: Exception) {}
                })
        }
    }

    @Test
    fun testSendFeatureReport_SecurityException() {
        // Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val latch = CountDownLatch(1)
        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))
        val errorRef = AtomicReference<Exception>()

        // Mock service throwing a SecurityException.
        doThrow(SecurityException("Permission denied"))
            .`when`(service).sendFeatureReport(any(), any())

        val unexpectedSuccessRef = AtomicReference(false)

        device.sendFeatureReport(report, immediateExecutor,
            object : OutcomeReceiver<Void?, Exception> {
                override fun onResult(result: Void?) {
                    unexpectedSuccessRef.set(true)
                    latch.countDown()
                }

                override fun onError(error: Exception) {
                    errorRef.set(error)
                    latch.countDown()
                }
            })

        assertThat(latch.await(1, TimeUnit.SECONDS)).isTrue()
        assertThat(unexpectedSuccessRef.get()).isFalse()
        val error = errorRef.get()
        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(SecurityException::class.java)
        assertThat(error.message).isEqualTo("Permission denied")
        assertThat(device.isOpen).isFalse()
    }

    @Test
    fun testSendFeatureReport_NullCallback() {
        // Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))

        // Use reflection to bypass Kotlin's compile-time null checks
        // and invoke the Java method directly.
        val targetException = assertThrows(InvocationTargetException::class.java) {
            HidDevice::class.java.getMethod(
                "sendFeatureReport",
                Report::class.java,
                Executor::class.java,
                OutcomeReceiver::class.java
            ).invoke(device, report, immediateExecutor, null)
         }

        // Verify that the exception thrown INSIDE the Java method was an NPE.
        assertThat(targetException).hasCauseThat().isInstanceOf(NullPointerException::class.java)
    }

    @Test
    fun testSendOutputReport_Success() {
        // Open the device first.
        val error = performOpen()
        assertThat(error).isNull()
        assertThat(device.isOpen).isTrue()

        val reportId = 0x02
        val payload = ubyteArrayOf(0xDEu, 0xADu, 0xBEu, 0xEFu).toByteArray()
        val report = Report(reportId, ByteBuffer.wrap(payload))
        val reportCaptor = ArgumentCaptor.forClass(AidlReport::class.java)

        val unexpectedError = performSendOutputReport(report, true)
        assertThat(unexpectedError).isNull()

        // Verify the Framework-to-AIDL conversion and service call.
        verify(service).sendOutputReport(eq(info), reportCaptor.capture())
        assertThat(reportCaptor.value.reportId).isEqualTo(reportId)
        assertThat(reportCaptor.value.data).isEqualTo(payload)
    }

    @Test
    fun testSendOutputReport_ServiceSpecificException() {
        // Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))
        // Mock a Binder ServiceSpecificException failure.
        doThrow(ServiceSpecificException(-1, "Hardware error"))
            .`when`(service).sendOutputReport(any(), any())

        val error = performSendOutputReport(report, false)
        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(IOException::class.java)
        assertThat(error?.cause).isInstanceOf(ServiceSpecificException::class.java)
    }

    @Test
    fun testSendOutputReport_FailsWhenClosed() {
        assertThat(device.isOpen).isFalse()
        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))

        assertThrows(IllegalStateException::class.java) {
            device.sendOutputReport(report, immediateExecutor,
                object : OutcomeReceiver<Void?, Exception> {
                    override fun onResult(result: Void?) {}
                    override fun onError(e: Exception) {}
                })
        }
    }

    @Test
    fun testSendOutputReport_SecurityException() {
        // Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))
        doThrow(SecurityException("Permission denied"))
            .`when`(service).sendOutputReport(any(), any())

        val error = performSendOutputReport(report, false)
        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(SecurityException::class.java)
        assertThat(error?.message).isEqualTo("Permission denied")
        assertThat(device.isOpen).isFalse()
    }

    @Test
    fun testSendOutputReport_NullCallback() {
        // Open the device first.
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))

        // Use reflection to bypass Kotlin's compile-time null checks
        // and invoke the Java method directly.
        val targetException = assertThrows(InvocationTargetException::class.java) {
            HidDevice::class.java.getMethod(
                "sendOutputReport",
                Report::class.java,
                Executor::class.java,
                OutcomeReceiver::class.java
            ).invoke(device, report, immediateExecutor, null)
         }

        // Verify that the exception thrown INSIDE the Java method was an NPE.
        assertThat(targetException).hasCauseThat().isInstanceOf(NullPointerException::class.java)
    }

    @Test
    fun testSendOutputReport_DeviceMismatch_ThrowsIllegalArgumentException() {
        performOpen()
        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))

        doThrow(ServiceSpecificException(IHidManager.ERROR_DEVICE_MISMATCH, "Device mismatch"))
            .`when`(service).sendOutputReport(any(), any())

        val error = performSendOutputReport(report, false)
        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasCauseThat().isInstanceOf(ServiceSpecificException::class.java)
    }

    @Test
    fun testSendOutputReport_InvalidArgument_ThrowsIllegalArgumentException() {
        performOpen()
        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))

        doThrow(ServiceSpecificException(IHidManager.ERROR_INVALID_ARGUMENT, "Invalid argument"))
            .`when`(service).sendOutputReport(any(), any())

        val error = performSendOutputReport(report, false)
        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error?.cause).isInstanceOf(ServiceSpecificException::class.java)
    }

    @Test
    fun testSendOutputReport_InvalidState_ThrowsIllegalStateException() {
        performOpen()
        val report = Report(1, ByteBuffer.wrap(byteArrayOf(0x00)))

        doThrow(ServiceSpecificException(IHidManager.ERROR_INVALID_STATE, "Invalid state"))
            .`when`(service).sendOutputReport(any(), any())

        val error = performSendOutputReport(report, false)
        assertThat(error).isNotNull()
        assertThat(error).isInstanceOf(IllegalStateException::class.java)
        assertThat(error?.cause).isInstanceOf(ServiceSpecificException::class.java)
    }

    private fun createSampleInfo(): HidDeviceInfo {
        return HidDeviceInfo().apply {
            name = "hidraw0"
            vendorId = 0x1234
            productId = 0x5678
            physicalAddress = "1-1.2"
            uniqueId = "serial123"
            reportDescriptor = byteArrayOf(0x05, 0x01)
            hidrawPath = "/dev/hidraw0"
        }
    }

    private fun performOpen(): Exception? {
        val latch = CountDownLatch(1)
        val errorRef = AtomicReference<Exception>()

        device.open(immediateExecutor, object : OutcomeReceiver<HidDevice, Exception> {
            override fun onResult(result: HidDevice) {
                latch.countDown()
            }

            override fun onError(error: Exception) {
                errorRef.set(error)
                latch.countDown()
            }
        })
        val completed = latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)
        assertThat(completed).isTrue()
        return errorRef.get()
    }

    /**
     * Helper method to perform a sendOutputReport operation and wait for the result.
     */
    private fun performSendOutputReport(report: Report, expectSuccess: Boolean): Exception? {
        val latch = CountDownLatch(1)
        val errorRef = AtomicReference<Exception>()
        val successRef = AtomicReference(false)

        device.sendOutputReport(
                report,
                immediateExecutor,
                object : OutcomeReceiver<Void?, Exception> {
            override fun onResult(result: Void?) {
                successRef.set(true)
                latch.countDown()
            }

            override fun onError(error: Exception) {
                errorRef.set(error)
                latch.countDown()
            }
        })

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue()
        if (!expectSuccess) {
            assertThat(successRef.get()).isFalse()
        }
        return errorRef.get()
    }

    @Test
    fun testDeathRecipient_RegisteredOnOpen() {
        val error = performOpen()
        assertThat(error).isNull()

        verify(binder).linkToDeath(any(IBinder.DeathRecipient::class.java), eq(0))
    }

    @Test
    fun testDeathRecipient_UnregisteredOnClose() {
        val error = performOpen()
        assertThat(error).isNull()

        val recipientCaptor = ArgumentCaptor.forClass(IBinder.DeathRecipient::class.java)
        verify(binder).linkToDeath(recipientCaptor.capture(), eq(0))

        device.close()

        verify(binder).unlinkToDeath(eq(recipientCaptor.value), eq(0))
    }

    @Test
    fun testServiceDeath_ClosesDeviceAndBypassesCloseIPC() {
        val error = performOpen()
        assertThat(error).isNull()

        val recipientCaptor = ArgumentCaptor.forClass(IBinder.DeathRecipient::class.java)
        verify(binder).linkToDeath(recipientCaptor.capture(), eq(0))

        // Trigger death
        recipientCaptor.value.binderDied()

        // Wait for background close to complete.
        var closed = false
        for (i in 0 until 50) {
            if (!device.isOpen) {
                closed = true
                break
            }
            Thread.sleep(10)
        }
        assertThat(closed).isTrue()

        // Verify we did NOT call service.close()
        verify(service, never()).close(any(HidDeviceInfo::class.java))

        // Verify we unlinked
        verify(binder).unlinkToDeath(eq(recipientCaptor.value), eq(0))
    }

    @Test
    fun testRegisterEventListener_FailsWhenClosed() {
        assertThat(device.isOpen).isFalse()
        assertThrows(IllegalStateException::class.java) {
            device.registerEventListener(immediateExecutor, object : HidEventListener {
                override fun onInputReport(report: Report) {}
                override fun onDisconnected() {}
                override fun onError(cause: Exception) {}
            })
        }
    }

    @Test
    fun testRegisterEventListener_DuplicateIsNoOp() {
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val listener = object : HidEventListener {
            override fun onInputReport(report: Report) {}
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }

        device.registerEventListener(immediateExecutor, listener)
        verify(service, org.mockito.Mockito.times(1)).getInputReportQueue(eq(info))
        assertThat(device.registeredListenerCount).isEqualTo(1)

        device.registerEventListener(immediateExecutor, listener)

        // Verify the second registration did not request another queue descriptor
        verify(service, org.mockito.Mockito.times(1)).getInputReportQueue(eq(info))
        // Verify that the listener list did not grow
        assertThat(device.registeredListenerCount).isEqualTo(1)

        // Verify that unregistering the listener just once tears down the FMQ session,
        // proving that the duplicate registration was a true no-op and did not append
        // a second instance to the internal listener list. If it had been duplicated
        // in the list, a single unregister would leave size = 1 and skip the release call.
        device.unregisterEventListener(listener)
        verify(service, org.mockito.Mockito.times(1)).releaseInputReportQueue(eq(info))
        assertThat(device.registeredListenerCount).isEqualTo(0)
    }

    @Test
    fun testUnregisterEventListener_UnknownIsNoOp() {
        val openError = performOpen()
        assertThat(openError).isNull()

        // Unregistering an unknown listener should just return cleanly
        val unknown = object : HidEventListener {
            override fun onInputReport(report: Report) {}
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }
        device.unregisterEventListener(unknown)
        verify(service, org.mockito.Mockito.never()).releaseInputReportQueue(any())
    }

    @Test
    fun testRegisterEventListener_ReadLoopIOExceptionNotifiesListeners() {
        val openError = performOpen()
        assertThat(openError).isNull()

        val disconnectLatch = java.util.concurrent.CountDownLatch(1)
        val errorRef = AtomicReference<Exception>()

        val listener = object : HidEventListener {
            override fun onInputReport(report: Report) {}
            override fun onDisconnected() {
                disconnectLatch.countDown()
            }
            override fun onError(cause: Exception) {
                errorRef.set(cause)
            }
        }

        // Override the default mock to throw immediately.
        org.mockito.Mockito.doAnswer {
            throw IOException("Device read fatal error")
        }.`when`(mockFmqSession).readBlocking(org.mockito.Mockito.any())

        device.registerEventListener(immediateExecutor, listener)

        // The event loop is on another thread, wait for the callback
        assertThat(disconnectLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
        assertThat(errorRef.get()).isInstanceOf(IOException::class.java)
        assertThat(errorRef.get()?.message).contains("Device read fatal error")
    }

    @Test
    fun testRegisterEventListener_IpcFailureClearsListAndNotifiesStrandedListeners() {
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val errorRef1 = AtomicReference<Exception>()
        val disconnectRef1 = AtomicReference(false)
        val l1 = object : HidEventListener {
            override fun onInputReport(report: Report) {}
            override fun onDisconnected() {
                disconnectRef1.set(true)
            }
            override fun onError(cause: Exception) {
                errorRef1.set(cause)
            }
        }

        val errorRef2 = AtomicReference<Exception>()
        val disconnectRef2 = AtomicReference(false)
        val l2 = object : HidEventListener {
            override fun onInputReport(report: Report) {}
            override fun onDisconnected() {
                disconnectRef2.set(true)
            }
            override fun onError(cause: Exception) {
                errorRef2.set(cause)
            }
        }

        // Simulate concurrent registration: while l1 is waiting on the IPC (and the device lock
        // is dropped), another thread registers l2. l2's registration succeeds immediately
        // because it is not the first listener.
        `when`(service.getInputReportQueue(eq(info))).thenAnswer {
            device.registerEventListener(immediateExecutor, l2)
            throw DeadObjectException("Binder died")
        }

        // Call registerEventListener for l1. This will trigger the mock above.
        val e = assertThrows(IllegalStateException::class.java) {
            device.registerEventListener(immediateExecutor, l1)
        }
        assertThat(e.cause).isInstanceOf(DeadObjectException::class.java)

        // For l1, because it received the synchronous exception directly, it should NOT get
        // asynchronous error callbacks.
        assertThat(errorRef1.get()).isNull()
        assertThat(disconnectRef1.get()).isFalse()

        // For l2, because it was added concurrently and its register() call bypassed IPC,
        // it SHOULD get asynchronous callbacks when l1's IPC fails and clears the list.
        assertThat(errorRef2.get()).isInstanceOf(IllegalStateException::class.java)
        assertThat(errorRef2.get()?.cause).isInstanceOf(DeadObjectException::class.java)
        assertThat(disconnectRef2.get()).isTrue()

        // Verify that the listener list is completely cleared. A subsequent registration
        // should evaluate as the first listener and attempt IPC again.
        val l3 = object : HidEventListener {
            override fun onInputReport(report: Report) {}
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }

        // Mock a different failure just to differentiate.
        doThrow(SecurityException("Try again")).`when`(service).getInputReportQueue(eq(info))

        val e3 = assertThrows(IllegalStateException::class.java) {
            device.registerEventListener(immediateExecutor, l3)
        }
        assertThat(e3.cause).isInstanceOf(SecurityException::class.java)
        // IPC was attempted again, validating that the list was cleared properly.
        verify(service, org.mockito.Mockito.times(2)).getInputReportQueue(eq(info))
    }

    @Test
    fun testMultipleListeners_ShareQueueAndReleaseOnLastUnregister() {
        val openError = performOpen()
        assertThat(openError).isNull()
        assertThat(device.isOpen).isTrue()

        val l1 = object : HidEventListener {
            override fun onInputReport(report: Report) {}
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }
        val l2 = object : HidEventListener {
            override fun onInputReport(report: Report) {}
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }

        device.registerEventListener(immediateExecutor, l1)
        device.registerEventListener(immediateExecutor, l2)

        // Verifying it got called once during the first registration setup
        verify(service, org.mockito.Mockito.times(1)).getInputReportQueue(eq(info))

        // Unregistering the first listener shouldn't release anything since l2 is still active
        device.unregisterEventListener(l1)
        verify(service, org.mockito.Mockito.never()).releaseInputReportQueue(any())

        // Unregistering the last listener should trigger the teardown
        device.unregisterEventListener(l2)
        verify(service, org.mockito.Mockito.times(1)).releaseInputReportQueue(eq(info))
    }

    @Test
    fun testFmqData_SingleChunkAssembled() {
        val openError = performOpen()
        assertThat(openError).isNull()

        val reportLatch = java.util.concurrent.CountDownLatch(1)
        val reportRef = AtomicReference<Report>()

        val listener = object : HidEventListener {
            override fun onInputReport(report: Report) {
                reportRef.set(report)
                reportLatch.countDown()
            }
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }

        val invocationCount = AtomicInteger(0)
        org.mockito.Mockito.doAnswer { invocation ->
            val p = invocation.arguments[0] as HidReportPacket
            p.currentChunk = 0
            p.totalChunks = 1
            p.payloadSize = 3
            System.arraycopy(byteArrayOf(0x01, 0x02, 0x03), 0, p.payload, 0, 3)

            if (invocationCount.getAndIncrement() == 0) {
                return@doAnswer true
            }
            // Second read blocks forever so thread doesn't spin
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.DAYS.toNanos(1))
            return@doAnswer true
        }.`when`(mockFmqSession).readBlocking(org.mockito.Mockito.any())

        device.registerEventListener(immediateExecutor, listener)

        assertThat(reportLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
        val report = reportRef.get()
        assertThat(report).isNotNull()
        assertThat(report.reportId).isEqualTo(0x01)
        val buf = report.data
        assertThat(buf.capacity()).isEqualTo(2)
        assertThat(buf.get(0)).isEqualTo(0x02)
        assertThat(buf.get(1)).isEqualTo(0x03)
    }

    @Test
    fun testFmqData_MultiChunkAssembled() {
        val openError = performOpen()
        assertThat(openError).isNull()

        val reportLatch = java.util.concurrent.CountDownLatch(1)
        val reportRef = AtomicReference<Report>()

        val listener = object : HidEventListener {
            override fun onInputReport(report: Report) {
                reportRef.set(report)
                reportLatch.countDown()
            }
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }

        val invocationCount = AtomicInteger(0)
        org.mockito.Mockito.doAnswer { invocation ->
            val p = invocation.arguments[0] as HidReportPacket
            val callIdx = invocationCount.getAndIncrement()

            if (callIdx == 0) {
                p.currentChunk = 0
                p.totalChunks = 2
                p.payloadSize = 64
                val buf = ByteArray(64)
                buf[0] = 0x01
                buf[1] = 0x02
                buf[2] = 0x03
                buf[63] = 0x3F
                System.arraycopy(buf, 0, p.payload, 0, 64)
                return@doAnswer true
            } else if (callIdx == 1) {
                p.currentChunk = 1
                p.totalChunks = 2
                p.payloadSize = 2
                System.arraycopy(byteArrayOf(0x04, 0x05), 0, p.payload, 0, 2)
                return@doAnswer true
            }
            // Subsequent read blocks forever so thread doesn't spin
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.DAYS.toNanos(1))
            return@doAnswer true
        }.`when`(mockFmqSession).readBlocking(org.mockito.Mockito.any())

        device.registerEventListener(immediateExecutor, listener)

        assertThat(reportLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
        val report = reportRef.get()
        assertThat(report).isNotNull()
        assertThat(report.reportId).isEqualTo(0x01)
        val buf = report.data
        assertThat(buf.capacity()).isEqualTo(65)
        assertThat(buf.get(0)).isEqualTo(0x02)
        assertThat(buf.get(1)).isEqualTo(0x03)
        assertThat(buf.get(62)).isEqualTo(0x3F)
        assertThat(buf.get(63)).isEqualTo(0x04)
        assertThat(buf.get(64)).isEqualTo(0x05)
    }

    @Test
    fun testFmqData_MalformedChunksDropped() {
        val openError = performOpen()
        assertThat(openError).isNull()

        val reportLatch = java.util.concurrent.CountDownLatch(1)
        val reportRef = AtomicReference<Report>()

        val listener = object : HidEventListener {
            override fun onInputReport(report: Report) {
                reportRef.set(report)
                reportLatch.countDown()
            }
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }

        val invocationCount = AtomicInteger(0)
        org.mockito.Mockito.doAnswer { invocation ->
            val p = invocation.arguments[0] as HidReportPacket
            val callIdx = invocationCount.getAndIncrement()

            if (callIdx == 0) {
                // Out of order: chunk 1 when expecting chunk 0
                p.currentChunk = 1
                p.totalChunks = 2
                p.payloadSize = 2
                System.arraycopy(byteArrayOf(0x01, 0x02), 0, p.payload, 0, 2)
                return@doAnswer true
            } else if (callIdx == 1) {
                // Valid single chunk
                p.currentChunk = 0
                p.totalChunks = 1
                p.payloadSize = 2
                System.arraycopy(byteArrayOf(0x05, 0x06), 0, p.payload, 0, 2)
                return@doAnswer true
            }
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.DAYS.toNanos(1))
            return@doAnswer true
        }.`when`(mockFmqSession).readBlocking(org.mockito.Mockito.any())

        device.registerEventListener(immediateExecutor, listener)

        assertThat(reportLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
        val report = reportRef.get()
        assertThat(report).isNotNull()
        assertThat(report.reportId).isEqualTo(0x05)
        val buf = report.data
        assertThat(buf.capacity()).isEqualTo(1)
        assertThat(buf.get(0)).isEqualTo(0x06)
    }

    @Test
    fun testFmqData_ExceedsMaxSizeDropped() {
        val openError = performOpen()
        assertThat(openError).isNull()

        val reportLatch = java.util.concurrent.CountDownLatch(1)
        val reportRef = AtomicReference<Report>()

        val listener = object : HidEventListener {
            override fun onInputReport(report: Report) {
                reportRef.set(report)
                reportLatch.countDown()
            }
            override fun onDisconnected() {}
            override fun onError(cause: Exception) {}
        }

        val invocationCount = AtomicInteger(0)
        org.mockito.Mockito.doAnswer { invocation ->
            val p = invocation.arguments[0] as HidReportPacket
            val callIdx = invocationCount.getAndIncrement()

            if (callIdx < 257) {
                // Dispatch 257 sequential chunks of 64 bytes = 16448 bytes > 16384.
                p.currentChunk = callIdx
                p.totalChunks = 258 // Fake total to keep it accumulating
                p.payloadSize = 64
                return@doAnswer true
            } else if (callIdx == 257) {
                // Subsequent valid single chunk to verify state recovers after oversize drop.
                p.currentChunk = 0
                p.totalChunks = 1
                p.payloadSize = 2
                System.arraycopy(byteArrayOf(0x0A, 0x0B), 0, p.payload, 0, 2)
                return@doAnswer true
            }
            java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.DAYS.toNanos(1))
            return@doAnswer true
        }.`when`(mockFmqSession).readBlocking(org.mockito.Mockito.any())

        device.registerEventListener(immediateExecutor, listener)

        assertThat(reportLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue()
        val report = reportRef.get()
        assertThat(report).isNotNull()
        assertThat(report.reportId).isEqualTo(0x0A)
        val buf = report.data
        assertThat(buf.capacity()).isEqualTo(1)
        assertThat(buf.get(0)).isEqualTo(0x0B)
    }
}
