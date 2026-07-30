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
package com.android.internal.dynamicanimation.animation;

import android.app.Instrumentation;

import androidx.test.annotation.UiThreadTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Basic test for {@link SpringAnimatio} and the relevant classes.
 */
public class SpringAnimationTest {
    @Rule
    public final Expect mExpect = Expect.create();

    private static final Instrumentation sInstrumentation =
            InstrumentationRegistry.getInstrumentation();

    // We need to observe the current value from a different thraed, so need a volatile value.
    private volatile float mCurrentValue;

    private final FloatValueHolder mValueHolder = new FloatValueHolder() {
        @Override
        public void setValue(float value) {
            super.setValue(value);
            mCurrentValue = value;
        }

        @Override
        public float getValue() {
            return super.getValue();
        }
    };

    @Before
    public void setUp() {
        mCurrentValue = 0;

    }

    @Test
    @UiThreadTest
    public void testGetSpring() {
        var sa = new SpringAnimation(mValueHolder, 100);

        var spring = sa.getSpring();
        mExpect.that(spring.getDampingRatio()).isEqualTo(SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY);
        mExpect.that(spring.getStiffness()).isEqualTo(SpringForce.STIFFNESS_MEDIUM);
    }

    @Test
    public void testStartStop() throws Exception {
        var updateCount = new AtomicInteger(0);
        var endLatch = new CountDownLatch(1);
        var endCanceled = new AtomicBoolean(true);

        sInstrumentation.runOnMainSync(() -> {
            var sa = new SpringAnimation(mValueHolder, 100);

            sa.addUpdateListener((anim, value, velocity) -> {
                updateCount.incrementAndGet();
            });

            sa.addEndListener((anim, canceled, value, velocity) -> {
                endCanceled.set(canceled);
                endLatch.countDown();
            });
            sa.start();
        });

        // Wait until addEndListener is called with a 10 seconds timeout.
        boolean finished = endLatch.await(10, TimeUnit.SECONDS);
        mExpect.that(finished).isTrue();

        // Verify update listener was called, final value reached target position,
        // and canceled is false.
        mExpect.that(endCanceled.get()).isFalse();
        mExpect.that(updateCount.get()).isGreaterThan(0);
        mExpect.that(mCurrentValue).isEqualTo(100f);
    }

    @Test
    public void testStartCancel() throws Exception {
        var endLatch = new CountDownLatch(1);
        var endCanceled = new AtomicBoolean(false);

        sInstrumentation.runOnMainSync(() -> {
            var sa = new SpringAnimation(mValueHolder, 100);

            sa.addUpdateListener((anim, value, velocity) -> {
            });

            sa.addEndListener((anim, canceled, value, velocity) -> {
                endCanceled.set(canceled);
                endLatch.countDown();
            });
            sa.start();
            sa.cancel();
        });

        // Wait until addEndListener is called with a 10 seconds timeout.
        boolean finished = endLatch.await(10, TimeUnit.SECONDS);
        mExpect.that(finished).isTrue();

        // Verify that the end listener's "canceled" is true when animation is canceled.
        mExpect.that(endCanceled.get()).isTrue();
    }
}


