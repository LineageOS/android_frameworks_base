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

package com.android.server.personalcontext;

import android.Manifest;
import android.annotation.EnforcePermission;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.app.personalcontext.IPersonalContextManager;
import android.app.personalcontext.PersonalContextManager;
import android.app.personalcontext.PersonalContextManagerMetadata;
import android.app.personalcontext.RenderToken;
import android.app.personalcontext.Token;
import android.app.personalcontext.hint.ContextHintWrapper;
import android.app.personalcontext.hint.PublishedContextHintWrapper;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.app.personalcontext.insight.interaction.InsightEvent;
import android.content.ComponentName;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.PermissionEnforcer;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.insight.InsightConversionUtils;
import android.view.autofill.AutofillId;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.server.personalcontext.PersonalContextManagerService.BinderProxy;
import com.android.server.personalcontext.PersonalContextManagerService.ServiceInvocation;

import java.io.FileDescriptor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class AppBinderService extends IPersonalContextManager.Stub {
    private final BinderProxy mProxy;

    @VisibleForTesting
    AppBinderService(BinderProxy proxy, PermissionEnforcer permissionEnforcer) {
        super(permissionEnforcer);
        mProxy = proxy;
    }

    private android.service.personalcontext.PersonalContextManagerMetadata mapMetadata(
            PersonalContextManagerMetadata metadata) {
        Objects.requireNonNull(metadata, "metadata must not be null");
        return new android.service.personalcontext.PersonalContextManagerMetadata(
                metadata.getUserId(), metadata.getPackageName());
    }

    private android.service.personalcontext.insight.interaction.InsightEvent mapEvent(
            InsightEvent event) {
        if (event == null) {
            return null;
        }
        return InsightConversionUtils.toService(event);
    }

    private List<android.service.personalcontext.insight.ContextInsightWrapper> mapInsights(
            List<ContextInsightWrapper> insights) {
        if (insights == null) {
            return null;
        }
        List<android.service.personalcontext.insight.ContextInsightWrapper> result =
                new ArrayList<>();
        for (ContextInsightWrapper insight : insights) {
            result.add(InsightConversionUtils.toService(insight));
        }
        return result;
    }

    private ServiceInvocation createInvocation(PersonalContextManagerMetadata metadata) {
        return new ServiceInvocation(mapMetadata(metadata), getCallingPid(), getCallingUid());
    }

    @PermissionManuallyEnforced
    @Override
    public boolean isPersonalContextModeEnabled(
            PersonalContextManagerMetadata metadata,
            String packageName) {
        return mProxy.isPersonalContextModeEnabled(
                createInvocation(metadata), packageName);
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.CHANGE_PERSONAL_CONTEXT_MODE)
    @Override
    public void setPersonalContextModeEnabled(
            PersonalContextManagerMetadata metadata,
            String packageName,
            boolean enabled) {
        mProxy.setPersonalContextModeEnabled(
                createInvocation(metadata), packageName, enabled,
                this::setPersonalContextModeEnabled_enforcePermission);
    }

    @RequiresNoPermission
    @Override
    public boolean isEnabled(PersonalContextManagerMetadata metadata) {
        return mProxy.isEnabled(createInvocation(metadata));
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
    @Override
    public void setEnabled(
            PersonalContextManagerMetadata metadata,
            boolean enabled) {
        mProxy.setEnabled(
                createInvocation(metadata), enabled, this::setEnabled_enforcePermission);
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
    @Override
    public void publishTriggeringHint(
            PersonalContextManagerMetadata metadata,
            List<ContextHintWrapper> hints,
            List<RenderToken> renderTokens,
            List<ContextHintWrapper> attributionHints) {
        mProxy.publishTriggeringHint(
                createInvocation(metadata), hints, renderTokens, attributionHints);
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
    @Override
    public void publishRemoteAutofillHint(
            PersonalContextManagerMetadata metadata,
            ContextHintWrapper hintWrapper,
            AutofillId autofillId,
            IBinder activityToken,
            int taskId) {
        mProxy.publishRemoteAutofillHint(
                createInvocation(metadata), hintWrapper, autofillId, activityToken, taskId);
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS)
    @Override
    public void publishInsight(
            PersonalContextManagerMetadata metadata,
            List<ContextInsightWrapper> insights,
            ParcelUuid componentId) {
        mProxy.publishInsight(
                createInvocation(metadata), mapInsights(insights), componentId);
    }

    @RequiresNoPermission
    @Override
    public PublishedContextHintWrapper signHint(
            PersonalContextManagerMetadata metadata,
            ContextHintWrapper hint,
            List<ContextHintWrapper> attributionHints) {
        return mProxy.signHint(
                createInvocation(metadata), hint, attributionHints);
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE)
    @Override
    public void registerInsightSurfaceClient(
            PersonalContextManagerMetadata metadata,
            InsightSurfaceClientInfo clientInfo) {
        mProxy.registerInsightSurfaceClient(
                createInvocation(metadata), clientInfo);
    }

    @PermissionManuallyEnforced
    @Override
    public Token mintToken() {
        return mProxy.mintToken();
    }

    @PermissionManuallyEnforced
    @Override
    public void unregisterInsightSurfaceClient(
            PersonalContextManagerMetadata metadata,
            ParcelUuid id) {
        mProxy.unregisterInsightSurfaceClient(
                createInvocation(metadata), id);
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)
    @Override
    public void publishInsightSurfaceHints(
            PersonalContextManagerMetadata metadata,
            List<ContextHintWrapper> hints,
            InsightSurfaceClientInfo clientInfo) {
        mProxy.publishInsightSurfaceHints(
                createInvocation(metadata), hints, clientInfo);
    }

    @PermissionManuallyEnforced
    @Override
    public void reportEvent(
            PersonalContextManagerMetadata metadata,
            ContextInsightWrapper parentInsight,
            InsightEvent event) {
        mProxy.reportEvent(
                createInvocation(metadata),
                parentInsight != null ? InsightConversionUtils.toService(parentInsight) : null,
                mapEvent(event));
    }

    @PermissionManuallyEnforced
    @Override
    public void showAttribution(
            PersonalContextManagerMetadata metadata,
            ContextInsightWrapper insight) {
        throw new UnsupportedOperationException();
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.CHANGE_PERSONAL_CONTEXT_OPERATING_MODE)
    @Override
    public void setOperatingMode(
            PersonalContextManagerMetadata metadata,
            int mode) {
        mProxy.setOperatingMode(
                createInvocation(metadata), mode, this::setOperatingMode_enforcePermission);
    }

    @PermissionManuallyEnforced
    @Override
    public void updateEmbeddedClientInfo(
            PersonalContextManagerMetadata metadata,
            InsightSurfaceClientInfo oldClientInfo,
            InsightSurfaceClientInfo newClientInfo) {
        mProxy.updateEmbeddedClientInfo(
                createInvocation(metadata), oldClientInfo, newClientInfo);
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
    @Override
    public void setUnderstanderEnabled(
            PersonalContextManagerMetadata metadata,
            ComponentName componentName,
            @PersonalContextManager.UnderstanderType int understanderType,
            boolean enabled) {
        mProxy.setUnderstanderEnabled(
                createInvocation(metadata), componentName, understanderType, enabled,
                this::setUnderstanderEnabled_enforcePermission);
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
    @Override
    public void requestUnderstanderEnabled(
            PersonalContextManagerMetadata metadata,
            ComponentName componentName,
            @PersonalContextManager.UnderstanderType int understanderType) {
        mProxy.requestUnderstanderEnabled(
                createInvocation(metadata), componentName, understanderType,
                this::requestUnderstanderEnabled_enforcePermission);
    }

    @RequiresNoPermission
    @Override
    public int getPersonalContextModeEnabledDefault(
            PersonalContextManagerMetadata metadata) {
        return mProxy.getPersonalContextModeEnabledDefault(createInvocation(metadata));
    }

    @SuppressWarnings("MissingEnforcePermissionHelper")
    @EnforcePermission(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS)
    @Override
    public void setPersonalContextModeEnabledDefault(
            PersonalContextManagerMetadata metadata, int value) {
        mProxy.setPersonalContextModeEnabledDefault(
                createInvocation(metadata), value,
                this::setPersonalContextModeEnabledDefault_enforcePermission);
    }

    @RequiresNoPermission
    @Override
    public List<ComponentName> getEnabledUnderstanders(
            PersonalContextManagerMetadata metadata) {
        return mProxy.getEnabledUnderstanders(createInvocation(metadata));
    }

    @RequiresNoPermission
    @Override
    public void registerUnderstanderCallback(
            PersonalContextManagerMetadata metadata,
            android.app.personalcontext.IUnderstanderCallback callback) {
        mProxy.registerUnderstanderCallback(createInvocation(metadata), callback);
    }

    @RequiresNoPermission
    @Override
    public void unregisterUnderstanderCallback(
            PersonalContextManagerMetadata metadata,
            android.app.personalcontext.IUnderstanderCallback callback) {
        mProxy.unregisterUnderstanderCallback(createInvocation(metadata), callback);
    }

    @RequiresNoPermission
    @Override
    public boolean isUnderstanderComponentAllowed(
            PersonalContextManagerMetadata metadata,
            ComponentName componentName,
            int understanderType) {
        return mProxy.isUnderstanderComponentAllowed(
                createInvocation(metadata), componentName, understanderType);
    }

    @RequiresNoPermission
    @Override
    public void onShellCommand(@Nullable FileDescriptor in, @Nullable FileDescriptor out,
            @Nullable FileDescriptor err, @NonNull String[] args,
            @Nullable ShellCallback callback, @NonNull ResultReceiver resultReceiver)
            throws RemoteException {
        mProxy.onShellCommand(this, in, out, err, args, callback, resultReceiver);
    }
}
