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
package com.android.ravenwoodtest.coretest;

import android.app.AppInteractionDeniedException;
import android.app.AppInteractionException;
import android.app.AuthenticationRequiredException;
import android.app.BackgroundServiceStartNotAllowedException;
import android.app.ForegroundServiceStartNotAllowedException;
import android.app.ForegroundServiceTypeException;
import android.app.InfeasibleActivityOptionsException;
import android.app.InvalidForegroundServiceTypeException;
import android.app.MissingForegroundServiceTypeException;
import android.app.PendingIntent;
import android.app.RemoteServiceException;
import android.app.ServiceStartNotAllowedException;
import android.app.StackTrace;
import android.app.StartForegroundCalledOnStoppedServiceException;
import android.content.ActivityNotFoundException;
import android.content.OperationApplicationException;
import android.content.ReceiverCallNotAllowedException;
import android.os.Bundle;
import android.os.DeadSystemRuntimeException;
import android.os.FileUriExposedException;
import android.os.FrozenObjectException;
import android.os.LimitExceededException;
import android.os.NetworkOnMainThreadException;

import com.android.internal.os.FuseUnavailableMountException;

import org.junit.Test;
import org.mockito.Mockito;

/**
 * Simple test class to ensure various trivial exception classes can be instantiated.
 */
public class RavenwoodExceptionsTest {
    @Test
    public void testAppInteractionDeniedException() {
        new AppInteractionDeniedException("test",
                AppInteractionDeniedException.REASON_USER_DENIED);
        new AppInteractionDeniedException("test",
                AppInteractionDeniedException.REASON_USER_DENIED, new Bundle());
    }

    @Test
    public void testAppInteractionException() throws Exception {
        var constructor = AppInteractionException.class.getDeclaredConstructor(String.class);
        constructor.setAccessible(true);
        constructor.newInstance("test");

        var constructorWithBundle = AppInteractionException.class.getDeclaredConstructor(
                String.class, Bundle.class);
        constructorWithBundle.setAccessible(true);
        constructorWithBundle.newInstance("test", new Bundle());
    }

    @Test
    public void testAuthenticationRequiredException() {
        new AuthenticationRequiredException(new Exception("test"),
                Mockito.mock(PendingIntent.class));
    }

    @Test
    public void testBackgroundServiceStartNotAllowedException() {
        new BackgroundServiceStartNotAllowedException("test");
    }

    @Test
    public void testForegroundServiceStartNotAllowedException() {
        new ForegroundServiceStartNotAllowedException("test");
    }

    @Test
    public void testForegroundServiceTypeException() {
        new ForegroundServiceTypeException("test") {};
    }

    @Test
    public void testInfeasibleActivityOptionsException() {
        new InfeasibleActivityOptionsException("test");
    }

    @Test
    public void testInvalidForegroundServiceTypeException() {
        new InvalidForegroundServiceTypeException("test");
    }

    @Test
    public void testMissingForegroundServiceTypeException() {
        new MissingForegroundServiceTypeException("test");
    }

    @Test
    public void testRemoteServiceException() {
        new RemoteServiceException("test");
        new RemoteServiceException("test", new Throwable());
    }

    @Test
    public void testServiceStartNotAllowedException() {
        ServiceStartNotAllowedException.newInstance(true, "test");
        ServiceStartNotAllowedException.newInstance(false, "test");
    }

    @Test
    public void testStackTrace() {
        new StackTrace("test");
        new StackTrace("test", new Throwable());
    }

    @Test
    public void testStartForegroundCalledOnStoppedServiceException() {
        new StartForegroundCalledOnStoppedServiceException("test");
    }

    @Test
    public void testActivityNotFoundException() {
        new ActivityNotFoundException();
        new ActivityNotFoundException("test");
    }

    @Test
    public void testOperationApplicationException() {
        new OperationApplicationException();
        new OperationApplicationException("test");
        new OperationApplicationException("test", new Throwable());
        new OperationApplicationException(new Throwable());
        new OperationApplicationException(1);
        new OperationApplicationException("test", 1);
    }

    @Test
    public void testReceiverCallNotAllowedException() {
        new ReceiverCallNotAllowedException("test");
    }

    @Test
    public void testFuseUnavailableMountException() {
        new FuseUnavailableMountException(1);
    }

    @Test
    public void testZygoteSecurityException() throws Exception {
        var clazz = Class.forName("com.android.internal.os.ZygoteSecurityException");
        var constructor = clazz.getDeclaredConstructor(String.class);
        constructor.setAccessible(true);
        constructor.newInstance("test");
    }

    @Test
    public void testDeadSystemRuntimeException() {
        new DeadSystemRuntimeException();
    }

    @Test
    public void testFileUriExposedException() {
        new FileUriExposedException("test");
    }

    @Test
    public void testFrozenObjectException() {
        new FrozenObjectException();
        new FrozenObjectException("test");
    }

    @Test
    public void testLimitExceededException() {
        new LimitExceededException();
        new LimitExceededException("test");
    }

    @Test
    public void testNetworkOnMainThreadException() {
        new NetworkOnMainThreadException();
    }
}
