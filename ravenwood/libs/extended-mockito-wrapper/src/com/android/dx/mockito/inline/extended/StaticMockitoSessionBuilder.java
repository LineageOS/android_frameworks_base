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
import org.mockito.Mockito;
import org.mockito.quality.Strictness;
import org.mockito.session.MockitoSessionBuilder;
import org.mockito.session.MockitoSessionLogger;
import org.mockito.stubbing.Answer;

import java.util.ArrayList;
import java.util.List;

public class StaticMockitoSessionBuilder implements MockitoSessionBuilder {
    private final MockitoSessionBuilder mBuilder;
    private final List<StaticMocking<?>> mStaticMockings = new ArrayList<>();

    private static class StaticMocking<T> {
        final Class<T> mClazz;
        final Answer<?> mDefaultAnswer;
        final MockSettings mSettings;

        StaticMocking(Class<T> clazz, Answer<?> defaultAnswer, MockSettings settings) {
            this.mClazz = clazz;
            this.mDefaultAnswer = defaultAnswer;
            this.mSettings = settings;
        }
    }

    StaticMockitoSessionBuilder(MockitoSessionBuilder builder) {
        mBuilder = builder;
    }

    public <T> StaticMockitoSessionBuilder mockStatic(Class<T> clazz) {
        mStaticMockings.add(new StaticMocking<>(clazz, null, null));
        return this;
    }

    public <T> StaticMockitoSessionBuilder mockStatic(Class<T> clazz, Answer defaultAnswer) {
        mStaticMockings.add(new StaticMocking<>(clazz, defaultAnswer, null));
        return this;
    }

    public <T> StaticMockitoSessionBuilder mockStatic(Class<T> clazz, MockSettings settings) {
        mStaticMockings.add(new StaticMocking<>(clazz, null, settings));
        return this;
    }

    public <T> StaticMockitoSessionBuilder spyStatic(Class<T> clazz) {
        return mockStatic(clazz, Mockito.withSettings().defaultAnswer(Mockito.CALLS_REAL_METHODS));
    }

    @Override
    public StaticMockitoSessionBuilder initMocks(Object testClassInstance) {
        mBuilder.initMocks(testClassInstance);
        return this;
    }

    @Override
    public StaticMockitoSessionBuilder initMocks(Object... testClassInstances) {
        mBuilder.initMocks(testClassInstances);
        return this;
    }

    @Override
    public StaticMockitoSessionBuilder name(String name) {
        mBuilder.name(name);
        return this;
    }

    @Override
    public StaticMockitoSessionBuilder strictness(Strictness strictness) {
        mBuilder.strictness(strictness);
        return this;
    }

    @Override
    public StaticMockitoSessionBuilder logger(MockitoSessionLogger logger) {
        mBuilder.logger(logger);
        return this;
    }

    @Override
    public StaticMockitoSession startMocking() {
        StaticMockitoSession session = new StaticMockitoSession(mBuilder.startMocking());
        for (StaticMocking<?> m : mStaticMockings) {
            if (m.mSettings != null) {
                session.addStaticMock(m.mClazz, Mockito.mockStatic(m.mClazz, m.mSettings));
            } else if (m.mDefaultAnswer != null) {
                session.addStaticMock(m.mClazz, Mockito.mockStatic(m.mClazz, m.mDefaultAnswer));
            } else {
                session.addStaticMock(m.mClazz, Mockito.mockStatic(m.mClazz));
            }
        }
        ExtendedMockito.addSession(session);
        return session;
    }
}
