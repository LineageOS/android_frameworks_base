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

package android.app;

import static com.google.common.truth.Truth.assertThat;

import android.content.BroadcastReceiver;
import android.content.BroadcastReceiver.PendingResult;
import android.content.Context;
import android.content.IIntentReceiver;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class SelfBroadcastQueueTest {
    private static final String TAG = "SelfBroadcastQueueTest";
    private static final long TIMEOUT_MS = 5000;
    private static final String TEST_ACTION = "TEST_ACTION";
    private static final String SECONDARY_TEST_ACTION = "SECONDARY_TEST_ACTION";
    private static final String EMPTY_BROADCAST_ACTION_PREFIX = "EMPTY_BROADCAST_ACTION_";
    private static final String UNORDERED_BROADCAST_ACTION_PREFIX = "UNORDERED_BROADCAST_ACTION_";

    private static final int INITIAL_RESULT_CODE = 100;
    private static final int R1_RESULT_CODE = 101;
    private static final int R2_RESULT_CODE = 102;

    private SelfBroadcastQueue mQueue;
    private Handler mMainHandler;
    private LoadedApk mLoadedApk;

    @Before
    public void setUp() {
        mQueue = SelfBroadcastQueue.getInstance();
        mMainHandler = new Handler(Looper.getMainLooper());
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mLoadedApk = ActivityThread.currentActivityThread()
                .getPackageInfoNoCheck(context.getApplicationInfo());
        assertThat(mLoadedApk).isNotNull();
    }

    @After
    public void tearDown() {
        mQueue.resetStateForTesting(TIMEOUT_MS);
    }

    private void syncMainHandler() {
        final CountDownLatch latch = new CountDownLatch(1);
        mMainHandler.post(latch::countDown);
        try {
            assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new RuntimeException("Main handler sync interrupted", e);
        }
    }

    private ReceiverInfo createRegisteredReceiverInfo(BroadcastReceiver receiver, boolean ordered) {
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        final IIntentReceiver receiverBinder = mLoadedApk.getReceiverDispatcher(
                receiver,
                context,
                mMainHandler,
                null /* instrumentation */,
                true /* registered */);
        assertThat(receiverBinder).isNotNull();

        final ReceiverInfo r = new ReceiverInfo();
        r.registered = true;
        r.receiver = receiverBinder;
        r.ordered = ordered;
        r.intent = new Intent(TEST_ACTION);
        r.assumeDelivered = false;
        return r;
    }

    @Test
    public void testOrderedExecution() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(2);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                latch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                latch.countDown();
            }
        };

        final TestResultTo resultTo = new TestResultTo();

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.ordered = true;
        data.resultTo = resultTo;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, true),
                createRegisteredReceiverInfo(r2, true)
        );

        mQueue.enqueue(data);

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(resultTo.mLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(executionOrder).containsExactly(r1, r2).inOrder();
    }

    @Test
    public void testRegularBroadcastExecution() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(2);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                latch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                latch.countDown();
            }
        };

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.ordered = false;
        data.resultTo = null;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, false),
                createRegisteredReceiverInfo(r2, false)
        );

        mQueue.enqueue(data);

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(executionOrder).containsExactly(r1, r2).inOrder();
    }

    @Test
    public void testUnorderedResultToExecution() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(3);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                latch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                latch.countDown();
            }
        };

        final BroadcastReceiver r3 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                latch.countDown();
            }
        };

        final TestResultTo resultTo = new TestResultTo();

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.ordered = false;
        data.resultTo = resultTo;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, false),
                createRegisteredReceiverInfo(r2, false),
                createRegisteredReceiverInfo(r3, false)
        );

        mQueue.enqueue(data);

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(resultTo.mLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(executionOrder).containsExactly(r1, r2, r3);
    }

    @Test
    public void testUnorderedExecution_CannotModifyResultsOrAbort() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(2);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                // Verify initial results are visible
                assertThat(getResultCode()).isEqualTo(INITIAL_RESULT_CODE);
                assertThat(getResultData()).isEqualTo("initial_data");

                // Attempt to modify results and abort (should be ignored for unordered!)
                setResult(R1_RESULT_CODE, "r1_data", null);
                abortBroadcast();
                latch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                // Verify that r2 sees the INITIAL results, NOT the modified r1 results!
                assertThat(getResultCode()).isEqualTo(INITIAL_RESULT_CODE);
                assertThat(getResultData()).isEqualTo("initial_data");
                latch.countDown();
            }
        };

        final TestResultTo resultTo = new TestResultTo();

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.ordered = false;
        data.resultCode = INITIAL_RESULT_CODE;
        data.resultData = "initial_data";
        data.resultTo = resultTo;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, false),
                createRegisteredReceiverInfo(r2, false)
        );

        mQueue.enqueue(data);

        // Verify both receivers executed (abort was ignored!)
        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        // Verify final resultTo was called (abort was ignored!)
        assertThat(resultTo.mLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();

        // Verify execution order
        assertThat(executionOrder).containsExactly(r1, r2).inOrder();

        // Verify that final resultTo received INITIAL results, NOT modified r1 results!
        assertThat(resultTo.mResultCode).isEqualTo(INITIAL_RESULT_CODE);
        assertThat(resultTo.mData).isEqualTo("initial_data");
    }

    @Test
    public void testAbortBroadcast() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(1);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                abortBroadcast();
                latch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
            }
        };

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.ordered = true;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, true),
                createRegisteredReceiverInfo(r2, true)
        );

        mQueue.enqueue(data);

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        syncMainHandler();
        assertThat(executionOrder).containsExactly(r1);
    }

    @Test
    public void testAbortBroadcast_notAbortable() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch latch = new CountDownLatch(2);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                abortBroadcast();
                latch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                latch.countDown();
            }
        };

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.intent.addFlags(Intent.FLAG_RECEIVER_NO_ABORT);
        data.ordered = true;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, true),
                createRegisteredReceiverInfo(r2, true)
        );

        mQueue.enqueue(data);

        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        syncMainHandler();
        assertThat(executionOrder).containsExactly(r1, r2).inOrder();
    }

    @Test
    public void testAsyncExecution() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch r1Latch = new CountDownLatch(1);
        final CountDownLatch r2Latch = new CountDownLatch(1);

        final List<PendingResult> pendingResults = new ArrayList<>();

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                PendingResult result = goAsync();
                pendingResults.add(result);
                r1Latch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                r2Latch.countDown();
            }
        };

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.ordered = true;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, true),
                createRegisteredReceiverInfo(r2, true)
        );

        mQueue.enqueue(data);

        assertThat(r1Latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(executionOrder).containsExactly(r1);

        syncMainHandler();
        assertThat(executionOrder).containsExactly(r1);

        assertThat(pendingResults).hasSize(1);
        final PendingResult r1Result = pendingResults.get(0);
        mMainHandler.post(() -> {
            executionOrder.add(r1Result);
            r1Result.finish();
        });

        assertThat(r2Latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(executionOrder).containsExactly(r1, r1Result, r2).inOrder();
    }

    @Test
    public void testOrderedExecution_WithResultTo() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch receiversLatch = new CountDownLatch(2);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                setResult(R1_RESULT_CODE, "r1_data", null);
                receiversLatch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                setResult(R2_RESULT_CODE, "r2_data", null);
                receiversLatch.countDown();
            }
        };

        final TestResultTo resultTo = new TestResultTo();

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.ordered = true;
        data.resultCode = INITIAL_RESULT_CODE;
        data.resultData = "initial_data";
        data.resultTo = resultTo;
        data.userId = 42;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, true),
                createRegisteredReceiverInfo(r2, true)
        );

        mQueue.enqueue(data);

        assertThat(receiversLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(resultTo.mLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();

        assertThat(executionOrder).containsExactly(r1, r2).inOrder();

        assertThat(resultTo.mResultCode).isEqualTo(R2_RESULT_CODE);
        assertThat(resultTo.mData).isEqualTo("r2_data");
        assertThat(resultTo.mSendingUser).isEqualTo(42);
        assertThat(resultTo.mIntent.getAction()).isEqualTo(TEST_ACTION);
    }

    @Test
    public void testOrderedExecution_WithResultTo_Aborted() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch receiversLatch = new CountDownLatch(1);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                setResult(R1_RESULT_CODE, "r1_data", null);
                abortBroadcast();
                receiversLatch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
            }
        };

        final TestResultTo resultTo = new TestResultTo();

        final SelfBroadcastData data = new SelfBroadcastData();
        data.intent = new Intent(TEST_ACTION);
        data.ordered = true;
        data.resultCode = INITIAL_RESULT_CODE;
        data.resultData = "initial_data";
        data.resultTo = resultTo;
        data.receivers = List.of(
                createRegisteredReceiverInfo(r1, true),
                createRegisteredReceiverInfo(r2, true)
        );

        mQueue.enqueue(data);

        assertThat(receiversLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(resultTo.mLatch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();

        assertThat(executionOrder).containsExactly(r1);

        assertThat(resultTo.mResultCode).isEqualTo(R1_RESULT_CODE);
        assertThat(resultTo.mData).isEqualTo("r1_data");
    }

    @Test
    public void testUnorderedExecution_AssumeDeliveredPipelinesQueue() throws Exception {
        final List<Object> executionOrder = new ArrayList<>();
        final CountDownLatch r1Latch = new CountDownLatch(1);
        final CountDownLatch r3Latch = new CountDownLatch(1);

        final BroadcastReceiver r1 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                goAsync();
                r1Latch.countDown();
            }
        };

        final BroadcastReceiver r2 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
            }
        };

        SelfBroadcastData b1 = new SelfBroadcastData();
        b1.intent = new Intent(TEST_ACTION);
        b1.ordered = false;
        b1.receivers = List.of(
                createRegisteredReceiverInfo(r1, false),
                createRegisteredReceiverInfo(r2, false)
        );

        // B2: Subsequent ordered broadcast -> should execute instantly because B1 is
        // assumed delivered!
        final BroadcastReceiver r3 = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                executionOrder.add(this);
                r3Latch.countDown();
            }
        };

        final SelfBroadcastData b2 = new SelfBroadcastData();
        b2.intent = new Intent(SECONDARY_TEST_ACTION);
        b2.ordered = true;
        b2.receivers = List.of(createRegisteredReceiverInfo(r3, true));

        mQueue.enqueue(b1);
        mQueue.enqueue(b2);

        assertThat(r1Latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
        assertThat(r3Latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();

        syncMainHandler();

        assertThat(executionOrder).contains(r1);
        assertThat(executionOrder).contains(r3);
    }

    @Test
    public void testBurstOfEmptyBroadcasts_DoesNotStackOverflow() throws Exception {
        final int burstSize = 1000;
        final CountDownLatch latch = new CountDownLatch(1);

        // Enqueue a massive burst of empty broadcasts
        for (int i = 0; i < burstSize; i++) {
            SelfBroadcastData emptyData = new SelfBroadcastData();
            emptyData.intent = new Intent(EMPTY_BROADCAST_ACTION_PREFIX + i);
            emptyData.ordered = true;
            emptyData.receivers = List.of();
            mQueue.enqueue(emptyData);
        }

        // Enqueue a final, valid broadcast to verify completion
        final BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                latch.countDown();
            }
        };

        final SelfBroadcastData finalData = new SelfBroadcastData();
        finalData.intent = new Intent(TEST_ACTION);
        finalData.ordered = true;
        finalData.receivers = List.of(createRegisteredReceiverInfo(r, true));
        mQueue.enqueue(finalData);

        // Verify that the final broadcast executes successfully
        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
    }

    @Test
    public void testBurstOfUnorderedBroadcasts_DoesNotStackOverflow() throws Exception {
        final int burstSize = 1000;
        final CountDownLatch latch = new CountDownLatch(1);

        // Enqueue a massive burst of unordered broadcasts
        for (int i = 0; i < burstSize; i++) {
            final BroadcastReceiver r = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                }
            };

            final SelfBroadcastData data = new SelfBroadcastData();
            data.intent = new Intent(UNORDERED_BROADCAST_ACTION_PREFIX + i);
            data.ordered = false;
            data.receivers = List.of(createRegisteredReceiverInfo(r, false));
            mQueue.enqueue(data);
        }

        // Enqueue a final, valid broadcast to verify completion
        final BroadcastReceiver finalReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                latch.countDown();
            }
        };

        final SelfBroadcastData finalData = new SelfBroadcastData();
        finalData.intent = new Intent(TEST_ACTION);
        finalData.ordered = true;
        finalData.receivers = List.of(createRegisteredReceiverInfo(finalReceiver, true));
        mQueue.enqueue(finalData);

        // Verify that all 1,001 broadcasts execute successfully
        assertThat(latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)).isTrue();
    }

    private static class TestResultTo extends IIntentReceiver.Stub {
        final CountDownLatch mLatch = new CountDownLatch(1);
        Intent mIntent;
        int mResultCode;
        String mData;
        int mSendingUser;

        @Override
        public void performReceive(Intent intent, int resultCode, String data,
                Bundle extras, boolean ordered, boolean sticky, int sendingUser) {
            this.mIntent = intent;
            this.mResultCode = resultCode;
            this.mData = data;
            this.mSendingUser = sendingUser;
            mLatch.countDown();
        }
    }
}
