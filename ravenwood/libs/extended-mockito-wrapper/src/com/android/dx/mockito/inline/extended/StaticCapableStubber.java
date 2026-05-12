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
import org.mockito.stubbing.Answer;
import org.mockito.stubbing.OngoingStubbing;
import org.mockito.stubbing.Stubber;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class StaticCapableStubber implements Stubber {
    enum ActionType {
        RETURN,
        THROW,
        ANSWER,
        NOTHING,
        CALL_REAL_METHOD
    }

    static class Action {
        ActionType mType;
        Object mValue;
        Object[] mNextValues;
        Throwable[] mThrowsList;
        Class<? extends Throwable> mThrowClass;
        Class<? extends Throwable>[] mNextThrowClasses;
        Answer<?> mAnswer;

        Action(ActionType type) {
            this.mType = type;
        }

        Action(ActionType type, Object value, Object[] nextValues, Throwable[] throwsList,
                Class<? extends Throwable> throwClass,
                Class<? extends Throwable>[] nextThrowClasses, Answer<?> answer) {
            this.mType = type;
            this.mValue = value;
            this.mNextValues = nextValues;
            this.mThrowsList = throwsList;
            this.mThrowClass = throwClass;
            this.mNextThrowClasses = nextThrowClasses;
            this.mAnswer = answer;
        }
    }

    private final List<Action> mActions = new ArrayList<>();

    StaticCapableStubber(ActionType actionType) {
        mActions.add(new Action(actionType));
    }

    StaticCapableStubber value(Object value) {
        mActions.get(0).mValue = value;
        return this;
    }

    StaticCapableStubber nextValues(Object[] nextValues) {
        mActions.get(0).mNextValues = nextValues;
        return this;
    }

    StaticCapableStubber throwsList(Throwable[] throwsList) {
        mActions.get(0).mThrowsList = throwsList;
        return this;
    }

    StaticCapableStubber throwClass(Class<? extends Throwable> throwClass) {
        mActions.get(0).mThrowClass = throwClass;
        return this;
    }

    StaticCapableStubber nextThrowClasses(Class<? extends Throwable>[] nextThrowClasses) {
        mActions.get(0).mNextThrowClasses = nextThrowClasses;
        return this;
    }

    StaticCapableStubber answer(Answer<?> answer) {
        mActions.get(0).mAnswer = answer;
        return this;
    }

    @Override
    public <T> T when(T mock) {
        Stubber stubber = null;
        for (Action action : mActions) {
            Stubber nextStubber;
            switch (action.mType) {
                case RETURN:
                    if (action.mNextValues != null) {
                        nextStubber = Mockito.doReturn(action.mValue, action.mNextValues);
                    } else {
                        nextStubber = Mockito.doReturn(action.mValue);
                    }
                    break;
                case THROW:
                    if (action.mThrowsList != null) {
                        nextStubber = Mockito.doThrow(action.mThrowsList);
                    } else if (action.mNextThrowClasses != null) {
                        nextStubber = Mockito.doThrow(action.mThrowClass, action.mNextThrowClasses);
                    } else {
                        nextStubber = Mockito.doThrow(action.mThrowClass);
                    }
                    break;
                case ANSWER:
                    nextStubber = Mockito.doAnswer(action.mAnswer);
                    break;
                case NOTHING:
                    nextStubber = Mockito.doNothing();
                    break;
                case CALL_REAL_METHOD:
                    nextStubber = Mockito.doCallRealMethod();
                    break;
                default:
                    throw new IllegalStateException();
            }
            if (stubber == null) {
                stubber = nextStubber;
            } else {
                // Chain actions
                switch (action.mType) {
                    case RETURN:
                        if (action.mNextValues != null) {
                            stubber = stubber.doReturn(action.mValue, action.mNextValues);
                        } else {
                            stubber = stubber.doReturn(action.mValue);
                        }
                        break;
                    case THROW:
                        if (action.mThrowsList != null) {
                            stubber = stubber.doThrow(action.mThrowsList);
                        } else if (action.mNextThrowClasses != null) {
                            stubber = stubber.doThrow(action.mThrowClass, action.mNextThrowClasses);
                        } else {
                            stubber = stubber.doThrow(action.mThrowClass);
                        }
                        break;
                    case ANSWER:
                        stubber = stubber.doAnswer(action.mAnswer);
                        break;
                    case NOTHING:
                        stubber = stubber.doNothing();
                        break;
                    case CALL_REAL_METHOD:
                        stubber = stubber.doCallRealMethod();
                        break;
                }
            }
        }
        return stubber.when(mock);
    }

    public <T> void when(MockedMethod<T> method) {
        StaticMockitoSession session = ExtendedMockito.getSession();
        if (session == null) {
            throw new IllegalStateException("No active StaticMockitoSession");
        }
        Collection<MockedStatic<?>> mocks = session.getStaticMocks();
        for (MockedStatic<?> ms : mocks) {
            OngoingStubbing<T> ongoing = ms.when(method::get);
            applyActions(ongoing);
            session.addStubbing(new StaticMockitoSession.StaticStubbing(method, this));
            return;
        }
        throw new IllegalArgumentException("No static mock found for this call");
    }

    <T> void applyActions(OngoingStubbing<T> ongoing) {
        for (Action action : mActions) {
            switch (action.mType) {
                case RETURN:
                    if (action.mNextValues != null) {
                        ongoing = ongoing.thenReturn((T) action.mValue, (T[]) action.mNextValues);
                    } else {
                        ongoing = ongoing.thenReturn((T) action.mValue);
                    }
                    break;
                case THROW:
                    if (action.mThrowsList != null) {
                        ongoing = ongoing.thenThrow(action.mThrowsList);
                    } else if (action.mNextThrowClasses != null) {
                        ongoing = ongoing.thenThrow(action.mThrowClass, action.mNextThrowClasses);
                    } else {
                        ongoing = ongoing.thenThrow(action.mThrowClass);
                    }
                    break;
                case ANSWER:
                    ongoing = ongoing.thenAnswer((Answer<T>) action.mAnswer);
                    break;
                case NOTHING:
                    ongoing = ongoing.thenAnswer(invocation -> null);
                    break;
                case CALL_REAL_METHOD:
                    ongoing = ongoing.thenCallRealMethod();
                    break;
            }
        }
    }

    public void when(MockedVoidMethod method) {
        StaticMockitoSession session = ExtendedMockito.getSession();
        if (session == null) {
            throw new IllegalStateException("No active StaticMockitoSession");
        }
        Collection<MockedStatic<?>> mocks = session.getStaticMocks();
        for (MockedStatic<?> ms : mocks) {
            OngoingStubbing<Void> ongoing = ms.when(method::run);
            applyActions(ongoing);
            session.addStubbing(new StaticMockitoSession.StaticStubbing(method, this));
            return;
        }
        throw new IllegalArgumentException("No static mock found for this call");
    }

    @Override
    public StaticCapableStubber doThrow(Throwable... toBeThrown) {
        mActions.add(new Action(ActionType.THROW, null, null, toBeThrown, null, null, null));
        return this;
    }

    @Override
    public StaticCapableStubber doThrow(Class<? extends Throwable> toBeThrown) {
        mActions.add(new Action(ActionType.THROW, null, null, null, toBeThrown, null, null));
        return this;
    }

    @Override
    @SafeVarargs
    public final StaticCapableStubber doThrow(Class<? extends Throwable> toBeThrown,
            Class<? extends Throwable>... nextToBeThrown) {
        mActions.add(new Action(ActionType.THROW, null, null, null, toBeThrown,
                nextToBeThrown, null));
        return this;
    }

    @Override
    public StaticCapableStubber doAnswer(Answer answer) {
        mActions.add(new Action(ActionType.ANSWER, null, null, null, null, null, answer));
        return this;
    }

    @Override
    public StaticCapableStubber doNothing() {
        mActions.add(new Action(ActionType.NOTHING, null, null, null, null, null, null));
        return this;
    }

    @Override
    public StaticCapableStubber doReturn(Object toBeReturned) {
        mActions.add(new Action(ActionType.RETURN, toBeReturned, null, null, null, null, null));
        return this;
    }

    @Override
    public StaticCapableStubber doReturn(Object toBeReturned, Object... nextToBeReturned) {
        mActions.add(new Action(ActionType.RETURN, toBeReturned, nextToBeReturned, null, null,
                null, null));
        return this;
    }

    @Override
    public StaticCapableStubber doCallRealMethod() {
        mActions.add(new Action(ActionType.CALL_REAL_METHOD, null, null, null, null, null, null));
        return this;
    }
}
