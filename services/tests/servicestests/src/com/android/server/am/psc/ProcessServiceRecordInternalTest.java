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

package com.android.server.am.psc;

import static android.content.Context.BIND_ABOVE_CLIENT;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import android.annotation.Nullable;
import android.platform.test.annotations.Presubmit;

import org.junit.Before;
import org.junit.Test;

@Presubmit
@SuppressWarnings("GuardedBy")
public class ProcessServiceRecordInternalTest {

    private final Object mServiceLock = new Object();
    private ProcessServiceRecordInternal mPsr;
    private ProcessRecordInternal mHost;

    @Before
    public void setUp() {
        mPsr = new ProcessServiceRecordInternal(new OomAdjuster.Constants(),
                mock(ProcessServiceRecordInternal.Observer.class), mServiceLock);
        mHost = createMockHostProcess(mPsr);
    }

    @Test
    public void isBindingToSelf_sameProcessInstance_returnsTrue() {
        ConnectionRecordInternal connection = createMockConnectionRecord();
        ProcessRecordInternal proc = mock(ProcessRecordInternal.class);

        when(connection.getClient()).thenReturn(proc);
        when(connection.getService()).thenReturn(mock(ServiceRecordInternal.class));
        when(connection.getService().getHostProcessInternal()).thenReturn(proc);

        assertTrue("Should be true when host == getClient", connection.isBindingToSelf());
    }

    @Test
    public void isBindingToSelf_differentProcessInstance_returnsFalse() {
        ConnectionRecordInternal connection = createMockConnectionRecord();

        when(connection.getClient()).thenReturn(mock(ProcessRecordInternal.class));
        when(connection.getService()).thenReturn(mock(ServiceRecordInternal.class));
        when(connection.getService().getHostProcessInternal()).thenReturn(
                mock(ProcessRecordInternal.class));

        assertFalse("Should be false when host != getClient", connection.isBindingToSelf());
    }

    @Test
    public void bindAboveClient_lifecycle_isAccurate() {
        ConnectionRecordInternal normalConn = createMockConnection(
                /* isSelf= */ false, /* bindAboveClient= */ false);
        ConnectionRecordInternal aboveConn = createMockConnection(
                /* isSelf= */ false, /* bindAboveClient= */ true);

        // 1. Initially false
        assertFalse(mPsr.hasBindAboveClient());

        // 2. addConnection (without bind above flag connection) -> remains false
        mPsr.addConnection(normalConn);
        assertFalse(mPsr.hasBindAboveClient());

        // 3. addConnection (with bind above flag connection) -> true
        mPsr.addConnection(aboveConn);
        assertTrue(mPsr.hasBindAboveClient());

        // 4. removeConnection (without bind above flag) -> remains true
        mPsr.removeConnection(normalConn);
        assertTrue("Flag should remain true while bindAboveClient connection is active",
                mPsr.hasBindAboveClient());

        // 5. another removeConnection (with bind above flag) -> false
        mPsr.removeConnection(aboveConn);
        assertFalse(mPsr.hasBindAboveClient());
    }

    @Test
    public void bindAboveClient_selfBindingAbove_remainsFalse() {
        ConnectionRecordInternal selfAboveConn = createMockConnection(
                /* isSelf= */ true, /* bindAboveClient= */ true);

        mPsr.addConnection(selfAboveConn);

        assertFalse("Should be false for a self-binding even with BIND_ABOVE_CLIENT",
                mPsr.hasBindAboveClient());
    }

    @Test
    public void addRunningService_startedService_incrementsCounter() {
        ServiceRecordInternal startedService = createMockService(/* startRequested= */ true);

        assertEquals(0, mPsr.getNumStartedServices());

        assertTrue(mPsr.addRunningService(startedService));
        assertEquals(1, mPsr.getNumStartedServices());
    }

