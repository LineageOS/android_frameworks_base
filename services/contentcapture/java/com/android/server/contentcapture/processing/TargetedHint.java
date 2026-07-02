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
package com.android.server.contentcapture.processing;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.service.personalcontext.hint.ContextHint;
import java.util.EnumSet;

/** A final class to hold a ContextHint and its destination(s). */
public final class TargetedHint {
    public enum Destination {
        ACE,
        SYSTEM_UI_INTELLIGENCE
    }

    @NonNull private final ContextHint mHint;
    @NonNull private final EnumSet<Destination> mDestinations;
    @Nullable private final String mPackageName;

    public TargetedHint(@NonNull ContextHint hint, @NonNull Destination destination) {
        this(hint, EnumSet.of(destination), null);
    }

    public TargetedHint(@NonNull ContextHint hint, @NonNull EnumSet<Destination> destinations) {
        this(hint, destinations, null);
    }

    public TargetedHint(
            @NonNull ContextHint hint,
            @NonNull Destination destination,
            @Nullable String packageName) {
        this(hint, EnumSet.of(destination), packageName);
    }

    public TargetedHint(
            @NonNull ContextHint hint,
            @NonNull EnumSet<Destination> destinations,
            @Nullable String packageName) {
        mHint = hint;
        mDestinations = EnumSet.copyOf(destinations);
        mPackageName = packageName;
    }

    @NonNull
    public ContextHint getHint() {
        return mHint;
    }

    @Nullable
    public String getPackageName() {
        return mPackageName;
    }

    @NonNull
    public EnumSet<Destination> getDestinations() {
        return EnumSet.copyOf(mDestinations);
    }

    public boolean isTargetedForACE() {
        return mDestinations.contains(Destination.ACE);
    }

    public boolean isTargetedForSystemUIIntelligence() {
        return mDestinations.contains(Destination.SYSTEM_UI_INTELLIGENCE);
    }
}
