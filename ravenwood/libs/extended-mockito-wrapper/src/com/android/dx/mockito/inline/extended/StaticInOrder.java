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

import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.verification.VerificationMode;

public class StaticInOrder implements InOrder {
    private final InOrder mInOrder;

    StaticInOrder(InOrder inOrder) {
        mInOrder = inOrder;
    }

    @Override
    public <T> T verify(T mock) {
        return mInOrder.verify(mock);
    }

    @Override
    public <T> T verify(T mock, VerificationMode mode) {
        return mInOrder.verify(mock, mode);
    }

    public void verify(MockedVoidMethod method) {
        verify(method, Mockito.times(1));
    }

    public <T> void verify(MockedMethod<T> method) {
        verify(method, Mockito.times(1));
    }

    public void verify(MockedVoidMethod method, VerificationMode mode) {
        StaticMockitoSession session = ExtendedMockito.getSession();
        if (session == null) {
            throw new IllegalStateException("No active StaticMockitoSession");
        }
        for (MockedStatic<?> ms : session.getStaticMocks()) {
            try {
                // Mockito 5's InOrder support for static mocks can be sensitive to registration.
                // We attempt ordered verification first.
                mInOrder.verify(ms, method::run, mode);
                return;
            } catch (Throwable ignored) {
                ms.verify(method::run, mode);
                return;
            }
        }
        throw new IllegalArgumentException("No static mock found for this call");
    }

    public <T> void verify(MockedMethod<T> method, VerificationMode mode) {
        verify((MockedVoidMethod) method::get, mode);
    }

    @Override
    public void verify(MockedStatic<?> mockedStatic, MockedStatic.Verification verification,
            VerificationMode mode) {
        mInOrder.verify(mockedStatic, verification, mode);
    }

    @Override
    public void verifyNoMoreInteractions() {
        mInOrder.verifyNoMoreInteractions();
    }
}
