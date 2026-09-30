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

package android.app.personalcontext.insight;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.app.Flags;
import android.compat.annotation.UnsupportedAppUsage;
import android.os.Bundle;
import android.os.Parcel;

import java.util.Objects;

/**
 * An insight that provides information for Screen Whisper autofills. If the child insight is a
 * {@link DisplayInsight}, then the value will be inserted as an autofill on tap. If the child
 * insight is an {@link ActionableInsight}, then the action will be triggered on tap. If the child
 * insight is a {@link PromptInsight}, then the understander will be asked to disambiguate the
 * insight into either a {@link DisplayInsight} or {@link ActionableInsight} on tap.
 *
 * <p>Branding assets configured on this insight (via {@link Builder#setBranding(InsightBranding)})
 * define the visual styling for the Screen Whisper. Specifically, an icon with
 * {@link InsightBranding#ICON_TYPE_BACKGROUND} is used as the background drawable for the Screen
 * Whisper UI. Branding assets on child insights are not used for Screen Whisper styling.
 *
 * @see android.service.personalcontext.PersonalContextManager for a description of the personal
 * context service and the role that insights play in it.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_STATUS_BAR_AGENT_ICON)
public final class ScreenWhisperAutofillInsight extends ContextInsight {
    private static final String KEY_INSIGHT = "insight";

    private final ContextInsight mChildInsight;

    /**
     * Internal constructor only for use by {@link ContextInsight#createInsightFromBundle(Bundle)}
     * and {@link Builder}.
     */
    ScreenWhisperAutofillInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull Bundle b) {
        this(
                baseParams,
                b.getParcelable(KEY_INSIGHT, ContextInsightWrapper.class).getContextInsight());
    }

    @Hide
    ScreenWhisperAutofillInsight(
            @NonNull ConstructorParams baseParams, @NonNull ContextInsight childInsight) {
        super(baseParams);
        mChildInsight = childInsight;
    }

    /** Internal constructor only for use by {@link ContextInsight#readFromParcel}. */
    ScreenWhisperAutofillInsight(
            @NonNull ConstructorParams baseParams,
            @NonNull Parcel src) {
        this(baseParams, ContextInsight.readFromParcel(src));
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags, boolean includeHints) {
        mChildInsight.writeToParcel(dest, flags, includeHints);
    }

    @Override
    @InsightType
    int getInsightType() {
        return INSIGHT_TYPE_SCREEN_WHISPER_AUTOFILL;
    }

    /** Returns the child insight. */
    @NonNull
    @UnsupportedAppUsage
    public ContextInsight getChildInsight() {
        return mChildInsight;
    }

    @Override
    @NonNull
    Bundle toBundleImpl(boolean includeHints) {
        final Bundle result = new Bundle();
        result.putParcelable(KEY_INSIGHT, new ContextInsightWrapper(mChildInsight));
        return result;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ScreenWhisperAutofillInsight that)) return false;
        if (!super.equals(o)) return false;
        return mChildInsight.equals(that.mChildInsight);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), mChildInsight);
    }

    /** Builder for {@link ScreenWhisperAutofillInsight}. */
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private final ContextInsight mChildInsight;

        /**
         * Creates a builder for {@link ScreenWhisperAutofillInsight} with an
         * {@link ActionableInsight} child.
         */
        @UnsupportedAppUsage
        public Builder(@NonNull ActionableInsight actionableInsight) {
            mChildInsight = requireNonNull(actionableInsight);
        }

        /**
         * Creates a builder for {@link ScreenWhisperAutofillInsight} with an
         * {@link DisplayInsight} child.
         */
        @UnsupportedAppUsage
        public Builder(@NonNull DisplayInsight displayInsight) {
            mChildInsight = requireNonNull(displayInsight);
        }

        /**
         * Creates a builder for {@link ScreenWhisperAutofillInsight} with an
         * {@link PromptInsight} child.
         */
        @UnsupportedAppUsage
        public Builder(@NonNull PromptInsight promptInsight) {
            mChildInsight = requireNonNull(promptInsight);
        }

        /**
         * Sets branding to show the source of this insight.
         *
         * <p>An icon with {@link InsightBranding#ICON_TYPE_BACKGROUND} sets the background
         * drawable for the Screen Whisper UI.
         */
        @NonNull
        @UnsupportedAppUsage
        public Builder setBranding(@NonNull InsightBranding branding) {
            mBaseBuilder.setBranding(branding);
            return this;
        }

        /** Create and return a new {@link ScreenWhisperAutofillInsight}. */
        @NonNull
        @UnsupportedAppUsage
        public ScreenWhisperAutofillInsight build() {
            return new ScreenWhisperAutofillInsight(mBaseBuilder.build(), mChildInsight);
        }
    }
}
