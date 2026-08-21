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

package android.service.dataleakprevention;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.app.dataleakprevention.flags.Flags;
import android.os.RemoteException;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Unit tests for {@link FileContextForLoggingCallback}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class FileContextForLoggingCallbackTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private IFileContextForLoggingCallback mIFileContextForLoggingCallback;

    private FileContextForLoggingCallback mCallback;

    @Before
    public void setUp() {
        mIFileContextForLoggingCallback = mock(IFileContextForLoggingCallback.class);
        mCallback = new FileContextForLoggingCallback(mIFileContextForLoggingCallback);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testConstructor_nullCallback_throwsNullPointerException() {
        assertThrows(NullPointerException.class, () -> new FileContextForLoggingCallback(null));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnFileOpened_success() throws Exception {
        mCallback.onFileOpened();
        verify(mIFileContextForLoggingCallback).onFileOpened();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnFileOpened_remoteException_rethrowsRuntimeException() throws Exception {
        doThrow(new RemoteException("Binder failure"))
                .when(mIFileContextForLoggingCallback).onFileOpened();
        assertThrows(RuntimeException.class, () -> mCallback.onFileOpened());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnResult_success() throws Exception {
        FileContextForLoggingResult result = mock(FileContextForLoggingResult.class);

        mCallback.onResult(result);
        verify(mIFileContextForLoggingCallback).onResult(result);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnResult_nullResult_throwsNullPointerException() {
        assertThrows(NullPointerException.class, () -> mCallback.onResult(null));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnResult_remoteException_rethrowsRuntimeException() throws Exception {
        FileContextForLoggingResult result = mock(FileContextForLoggingResult.class);
        doThrow(new RemoteException("Binder failure"))
                .when(mIFileContextForLoggingCallback).onResult(result);
        assertThrows(RuntimeException.class, () -> mCallback.onResult(result));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnError_success() throws Exception {
        FileContextForLoggingError error = mock(FileContextForLoggingError.class);

        mCallback.onError(error);
        verify(mIFileContextForLoggingCallback).onError(error);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnError_nullError_throwsNullPointerException() {
        assertThrows(NullPointerException.class, () -> mCallback.onError(null));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
    public void testOnError_remoteException_rethrowsRuntimeException() throws Exception {
        FileContextForLoggingError error = mock(FileContextForLoggingError.class);
        doThrow(new RemoteException("Binder failure"))
                .when(mIFileContextForLoggingCallback).onError(error);
        assertThrows(RuntimeException.class, () -> mCallback.onError(error));
    }
}
