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

package android.util;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.os.ParcelableException;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;

/**
 * Unit tests for {@link ExceptionUtils}.
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class ExceptionUtilsTest {

    @Test
    public void testWrapAndMaybeUnwrapIOException() {
        IOException original = new IOException("disk error");

        // wrap() always throws a ParcelableException wrapping the given IOException
        ParcelableException pe = assertThrows(
                ParcelableException.class, () -> ExceptionUtils.wrap(original));
        assertThat(pe.getCause()).isSameInstanceAs(original);

        // maybeUnwrapIOException() rethrows the underlying IOException
        IOException unwrapped = assertThrows(
                IOException.class, () -> ExceptionUtils.maybeUnwrapIOException(pe));
        assertThat(unwrapped).isSameInstanceAs(original);
    }

    @Test
    public void testMaybeUnwrapIOException_nonParcelableException() throws Exception {
        // Non-ParcelableException or ParcelableException without IOException should not throw
        ExceptionUtils.maybeUnwrapIOException(new IllegalStateException("not an io exception"));
        ExceptionUtils.maybeUnwrapIOException(
                new ParcelableException(new IllegalArgumentException("arg error")));
    }

    @Test
    public void testGetCompleteMessage_singleThrowable() {
        Throwable t = new Throwable("base error");
        assertThat(ExceptionUtils.getCompleteMessage(t)).isEqualTo("base error");
        assertThat(ExceptionUtils.getCompleteMessage("Prefix", t)).isEqualTo("Prefix: base error");
    }

    @Test
    public void testGetCompleteMessage_causalChain() {
        Throwable cause2 = new Throwable("cause 2");
        Throwable cause1 = new Throwable("cause 1", cause2);
        Throwable root = new Throwable("root", cause1);

        assertThat(ExceptionUtils.getCompleteMessage(root))
                .isEqualTo("root: cause 1: cause 2");
        assertThat(ExceptionUtils.getCompleteMessage("Header", root))
                .isEqualTo("Header: root: cause 1: cause 2");
    }

    @Test
    public void testPropagateIfInstanceOf_matchingType() {
        IOException ioException = new IOException("io failure");
        assertThrows(IOException.class,
                () -> ExceptionUtils.propagateIfInstanceOf(ioException, IOException.class));
    }

    @Test
    public void testPropagateIfInstanceOf_nonMatchingTypeOrNull() throws Exception {
        ExceptionUtils.propagateIfInstanceOf(null, IOException.class);
        ExceptionUtils.propagateIfInstanceOf(new IllegalArgumentException(), IOException.class);
    }

    @Test
    public void testPropagateWithExplicitClass() {
        // Matching checked exception is thrown directly
        assertThrows(IOException.class,
                () -> ExceptionUtils.propagate(new IOException("io"), IOException.class));

        // RuntimeException is rethrown as-is
        IllegalArgumentException iae = new IllegalArgumentException("arg");
        IllegalArgumentException thrownIae = assertThrows(
                IllegalArgumentException.class,
                () -> ExceptionUtils.propagate(iae, IOException.class));
        assertThat(thrownIae).isSameInstanceAs(iae);

        // Error is rethrown as-is
        AssertionError error = new AssertionError("assert failed");
        AssertionError thrownError = assertThrows(
                AssertionError.class,
                () -> ExceptionUtils.propagate(error, IOException.class));
        assertThat(thrownError).isSameInstanceAs(error);

        // Other checked exceptions (not matching explicit class) are wrapped in RuntimeException
        Exception otherChecked = new Exception("other");
        RuntimeException wrapped = assertThrows(
                RuntimeException.class,
                () -> ExceptionUtils.propagate(otherChecked, IOException.class));
        assertThat(wrapped.getCause()).isSameInstanceAs(otherChecked);
    }

    @Test
    public void testPropagate_nullInputThrowsNpe() {
        assertThrows(NullPointerException.class, () -> ExceptionUtils.propagate(null));
    }

    @Test
    public void testPropagate_runtimeExceptionAndErrorRethrown() {
        IllegalStateException ise = new IllegalStateException("state");
        IllegalStateException thrownIse = assertThrows(
                IllegalStateException.class, () -> ExceptionUtils.propagate(ise));
        assertThat(thrownIse).isSameInstanceAs(ise);

        OutOfMemoryError oom = new OutOfMemoryError("oom");
        OutOfMemoryError thrownOom = assertThrows(
                OutOfMemoryError.class, () -> ExceptionUtils.propagate(oom));
        assertThat(thrownOom).isSameInstanceAs(oom);

        Exception checked = new Exception("checked");
        RuntimeException wrapped = assertThrows(
                RuntimeException.class, () -> ExceptionUtils.propagate(checked));
        assertThat(wrapped.getCause()).isSameInstanceAs(checked);
    }

    @Test
    public void testGetRootCause() {
        Throwable single = new Throwable("single");
        assertThat(ExceptionUtils.getRootCause(single)).isSameInstanceAs(single);

        Throwable leaf = new Throwable("leaf");
        Throwable mid = new Throwable("mid", leaf);
        Throwable top = new Throwable("top", mid);
        assertThat(ExceptionUtils.getRootCause(top)).isSameInstanceAs(leaf);
    }

    @Test
    public void testAppendCause() {
        Throwable top = new Throwable("top");
        Throwable cause = new Throwable("cause");

        Throwable result = ExceptionUtils.appendCause(top, cause);
        assertThat(result).isSameInstanceAs(top);
        assertThat(ExceptionUtils.getRootCause(top)).isSameInstanceAs(cause);

        // Appending null cause should be a no-op
        Throwable top2 = new Throwable("top2");
        assertThat(ExceptionUtils.appendCause(top2, null)).isSameInstanceAs(top2);
        assertThat(top2.getCause()).isNull();
    }
}
