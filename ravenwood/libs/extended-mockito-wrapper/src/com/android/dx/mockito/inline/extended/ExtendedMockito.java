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
package com.android.dx.mockito.inline.extended;

import android.platform.test.ravenwood.RavenwoodUnsupportedApiException;

import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.mockito.verification.VerificationMode;

import java.util.ArrayList;
import java.util.List;

public class ExtendedMockito extends Mockito {
    private static final Object sLock = new Object();

    //@GuardedBy("sLock")
    private static final List<StaticMockitoSession> sSessions = new ArrayList<>();

    private static void ensureEnabled() {
        if (!"1".equals(System.getProperty(
                "android.ravenwood.prop.ravenwood.enable_extended_mockito", ""))) {
            throw new RavenwoodUnsupportedApiException()
                    .setReason("com.android.dx.mockito.inline.extended.ExtendedMockito");
        }
    }

    static void addSession(StaticMockitoSession session) {
        ensureEnabled();
        synchronized (sLock) {
            sSessions.add(session);
        }
    }

    static void removeSession(StaticMockitoSession session) {
        synchronized (sLock) {
            sSessions.remove(session);
        }
    }

    public static StaticMockitoSession getSession() {
        ensureEnabled();
        synchronized (sLock) {
            if (sSessions.isEmpty()) {
                return null;
            }
            return sSessions.get(sSessions.size() - 1);
        }
    }

    public static StaticMockitoSessionBuilder mockitoSession() {
        return new StaticMockitoSessionBuilder(Mockito.mockitoSession());
    }

    public static StaticCapableStubber doReturn(Object toBeReturned) {
        return new StaticCapableStubber(StaticCapableStubber.ActionType.RETURN).value(toBeReturned);
    }

    public static StaticCapableStubber doReturn(Object toBeReturned, Object... nextToBeReturned) {
        return new StaticCapableStubber(StaticCapableStubber.ActionType.RETURN)
                .value(toBeReturned)
                .nextValues(nextToBeReturned);
    }

    public static StaticCapableStubber doThrow(Throwable... toBeThrown) {
        return new StaticCapableStubber(StaticCapableStubber.ActionType.THROW)
                .throwsList(toBeThrown);
    }

    public static StaticCapableStubber doThrow(Class<? extends Throwable> toBeThrown) {
        return new StaticCapableStubber(StaticCapableStubber.ActionType.THROW)
                .throwClass(toBeThrown);
    }

    @SafeVarargs
    public static StaticCapableStubber doThrow(Class<? extends Throwable> toBeThrown,
            Class<? extends Throwable>... nextToBeThrown) {
        return new StaticCapableStubber(StaticCapableStubber.ActionType.THROW)
                .throwClass(toBeThrown)
                .nextThrowClasses(nextToBeThrown);
    }

    public static StaticCapableStubber doAnswer(Answer answer) {
        return new StaticCapableStubber(StaticCapableStubber.ActionType.ANSWER).answer(answer);
    }

    public static StaticCapableStubber doNothing() {
        return new StaticCapableStubber(StaticCapableStubber.ActionType.NOTHING);
    }

    public static StaticCapableStubber doCallRealMethod() {
        return new StaticCapableStubber(StaticCapableStubber.ActionType.CALL_REAL_METHOD);
    }

    public static <T> T staticMockMarker(Class<T> clazz) {
        StaticMockitoSession session = getSession();
        if (session != null) {
            return session.getMarker(clazz);
        }
        return null;
    }

    public static Object[] staticMockMarker(Class<?>... clazzes) {
        Object[] markers = new Object[clazzes.length];
        for (int i = 0; i < clazzes.length; i++) {
            markers[i] = staticMockMarker(clazzes[i]);
            if (markers[i] == null) {
                return null;
            }
        }
        return markers;
    }

    public static StaticInOrder inOrder(Object... mocks) {
        StaticMockitoSession session = getSession();
        List<Object> transformedMocks = new ArrayList<>();
        for (Object mock : mocks) {
            if (mock instanceof Class<?> clazz) {
                if (session != null) {
                    Object marker = session.getMarker(clazz);
                    if (marker != null) {
                        transformedMocks.add(marker);
                    }
                }
            } else {
                transformedMocks.add(mock);
            }
        }
        return new StaticInOrder(Mockito.inOrder(transformedMocks.toArray()));
    }

    @SuppressWarnings("CheckReturnValue")
    public static void spyOn(Object toSpy) {
        spy(toSpy);
    }

