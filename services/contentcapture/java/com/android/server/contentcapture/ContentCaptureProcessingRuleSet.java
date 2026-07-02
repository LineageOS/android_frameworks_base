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

package com.android.server.contentcapture;

import android.annotation.NonNull;
import android.service.contentcapture.ContentCaptureProcessingRule;
import java.util.List;
import java.util.Objects;

/** Holds a set of processing rules attributed to a specific provider service. */
public final class ContentCaptureProcessingRuleSet {
    @NonNull private final String mPackageName;
    @NonNull private final List<ContentCaptureProcessingRule> mRules;

    /**
     * Constructs a valid rule set.
     *
     * @param packageName The package name of the provider supplying these rules.
     * @param rules The rules supplied by the provider.
     */
    public ContentCaptureProcessingRuleSet(
            @NonNull String packageName, @NonNull List<ContentCaptureProcessingRule> rules) {
        mPackageName = Objects.requireNonNull(packageName);
        mRules = List.copyOf(Objects.requireNonNull(rules));
    }

    @NonNull
    public String getPackageName() {
        return mPackageName;
    }

    @NonNull
    public List<ContentCaptureProcessingRule> getRules() {
        return mRules;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ContentCaptureProcessingRuleSet that = (ContentCaptureProcessingRuleSet) o;
        return Objects.equals(mPackageName, that.mPackageName)
                && Objects.equals(mRules, that.mRules);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, mRules);
    }

    @Override
    public String toString() {
        return "ContentCaptureProcessingRuleSet{"
                + "packageName='"
                + mPackageName
                + '\''
                + ", rules="
                + mRules
                + '}';
    }
}