    @Test
    public void addRunningService_nonStartedService_doesNotIncrementCounter() {
        ServiceRecordInternal nonStartedService = createMockService(/* startRequested= */ false);

        assertTrue(mPsr.addRunningService(nonStartedService));
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void addRunningService_duplicateStartedService_doesNotDoubleIncrement() {
        ServiceRecordInternal startedService = createMockService(/* startRequested= */ true);

        assertTrue(mPsr.addRunningService(startedService));
        assertEquals(1, mPsr.getNumStartedServices());

        assertFalse(mPsr.addRunningService(startedService));
        assertEquals(1, mPsr.getNumStartedServices());
    }

    @Test
    public void removeRunningService_startedService_decrementsCounter() {
        ServiceRecordInternal startedService1 = createMockService(/* startRequested= */ true);
        ServiceRecordInternal startedService2 = createMockService(/* startRequested= */ true);

        mPsr.addRunningService(startedService1);
        mPsr.addRunningService(startedService2);
        assertEquals(2, mPsr.getNumStartedServices());

        assertTrue(mPsr.removeRunningService(startedService1));
        assertEquals(1, mPsr.getNumStartedServices());

        assertTrue(mPsr.removeRunningService(startedService2));
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void removeRunningService_nonStartedService_doesNotDecrementCounter() {
        ServiceRecordInternal nonStartedService = createMockService(/* startRequested= */ false);

        mPsr.addRunningService(nonStartedService);
        assertEquals(0, mPsr.getNumStartedServices());

        assertTrue(mPsr.removeRunningService(nonStartedService));
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void removeRunningService_nonExistentService_doesNotDecrementCounter() {
        ServiceRecordInternal startedService = createMockService(/* startRequested= */ true);

        assertFalse(mPsr.removeRunningService(startedService));
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void setStartRequested_togglesCounterOnHostProcess() {
        ProcessRecordInternal host = mock(ProcessRecordInternal.class);
        when(host.getServices()).thenReturn(mPsr);

        ServiceRecordInternal service = createMockService(host,
                /* startRequested= */ false);

        mPsr.addRunningService(service);
        assertEquals(0, mPsr.getNumStartedServices());

        // Toggle startRequested false -> true
        service.setStartRequested(true);
        assertEquals(1, mPsr.getNumStartedServices());

        // Repeated setStartRequested(true) -> no double increment
        service.setStartRequested(true);
        assertEquals(1, mPsr.getNumStartedServices());

        // Toggle startRequested true -> false
        service.setStartRequested(false);
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void setStartRequested_noHostProcess_doesNotCrash() {
        ServiceRecordInternal service = createMockService(/* host= */ null,
                /* startRequested= */ false);
        assertNull(service.getHostProcessInternal());

        // Should not throw NullPointerException
        service.setStartRequested(true);
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void setStartRequested_beforeHostProcessAssigned_incrementsCounterOnAddRunningService() {
        ServiceRecordInternal service = createMockService(/* host= */ null,
                /* startRequested= */ false);
        assertNull(service.getHostProcessInternal());

        // Toggling startRequested before host process is assigned should not modify counter
        service.setStartRequested(true);
        assertEquals(0, mPsr.getNumStartedServices());

        // Assign host process and add service to mPsr running services
        ProcessRecordInternal host = mock(ProcessRecordInternal.class);
        when(host.getServices()).thenReturn(mPsr);
        service.setHostProcess(host);

        mPsr.addRunningService(service);
        assertEquals(1, mPsr.getNumStartedServices());

        // Removing running service decrements counter to 0
        mPsr.removeRunningService(service);
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void setStartRequested_notInRunningServices_doesNotModifyCounter() {
        ProcessRecordInternal host = mock(ProcessRecordInternal.class);
        when(host.getServices()).thenReturn(mPsr);

        ServiceRecordInternal service = createMockService(host, /* startRequested= */ false);

        // Toggling startRequested on service NOT added to mPsr running services should not modify
        // counter.
        service.setStartRequested(true);
        assertEquals(0, mPsr.getNumStartedServices());

        // Now adding running service should increment counter exactly once.
        mPsr.addRunningService(service);
        assertEquals(1, mPsr.getNumStartedServices());

        // Removing running service decrements counter to 0.
        mPsr.removeRunningService(service);
        assertEquals(0, mPsr.getNumStartedServices());

        // Toggling startRequested after removal should not decrement counter below 0.
        service.setStartRequested(false);
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void stopAllServices_resetsStartedServicesCounter() {
        ServiceRecordInternal startedService1 = createMockService(/* startRequested= */ true);
        ServiceRecordInternal startedService2 = createMockService(/* startRequested= */ true);

        mPsr.addRunningService(startedService1);
        mPsr.addRunningService(startedService2);
        assertEquals(2, mPsr.getNumStartedServices());

        mPsr.stopAllServices();
        assertEquals(0, mPsr.getNumStartedServices());
    }

    @Test
    public void recalculateNumStartedServices_outOfBoundsCounter_selfHeals() {
        ServiceRecordInternal startedService = createMockService(/* startRequested= */ true);
        ServiceRecordInternal nonStartedService = createMockService(/* startRequested= */ false);

        mPsr.addRunningService(startedService);
        mPsr.addRunningService(nonStartedService);
        assertEquals(1, mPsr.getNumStartedServices());

        // Calling updateStartedServiceCount with startRequested=false on a non-started service
        // drops the counter from 1 to 0. Calling it again drops the counter to -1 (out of bounds),
        // triggering self-healing via recalculateNumStartedServicesWhenNeeded().
        mPsr.updateStartedServiceCount(nonStartedService, /* startRequested= */ false);
        assertEquals(0, mPsr.getNumStartedServices());

        mPsr.updateStartedServiceCount(nonStartedService, /* startRequested= */ false);
        // Self-healed back to the actual number of started services (1: startedService)
        assertEquals(1, mPsr.getNumStartedServices());
    }

    @Test
    public void hasRunningService_lifecycle_returnsCorrectStatus() {
        ServiceRecordInternal service = createMockService(/* startRequested= */ false);

        assertFalse(mPsr.hasRunningService(service));

        mPsr.addRunningService(service);
        assertTrue(mPsr.hasRunningService(service));

        mPsr.removeRunningService(service);
        assertFalse(mPsr.hasRunningService(service));
    }

    @Test
    public void setHostProcess_hostedByAnotherProcess_updatesBothHosts() {
        ProcessServiceRecordInternal oldPsr = createProcessServiceRecord();
        ProcessRecordInternal oldHost = createMockHostProcess(oldPsr);

        ProcessServiceRecordInternal newPsr = createProcessServiceRecord();
        ProcessRecordInternal newHost = createMockHostProcess(newPsr);

        ServiceRecordInternal service = createMockService(oldHost, /* startRequested= */ true);
        oldPsr.addRunningService(service);
        newPsr.addRunningService(service);
        assertEquals(1, oldPsr.getNumStartedServices());
        assertEquals(0, newPsr.getNumStartedServices());

        // Switch host from oldHost to newHost
        service.setHostProcess(newHost);

        // Verify service is still in oldPsr.mServices, but no longer counted as started on oldPsr
        assertTrue(oldPsr.hasRunningService(service));
        assertEquals(0, oldPsr.getNumStartedServices());

        // Verify service is now counted as started on newPsr
        assertTrue(newPsr.hasRunningService(service));
        assertEquals(1, newPsr.getNumStartedServices());
        assertEquals(newHost, service.getHostProcessInternal());
    }

    @Test
    public void killServicesLocked_twoStageCleanup_simulatedFlow() {
        ProcessServiceRecordInternal oldPsr = createProcessServiceRecord();
        ProcessRecordInternal oldHost = createMockHostProcess(oldPsr);

        ServiceRecordInternal service = createMockService(oldHost, /* startRequested= */ true);
        oldPsr.addRunningService(service);
        assertEquals(1, oldPsr.getNumStartedServices());
        assertEquals(1, oldPsr.numberOfRunningServices());

        // Stage 1: ActiveServices.killServicesLocked calls sr.setProcess(null)
        service.setHostProcess(null);

        // Verification: service remains in mServices for stage 2 iteration, but started count is 0
        assertTrue(oldPsr.hasRunningService(service));
        assertEquals(1, oldPsr.numberOfRunningServices());
        assertEquals(0, oldPsr.getNumStartedServices());
        assertNull(service.getHostProcessInternal());

        // Stage 2: ActiveServices.killServicesLocked calls psr.stopService(sr)
        oldPsr.removeRunningService(service);

        // Verification: service is now removed from mServices and counter stays 0
        assertFalse(oldPsr.hasRunningService(service));
        assertEquals(0, oldPsr.numberOfRunningServices());
        assertEquals(0, oldPsr.getNumStartedServices());
    }

    @Test
    public void setHostProcess_nonStartedService_doesNotChangeCounter() {
        ProcessServiceRecordInternal oldPsr = createProcessServiceRecord();
        ProcessRecordInternal oldHost = createMockHostProcess(oldPsr);
        ProcessRecordInternal newHost = createMockHostProcess(createProcessServiceRecord());

        ServiceRecordInternal service = createMockService(oldHost, /* startRequested= */ false);
        oldPsr.addRunningService(service);
        assertEquals(0, oldPsr.getNumStartedServices());

        service.setHostProcess(newHost);

        assertTrue(oldPsr.hasRunningService(service));
        assertEquals(0, oldPsr.getNumStartedServices());
        assertEquals(newHost, service.getHostProcessInternal());
    }

    @Test
    public void setHostProcess_sameProcess_isNoOp() {
        ProcessServiceRecordInternal oldPsr = createProcessServiceRecord();
        ProcessRecordInternal oldHost = createMockHostProcess(oldPsr);

        ServiceRecordInternal service = createMockService(oldHost, /* startRequested= */ true);
        oldPsr.addRunningService(service);

        // Setting host process to the same instance should be a no-op
        service.setHostProcess(oldHost);

        assertTrue(oldPsr.hasRunningService(service));
        assertEquals(1, oldPsr.getNumStartedServices());
    }

    @Test
    public void setHostProcess_migrationEndToEnd_transfersServiceState() {
        ProcessServiceRecordInternal oldPsr = createProcessServiceRecord();
        ProcessRecordInternal oldHost = createMockHostProcess(oldPsr);

        ProcessServiceRecordInternal newPsr = createProcessServiceRecord();
        ProcessRecordInternal newHost = createMockHostProcess(newPsr);

        ServiceRecordInternal service = createMockService(oldHost, /* startRequested= */ true);
        oldPsr.addRunningService(service);

        // Perform migration: switch host process to newHost and add to newPsr
        service.setHostProcess(newHost);
        newPsr.addRunningService(service);

        // Verify oldPsr has 0 started services and newPsr has 1 started service
        assertEquals(0, oldPsr.getNumStartedServices());
        assertTrue(newPsr.hasRunningService(service));
        assertEquals(1, newPsr.getNumStartedServices());
        assertEquals(newHost, service.getHostProcessInternal());

        // Cleanup from old host
        oldPsr.removeRunningService(service);
        assertFalse(oldPsr.hasRunningService(service));
        assertEquals(0, oldPsr.getNumStartedServices());
    }

    @Test
    public void sdkSandboxConnections_throwsException() {
        assertEquals(0, mPsr.numberOfSdkSandboxConnections());
        assertThrows(ArrayIndexOutOfBoundsException.class,
                () -> mPsr.getSdkSandboxConnectionInternalAt(0));
        assertThrows(ArrayIndexOutOfBoundsException.class,
                () -> mPsr.getSdkSandboxConnectionInternalAt(-1));

        mPsr.addSdkSandboxConnection(createMockConnectionRecord());
        mPsr.addSdkSandboxConnection(createMockConnectionRecord());

        assertEquals(2, mPsr.numberOfSdkSandboxConnections());
        assertThrows(ArrayIndexOutOfBoundsException.class,
                () -> mPsr.getSdkSandboxConnectionInternalAt(-1));
        assertThrows(ArrayIndexOutOfBoundsException.class,
                () -> mPsr.getSdkSandboxConnectionInternalAt(2));
    }

    /** Creates a new {@link ProcessServiceRecordInternal} instance for testing. */
    private ProcessServiceRecordInternal createProcessServiceRecord() {
        return new ProcessServiceRecordInternal(
                new OomAdjuster.Constants(), mock(ProcessServiceRecordInternal.Observer.class),
                mServiceLock);
    }

    /**
     * Creates a mock {@link ProcessRecordInternal} that returns the specified
     * {@link ProcessServiceRecordInternal}.
     */
    private ProcessRecordInternal createMockHostProcess(ProcessServiceRecordInternal psr) {
        ProcessRecordInternal host = mock(ProcessRecordInternal.class);
        when(host.getServices()).thenReturn(psr);
        return host;
    }

    /**
     * Creates a mock {@link ServiceRecordInternal} with the default host process {@link #mHost}.
     *
     * @param startRequested Whether the service has been requested to start.
     * @return A mock service record instance.
     */
    private ServiceRecordInternal createMockService(boolean startRequested) {
        return createMockService(mHost, startRequested);
    }

    /**
     * Creates a mock {@link ServiceRecordInternal} with the specified host process.
     *
     * @param host The host process for the service, or {@code null} if unassigned.
     * @param startRequested Whether the service has been requested to start.
     * @return A mock service record instance.
     */
    private ServiceRecordInternal createMockService(@Nullable ProcessRecordInternal host,
            boolean startRequested) {
        ServiceRecordInternal service = mock(ServiceRecordInternal.class,
                withSettings().defaultAnswer(CALLS_REAL_METHODS));
        service.setHostProcess(host);
        service.setStartRequested(startRequested);
        return service;
    }

    /** Creates a mock {@link ConnectionRecordInternal} with real method defaults. */
    private ConnectionRecordInternal createMockConnectionRecord() {
        return mock(ConnectionRecordInternal.class,
                withSettings().defaultAnswer(CALLS_REAL_METHODS));
    }

    /**
     * Creates a mock {@link ConnectionRecordInternal} with the specified client-host
     * relationship and binding flags.
     *
     * @param isSelf Whether the connection is binding to the same process (self-binding).
     * @param bindAboveClient Whether the {@link Context#BIND_ABOVE_CLIENT} flag is set.
     * @return A configured mock connection record.
     */
    private ConnectionRecordInternal createMockConnection(boolean isSelf, boolean bindAboveClient) {
        ConnectionRecordInternal conn = createMockConnectionRecord();
        ProcessRecordInternal client = mock(ProcessRecordInternal.class);
        ProcessRecordInternal host = isSelf ? client : mock(ProcessRecordInternal.class);
        ServiceRecordInternal service = mock(ServiceRecordInternal.class);

        when(conn.getClient()).thenReturn(client);
        when(conn.getService()).thenReturn(service);
        when(service.getHostProcessInternal()).thenReturn(host);
        when(conn.hasFlag(BIND_ABOVE_CLIENT)).thenReturn(bindAboveClient);
        when(conn.isBindingToSelf()).thenAnswer(inv ->
                conn.getClient() == conn.getService().getHostProcessInternal());

        return conn;
    }
}