    public static void verify(MockedVoidMethod method) {
        verify(method, times(1));
    }

    public static void verify(MockedMethod<?> method) {
        verify(method, times(1));
    }

    public static void verify(MockedVoidMethod method, VerificationMode mode) {
        StaticMockitoSession session = getSession();
        if (session == null) {
            throw new IllegalStateException("No active StaticMockitoSession");
        }
        List<Throwable> errors = new ArrayList<>();
        for (MockedStatic<?> ms : session.getStaticMocks()) {
            try {
                ms.verify(method::run, mode);
                return;
            } catch (org.mockito.exceptions.misusing.UnfinishedVerificationException e) {
                // This mock was not called in the lambda, try next one
            } catch (Throwable t) {
                // Potential verification failure or other error
                errors.add(t);
            }
        }
        if (!errors.isEmpty()) {
            // Prefer throwing MockitoAssertionError if we have one
            for (Throwable t : errors) {
                if (t instanceof org.mockito.exceptions.base.MockitoAssertionError) {
                    throw (org.mockito.exceptions.base.MockitoAssertionError) t;
                }
            }
            // Otherwise throw the first error found
            sneakyThrow(errors.get(0));
        }
        throw new IllegalArgumentException("No static mock found for this call");
    }

    private static <E extends Throwable> void sneakyThrow(Throwable e) throws E {
        throw (E) e;
    }

    public static void verify(MockedMethod<?> method, VerificationMode mode) {
        verify((MockedVoidMethod) method::get, mode);
    }

    public static void reset(Object... mocks) {
        StaticMockitoSession session = getSession();
        for (Object mock : mocks) {
            if (mock instanceof Class<?> clazz) {
                if (session != null) {
                    MockedStatic<?> ms = session.getStaticMock(clazz);
                    if (ms != null) {
                        ms.reset();
                    }
                }
            } else {
                Class<?> clazz = (session != null ? session.getClassForMarker(mock) : null);
                if (clazz != null) {
                    MockedStatic<?> ms = session.getStaticMock(clazz);
                    if (ms != null) {
                        ms.reset();
                    }
                } else {
                    Mockito.reset(mock);
                }
            }
        }
    }

    public static void clearInvocations(Object... mocks) {
        StaticMockitoSession session = getSession();
        for (Object mock : mocks) {
            if (mock instanceof Class<?> clazz) {
                if (session != null) {
                    MockedStatic<?> ms = session.getStaticMock(clazz);
                    if (ms != null) {
                        ms.clearInvocations();
                    }
                }
            } else {
                Class<?> clazz = (session != null ? session.getClassForMarker(mock) : null);
                if (clazz != null) {
                    MockedStatic<?> ms = session.getStaticMock(clazz);
                    if (ms != null) {
                        ms.clearInvocations();
                    }
                } else {
                    Mockito.clearInvocations(mock);
                }
            }
        }
    }

    public static void verifyNoMoreInteractions(Object... mocks) {
        StaticMockitoSession session = getSession();
        for (Object mock : mocks) {
            if (mock instanceof Class<?> clazz) {
                if (session != null) {
                    MockedStatic<?> ms = session.getStaticMock(clazz);
                    if (ms != null) {
                        ms.verifyNoMoreInteractions();
                    }
                }
            } else {
                Class<?> clazz = (session != null ? session.getClassForMarker(mock) : null);
                if (clazz != null) {
                    MockedStatic<?> ms = session.getStaticMock(clazz);
                    if (ms != null) {
                        ms.verifyNoMoreInteractions();
                    }
                } else {
                    Mockito.verifyNoMoreInteractions(mock);
                }
            }
        }
    }

    public static void verifyNoInteractions(Object... mocks) {
        StaticMockitoSession session = getSession();
        for (Object mock : mocks) {
            if (mock instanceof Class<?> clazz) {
                if (session != null) {
                    MockedStatic<?> ms = session.getStaticMock(clazz);
                    if (ms != null) {
                        ms.verifyNoInteractions();
                    }
                }
            } else {
                Class<?> clazz = (session != null ? session.getClassForMarker(mock) : null);
                if (clazz != null) {
                    MockedStatic<?> ms = session.getStaticMock(clazz);
                    if (ms != null) {
                        ms.verifyNoInteractions();
                    }
                } else {
                    Mockito.verifyNoInteractions(mock);
                }
            }
        }
    }

    @Deprecated
    public static void verifyZeroInteractions(Object... mocks) {
        verifyNoInteractions(mocks);
    }
}
