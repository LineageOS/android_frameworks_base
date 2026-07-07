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

import org.mockito.internal.creation.bytebuddy.InlineByteBuddyMockMaker;
import org.mockito.invocation.MockHandler;
import org.mockito.mock.MockCreationSettings;

import java.lang.reflect.Field;
import java.util.Optional;

public class RavenwoodMockMaker extends InlineByteBuddyMockMaker {
    private final Object mInlineDelegate;
    private final Object mMocksMap;

    public RavenwoodMockMaker() {
        super();
        try {
            Field delegateField = InlineByteBuddyMockMaker.class.getDeclaredField(
                    "inlineDelegateByteBuddyMockMaker");
            delegateField.setAccessible(true);
            this.mInlineDelegate = delegateField.get(this);

            Field mocksField = mInlineDelegate.getClass().getDeclaredField("mocks");
            mocksField.setAccessible(true);
            this.mMocksMap = mocksField.get(mInlineDelegate);
        } catch (Exception e) {
            throw new RuntimeException("Failed to initialize RavenwoodMockMaker", e);
        }
    }

    @Override
    public <T> Optional<T> createSpy(
            MockCreationSettings<T> settings, MockHandler handler, T instance) {

        if (ExtendedMockito.isSpyInProgress(instance)) {
            // Trigger Mockito's own class instrumentation
            createMockType(settings);

            // MockMethodInterceptor moved from 'org.mockito.internal.creation.bytebuddy'
            // to 'org.mockito.internal.creation.bytebuddy.access' between Mockito 5.14.2 and
            // 5.23.0.
            // We use reflection to resolve the class dynamically so this wrapper remains
            // compatible with both Mockito versions, allowing it to build on HEAD while being
            // ready for the upcoming Mockito upgrade.
            Object mockMethodInterceptor;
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
                        MockHandler.class, MockCreationSettings.class);
                mockMethodInterceptor = constructor.newInstance(handler, settings);
            } catch (Exception e) {
                throw new RuntimeException("Failed to create MockMethodInterceptor", e);
            }

            // Register the existing instance in Mockito's mocks map via reflection
            try {
                java.lang.reflect.Method putMethod = mMocksMap.getClass().getMethod(
                        "put", Object.class, Object.class);
                putMethod.invoke(mMocksMap, instance, mockMethodInterceptor);
            } catch (Exception e) {
                throw new RuntimeException("Failed to register spy in mocks map", e);
            }

            return Optional.of(instance);
        }

        return super.createSpy(settings, handler, instance);
    }

    /**
     * Removes a spy from the internal mocks map.
     */
    public void removeSpy(Object spy) {
        try {
            java.lang.reflect.Method removeMethod = mMocksMap.getClass().getMethod(
                    "remove", Object.class);
            removeMethod.invoke(mMocksMap, spy);
        } catch (Exception e) {
            throw new RuntimeException("Failed to remove spy from mocks map", e);
        }
    }
}
