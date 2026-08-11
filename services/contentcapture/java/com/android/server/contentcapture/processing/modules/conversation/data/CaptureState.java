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

package com.android.server.contentcapture.processing.modules.conversation.data;

import android.annotation.Nullable;
import android.app.assist.ActivityId;
import android.content.ComponentName;
import android.os.IBinder;
import android.view.autofill.AutofillId;

import java.time.Instant;
import java.util.Objects;

/** Contains the state of the system during a capture event. This is an immutable value class. */
public final class CaptureState {

    private final ComponentName mComponentName;
    private final String mVcSessionId;
    @Nullable private final String mLocusId;
    @Nullable private final String mExitLocusId;
    @Nullable private final String mShortcutId;
    private final Instant mTimestamp;
    private final ActivityId mActivityId;
    private final boolean mIsGroupChat;
    private final boolean mNeedsRevision;
    @Nullable private final IBinder mWindowToken;
    @Nullable private final AutofillId mAutofillId;
    @Nullable private final String mInputBoxText;
    private final boolean mKeyboardShown;

    private CaptureState(Builder builder) {
        mComponentName = builder.mComponentName;
        mVcSessionId = builder.mVcSessionId;
        mLocusId = builder.mLocusId;
        mExitLocusId = builder.mExitLocusId;
        mShortcutId = builder.mShortcutId;
        mTimestamp = builder.mTimestamp;
        mActivityId = builder.mActivityId;
        mIsGroupChat = builder.mIsGroupChat;
        mNeedsRevision = builder.mNeedsRevision;
        mWindowToken = builder.mWindowToken;
        mAutofillId = builder.mAutofillId;
        mInputBoxText = builder.mInputBoxText;
        mKeyboardShown = builder.mKeyboardShown;
    }

    /**
     * Returns the component name of the activity containing the view update in the capture event.
     */
    public ComponentName componentName() {
        return mComponentName;
    }

    /** Returns the package of the app containing the view update in the capture event. */
    public String packageName() {
        return mComponentName.getPackageName();
    }

    /** Returns the content capture pipeline session id the capture state is captured in. */
    public String vcSessionId() {
        return mVcSessionId;
    }

    /** Returns an opaque id for the locus id associated with the session. */
    @Nullable
    public String locusId() {
        return mLocusId;
    }

    /** Returns an opaque id for the exit locus id associated with the package. */
    @Nullable
    public String exitLocusId() {
        return mExitLocusId;
    }

    /** Returns an opaque id for the shortcut id associated with the session. */
    @Nullable
    public String shortcutId() {
        return mShortcutId;
    }

    /** Returns the timestamp of the moment of the capture event. */
    public Instant timestamp() {
        return mTimestamp;
    }

    /** Returns the activity id of the moment of the capture event. */
    public ActivityId activityId() {
        return mActivityId;
    }

    /** Returns whether it is Group Chat of the moment of the capture event. */
    public boolean isGroupChat() {
        return mIsGroupChat;
    }

    /** Returns whether this App needs revision of the moment of the capture event. */
    public boolean needsRevision() {
        return mNeedsRevision;
    }

    /** Returns the WindowToken of the moment of the capture event. */
    @Nullable
    public IBinder windowToken() {
        return mWindowToken;
    }

    /** Returns the AutofillId which represents the input box in the chat app. */
    @Nullable
    public AutofillId autofillId() {
        return mAutofillId;
    }

    /**
     * Returns the text in the input box in the chat app.
     *
     * <p>This value may be null if input box text is not available or relevant for a given capture
     * event.
     */
    @Nullable
    public String inputBoxText() {
        return mInputBoxText;
    }

    /** Returns the derived keyboard status of the moment of the capture event. */
    public boolean keyboardShown() {
        return mKeyboardShown;
    }

    /** Creates a fully populated {@link CaptureState} */
    public static CaptureState create(
            ComponentName componentName,
            @Nullable String locusId,
            @Nullable String shortcutId,
            String vcSessionId,
            Instant timestamp,
            @Nullable ActivityId activityId) {
        return create(
                componentName,
                locusId,
                shortcutId,
                vcSessionId,
                timestamp,
                activityId,
                /* autofillId= */ null,
                /* inputBoxText= */ null);
    }

