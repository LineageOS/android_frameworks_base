/*
 * Copyright 2026 The Android Open Source Project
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
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.service.personalcontext.Flags;

import java.util.Objects;

/**
 * A response containing the result of a prompt interaction.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class PromptResponse {

    private final PromptRequest mPromptRequest;
    @Nullable private final ContextInsight mContextInsight;

    /**
     * Creates a new {@link PromptResponse}.
     *
     * @param promptRequest the associated prompt request
     * @param contextInsight the resulting context insight, or {@code null} if the user cancelled
     *                       the prompt
     */
    public PromptResponse(
            @NonNull PromptRequest promptRequest,
            @Nullable ContextInsight contextInsight) {
        mPromptRequest = requireNonNull(promptRequest);
        mContextInsight = contextInsight;
    }

    /**
     * Returns the {@link PromptRequest} associated with this response.
     */
    @NonNull
    public PromptRequest getPromptRequest() {
        return mPromptRequest;
    }

    /**
     * Returns the {@link ContextInsight} associated with this response. A {@code null} return
     * indicates the user has cancelled the prompt.
     */
    @Nullable
    public ContextInsight getContextInsight() {
        return mContextInsight;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PromptResponse that)) return false;
        return Objects.equals(mPromptRequest, that.mPromptRequest)
                && Objects.equals(mContextInsight, that.mContextInsight);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPromptRequest, mContextInsight);
    }

    @Override
    public String toString() {
        return "PromptResponse{"
                + "mPromptRequest=" + mPromptRequest
                + ", mContextInsight=" + mContextInsight
                + '}';
    }
}
