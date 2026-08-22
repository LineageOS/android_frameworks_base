/*
 * Copyright (C) 2006 The Android Open Source Project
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

package android.app.activity;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.IntentSender;
import android.os.Bundle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@LargeTest
public class IntentSenderTest extends BroadcastTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    private static final String EXTRA_PAYLOAD = "payload";
    private static final String ACTION_NESTED = "nested";
    private static final long TIMEOUT_MS = 5000;

    @Override
    @Before
    public void setUp() throws Exception {
        setContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
        super.setUp();
    }

    @Override
    @After
    public void tearDown() throws Exception {
        super.tearDown();
    }

    public void ignore_testRegisteredReceivePermissionGranted() throws Exception {
        setExpectedReceivers(new String[]{RECEIVER_REG});
        registerMyReceiver(new IntentFilter(BROADCAST_REGISTERED), PERMISSION_GRANTED);
        addIntermediate("after-register");
        PendingIntent is = PendingIntent.getBroadcast(getContext(), 0,
                makeBroadcastIntent(BROADCAST_REGISTERED).setPackage(getContext().getPackageName()),
                PendingIntent.FLAG_MUTABLE);
        is.send();
        waitForResultOrThrow(BROADCAST_TIMEOUT);
        is.cancel();
    }

    @Test
    public void testRegisteredReceivePermissionDenied() throws Exception {
        final Intent intent = makeBroadcastIntent(BROADCAST_REGISTERED)
                .setPackage(getContext().getPackageName());

        setExpectedReceivers(new String[]{RECEIVER_RESULTS});
        registerMyReceiver(new IntentFilter(BROADCAST_REGISTERED), PERMISSION_DENIED);
        addIntermediate("after-register");

        PendingIntent.OnFinished finish = new PendingIntent.OnFinished() {
            public void onSendFinished(PendingIntent pi, Intent intent,
                    int resultCode, String resultData, Bundle resultExtras) {
                gotReceive(RECEIVER_RESULTS, intent);
            }
        };

        PendingIntent is = PendingIntent.getBroadcast(getContext(), 0, intent,
                PendingIntent.FLAG_MUTABLE);
        is.send(Activity.RESULT_CANCELED, finish, null);
        waitForResultOrThrow(BROADCAST_TIMEOUT);
        is.cancel();
    }

    @Test
    public void testLocalReceivePermissionGranted() throws Exception {
        setExpectedReceivers(new String[]{RECEIVER_LOCAL});
        PendingIntent is = PendingIntent.getBroadcast(getContext(), 0,
                makeBroadcastIntent(BROADCAST_LOCAL_GRANTED)
                        .setPackage(getContext().getPackageName()), PendingIntent.FLAG_MUTABLE);
        is.send();
        waitForResultOrThrow(BROADCAST_TIMEOUT);
        is.cancel();
    }

    public void ignore_testLocalReceivePermissionDenied() throws Exception {
        final Intent intent = makeBroadcastIntent(BROADCAST_LOCAL_DENIED)
                .setPackage(getContext().getPackageName());

        setExpectedReceivers(new String[]{RECEIVER_RESULTS});

        PendingIntent.OnFinished finish = new PendingIntent.OnFinished() {
            public void onSendFinished(PendingIntent pi, Intent intent,
                    int resultCode, String resultData, Bundle resultExtras) {
                gotReceive(RECEIVER_RESULTS, intent);
            }
        };

        PendingIntent is = PendingIntent.getBroadcast(getContext(), 0, intent,
                PendingIntent.FLAG_MUTABLE);
        is.send(Activity.RESULT_CANCELED, finish, null);
        waitForResultOrThrow(BROADCAST_TIMEOUT);
        is.cancel();
    }

    @Test
    @EnableFlags(Flags.FLAG_PREVENT_INTENT_REDIRECT_IN_FINISHED_DISPATCHER)
    public void testOnFinishedIntentRedirectionVerification() throws Exception {
        runOnFinishedIntentRedirectionVerification(/* expectFlagToBeSet= */ true);
    }

    @Test
    @DisableFlags(Flags.FLAG_PREVENT_INTENT_REDIRECT_IN_FINISHED_DISPATCHER)
    public void testOnFinishedIntentRedirectionVerification_flagDisabled() throws Exception {
        runOnFinishedIntentRedirectionVerification(/* expectFlagToBeSet= */ false);
    }

    @Test
    @EnableFlags(Flags.FLAG_PREVENT_INTENT_REDIRECT_IN_FINISHED_DISPATCHER)
    public void testPendingIntentOnFinishedIntentRedirectionVerification() throws Exception {
        runPendingIntentOnFinishedIntentRedirectionVerification(/* expectFlagToBeSet= */ true);
    }

    @Test
    @DisableFlags(Flags.FLAG_PREVENT_INTENT_REDIRECT_IN_FINISHED_DISPATCHER)
    public void testPendingIntentOnFinishedIntentRedirectionVerification_flagDisabled()
            throws Exception {
        runPendingIntentOnFinishedIntentRedirectionVerification(/* expectFlagToBeSet= */ false);
    }

    /**
     * An {@link Intent} wrapper used to clear collected nested intent key metadata during
     * serialization.
     *
     * <p>This prevents the dispatcher logic from auto-trusting nested intents introduced
     * in the fillIn intent dynamically, permitting us to test that they are correctly flagged
     * with {@code EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN}.
     */
    private static final class SneakyIntent extends Intent {
        SneakyIntent(Intent o) {
            super(o);
        }

        @Override
        public void writeToParcel(android.os.Parcel out, int flags) {
            removeCreatorTokenInfo();
            super.writeToParcel(out, flags);
        }
    }

    /** Functional interface representing a call that triggers sending/dispatching an intent. */
    @FunctionalInterface
    private interface SenderCall {
        void send(
                PendingIntent pi,
                Intent fillInIntent,
                CountDownLatch latch,
                AtomicInteger extendedFlags)
                throws Exception;
    }

    /** Extracts nested/payload intent's extended flags from the incoming dispatch intent. */
    private static void getExtendedFlagsFromIntent(Intent intent, AtomicInteger extendedFlags) {
        if (intent != null) {
            Intent nestedIntent = intent.getParcelableExtra(EXTRA_PAYLOAD, Intent.class);
            if (nestedIntent != null) {
                try {
                    extendedFlags.set(nestedIntent.getExtendedFlags());
                } catch (NoSuchMethodError e) {
                    // Fallback in case of runtime system version mismatch
                    extendedFlags.set(-1);
                }
            }
        }
    }

    /**
     * Core helper method to verify intent redirection mitigation during callback dispatching.
     *
     * <p>Specifically, it tests that when the flag {@code
     * FLAG_PREVENT_INTENT_REDIRECT_IN_FINISHED_DISPATCHER} is enabled, any nested intent
     * deserialized/unparceled within the callback is marked with the extended flag {@code
     * EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN}. This prevents the nested intent from being
     * started/executed in a privileged context as a form of untrusted intent redirect mitigation.
     *
     * @param expectFlagToBeSet {@code true} if we expect {@code
     *     EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN} to be set on the nested/payload intent;
     *     {@code false} otherwise.
     * @param senderCall The strategy defining how the intent dispatch is triggered.
     */
    private void runIntentRedirectionVerification(boolean expectFlagToBeSet, SenderCall senderCall)
            throws Exception {
        final Intent targetIntent =
                makeBroadcastIntent(BROADCAST_REGISTERED).setPackage(getContext().getPackageName());

        PendingIntent pi =
                PendingIntent.getBroadcast(
                        getContext(), 0, targetIntent, PendingIntent.FLAG_MUTABLE);
        try {
            final CountDownLatch latch = new CountDownLatch(1);
            final AtomicInteger extendedFlags = new AtomicInteger(-2);

            Intent fillInIntent = new Intent();
            fillInIntent.putExtra(EXTRA_PAYLOAD, new Intent(ACTION_NESTED));

            senderCall.send(pi, new SneakyIntent(fillInIntent), latch, extendedFlags);

            if (!latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                fail("OnFinished callback not called");
            }

            if (extendedFlags.get() == -2) {
                fail("extendedFlags was not set, indicating intent payload retrieval failure");
            }

            if (extendedFlags.get() != -1) {
                int missingTokenFlag = Intent.EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN;
                boolean hasFlag = (extendedFlags.get() & missingTokenFlag) != 0;
                if (expectFlagToBeSet && !hasFlag) {
                    fail("EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN not set on nested intent");
                } else if (!expectFlagToBeSet && hasFlag) {
                    fail(
                            "EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN set on nested intent"
                                + " even when flag is disabled");
                }
            }
        } finally {
            pi.cancel();
        }
    }

    /**
     * Helper to run redirection verification specifically using the {@link IntentSender.OnFinished}
     * callback dispatch path.
     *
     * @param expectFlagToBeSet {@code true} if the extended token flags are expected to be set.
     */
    private void runOnFinishedIntentRedirectionVerification(boolean expectFlagToBeSet)
            throws Exception {
        runIntentRedirectionVerification(
                expectFlagToBeSet,
                (pi, fillInIntent, latch, extendedFlags) -> {
                    IntentSender is = pi.getIntentSender();
                    IntentSender.OnFinished finish =
                            (intentSender, intent, resultCode, resultData, resultExtras) -> {
                                getExtendedFlagsFromIntent(intent, extendedFlags);
                                latch.countDown();
                            };
                    is.sendIntent(getContext(), 0, fillInIntent, finish, /* handler= */ null);
                });
    }

    /**
     * Helper to run redirection verification specifically using the {@link
     * PendingIntent.OnFinished} callback dispatch path.
     *
     * @param expectFlagToBeSet {@code true} if the extended token flags are expected to be set.
     */
    private void runPendingIntentOnFinishedIntentRedirectionVerification(boolean expectFlagToBeSet)
            throws Exception {
        runIntentRedirectionVerification(
                expectFlagToBeSet,
                (pi, fillInIntent, latch, extendedFlags) -> {
                    PendingIntent.OnFinished finish =
                            (pendingIntent, intent, resultCode, resultData, resultExtras) -> {
                                getExtendedFlagsFromIntent(intent, extendedFlags);
                                latch.countDown();
                            };
                    pi.send(getContext(), 0, fillInIntent, finish, /* handler= */ null);
                });
    }
}
