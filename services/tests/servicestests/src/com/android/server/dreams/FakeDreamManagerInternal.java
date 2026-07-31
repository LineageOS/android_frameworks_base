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

package com.android.server.dreams;

import android.app.DreamManager;
import android.service.dreams.DreamManagerInternal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Fake implementation of {@link DreamManagerInternal} for testing.
 */
public class FakeDreamManagerInternal extends DreamManagerInternal {
    private boolean mCanStartDreaming = true;
    private boolean mIsDreaming = false;
    private final List<Integer> mDreamStartReasons = new ArrayList<>();

    @Override
    public void startDream(boolean doze, @DreamManager.DreamStartReason int reason) {
        mIsDreaming = true;
        mDreamStartReasons.add(reason);
    }

    @Override
    public void stopDream(boolean immediate, @DreamManager.DreamStopReason int reason) {
        mIsDreaming = false;
    }

    @Override
    public boolean isDreaming() {
        return mIsDreaming;
    }

    @Override
    public void requestDream(@DreamManager.DreamStartReason int reason) {
        mIsDreaming = true;
        mDreamStartReasons.add(reason);
    }

    @Override
    public boolean canStartDreaming(boolean isScreenOn) {
        return mCanStartDreaming;
    }

    @Override
    public boolean dreamConditionActive() {
        return true;
    }

    @Override
    public void registerDreamManagerStateListener(DreamManagerStateListener listener) {}

    @Override
    public void unregisterDreamManagerStateListener(DreamManagerStateListener listener) {}

    @Override
    public void registerDreamManagerPolicyListener(DreamManagerPolicyListener listener) {}

    @Override
    public void unregisterDreamManagerPolicyListener(DreamManagerPolicyListener listener) {}

    public void setCanStartDreaming(boolean canStartDreaming) {
        mCanStartDreaming = canStartDreaming;
    }

    public void setIsDreaming(boolean isDreaming) {
        mIsDreaming = isDreaming;
    }

    public List<Integer> getDreamStartReasons() {
        return Collections.unmodifiableList(new ArrayList<>(mDreamStartReasons));
    }
}

