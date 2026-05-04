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

import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

public class StaticMockitoSession implements MockitoSession {
    private final MockitoSession mSession;
    private final Map<Class<?>, MockedStatic<?>> mStaticMocks = new HashMap<>();
    private final Map<Class<?>, Object> mMarkers = new HashMap<>();
    private final Map<Object, Class<?>> mMarkerToClass = new HashMap<>();

    StaticMockitoSession(MockitoSession session) {
        mSession = session;
    }

    void addStaticMock(Class<?> clazz, MockedStatic<?> mockedStatic) {
        mStaticMocks.put(clazz, mockedStatic);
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

    Collection<MockedStatic<?>> getStaticMocks() {
        return mStaticMocks.values();
    }

    public <T> MockedStatic<T> getStaticMock(Class<T> clazz) {
        return (MockedStatic<T>) mStaticMocks.get(clazz);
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
            for (MockedStatic<?> ms : mStaticMocks.values()) {
                ms.close();
            }
        } finally {
            mSession.finishMocking(failure);
            ExtendedMockito.removeSession(this);
        }
    }
}
