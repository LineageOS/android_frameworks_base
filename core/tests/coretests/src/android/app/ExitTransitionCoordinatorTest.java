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

import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.Presubmit;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tests for {@link ExitTransitionCoordinator}.
 */
@RunWith(AndroidJUnit4.class)
@Presubmit
@MediumTest
@DisabledOnRavenwood(reason = "ActivityScenario is not supported on Ravenwood")
public class ExitTransitionCoordinatorTest {

    @Test
    public void testForwardExitTransition_msgCancelDoesNotCallOnFinish() {
        try (ActivityScenario<EmptyActivity> scenario =
                     ActivityScenario.launch(EmptyActivity.class)) {
            scenario.onActivity(activity -> {
                AtomicBoolean finishCalled = new AtomicBoolean(false);
                ExitTransitionCoordinator.ExitTransitionCallbacks callbacks =
                        new ExitTransitionCoordinator.ExitTransitionCallbacks() {
                            @Override
                            public boolean isReturnTransitionAllowed() {
                                return true;
                            }

                            @Override
                            public void onFinish() {
                                finishCalled.set(true);
                            }
                        };
                ExitTransitionCoordinator coordinator = new ExitTransitionCoordinator(
                        callbacks, activity.getWindow(), null, new ArrayList<>(),
                        new ArrayList<>(), new ArrayList<>(), /*isReturning=*/ false);

                coordinator.onReceiveResult(ActivityTransitionCoordinator.MSG_CANCEL, null);

                assertThat(finishCalled.get()).isFalse();
                assertThat(activity.isFinishing()).isFalse();
            });
        }
    }

    @Test
    public void testReturningExitTransition_msgCancelCallsOnFinish() {
        try (ActivityScenario<EmptyActivity> scenario =
                     ActivityScenario.launch(EmptyActivity.class)) {
            scenario.onActivity(activity -> {
                AtomicBoolean finishCalled = new AtomicBoolean(false);
                ExitTransitionCoordinator.ExitTransitionCallbacks callbacks =
                        new ExitTransitionCoordinator.ExitTransitionCallbacks() {
                            @Override
                            public boolean isReturnTransitionAllowed() {
                                return true;
                            }

                            @Override
                            public void onFinish() {
                                finishCalled.set(true);
                            }
                        };
                ExitTransitionCoordinator coordinator = new ExitTransitionCoordinator(
                        callbacks, activity.getWindow(), null, new ArrayList<>(),
                        new ArrayList<>(), new ArrayList<>(), /*isReturning=*/ true);

                coordinator.onReceiveResult(ActivityTransitionCoordinator.MSG_CANCEL, null);

                assertThat(finishCalled.get()).isTrue();
            });
        }
    }

    @Test
    public void testActivityExitTransitionCallbacks_forwardCoordinatorDoesNotFinishActivity() {
        try (ActivityScenario<EmptyActivity> scenario =
                     ActivityScenario.launch(EmptyActivity.class)) {
            scenario.onActivity(activity -> {
                ExitTransitionCoordinator.ExitTransitionCallbacks callbacks =
                        new ExitTransitionCoordinator.ActivityExitTransitionCallbacks(activity);
                ExitTransitionCoordinator coordinator = new ExitTransitionCoordinator(
                        callbacks, activity.getWindow(), null, new ArrayList<>(),
                        new ArrayList<>(), new ArrayList<>(), /*isReturning=*/ false);

                coordinator.onReceiveResult(ActivityTransitionCoordinator.MSG_CANCEL, null);

                assertThat(activity.isFinishing()).isFalse();
            });
        }
    }

    @Test
    public void testClearState_clearsExitCallbacks() {
        try (ActivityScenario<EmptyActivity> scenario =
                     ActivityScenario.launch(EmptyActivity.class)) {
            scenario.onActivity(activity -> {
                AtomicBoolean finishCalled = new AtomicBoolean(false);
                ExitTransitionCoordinator.ExitTransitionCallbacks callbacks =
                        new ExitTransitionCoordinator.ExitTransitionCallbacks() {
                            @Override
                            public boolean isReturnTransitionAllowed() {
                                return true;
                            }

                            @Override
                            public void onFinish() {
                                finishCalled.set(true);
                            }
                        };
                ExitTransitionCoordinator coordinator = new ExitTransitionCoordinator(
                        callbacks, activity.getWindow(), null, new ArrayList<>(),
                        new ArrayList<>(), new ArrayList<>(), /*isReturning=*/ false);

                coordinator.clearState();

                // Even on returning coordinator, if clearState was called,
                // callbacks must be cleared before processing any further cancel messages.
                ExitTransitionCoordinator returningCoordinator = new ExitTransitionCoordinator(
                        callbacks, activity.getWindow(), null, new ArrayList<>(),
                        new ArrayList<>(), new ArrayList<>(), /*isReturning=*/ true);
                returningCoordinator.clearState();
                returningCoordinator.onReceiveResult(
                        ActivityTransitionCoordinator.MSG_CANCEL, null);

                assertThat(finishCalled.get()).isFalse();
            });
        }
    }
}
