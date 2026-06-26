/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.accessibility.magnification;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.view.MotionEvent;

import com.android.internal.annotations.VisibleForTesting;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * A data structure to store the parameters of
 * {@link com.android.server.accessibility.EventStreamTransformation#onMotionEvent(MotionEvent, MotionEvent, int)}.
 */
final class MotionEventInfo {
    private static final Object sPoolLock = new Object();
    private static final int MAX_POOL_SIZE = 10;
    private static MotionEventInfo sPool;
    private static int sPoolSize;

    private MotionEventInfo mNext;
    private MotionEvent mEvent;
    private MotionEvent mRawEvent;
    private int mPolicyFlags;
    private boolean mInPool;

    /**
     * Obtains a pooled MotionEventInfo instance, or creates a new one if the pool is empty.
     */
    static MotionEventInfo obtain(MotionEvent event, MotionEvent rawEvent, int policyFlags) {
        synchronized (sPoolLock) {
            if (sPool != null) {
                sPoolSize--;
                MotionEventInfo info = sPool;
                sPool = info.mNext;
                info.mNext = null;
                info.mInPool = false;
                info.initialize(event, rawEvent, policyFlags);
                return info;
            }
        }
        return new MotionEventInfo(event, rawEvent, policyFlags);
    }

    private MotionEventInfo(MotionEvent event, MotionEvent rawEvent, int policyFlags) {
        initialize(event, rawEvent, policyFlags);
    }

    private void initialize(MotionEvent event, MotionEvent rawEvent, int policyFlags) {
        mEvent = MotionEvent.obtain(event);
        mRawEvent = MotionEvent.obtain(rawEvent);
        mPolicyFlags = policyFlags;
    }

    private void clear() {
        mEvent = recycleAndNullify(mEvent);
        mRawEvent = recycleAndNullify(mRawEvent);
        mPolicyFlags = 0;
    }

    private static MotionEvent recycleAndNullify(@Nullable MotionEvent event) {
        if (event != null) {
            event.recycle();
        }
        return null;
    }

    void recycle() {
        synchronized (sPoolLock) {
            if (mInPool) {
                throw new IllegalStateException("MotionEventInfo already recycled!");
            }
            clear();
            if (sPoolSize < MAX_POOL_SIZE) {
                sPoolSize++;
                mNext = sPool;
                sPool = this;
                mInPool = true;
            }
        }
    }

    @Override
    public String toString() {
        if (mEvent == null) {
            return "empty";
        }
        return MotionEvent.actionToString(mEvent.getAction()).replace("ACTION_", "");
    }

    /**
     * Consumes each {@link MotionEventInfo} in the specified event chain using the provided
     * consumer.
     * This method safely copies the next pointer before invoking the consumer, allowing the
     * consumer to safely recycle the object.
     *
     * @param head The head of the event chain, which may be {@code null}.
     * @param consumer The consumer to process each event info, which must not be {@code null}.
     */
    public static void consume(@Nullable MotionEventInfo head,
            @NonNull Consumer<MotionEventInfo> consumer) {
        MotionEventInfo ptr = head;
        while (ptr != null) {
            MotionEventInfo info = ptr;
            ptr = info.mNext;
            consumer.accept(info);
        }
    }

    /**
     * Clears and recycles all {@link MotionEventInfo} objects in the specified event chain.
     *
     * @param head The head of the event chain to clear, which may be {@code null}.
     */
    public static void clear(@Nullable MotionEventInfo head) {
        consume(head, MotionEventInfo::recycle);
    }

    public MotionEvent getEvent() {
        return mEvent;
    }

    public MotionEvent getRawEvent() {
        return mRawEvent;
    }

    public int getPolicyFlags() {
        return mPolicyFlags;
    }

    @VisibleForTesting
    @Nullable
    MotionEventInfo getNext() {
        return mNext;
    }

    /**
     * Appends a new {@link MotionEventInfo} to the end of the specified event chain,
     * or creates a new chain head if the specified chain is {@code null}.
     *
     * @param head The head of the existing event chain, which may be {@code null}.
     * @param info The new event info to append to the chain, which must not be {@code null}.
     * @return The head of the updated chain. If the input {@code head} was {@code null},
     *         the appended {@code info} itself is returned as the new head of the chain.
     */
    public static MotionEventInfo appendOrCreate(@Nullable MotionEventInfo head,
            @NonNull MotionEventInfo info) {
        if (head == null) {
            return info;
        }
        MotionEventInfo tail = head;
        while (tail.mNext != null) {
            tail = tail.mNext;
        }
        tail.mNext = info;
        return head;
    }

    public static int countOf(MotionEventInfo info, int eventType) {
        if (info == null) return 0;
        return (info.mEvent.getAction() == eventType ? 1 : 0)
                + countOf(info.mNext, eventType);
    }

    public static List<Long> intervalsOf(MotionEventInfo info, int eventType) {
        List<Long> intervals = new ArrayList<>();
        MotionEventInfo current = info;
        MotionEventInfo previous = null;

        while (current != null) {
            if (current.mEvent.getAction() == eventType) {
                if (previous != null) {
                    intervals.add(current.mEvent.getDownTime() - previous.mEvent.getDownTime());
                }
                previous = current;
            }
            current = current.mNext;
        }
        return intervals;
    }

    /**
     * Dumps the actions in the given event queue into a string.
     */
    public static String dumpToString(@Nullable MotionEventInfo head) {
        return head == null
                ? ""
                : head + " " + MotionEventInfo.dumpToString(head.mNext);
    }
}