    /** Creates a fully populated {@link CaptureState} */
    public static CaptureState create(
            ComponentName componentName,
            @Nullable String locusId,
            @Nullable String shortcutId,
            String vcSessionId,
            Instant timestamp,
            @Nullable ActivityId activityId,
            @Nullable AutofillId autofillId,
            @Nullable String inputBoxText) {
        return new Builder()
                .setComponentName(componentName)
                .setLocusId(locusId)
                .setShortcutId(shortcutId)
                .setVcSessionId(vcSessionId)
                .setTimestamp(timestamp)
                .setActivityId(activityId)
                .setAutofillId(autofillId)
                .setInputBoxText(inputBoxText)
                .build();
    }

    /** Creates a fully populated {@link CaptureState} */
    public static CaptureState createState(
            ComponentName componentName,
            @Nullable String locusId,
            @Nullable String shortcutId,
            String vcSessionId,
            Instant timestamp,
            @Nullable ActivityId activityId,
            boolean isGroupChat,
            boolean needsRevision,
            @Nullable String exitLocusId,
            @Nullable IBinder windowToken,
            @Nullable AutofillId autofillId,
            @Nullable String inputBoxText,
            boolean keyboardShown) {
        return new Builder()
                .setComponentName(componentName)
                .setLocusId(locusId)
                .setShortcutId(shortcutId)
                .setVcSessionId(vcSessionId)
                .setTimestamp(timestamp)
                .setActivityId(activityId)
                .setIsGroupChat(isGroupChat)
                .setNeedsRevision(needsRevision)
                .setExitLocusId(exitLocusId)
                .setWindowToken(windowToken)
                .setAutofillId(autofillId)
                .setKeyboardShown(keyboardShown)
                .setInputBoxText(inputBoxText)
                .build();
    }

    /**
     * Creates a CaptureState from individual components.
     */
    public static CaptureState createFromComponents(
            ComponentName componentName,
            @Nullable String locusId,
            String vcSessionId,
            Instant timestamp,
            @Nullable ActivityId activityId,
            @Nullable IBinder windowToken,
            boolean needsRevision,
            boolean isGroupChat,
            @Nullable String exitLocusId) {
        return createFromComponents(
                componentName,
                locusId,
                vcSessionId,
                timestamp,
                activityId,
                windowToken,
                needsRevision,
                isGroupChat,
                exitLocusId,
                null,
                null,
                false);
    }

    /**
     * Creates a CaptureState from individual components.
     */
    public static CaptureState createFromComponents(
            ComponentName componentName,
            @Nullable String locusId,
            String vcSessionId,
            Instant timestamp,
            @Nullable ActivityId activityId,
            @Nullable IBinder windowToken,
            boolean needsRevision,
            boolean isGroupChat,
            @Nullable String exitLocusId,
            @Nullable AutofillId autofillId,
            @Nullable String inputBoxText,
            boolean keyboardShown) {
        return createState(
                componentName,
                locusId,
                null, // shortcutId
                vcSessionId,
                timestamp,
                activityId,
                isGroupChat,
                needsRevision,
                exitLocusId,
                windowToken,
                autofillId,
                inputBoxText,
                keyboardShown);
    }

