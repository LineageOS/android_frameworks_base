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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.anyInt;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doThrow;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.startsWith;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static com.google.common.truth.Truth.assertWithMessage;

import android.annotation.Nullable;
import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.modules.utils.testing.ExtendedMockitoRule;

import com.google.errorprone.annotations.FormatMethod;
import com.google.errorprone.annotations.FormatString;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.io.File;

public final class ContextImplTest {

    @Rule
    public final ExtendedMockitoRule extendedMockito = new ExtendedMockitoRule.Builder(this)
            .spyStatic(Log.class)
            .spyStatic(Os.class)
            .build();

    private final Context mSpiedContext =
            InstrumentationRegistry.getInstrumentation().getTargetContext();

    private final ErrnoException mErrornoException =
            new ErrnoException("D'OH!", OsConstants.EACCES);

    @Before
    public void setFixtures() {
        // ContextImpl is package-private, so we can't mock it directly or use it as a type;
        // spyOn() allows us to mock its internal methods (like getDataDir()) by using its
        // base Context class.
        spyOn(mSpiedContext);
    }

    @Test
    public void testGetSharedPreferencesPath_logsFailure() throws Exception {
        File dataDir = mockGetDataDir("whatever");
        mockMkdirFailure(dataDir, mErrornoException);

        File prefsPath = mSpiedContext.getSharedPreferencesPath("whatsoever");

        assertWithMessage("getSharedPreferencesPath(whatever)")
                .that(prefsPath).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s", prefsPath.getParentFile());
    }

    private File mockGetDataDir(String path) {
        File dir = new File(path);
        doReturn(dir).when(mSpiedContext).getDataDir();
        return dir;
    }

    private void mockMkdirFailure(File dirOrParentDir, ErrnoException e) throws Exception {
        // NOTE: we could pass the full path, but then the caller would need to know what the child
        // directory is (for example, "shared_prefs"); using the parent is enough for this test
        // purposes.
        doThrow(e).when(
                () -> Os.mkdir(startsWith(dirOrParentDir.getAbsolutePath()), /* mode= */ anyInt()));
    }

    @FormatMethod
    private void verifyWarningLogged(Throwable expectedException, @FormatString String msgFmt,
            @Nullable Object... msgArgs) {
        verify(() -> Log.w("ContextImpl", String.format(msgFmt, msgArgs), expectedException));
    }
}
