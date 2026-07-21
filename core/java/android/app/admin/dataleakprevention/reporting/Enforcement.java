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

package android.app.admin.dataleakprevention.reporting;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Evaluated consequence determining how the {@link DataLeakPreventionService} handled the data
 * transfer after intercepting the operation.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class Enforcement {
    /** Verdict allowed. */
    public static final int VERDICT_ALLOWED = 1;

    /** Verdict blocked. */
    public static final int VERDICT_BLOCKED = 2;

    /**
     * Verdict redacted.
     *
     * <p>This typically indicates that the payload was partially redacted prior to the transfer.
     * Currently, this verdict is only applicable to screen capture events.
     */
    public static final int VERDICT_REDACTED = 3;

    @IntDef(
            prefix = {"VERDICT_"},
            value = {VERDICT_ALLOWED, VERDICT_BLOCKED, VERDICT_REDACTED})
    @android.annotation.SuppressLint("PublicTypedef")
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface Verdict {}

    private final @Verdict int mVerdict;

    /** Creates a new {@link Enforcement} with the specified verdict. */
    @Hide
    public Enforcement(@Verdict int verdict) {
        if (verdict == 0) {
            throw new IllegalArgumentException("Verdict must be set");
        }
        mVerdict = verdict;
    }

    /**
     * Returns the final administrative restriction outcome generated for this exact leak attempt.
     */
    public @Verdict int getVerdict() {
        return mVerdict;
    }

    @Override
    public String toString() {
        String acStr = "UNSPECIFIED";
        if (mVerdict == VERDICT_ALLOWED) {
            acStr = "ALLOWED";
        } else if (mVerdict == VERDICT_BLOCKED) {
            acStr = "BLOCKED";
        } else if (mVerdict == VERDICT_REDACTED) {
            acStr = "REDACTED";
        }
        return "Enforcement { verdict = " + acStr + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Enforcement that = (Enforcement) o;
        return mVerdict == that.mVerdict;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mVerdict);
    }
}
