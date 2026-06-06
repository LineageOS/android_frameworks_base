/*
 * Copyright (C) 2022 The Android Open Source Project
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

package android.libcore.regression;

import androidx.benchmark.BenchmarkState;
import androidx.benchmark.junit4.BenchmarkRule;
import androidx.benchmark.BlackHole;

import androidx.test.filters.LargeTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Many of these tests are bogus in that the cost will vary wildly depending on inputs. For _my_
 * current purposes, that's okay. But beware!
 */
@RunWith(AndroidJUnit4.class)
@LargeTest
public class MathPerfTest {
    @Rule public BenchmarkRule mBenchmarkRule = new BenchmarkRule();

    private final double mDouble = 1.2;
    private final float mFloat = 1.2f;
    private final int mInt = 1;
    private final long mLong = 1L;

    // NOTE: To avoid the benchmarked function from being optimized away, we store the result
    // and use it as the benchmark's return value. This is good enough for now but may not be in
    // the future, a smart compiler could determine that the result value will depend on whether
    // we get into the loop or not and turn the whole loop into an if statement.

    @Test
    public void timeAbsD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.abs(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeAbsF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.abs(mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeAbsI() {
        int result = mInt;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.abs(mInt);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeAbsL() {
        long result = mLong;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.abs(mLong);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeAcos() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.acos(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeAsin() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.asin(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeAtan() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.atan(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeAtan2() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.atan2(3, 4);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeCbrt() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.cbrt(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeCeil() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.ceil(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeCopySignD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.copySign(mDouble, mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeCopySignF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.copySign(mFloat, mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeCopySignD_strict() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = StrictMath.copySign(mDouble, mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeCopySignF_strict() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = StrictMath.copySign(mFloat, mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeCos() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.cos(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeCosh() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.cosh(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeExp() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.exp(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeExpm1() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.expm1(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeFloor() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.floor(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeGetExponentD() {
        int result = mInt;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.getExponent(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeGetExponentF() {
        int result = mInt;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.getExponent(mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeHypot() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.hypot(mDouble, mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeIEEEremainder() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.IEEEremainder(mDouble, mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeLog() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.log(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeLog10() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.log10(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeLog1p() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.log1p(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeMaxD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.max(mDouble, mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeMaxF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.max(mFloat, mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeMaxI() {
        int result = mInt;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.max(mInt, mInt);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeMaxL() {
        long result = mLong;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.max(mLong, mLong);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeMinD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.min(mDouble, mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeMinF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.min(mFloat, mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeMinI() {
        int result = mInt;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.min(mInt, mInt);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeMinL() {
        long result = mLong;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.min(mLong, mLong);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeNextAfterD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.nextAfter(mDouble, mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeNextAfterF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.nextAfter(mFloat, mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeNextUpD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.nextUp(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeNextUpF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.nextUp(mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timePow() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.pow(mDouble, mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeRandom() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.random();
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeRint() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.rint(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeRoundD() {
        long result = mLong;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.round(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeRoundF() {
        int result = mInt;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.round(mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeScalbD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.scalb(mDouble, 5);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeScalbF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.scalb(mFloat, 5);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeSignumD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.signum(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeSignumF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.signum(mFloat);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeSin() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.sin(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeSinh() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.sinh(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeSqrt() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.sqrt(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeTan() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.tan(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeTanh() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.tanh(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeToDegrees() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.toDegrees(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeToRadians() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.toRadians(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeUlpD() {
        double result = mDouble;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.ulp(mDouble);
        }
        BlackHole.consume(result);
    }

    @Test
    public void timeUlpF() {
        float result = mFloat;
        final BenchmarkState state = mBenchmarkRule.getState();
        while (state.keepRunning()) {
            result = Math.ulp(mFloat);
        }
        BlackHole.consume(result);
    }
}
