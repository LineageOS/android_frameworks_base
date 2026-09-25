/**
 * Copyright (c) 2025, The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.personalcontext;

import android.content.ComponentName;
import android.os.Bundle;
import android.os.ParcelUuid;
import android.app.personalcontext.IUnderstanderCallback;
import android.app.personalcontext.PersonalContextManagerMetadata;
import android.app.personalcontext.RenderToken;
import android.app.personalcontext.Token;
// TODO(b/542792380): Remove service dependency on InsightSurfaceClientInfo.
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.app.personalcontext.hint.PublishedContextHintWrapper;
import android.app.personalcontext.hint.ContextHintWrapper;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.app.personalcontext.insight.PublishedContextInsightWrapper;
import android.app.personalcontext.insight.interaction.InsightEvent;
import android.view.autofill.AutofillId;

/**
 * {@link IPersonalContextManager} is the internal interface for accessing the
 * PersonalContextManagerService. Public usage should go through PersonalContextManager.
 * @hide
 */
interface IPersonalContextManager {
    @EnforcePermission("PERSONAL_CONTEXT_PUBLISH_HINTS")
    oneway void publishTriggeringHint(
            in PersonalContextManagerMetadata metadata,
            in List<ContextHintWrapper> hints,
            in List<RenderToken> renderTokens,
            in List<ContextHintWrapper> attributionHints);

    @EnforcePermission("PERSONAL_CONTEXT_PUBLISH_HINTS")
    oneway void publishRemoteAutofillHint(
            in PersonalContextManagerMetadata metadata,
            in ContextHintWrapper hint,
            in AutofillId autofillId,
            in IBinder activityToken,
            in int taskId);

    @EnforcePermission("PERSONAL_CONTEXT_PUBLISH_INSIGHTS")
    oneway void publishInsight(
            in PersonalContextManagerMetadata metadata,
            in List<ContextInsightWrapper> insights,
            in ParcelUuid componentId);

    PublishedContextHintWrapper signHint(
            in PersonalContextManagerMetadata metadata,
            in ContextHintWrapper hint,
            in List<ContextHintWrapper> attributionHints);

    @EnforcePermission("PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE")
    oneway void registerInsightSurfaceClient(
            in PersonalContextManagerMetadata metadata,
            in InsightSurfaceClientInfo clientInfo);

    oneway void unregisterInsightSurfaceClient(
            in PersonalContextManagerMetadata metadata,
            in ParcelUuid id);

    Token mintToken();

    @EnforcePermission("PERSONAL_CONTEXT_PUBLISH_HINTS")
    oneway void publishInsightSurfaceHints(
            in PersonalContextManagerMetadata metadata,
            in List<ContextHintWrapper> hints,
            in InsightSurfaceClientInfo clientInfo);

    oneway void showAttribution(
            in PersonalContextManagerMetadata metadata,
            in ContextInsightWrapper insight);

    oneway void reportEvent(
            in PersonalContextManagerMetadata metadata,
            in ContextInsightWrapper parentInsight,
            in InsightEvent event);

    boolean isPersonalContextModeEnabled(
            in PersonalContextManagerMetadata metadata,
            in String packageName);

    // Avoiding oneway so that get and set have a consistent ordering.
    @EnforcePermission("CHANGE_PERSONAL_CONTEXT_MODE")
    void setPersonalContextModeEnabled(
            in PersonalContextManagerMetadata metadata,
            in String packageName,
            boolean enabled);

    // Used to enable/disable the entire service.
    @EnforcePermission("PERSONAL_CONTEXT_WRITE_SETTINGS")
    void setEnabled(
            in PersonalContextManagerMetadata metadata,
            boolean enabled);

    @RequiresNoPermission
    boolean isEnabled(in PersonalContextManagerMetadata metadata);

    oneway void updateEmbeddedClientInfo(
            in PersonalContextManagerMetadata metadata,
            in InsightSurfaceClientInfo oldClientInfo,
            in InsightSurfaceClientInfo newClientInfo);

    @EnforcePermission("CHANGE_PERSONAL_CONTEXT_OPERATING_MODE")
    oneway void setOperatingMode(
            in PersonalContextManagerMetadata metadata,
            int mode);

    @EnforcePermission("PERSONAL_CONTEXT_WRITE_SETTINGS")
    void setUnderstanderEnabled(
            in PersonalContextManagerMetadata metadata,
            in ComponentName componentName,
            int understanderType,
            boolean enabled);

    int getPersonalContextModeEnabledDefault(in PersonalContextManagerMetadata metadata);

    @EnforcePermission("PERSONAL_CONTEXT_WRITE_SETTINGS")
    void setPersonalContextModeEnabledDefault(
            in PersonalContextManagerMetadata metadata,
            int value);

    @EnforcePermission("PERSONAL_CONTEXT_WRITE_SETTINGS")
    void requestUnderstanderEnabled(
            in PersonalContextManagerMetadata metadata,
            in ComponentName componentName,
            int understanderType);

    @RequiresNoPermission
    List<ComponentName> getEnabledUnderstanders(in PersonalContextManagerMetadata metadata);

    @RequiresNoPermission
    void registerUnderstanderCallback(
            in PersonalContextManagerMetadata metadata,
            in IUnderstanderCallback callback);

    @RequiresNoPermission
    void unregisterUnderstanderCallback(
            in PersonalContextManagerMetadata metadata,
            in IUnderstanderCallback callback);

    @RequiresNoPermission
    boolean isUnderstanderComponentAllowed(
            in PersonalContextManagerMetadata metadata,
            in ComponentName componentName,
            int understanderType);
}
