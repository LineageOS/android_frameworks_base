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

package com.android.server.am;

import static android.app.ActivityManager.PROCESS_CAPABILITY_CPU_TIME;
import static android.app.ActivityManager.PROCESS_CAPABILITY_IMPLICIT_CPU_TIME;

import com.android.server.tests.assertutils.FlagAssert;

/**
 * Assertion helper class for validating {@link ProcessRecord} state and capabilities in unit tests.
 */
class ProcessStateAssert {
    private final ProcessRecord mApp;

    private ProcessStateAssert(ProcessRecord app) {
        mApp = app;
    }

    /**
     * Entry point for fluent process state assertions.
     */
    static ProcessStateAssert assertThatProcess(ProcessRecord app) {
        return new ProcessStateAssert(app);
    }

    /**
     * Asserts that the process has the CPU time capability set and non-empty CPU time
     * reasons.
     *
     * @return a {@link CpuTimeReasonsAssert} to verify specific CPU time reasons.
     */
    CpuTimeReasonsAssert hasCpuTimeCapability() {
        FlagAssert.assertThat(mApp.getSetCapability()).hasSet(PROCESS_CAPABILITY_CPU_TIME);
        FlagAssert.assertThat(mApp.getCurCpuTimeReasons()).hasAnySet();
        return new CpuTimeReasonsAssert(mApp, mApp.getCurCpuTimeReasons());
    }

    /**
     * Asserts that the process does not have the CPU time capability set and has empty CPU time
     * reasons.
     */
    ProcessStateAssert notHasCpuTimeCapability() {
        FlagAssert.assertThat(mApp.getSetCapability()).hasNotSet(PROCESS_CAPABILITY_CPU_TIME);
        FlagAssert.assertThat(mApp.getCurCpuTimeReasons()).isEmpty();
        return this;
    }

    /**
     * Asserts that the process has the implicit CPU time capability set and non-empty implicit
     * CPU time reasons.
     *
     * @return a {@link CpuTimeReasonsAssert} to verify specific implicit CPU time reasons.
     */
    CpuTimeReasonsAssert hasImplicitCpuTimeCapability() {
        FlagAssert.assertThat(mApp.getSetCapability()).hasSet(
                PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
        FlagAssert.assertThat(mApp.getCurImplicitCpuTimeReasons()).hasAnySet();
        return new CpuTimeReasonsAssert(mApp, mApp.getCurImplicitCpuTimeReasons());
    }

    /**
     * Asserts that the process does not have the implicit CPU time capability set and has
     * empty implicit CPU time reasons.
     */
    ProcessStateAssert notHasImplicitCpuTimeCapability() {
        FlagAssert.assertThat(mApp.getSetCapability()).hasNotSet(
                PROCESS_CAPABILITY_IMPLICIT_CPU_TIME);
        FlagAssert.assertThat(mApp.getCurImplicitCpuTimeReasons()).isEmpty();
        return this;
    }

    /**
     * Asserts that the process has the specified capability set.
     */
    ProcessStateAssert hasCapability(int capability) {
        FlagAssert.assertThat(mApp.getSetCapability()).hasSet(capability);
        return this;
    }

    /**
     * Asserts that the process does not have the specified capability set.
     */
    ProcessStateAssert notHasCapability(int capability) {
        FlagAssert.assertThat(mApp.getSetCapability()).hasNotSet(capability);
        return this;
    }

    /**
     * Assertion helper class for validating CPU time reason flags on a {@link ProcessRecord}.
     */
    static final class CpuTimeReasonsAssert extends ProcessStateAssert {
        private final FlagAssert mReasonsAssert;

        CpuTimeReasonsAssert(ProcessRecord app, int reasons) {
            super(app);
            mReasonsAssert = FlagAssert.assertThat(reasons);
        }

        /**
         * Asserts that the specified CPU time reasons are set.
         */
        CpuTimeReasonsAssert withReasons(int reasons) {
            mReasonsAssert.hasSet(reasons);
            return this;
        }

        /**
         * Asserts that the specified CPU time reasons are not set.
         */
        CpuTimeReasonsAssert withoutReasons(int reasons) {
            mReasonsAssert.hasNotSet(reasons);
            return this;
        }

        /**
         * Asserts that the CPU time reasons match the exact specified flag mask.
         */
        CpuTimeReasonsAssert withExactReasons(int reasons) {
            mReasonsAssert.isEqualTo(reasons);
            return this;
        }
    }
}