    /** Returns a new {@link Builder} populated with values from this instance. */
    public Builder toBuilder() {
        return new Builder()
                .setComponentName(mComponentName)
                .setLocusId(mLocusId)
                .setShortcutId(mShortcutId)
                .setVcSessionId(mVcSessionId)
                .setTimestamp(mTimestamp)
                .setActivityId(mActivityId)
                .setIsGroupChat(mIsGroupChat)
                .setNeedsRevision(mNeedsRevision)
                .setExitLocusId(mExitLocusId)
                .setWindowToken(mWindowToken)
                .setAutofillId(mAutofillId)
                .setInputBoxText(mInputBoxText)
                .setKeyboardShown(mKeyboardShown);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        CaptureState that = (CaptureState) o;
        return mIsGroupChat == that.mIsGroupChat
                && mNeedsRevision == that.mNeedsRevision
                && mKeyboardShown == that.mKeyboardShown
                && mComponentName.equals(that.mComponentName)
                && mVcSessionId.equals(that.mVcSessionId)
                && Objects.equals(mLocusId, that.mLocusId)
                && Objects.equals(mExitLocusId, that.mExitLocusId)
                && Objects.equals(mShortcutId, that.mShortcutId)
                && mTimestamp.equals(that.mTimestamp)
                && Objects.equals(mActivityId, that.mActivityId)
                && Objects.equals(mWindowToken, that.mWindowToken)
                && Objects.equals(mAutofillId, that.mAutofillId)
                && Objects.equals(mInputBoxText, that.mInputBoxText);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mComponentName,
                mVcSessionId,
                mLocusId,
                mExitLocusId,
                mShortcutId,
                mTimestamp,
                mActivityId,
                mIsGroupChat,
                mNeedsRevision,
                mWindowToken,
                mAutofillId,
                mInputBoxText,
                mKeyboardShown);
    }

    @Override
    public String toString() {
        return "CaptureState{"
                + "mComponentName="
                + mComponentName
                + ", mVcSessionId='"
                + mVcSessionId
                + '\''
                + ", mLocusId='"
                + mLocusId
                + '\''
                + ", mExitLocusId='"
                + mExitLocusId
                + '\''
                + ", mShortcutId='"
                + mShortcutId
                + '\''
                + ", mTimestamp="
                + mTimestamp
                + ", mActivityId="
                + mActivityId
                + ", mIsGroupChat="
                + mIsGroupChat
                + ", mNeedsRevision="
                + mNeedsRevision
                + ", mWindowToken="
                + mWindowToken
                + ", mAutofillId="
                + mAutofillId
                + ", mKeyboardShown="
                + mKeyboardShown
                + '}';
    }

    /** Builder for creating new instances. */
    public static final class Builder {
        private ComponentName mComponentName;
        private String mVcSessionId;
        @Nullable private String mLocusId;
        @Nullable private String mExitLocusId;
        @Nullable private String mShortcutId;
        private Instant mTimestamp;
        private ActivityId mActivityId;
        private boolean mIsGroupChat = false;
        private boolean mNeedsRevision = false;
        @Nullable private IBinder mWindowToken;
        @Nullable private AutofillId mAutofillId;
        @Nullable private String mInputBoxText;
        private boolean mKeyboardShown = false;

        /** Sets component name. */
        public Builder setComponentName(ComponentName componentName) {
            this.mComponentName = Objects.requireNonNull(componentName);
            return this;
        }

        /** Sets VC session ID. */
        public Builder setVcSessionId(String vcSessionId) {
            this.mVcSessionId = Objects.requireNonNull(vcSessionId);
            return this;
        }

        /** Sets locus ID. */
        public Builder setLocusId(@Nullable String locusId) {
            this.mLocusId = locusId;
            return this;
        }

        /** Sets exit locus ID. */
        public Builder setExitLocusId(@Nullable String exitLocusId) {
            this.mExitLocusId = exitLocusId;
            return this;
        }

        /** Sets shortcut ID. */
        public Builder setShortcutId(@Nullable String shortcutId) {
            this.mShortcutId = shortcutId;
            return this;
        }

        /** Sets timestamp. */
        public Builder setTimestamp(Instant timestamp) {
            this.mTimestamp = Objects.requireNonNull(timestamp);
            return this;
        }

        /** Sets activity ID. */
        public Builder setActivityId(@Nullable ActivityId activityId) {
            this.mActivityId = activityId;
            return this;
        }

        /** Sets whether this is a group chat. */
        public Builder setIsGroupChat(boolean isGroupChat) {
            this.mIsGroupChat = isGroupChat;
            return this;
        }

        /** Sets whether revision is needed. */
        public Builder setNeedsRevision(boolean needsRevision) {
            this.mNeedsRevision = needsRevision;
            return this;
        }

        /** Sets window token. */
        public Builder setWindowToken(@Nullable IBinder windowToken) {
            this.mWindowToken = windowToken;
            return this;
        }

        /** Sets autofill ID. */
        public Builder setAutofillId(@Nullable AutofillId autofillId) {
            this.mAutofillId = autofillId;
            return this;
        }

        /** Sets input box text. */
        public Builder setInputBoxText(@Nullable String inputBoxText) {
            this.mInputBoxText = inputBoxText;
            return this;
        }

        /** Sets whether keyboard is shown. */
        public Builder setKeyboardShown(boolean keyboardShown) {
            this.mKeyboardShown = keyboardShown;
            return this;
        }

        /** Builds the CaptureState instance. */
        public CaptureState build() {
            Objects.requireNonNull(mComponentName, "ComponentName is required");
            Objects.requireNonNull(mVcSessionId, "VcSessionId is required");
            Objects.requireNonNull(mTimestamp, "Timestamp is required");

            CaptureState ct = new CaptureState(this);
            return ct;
        }
    }
}
