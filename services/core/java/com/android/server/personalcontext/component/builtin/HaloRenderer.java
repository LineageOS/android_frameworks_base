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

package com.android.server.personalcontext.component.builtin;

import android.annotation.Hide;
import android.app.assist.ActivityId;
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
import android.service.personalcontext.IOpCallback;
import android.service.personalcontext.builtin.IHaloBridge;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.destination.HaloWhisperDestinationSpec;
import android.util.Log;
import android.util.Slog;
import android.view.autofill.AutofillId;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.RemoteAutofillSurface;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.client.BaseServiceClientComponent;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

/** Renderer that forwards to an external Halo bridge in SystemUI. */
@Hide
public final class HaloRenderer
        extends BaseServiceClientComponent<IHaloBridge>
        implements Renderer {
    private static final String TAG = "HaloRenderer";

    /**
     * Returns a {@link ServiceInfo} for the Halo bridge service, or null if none was found.
     */
    @Nullable
    public static ServiceInfo findHaloBridgeService(Context context, UserHandle user) {
        final Intent intent = new Intent();
        final String componentNameString = context.getString(
                com.android.internal.R.string.config_haloBridgeComponent);
        if (componentNameString.isEmpty()) {
            Slog.e(TAG, "No configuration found for HaloBridgeService");
            return null;
        }
        final ComponentName componentName = ComponentName.unflattenFromString(componentNameString);
        if (componentName == null) {
            Slog.e(TAG, "Invalid configuration for HaloBridgeService: " + componentNameString);
            return null;
        }
        intent.setComponent(componentName);
        List<ResolveInfo> resolveInfos =
                context.getPackageManager()
                        .queryIntentServicesAsUser(
                                intent, PackageManager.GET_META_DATA, user.getIdentifier());
        if (resolveInfos.isEmpty()) {
            Slog.e(TAG, "No service found for HaloBridgeService");
            return null;
        }
        return resolveInfos.get(0).serviceInfo;
    }

    public HaloRenderer(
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
    }

    /** Mints a surface that supports displaying a whisper. */
    public ContextSurface mintWhisperSurface() {
        return new ContextSurface(getComponentId(), HaloWhisperDestinationSpec.INSTANCE);
    }

    /** Mints a surface for Halo Autofill. */
    public ContextSurface mintAutofillSurface(AutofillId autofillId, ActivityId activityId) {
        return new RemoteAutofillSurface(getComponentId(), autofillId, activityId);
    }

    @Override
    protected IHaloBridge getServiceWrapper(IBinder binder) {
        return IHaloBridge.Stub.asInterface(binder);
    }

    @Override
    public boolean isInterestedInInsight(ContextInsight insight) {
        // We only care about insights that have our surface, which is handled by the framework.
        return false;
    }

    @Override
    public void render(@NonNull ContextInsight insight, @NonNull ContextSurface contextSurface) {
        if (contextSurface.getDestination().getDestinationSpec().getClass()
                .equals(HaloWhisperDestinationSpec.class)) {
            runWithScopedBinder(
                    (binder, opCallback) -> {
                        try {
                            binder.showWhisper(new ContextInsightWrapper(insight));
                        } catch (RemoteException e) {
                            Slog.e(TAG, "Failed to call showWhisper", e);
                        } finally {
                            signalCompletionQuietly(opCallback);
                        }
                    });
        } else if (contextSurface instanceof RemoteAutofillSurface autofillSurface) {
            runWithScopedBinder(
                    (binder, opCallback) -> {
                        try {
                            ActivityId activityId = autofillSurface.getActivityId();
                            binder.showRemoteAutofill(
                                    new ContextInsightWrapper(insight),
                                    autofillSurface.getAutofillId(),
                                    activityId.getToken(),
                                    activityId.getTaskId());
                        } catch (RemoteException e) {
                            Slog.e(TAG, "Failed to call showRemoteAutofill", e);
                        } finally {
                            signalCompletionQuietly(opCallback);
                        }
                    });
        } else {
            Log.e(TAG, "Unrecognized Halo Surface");
        }
    }

    private void signalCompletionQuietly(IOpCallback callback) {
        try {
            callback.signalCompletion();
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to signal completion", e);
        }
    }
}
