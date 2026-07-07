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

import org.mockito.MockSettings;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;
import org.mockito.stubbing.OngoingStubbing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class StaticMockitoSession implements MockitoSession {
    static class StaticMocking<T> {
        final Class<T> mClazz;
        final Answer<?> mDefaultAnswer;
        final MockSettings mSettings;

        StaticMocking(Class<T> clazz, Answer<?> defaultAnswer, MockSettings settings) {
            this.mClazz = clazz;
            this.mDefaultAnswer = defaultAnswer;
            this.mSettings = settings;
        }
    }

    static class StaticStubbing {
        final MockedMethod<?> mMethod;
        final MockedVoidMethod mVoidMethod;
        final StaticCapableStubber mStubber;

        StaticStubbing(MockedMethod<?> method, StaticCapableStubber stubber) {
            mMethod = method;
            mVoidMethod = null;
            mStubber = stubber;
        }

        StaticStubbing(MockedVoidMethod method, StaticCapableStubber stubber) {
            mMethod = null;
            mVoidMethod = method;
            mStubber = stubber;
        }

        void replay(StaticMockitoSession session) {
            Collection<MockedStatic<?>> mocks = session.getStaticMocks();
            for (MockedStatic<?> ms : mocks) {
                if (mMethod != null) {
                    mStubber.applyActions((OngoingStubbing) ms.when(mMethod::get));
                } else {
                    mStubber.applyActions(ms.when(mVoidMethod::run));
                }
                return;
            }
        }
    }

    private final MockitoSession mSession;
    private final List<StaticMocking<?>> mMockingConfigs;
    private final Map<Thread, Map<Class<?>, MockedStatic<?>>> mThreadStaticMocks = new HashMap<>();
    private final List<StaticStubbing> mStubbings = new ArrayList<>();
    private final List<Object> mSpiedInstances = new ArrayList<>();

    private final Map<Class<?>, Object> mMarkers = new HashMap<>();
    private final Map<Object, Class<?>> mMarkerToClass = new HashMap<>();

    StaticMockitoSession(MockitoSession session, List<StaticMocking<?>> configs) {
        mSession = session;
        mMockingConfigs = new ArrayList<>(configs);
    }

    synchronized void addSpiedInstance(Object spy) {
        mSpiedInstances.add(spy);
    }

    synchronized void addStaticMock(Class<?> clazz, MockedStatic<?> mockedStatic) {
        mThreadStaticMocks.computeIfAbsent(Thread.currentThread(), t -> new HashMap<>())
                .put(clazz, mockedStatic);
    }

    <T> T getMarker(Class<T> clazz) {
        return (T) mMarkers.computeIfAbsent(clazz, c -> {
            Object marker = Mockito.mock(c);
            mMarkerToClass.put(marker, c);
            return marker;
        });
    }

    Class<?> getClassForMarker(Object marker) {
        return mMarkerToClass.get(marker);
    }

    synchronized Collection<MockedStatic<?>> getStaticMocks() {
        Map<Class<?>, MockedStatic<?>> mocks = mThreadStaticMocks.get(Thread.currentThread());
        return mocks != null ? mocks.values() : List.of();
    }

    public synchronized <T> MockedStatic<T> getStaticMock(Class<T> clazz) {
        Map<Class<?>, MockedStatic<?>> mocks = mThreadStaticMocks.get(Thread.currentThread());
        return mocks != null ? (MockedStatic<T>) mocks.get(clazz) : null;
    }

    synchronized void addStubbing(StaticStubbing stubbing) {
        mStubbings.add(stubbing);
    }

    public void initMocksOnCurrentThread() {
        synchronized (this) {
            if (mThreadStaticMocks.containsKey(Thread.currentThread())) {
                return;
            }
            for (StaticMocking<?> m : mMockingConfigs) {
                if (m.mSettings != null) {
                    addStaticMock(m.mClazz, Mockito.mockStatic(m.mClazz, m.mSettings));
                } else if (m.mDefaultAnswer != null) {
                    addStaticMock(m.mClazz, Mockito.mockStatic(m.mClazz, m.mDefaultAnswer));
                } else {
                    addStaticMock(m.mClazz, Mockito.mockStatic(m.mClazz));
                }
            }

            // Replay existing stubbings
            for (StaticStubbing stubbing : mStubbings) {
                stubbing.replay(this);
            }
        }
    }

    public void cleanUpMocksOnCurrentThread() {
        Map<Class<?>, MockedStatic<?>> mocks;
        synchronized (this) {
            mocks = mThreadStaticMocks.remove(Thread.currentThread());
        }
        if (mocks != null) {
            for (MockedStatic<?> ms : mocks.values()) {
                ms.close();
            }
        }
    }

    @Override
    public void setStrictness(Strictness strictness) {
        mSession.setStrictness(strictness);
    }

    @Override
    public void finishMocking() {
        finishMocking(null);
    }

    @Override
    public void finishMocking(Throwable failure) {
        try {
            synchronized (this) {
                for (Map<Class<?>, MockedStatic<?>> mocks : mThreadStaticMocks.values()) {
                    for (MockedStatic<?> ms : mocks.values()) {
                        ms.close();
                    }
                }
                mThreadStaticMocks.clear();

                // Release spied instances
                for (Object spy : mSpiedInstances) {
                    ExtendedMockito.releaseSpy(spy);
                }
                mSpiedInstances.clear();
            }
        } finally {
            mSession.finishMocking(failure);
            ExtendedMockito.removeSession(this);
        }
    }
}
