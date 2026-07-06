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

    private static final ThreadLocal<Object> sSpyInProgressInstance = new ThreadLocal<>();

    public static boolean isSpyInProgress(Object obj) {
        return sSpyInProgressInstance.get() == obj;
    }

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
        throw new RavenwoodUnsupportedApiException().setReason(
                "com.android.dx.mockito.inline.extended.ExtendedMockito#inOrder");
    }

    @SuppressWarnings("CheckReturnValue")
    public static void spyOn(Object toSpy) {
        ensureEnabled();

        var mode = System.getProperty(
                "android.ravenwood.prop.ravenwood.enable_extended_mockito_spyon", "");
        switch (mode) {
            case "0": // Use spy() as-is. It won't work, but keep it for referfences.
                Mockito.spy(toSpy);
                break;
            case "1":
                spyOnWithMockitoInternals(toSpy);
                break;
            case "3":
                spyOnWithCustomMockMaker(toSpy);
                break;
            default:
                throw new RavenwoodUnsupportedApiException()
                        .setReason("com.android.dx.mockito.inline.extended.ExtendedMockito#spyOn");
        }

        // Register the spy in the active session for cleanup
        StaticMockitoSession session = getSession();
        if (session != null) {
            session.addSpiedInstance(toSpy);
        }
    }


    /**
     * spyOn() implementation "mode 3". Cleanest.
     *
     * TODO: Once this proves useful enough, delete spyOnWithMockitoInternals().
     */
    @SuppressWarnings("CheckReturnValue")
    private static void spyOnWithCustomMockMaker(Object toSpy) {
        if (toSpy == null) {
            throw new IllegalArgumentException("Object to spy on cannot be null");
        }
        sSpyInProgressInstance.set(toSpy);
        try {
            Mockito.mock(
                    toSpy.getClass(),
                    Mockito.withSettings()
                            .spiedInstance(toSpy)
                            .defaultAnswer(Mockito.CALLS_REAL_METHODS));
        } finally {
            sSpyInProgressInstance.remove();
        }
    }

    /**
     * spyOn() implementation "mode 1". It's the first working version, but it uses mockito
     * internal via reflections, so we don't really want to use it. But we keep it for now so
     * we can try it, just in case "mode 3" doesn't work
     *
     * TODO If mode 3 works, we can delete it.
     */
    private static void spyOnWithMockitoInternals(Object toSpy) {
        if (toSpy == null) {
            throw new IllegalArgumentException("Object to spy on cannot be null");
        }
        Class<?> clazz = toSpy.getClass();
        try {
            // 1. Build settings for spy (calls real methods by default)
            org.mockito.internal.creation.MockSettingsImpl<?> settings =
                    (org.mockito.internal.creation.MockSettingsImpl<?>) Mockito.withSettings()
                            .defaultAnswer(Mockito.CALLS_REAL_METHODS);
            org.mockito.mock.MockCreationSettings<?> validatedSettings = settings.build(clazz);

            // 2. Get MockMaker and trigger class instrumentation
            Class<?> pluginsClass = Class.forName(
                    "org.mockito.internal.configuration.plugins.Plugins");
            java.lang.reflect.Method getMockMakerMethod = pluginsClass.getMethod("getMockMaker");
            Object mockMaker = getMockMakerMethod.invoke(null);

            if (mockMaker.getClass().getName().equals(
                    "org.mockito.internal.creation.bytebuddy.InlineByteBuddyMockMaker")
                    || mockMaker instanceof RavenwoodMockMaker) {
                
                java.lang.reflect.Method createMockTypeMethod = mockMaker.getClass().getMethod(
                        "createMockType", org.mockito.mock.MockCreationSettings.class);
                createMockTypeMethod.invoke(mockMaker, validatedSettings);

                // 3. Create handler and interceptor
                org.mockito.invocation.MockHandler<?> handler
                        = org.mockito.internal.handler.MockHandlerFactory
                        .createMockHandler(validatedSettings);
                // MockMethodInterceptor moved from 'org.mockito.internal.creation.bytebuddy'
                // to 'org.mockito.internal.creation.bytebuddy.access' between Mockito 5.14.2 and
                // 5.23.0.
                // We use reflection to resolve the class dynamically so this wrapper remains
                // compatible with both Mockito versions, allowing it to build on HEAD while being
                // ready for the upcoming Mockito upgrade.
                Object interceptor;
                try {
                    Class<?> interceptorClass;
                    try {
                        interceptorClass = Class.forName(
                                "org.mockito.internal.creation.bytebuddy.access.MockMethodInterceptor");
                    } catch (ClassNotFoundException e) {
                        interceptorClass = Class.forName(
                                "org.mockito.internal.creation.bytebuddy.MockMethodInterceptor");
                    }
                    java.lang.reflect.Constructor<?> constructor = interceptorClass.getConstructor(
                            org.mockito.invocation.MockHandler.class,
                            org.mockito.mock.MockCreationSettings.class);
                    interceptor = constructor.newInstance(handler, validatedSettings);
                } catch (Exception e) {
                    throw new RuntimeException("Failed to create MockMethodInterceptor", e);
                }

                // 4. Get 'mocks' map from delegate. Walk up the class hierarchy to locate
                // inlineDelegateByteBuddyMockMaker when mockMaker is a subclass of
                // InlineByteBuddyMockMaker.
                Class<?> currClass = mockMaker.getClass();
                while (currClass != null && currClass != Object.class) {
                    try {
                        java.lang.reflect.Field delegateField = currClass.getDeclaredField(
                                "inlineDelegateByteBuddyMockMaker");
                        delegateField.setAccessible(true);
                        Object delegate = delegateField.get(mockMaker);

                        java.lang.reflect.Field mocksField = delegate.getClass()
                                .getDeclaredField("mocks");
                        mocksField.setAccessible(true);
                        Object mocksMap = mocksField.get(delegate);

                        // 5. Put toSpy into mocks map
                        java.lang.reflect.Method putMethod = mocksMap.getClass().getMethod(
                                "put", Object.class, Object.class);
                        putMethod.invoke(mocksMap, toSpy, interceptor);
                        break;
                    } catch (NoSuchFieldException e) {
                        currClass = currClass.getSuperclass();
                    }
                }
            } else {
                throw new UnsupportedOperationException(
                        "spyOn is only supported with InlineByteBuddyMockMaker, but got: "
                        + (mockMaker == null ? "null" : mockMaker.getClass().getName()));
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to spy on " + clazz.getName(), e);
        }
    }

    /**
     * spyOn() implementation "mode 2" -- BROKEN!!
     *
     * It (mostly) avoids mockito internals, but is a lot more complicated.
     */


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

    /**
     * Releases a spied instance by removing it from the mock maker.
     */
    public static void releaseSpy(Object spy) {
        try {
            Class<?> pluginsClass = Class.forName(
                    "org.mockito.internal.configuration.plugins.Plugins");
            java.lang.reflect.Method getMockMakerMethod = pluginsClass.getMethod("getMockMaker");
            Object mockMaker = getMockMakerMethod.invoke(null);
            if (mockMaker instanceof RavenwoodMockMaker) {
                ((RavenwoodMockMaker) mockMaker).removeSpy(spy);
            } else if (mockMaker != null) {
                // When using Mode 1 without RavenwoodMockMaker (e.g., standard
                // InlineByteBuddyMockMaker), remove the spied instance from the internal
                // mocks map via reflection to prevent memory leaks.
                Class<?> currClass = mockMaker.getClass();
                while (currClass != null && currClass != Object.class) {
                    try {
                        java.lang.reflect.Field delegateField = currClass.getDeclaredField(
                                "inlineDelegateByteBuddyMockMaker");
                        delegateField.setAccessible(true);
                        Object delegate = delegateField.get(mockMaker);

                        java.lang.reflect.Field mocksField = delegate.getClass()
                                .getDeclaredField("mocks");
                        mocksField.setAccessible(true);
                        Object mocksMap = mocksField.get(delegate);

                        java.lang.reflect.Method removeMethod = mocksMap.getClass().getMethod(
                                "remove", Object.class);
                        removeMethod.invoke(mocksMap, spy);
                        break;
                    } catch (NoSuchFieldException e) {
                        currClass = currClass.getSuperclass();
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
