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
import kotlin.ExperimentalUnsignedTypes
import org.junit.Assert.assertThrows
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
        device = HidDevice(context, info, service)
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
}
