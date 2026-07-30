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

package com.android.server.personalcontext.autofill;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.personalcontext.builtin.IAutofillInsightConverterService;
import android.app.personalcontext.destination.AugmentedAutofillDestinationSpec;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.UserHandle;
import android.service.personalcontext.builtin.InlineAutofillData;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.insight.ContextInsight;
import android.text.TextUtils;
import android.util.Slog;

import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.client.BaseServiceClientComponent;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

/**
 * Renderer that forwards insights to the {@link IAutofillInsightConverterService} in SystemUI.
 * Insights and {@link InlineAutofillData} are forwarded because framework code does not have access
 * to the androidx dependencies necessary to integrate with inline augmented autofill.
 */
@Hide
public class AugmentedAutofillRenderer
        extends BaseServiceClientComponent<IAutofillInsightConverterService> implements Renderer {
    private static final String TAG = "AugAutofillRenderer";

    private final UUID mComponentId;

    /**
     * Returns a {@link ServiceInfo} for the autofill converter service for the given user, or null
     * if none was found.
     */
    @Nullable
    public static ServiceInfo findAutofillConverterService(Context context, UserHandle user) {
        final Intent intent = new Intent();
        final String componentNameString =
                context.getString(
                        com.android.internal.R.string.config_autofillInsightConverterComponent);
        if (TextUtils.isEmpty(componentNameString)) {
            Slog.e(TAG, "Configuration for AutofillInsightConverterService is empty or null");
            return null;
        }
        final ComponentName componentName = ComponentName.unflattenFromString(componentNameString);
        if (componentName == null) {
            Slog.e(
                    TAG,
                    "Invalid configuration for AutofillInsightConverterService: "
                            + componentNameString);
            return null;
        }
        intent.setComponent(componentName);
        List<ResolveInfo> resolveInfos =
                context.getPackageManager()
                        .queryIntentServicesAsUser(
                                intent, PackageManager.GET_META_DATA, user.getIdentifier());
        if (resolveInfos.isEmpty()) {
            Slog.e(TAG, "No service found for AutofillInsightConverterService");
            return null;
        }
        return resolveInfos.get(0).serviceInfo;
    }

    public AugmentedAutofillRenderer(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            UserHandle userHandle,
            OperatingModeProvider operatingModeProvider) {
        super(
                context,
                accessController,
                componentId,
                serviceInfo,
                userHandle,
                Executors.newSingleThreadExecutor(),
                new Handler(Looper.getMainLooper()),
                operatingModeProvider);
        mComponentId = componentId;
    }

    @Override
    protected IAutofillInsightConverterService getServiceWrapper(IBinder binder) {
        return IAutofillInsightConverterService.Stub.asInterface(binder);
    }

    @Override
    public boolean isInterestedInInsight(ContextInsight insight) {
        // We only care about insights that have our surface, which is handled by the framework.
        return false;
    }

    @Override
    public void render(
            @NonNull InsightRenderParams params, @NonNull ContextSurface contextSurface) {
        final ContextInsight insight = params.getInsight();
        if (!(contextSurface instanceof AutofillContextSurface autofillSurface)) {
            Slog.e(TAG, "Invalid ContextSurface");
            return;
        }

        if (!AugmentedAutofillDestinationSpec.INSTANCE.validate(
                HintConversionUtils.toApp(insight))) {
            Slog.e(TAG, "Insight structure is not valid for Autofill");
            return;
        }

        final InlineAutofillData data = autofillSurface.getInlineAutofillData();

        runWithScopedBinder(
                (binder, opCallback) -> {
                    try {
                        binder.convert(
                                new ContextInsightWrapper(HintConversionUtils.toApp(insight)),
                                data);
                    } catch (RemoteException e) {
                        Slog.e(TAG, "Failed to call SysUI converter", e);
                    }
                });
    }

    /** Mints a surface that can be used to render autofill inline suggestion chips. */
    public ContextSurface mintSurface(@NonNull InlineAutofillData data) {
        return new AutofillContextSurface(mComponentId, data);
    }

    private static final class AutofillContextSurface extends ContextSurface {
        private final InlineAutofillData mInlineAutofillData;

        AutofillContextSurface(
                @NonNull UUID componentId, @NonNull InlineAutofillData inlineAutofillData) {
            super(componentId, AugmentedAutofillDestinationSpec.INSTANCE);
            mInlineAutofillData = inlineAutofillData;
        }

        @NonNull
        public InlineAutofillData getInlineAutofillData() {
            return mInlineAutofillData;
        }
    }
}
