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

package com.android.server.privatecompute;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.AssistantQueryResponse;
import android.app.privatecompute.AuditLogDataEntry;
import android.os.PersistableBundle;
import android.service.personalcontext.hint.ContextHint;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Assistant Query specific egress event.
 */
final class AssistantQueryEgressEvent extends EgressEvent {

    private final AssistantQueryRequest mRequest;
    private final AssistantQueryResponse mResponse;
    private final List<ContextHint> mContextHints;

    /**
     * Constructs a new {@link AssistantQueryEgressEvent}.
     *
     * @param userId The Android user ID.
     * @param callingUid The UID of the calling app.
     * @param targetUid The UID of the target package.
     * @param packageName The package name of the client app.
     * @param request The assistant query request.
     * @param response The assistant query response (optional).
     * @param contextHints The list of hints associated with this query (optional).
     */
    AssistantQueryEgressEvent(
            @UserIdInt final int userId,
            final int callingUid,
            final int targetUid,
            @NonNull final String packageName,
            @NonNull final AssistantQueryRequest request,
            @Nullable final AssistantQueryResponse response,
            @Nullable final List<ContextHint> contextHints) {
        super(userId, callingUid, targetUid, packageName);
        mRequest = Objects.requireNonNull(request, "request must not be null");
        mResponse = response;
        mContextHints = contextHints;
    }

    /**
     * Returns the session ID extracted from the request.
     */
    @NonNull
    public String getSessionId() {
        return EgressValidationUtils.getSessionId(mRequest);
    }

    /**
     * Returns the {@link AssistantQueryRequest}.
     */
    @NonNull
    public AssistantQueryRequest getRequest() {
        return mRequest;
    }

    /**
     * Returns the {@link AssistantQueryResponse}, or {@code null} if this is a request-only event.
     */
    @Nullable
    public AssistantQueryResponse getResponse() {
        return mResponse;
    }

    /**
     * Returns the list of {@link ContextHint}s associated with this event, or {@code null} if none.
     */
    @Nullable
    public List<ContextHint> getContextHints() {
        return mContextHints;
    }

    @Override
    @AuditLogDataEntry.AuditFeature
    protected int getFeature() {
        return AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE;
    }

    @Override
    protected void writeFeatureToBundle(@NonNull final PersistableBundle bundle) {
        bundle.putString(AuditLogBundleKeys.SESSION_ID, getSessionId());
        bundle.putInt(AuditLogBundleKeys.USER_ID, getUserId());
        bundle.putInt(AuditLogBundleKeys.CALLING_UID, getCallingUid());
        bundle.putInt(AuditLogBundleKeys.DESTINATION_UID, getTargetUid());
        bundle.putInt(AuditLogBundleKeys.FEATURE, getFeature());
        bundle.putString(AuditLogBundleKeys.EGRESS_PACKAGE_NAME, getPackageName());

        // The request payload is always non-null (required to bind the event to the session).
        // Therefore, we determine whether this is a request or response audit event based
        // solely on the presence of the response payload.
        if (mResponse == null) {
            String queryStr =
                    mRequest.getQuery() != null
                            ? mRequest.getQuery().getQueryString()
                            : "";
            bundle.putString(AuditLogBundleKeys.QUERY, queryStr);
        } else {
            String responseStr =
                    mResponse.getQueryResponse() != null
                            ? mResponse.getQueryResponse()
                            : "";
            bundle.putString(AuditLogBundleKeys.RESPONSE, responseStr);
        }

        if (mContextHints != null) {
            String[] serializedHints =
                    EgressValidationUtils.serializeHintsToStrings(mContextHints);
            bundle.putStringArray(AuditLogBundleKeys.HINTS, serializedHints);

            String mostFrequentTrigger = getMostFrequentPublishingPackage();
            if (mostFrequentTrigger != null) {
                bundle.putString(AuditLogBundleKeys.TRIGGER, mostFrequentTrigger);
            }
        }
    }

    @Nullable
    private String getMostFrequentPublishingPackage() {
        if (mContextHints == null) {
            return null;
        }
        Map<String, Integer> packageCounts = new HashMap<>();
        String mostFrequentPublisher = null;
        int maxCount = 0;
        for (ContextHint hint : mContextHints) {
            String publishingPackage = hint.getPublishingPackage();
            if (publishingPackage != null) {
                int newCount = packageCounts.merge(publishingPackage, 1, Integer::sum);
                if (newCount > maxCount) {
                    maxCount = newCount;
                    mostFrequentPublisher = publishingPackage;
                }
            }
        }
        return mostFrequentPublisher;
    }
}
