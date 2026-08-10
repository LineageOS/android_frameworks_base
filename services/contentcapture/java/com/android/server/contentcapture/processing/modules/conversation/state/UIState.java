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

package com.android.server.contentcapture.processing.modules.conversation.state;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.view.autofill.AutofillId;

import com.android.server.contentcapture.processing.modules.conversation.data.MessageState;

import java.util.Objects;

/**
 * A mutable data class holding UI-level information, such as input box state, message states, and
 * keyboard status.
 */
public final class UIState {
    @Nullable private AutofillId mInputBoxAutofillId = null;
    @Nullable private String mInputBoxText = null;
    @NonNull private MessageState mZeroState = MessageState.EMPTY;

    private boolean mKeyBoardState = false;
    @Nullable private String mTaskLocusId = null;

    @NonNull private MessageState mMessageState = MessageState.EMPTY;
    @NonNull private MessageState mLatestMessageState = MessageState.EMPTY;

    UIState() {}

    /** Returns the baseline zero state for messages. */
    @NonNull
    public MessageState getZeroState() {
        return mZeroState;
    }

    /** Sets the baseline zero state for messages. */
    public void setZeroState(@Nullable MessageState zeroState) {
        this.mZeroState = zeroState != null ? zeroState : MessageState.EMPTY;
    }

    /** Returns the AutofillId of the current input box, or null if unset. */
    @Nullable
    public AutofillId getInputBoxAutofillId() {
        return mInputBoxAutofillId;
    }

    /** Sets the AutofillId of the current input box. */
    public void setInputBoxAutofillId(@Nullable AutofillId inputBoxAutofillId) {
        this.mInputBoxAutofillId = inputBoxAutofillId;
    }

    /** Returns the current text in the input box, or null if unset. */
    @Nullable
    public String getInputBoxText() {
        return mInputBoxText;
    }

    /** Sets the current text in the input box. */
    public void setInputBoxText(@Nullable String inputBoxText) {
        this.mInputBoxText = inputBoxText;
    }

    /** Returns whether the soft keyboard is currently visible. */
    public boolean getKeyBoardState() {
        return mKeyBoardState;
    }

    /** Sets whether the soft keyboard is currently visible. */
    public void setKeyBoardState(boolean keyBoardState) {
        this.mKeyBoardState = keyBoardState;
    }

    /** Returns the task locus ID associated with the current session, or null if unset. */
    @Nullable
    public String getTaskLocusId() {
        return mTaskLocusId;
    }

    /** Sets the task locus ID associated with the current session. */
    public void setTaskLocusId(@Nullable String locusId) {
        this.mTaskLocusId = locusId;
    }

    /** Returns the processed message state. */
    @NonNull
    public MessageState getMessageState() {
        return mMessageState;
    }

    /** Sets the processed message state. */
    public void setMessageState(@Nullable MessageState messageState) {
        this.mMessageState = messageState != null ? messageState : MessageState.EMPTY;
    }

    /** Returns the most recently captured message state. */
    @NonNull
    public MessageState getLatestMessageState() {
        return mLatestMessageState;
    }

    /** Sets the most recently captured message state. */
    public void setLatestMessageState(@Nullable MessageState latestMessageState) {
        this.mLatestMessageState =
                latestMessageState != null ? latestMessageState : MessageState.EMPTY;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof UIState)) {
            return false;
        }
        UIState uiState = (UIState) o;

        return mKeyBoardState == uiState.mKeyBoardState
                && Objects.equals(mInputBoxAutofillId, uiState.mInputBoxAutofillId)
                && Objects.equals(mInputBoxText, uiState.mInputBoxText)
                && Objects.equals(mZeroState, uiState.mZeroState)
                && Objects.equals(mTaskLocusId, uiState.mTaskLocusId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mInputBoxAutofillId, mInputBoxText, mZeroState, mKeyBoardState, mTaskLocusId);
    }

    @Override
    public String toString() {
        return "UIState{"
                + "mInputBoxAutofillId="
                + mInputBoxAutofillId
                + ", mZeroState="
                + mZeroState
                + ", mMessageState="
                + mMessageState
                + ", mLatestMessageState="
                + mLatestMessageState
                + ", mKeyBoardState="
                + mKeyBoardState
                + ", mTaskLocusId='"
                + mTaskLocusId
                + '\''
                + '}';
    }
}
