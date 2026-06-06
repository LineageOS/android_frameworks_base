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

package com.android.server.job;


import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.app.job.IJobCallback;
import android.app.job.JobParameters;
import android.net.Uri;
import android.os.Parcel;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;

import libcore.junit.util.compat.CoreCompatChangeRule;
import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

public class JobParametersTest {
    private static final String TAG = JobParametersTest.class.getSimpleName();
    private static final int TEST_JOB_ID_1 = 123;
    private static final String TEST_NAMESPACE = "TEST_NAMESPACE";
    private static final String TEST_DEBUG_STOP_REASON = "TEST_DEBUG_STOP_REASON";
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule
    public TestRule compatChangeRule = new CoreCompatChangeRule();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private MockitoSession mMockingSession;
    @Mock private Parcel mMockParcel;
    @Mock private IJobCallback.Stub mMockJobCallbackStub;

    @Before
    public void setUp() throws Exception {
        mMockingSession =
                mockitoSession().initMocks(this).strictness(Strictness.LENIENT).startMocking();

        when(mMockParcel.readInt())
                .thenReturn(TEST_JOB_ID_1) // Job ID
                .thenReturn(0) // No clip data
                .thenReturn(0) // No deadline expired
                .thenReturn(0) // No network
                .thenReturn(0) // No stop reason
                .thenReturn(0); // Internal stop reason
        when(mMockParcel.readString())
                .thenReturn(TEST_NAMESPACE) // Job namespace
                .thenReturn(TEST_DEBUG_STOP_REASON); // Debug stop reason
        when(mMockParcel.readPersistableBundle()).thenReturn(null);
        when(mMockParcel.readBundle()).thenReturn(null);
        when(mMockParcel.readStrongBinder()).thenReturn(mMockJobCallbackStub);
        when(mMockJobCallbackStub.queryLocalInterface(any())).thenReturn(mMockJobCallbackStub);
        when(mMockParcel.readBoolean())
                .thenReturn(false) // expedited
                .thenReturn(false); // user initiated
        when(mMockParcel.createTypedArray(any())).thenReturn(new Uri[0]);
        when(mMockParcel.createStringArray()).thenReturn(new String[0]);
    }

    @After
    public void tearDown() {
        if (mMockingSession != null) {
            mMockingSession.finishMocking();
        }
    }

    /**
     * Test to verify that the JobParameters created using Non-Parcelable constructor has not
     * cleaner attached
     */
    @Test
    public void testJobParametersNonParcelableConstructor_noCleaner() {
        JobParameters jobParameters =
                new JobParameters(
                        null,
                        TEST_NAMESPACE,
                        TEST_JOB_ID_1,
                        null,
                        null,
                        null,
                        0,
                        false,
                        false,
                        false,
                        null,
                        null,
                        null);

        // Verify that cleaner is not registered
        assertThat(jobParameters.getCleanable()).isNull();
        assertThat(jobParameters.getJobCleanupCallback()).isNull();
    }

    /**
     * Test to verify that the JobParameters created using Parcelable constructor has not cleaner
     * attached
     */
    @Test
    public void testJobParametersParcelableConstructor_noCleaner() {
        JobParameters jobParameters = JobParameters.CREATOR.createFromParcel(mMockParcel);

        // Verify that cleaner is not registered
        assertThat(jobParameters.getCleanable()).isNull();
        assertThat(jobParameters.getJobCleanupCallback()).isNull();
    }

    /** Test to verify that the JobParameters Cleaner is disabled */
    @Test
    @DisableCompatChanges({JobParameters.OVERRIDE_HANDLE_ABANDONED_JOBS})
    public void testCleanerWithLeakedNoJobCleaner_DisableCompatHandleAbandonedJobs() {
        // Inject real JobCallbackCleanup
        JobParameters jobParameters = JobParameters.CREATOR.createFromParcel(mMockParcel);

        // Enable the cleaner
        jobParameters.enableCleaner();

        // Verify the cleaner is enabled
        assertThat(jobParameters.getCleanable()).isNotNull();
        assertThat(jobParameters.getJobCleanupCallback()).isNotNull();
        assertThat(jobParameters.getJobCleanupCallback().isCleanerEnabled()).isTrue();

        // Disable the cleaner
        jobParameters.disableCleaner();

        // Verify the cleaner is disabled
        assertThat(jobParameters.getCleanable()).isNull();
        assertThat(jobParameters.getJobCleanupCallback()).isNull();
    }

