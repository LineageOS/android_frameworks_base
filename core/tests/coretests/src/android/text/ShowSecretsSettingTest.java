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

package android.text;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.os.UserHandle;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.test.mock.MockContentResolver;

import androidx.test.filters.SmallTest;

import org.junit.Test;

import java.util.concurrent.Executor;

@SmallTest
@DisabledOnRavenwood(
        blockedBy = ShowSecretsSetting.class,
        reason = "registerCallback is not supported on Ravenwood")
public class ShowSecretsSettingTest {

    @Test
    public void testRegisterCallback_usesUserAppContext_whenUsersDiffer() {
        Context mockContext = mock(Context.class);
        Context mockAppContext = mock(Context.class);
        Context mockUserAppContext = mock(Context.class);
        ContentResolver dummyResolver = new MockContentResolver();
        Executor mockExecutor = mock(Executor.class);
        Runnable mockCallback = mock(Runnable.class);
        UserHandle mockUserHandle = UserHandle.of(10);
        UserHandle mockAppUserHandle = UserHandle.of(0);

        when(mockContext.getApplicationContext()).thenReturn(mockAppContext);
        when(mockContext.getUser()).thenReturn(mockUserHandle);
        when(mockAppContext.getUser()).thenReturn(mockAppUserHandle);
        when(mockAppContext.createContextAsUser(mockUserHandle, 0)).thenReturn(mockUserAppContext);
        when(mockContext.getContentResolver()).thenReturn(dummyResolver);
        when(mockUserAppContext.getContentResolver()).thenReturn(dummyResolver);

        Runnable unregister =
                ShowSecretsSetting.registerCallback(mockContext, mockExecutor, mockCallback);

        verify(mockContext).getApplicationContext();
        verify(mockAppContext).createContextAsUser(mockUserHandle, 0);

        unregister.run();

        verify(mockUserAppContext).getContentResolver();
    }

    @Test
    public void testRegisterCallback_usesApplicationContext_whenUsersMatch() {
        Context mockContext = mock(Context.class);
        Context mockAppContext = mock(Context.class);
        ContentResolver dummyResolver = new MockContentResolver();
        Executor mockExecutor = mock(Executor.class);
        Runnable mockCallback = mock(Runnable.class);
        UserHandle mockUserHandle = UserHandle.of(0);

        when(mockContext.getApplicationContext()).thenReturn(mockAppContext);
        when(mockContext.getUser()).thenReturn(mockUserHandle);
        when(mockAppContext.getUser()).thenReturn(mockUserHandle);
        when(mockContext.getContentResolver()).thenReturn(dummyResolver);
        when(mockAppContext.getContentResolver()).thenReturn(dummyResolver);

        Runnable unregister =
                ShowSecretsSetting.registerCallback(mockContext, mockExecutor, mockCallback);

        verify(mockContext).getApplicationContext();

        unregister.run();

        verify(mockAppContext).getContentResolver();
    }

    @Test
    public void testRegisterCallback_usesOriginalContext_whenApplicationContextIsNull() {
        Context mockContext = mock(Context.class);
        ContentResolver dummyResolver = new MockContentResolver();
        Executor mockExecutor = mock(Executor.class);
        Runnable mockCallback = mock(Runnable.class);

        when(mockContext.getApplicationContext()).thenReturn(null);
        when(mockContext.getContentResolver()).thenReturn(dummyResolver);

        Runnable unregister =
                ShowSecretsSetting.registerCallback(mockContext, mockExecutor, mockCallback);

        verify(mockContext).getApplicationContext();

        unregister.run();

        verify(mockContext).getContentResolver();
    }
}
