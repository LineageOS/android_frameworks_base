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
package android.content;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;

import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import org.junit.Rule;
import org.junit.Test;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.File;

public final class ContextTest {

    @Rule
    public final MockitoRule mocks = MockitoJUnit.rule();

    @Rule
    public final SetFlagsRule setFlagsRule =
            new SetFlagsRule(SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT);

    // Uses a spy as most Context methods are abstract - this class is testing the concrete ones.
    @Spy
    private Context mSpyContext;

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetCacheDir_logIssuesFalse() {
        mockGetDataDir("/dev/null");

        assertWithMessage("getCacheDir(false)")
                .that(mSpyContext.getCacheDir(/* logIssues= */ false).getAbsolutePath())
                .isEqualTo("/dev/null/cache");
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetCacheDir_logIssuesFalse_flagDisabled() {
        mockGetDataDir("/dev/null");

        assertThrows(UnsupportedOperationException.class,
                () -> mSpyContext.getCacheDir(/* logIssues= */ false));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetCodeCacheDir_logIssuesFalse() {
        mockGetDataDir("/dev/null");

        assertWithMessage("getCodeCacheDir(false)")
                .that(mSpyContext.getCodeCacheDir(/* logIssues= */ false).getAbsolutePath())
                .isEqualTo("/dev/null/code_cache");
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetCodeCacheDir_logIssuesFalse_flagDisabled() {
        mockGetDataDir("/dev/null");

        assertThrows(UnsupportedOperationException.class,
                () -> mSpyContext.getCodeCacheDir(/* logIssues= */ false));
    }

    private void mockGetDataDir(String path) {
        when(mSpyContext.getDataDir()).thenReturn(new File(path));
    }
}
