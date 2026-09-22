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

package android.service.personalcontext.understander;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.personalcontext.hint.ContextHint;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;

import androidx.annotation.NonNull;

import java.util.Set;

/** Request data for {@link ContextUnderstanderService#onUnderstand}. */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class UnderstandRequest {
    private final Set<ContextHint> mHints;
    private final int mDestinations;
    private final String mSessionId;

    @Hide
    public UnderstandRequest(
            @NonNull Set<ContextHint> hints,
            @PersonalContextManager.Destination int destinations,
            @Nullable String sessionId) {
        mHints = hints;
        mDestinations = destinations;
        mSessionId = sessionId;
    }

    /** Gets hints that can be used to generate an insight. */
    @NonNull
    public Set<ContextHint> getHints() {
        return mHints;
    }

    /**
     * Gets the set of destinations that insights can be delivered to.
     *
     * @return a flag set composed of {@link PersonalContextManager.Destination} flags.
     */
    public @PersonalContextManager.Destination int getDestinations() {
        return mDestinations;
    }

    /**
     * Gets the active egress validation session ID.
     *
     * <p>This value can be set as the session ID for an {@link
     * android.app.privatecompute.AssistantQueryRequest.Query}.
     *
     * <p>This value will be {@code null} if egress functionality is not available.
     *
     * @see android.app.privatecompute.PccSandboxManager#egressData
     */
    @Nullable
    @FlaggedApi(Flags.FLAG_ENABLE_EGRESS_VALIDATION_FOR_UNDERSTANDER)
    public String getSessionId() {
        return mSessionId;
    }
}