    /**
     * Test to verify that the JobParameters Cleaner is not enabled
     * when the compat change is enabled.
     */
    @Test
    @EnableCompatChanges({JobParameters.OVERRIDE_HANDLE_ABANDONED_JOBS})
    public void testCleanerWithLeakedNoJobCleaner_EnableCompatHandleAbandonedJobs() {
        // Inject real JobCallbackCleanup
        JobParameters jobParameters = JobParameters.CREATOR.createFromParcel(mMockParcel);

        // Enable the cleaner
        jobParameters.enableCleaner();

        // Verify the cleaner is not enabled
        assertThat(jobParameters.getCleanable()).isNull();
        assertThat(jobParameters.getJobCleanupCallback()).isNull();

        // Disable the cleaner
        jobParameters.disableCleaner();

        // Verify the cleaner is disabled
        assertThat(jobParameters.getCleanable()).isNull();
        assertThat(jobParameters.getJobCleanupCallback()).isNull();
    }

    /**
     * Tests that the cleaner callback uses the non-blocking {@code handleAbandonedJobAsync}
     * binder call when the {@code non_blocking_abandoned_jobs} flag is enabled.
     * <p>
     * Note: {@code throws Exception} is declared to satisfy the compiler for Mockito
     * verifications of AIDL methods.
     */
    @Test
    @EnableFlags(android.app.job.Flags.FLAG_NON_BLOCKING_ABANDONED_JOBS)
    public void testCleanerWithLeakedJob_FlagEnabled_CallsAsync() throws Exception {
        JobParameters.JobCleanupCallback callback = enableAndGetCleanupCallback();

        callback.run();

        verify(mMockJobCallbackStub).handleAbandonedJobAsync(TEST_JOB_ID_1);
        verify(mMockJobCallbackStub, never()).handleAbandonedJob(TEST_JOB_ID_1);
    }

    /**
     * Tests that the cleaner callback uses the blocking {@code handleAbandonedJob}
     * binder call when the {@code non_blocking_abandoned_jobs} flag is disabled.
     * <p>
     * Note: {@code throws Exception} is declared to satisfy the compiler for Mockito
     * verifications of AIDL methods.
     */
    @Test
    @DisableFlags(android.app.job.Flags.FLAG_NON_BLOCKING_ABANDONED_JOBS)
    public void testCleanerWithLeakedJob_FlagDisabled_CallsSync() throws Exception {
        JobParameters.JobCleanupCallback callback = enableAndGetCleanupCallback();

        callback.run();

        verify(mMockJobCallbackStub).handleAbandonedJob(TEST_JOB_ID_1);
        verify(mMockJobCallbackStub, never()).handleAbandonedJobAsync(TEST_JOB_ID_1);
    }

    /**
     * Tests that the cleaner callback handles exceptions and does not propagate them
     * when the {@code non_blocking_abandoned_jobs} flag is enabled.
     * <p>
     * Note: {@code throws Exception} is declared to satisfy the compiler for Mockito
     * verifications of AIDL methods. We also use {@code doThrow} to simulate binder failure.
     */
    @Test
    @EnableFlags(android.app.job.Flags.FLAG_NON_BLOCKING_ABANDONED_JOBS)
    public void testCleanerWithLeakedJob_Async_HandlesException() throws Exception {
        JobParameters.JobCleanupCallback callback = enableAndGetCleanupCallback();

        doThrow(new RuntimeException("Simulated failure"))
                .when(mMockJobCallbackStub).handleAbandonedJobAsync(TEST_JOB_ID_1);

        try {
            callback.run();
        } catch (Exception e) {
            assertWithMessage("Callback should have handled and not propagated the exception")
                    .fail();
        }
    }

    /**
     * Tests that the cleaner callback handles exceptions and does not propagate them
     * when the {@code non_blocking_abandoned_jobs} flag is disabled.
     * <p>
     * Note: {@code throws Exception} is declared to satisfy the compiler for Mockito
     * verifications of AIDL methods. We also use {@code doThrow} to simulate binder failure.
     */
    @Test
    @DisableFlags(android.app.job.Flags.FLAG_NON_BLOCKING_ABANDONED_JOBS)
    public void testCleanerWithLeakedJob_Sync_HandlesException() throws Exception {
        JobParameters.JobCleanupCallback callback = enableAndGetCleanupCallback();

        doThrow(new RuntimeException("Simulated failure"))
                .when(mMockJobCallbackStub).handleAbandonedJob(TEST_JOB_ID_1);

        try {
            callback.run();
        } catch (Exception e) {
            assertWithMessage("Callback should have handled and not propagated the exception")
                    .fail();
        }
    }

    /**
     * Helper method to create JobParameters from a mocked parcel, enable the cleaner,
     * and retrieve the cleanup callback.
     */
    private JobParameters.JobCleanupCallback enableAndGetCleanupCallback() {
        JobParameters jobParameters = JobParameters.CREATOR.createFromParcel(mMockParcel);
        jobParameters.enableCleaner();
        JobParameters.JobCleanupCallback callback = jobParameters.getJobCleanupCallback();
        assertThat(callback).isNotNull();
        return callback;
    }
}
