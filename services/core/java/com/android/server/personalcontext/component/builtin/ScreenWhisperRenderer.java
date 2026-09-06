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
import android.annotation.RequiresNoPermission;
import android.app.ActivityOptions;
import android.app.ActivityTaskManager;
import android.app.PendingIntent;
import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionManager;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.assist.ActivityId;
import android.app.personalcontext.IOpCallback;
import android.app.personalcontext.builtin.IScreenWhisperBridge;
import android.app.personalcontext.builtin.IScreenWhisperBridgeCallback;
import android.app.personalcontext.destination.RemoteAutofillDestinationSpec;
import android.app.personalcontext.destination.ScreenWhisperDestinationSpec;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.OutcomeReceiver;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.service.personalcontext.Flags;
import android.service.personalcontext.hint.ContentCaptureConversationEvent;
import android.service.personalcontext.hint.ContentCaptureConversationHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ConversationEvent;
import android.service.personalcontext.hint.ConversationHint;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.insight.ActionableInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.DisplayInsight;
import android.service.personalcontext.insight.InsightActionDetails;
import android.service.personalcontext.insight.PromptInsight;
import android.service.personalcontext.insight.ScreenWhisperAutofillInsight;
import android.service.personalcontext.insight.ScreenWhisperInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.text.TextUtils;
import android.util.Log;
import android.util.Slog;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.view.autofill.IAutoFillManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.personalcontext.AccessController;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.PersonalContextManagerInternal;
import com.android.server.personalcontext.RemoteAutofillSurface;
import com.android.server.personalcontext.ScreenWhisperSurface;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.client.BaseServiceClientComponent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Renderer that forwards to an external Screen Whisper bridge in SystemUI. */
@Hide
public final class ScreenWhisperRenderer
        extends BaseServiceClientComponent<IScreenWhisperBridge>
        implements Renderer {
    private static final String TAG = "ScreenWhisperRenderer";

    /**
     * Returns a {@link ServiceInfo} for the Screen Whisper bridge service,
     * or null if none was found.
     */
    @Nullable
    public static ServiceInfo findScreenWhisperBridgeService(Context context, UserHandle user) {
        final String componentNameString = context.getString(
                com.android.internal.R.string.config_screenWhisperBridgeComponent);
        if (TextUtils.isEmpty(componentNameString)) {
            Slog.e(TAG, "No configuration found for ScreenWhisperBridgeService");
            return null;
        }
        final ComponentName componentName = ComponentName.unflattenFromString(componentNameString);
        if (componentName == null) {
            Slog.e(TAG, "Invalid configuration for ScreenWhisperBridgeService: "
                    + componentNameString);
            return null;
        }
        try {
            return context.getPackageManager().getServiceInfo(
                    componentName, PackageManager.GET_META_DATA);
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "No service found for ScreenWhisperBridgeService: "
                    + componentNameString, e);
            return null;
        }
    }

    private final SystemService.TargetUser mUser;

    public ScreenWhisperRenderer(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            SystemService.TargetUser user,
            OperatingModeProvider operatingModeProvider) {
        this(
                context,
                accessController,
                componentId,
                serviceInfo,
                user,
                Executors.newSingleThreadExecutor(),
                new Handler(Looper.getMainLooper()),
                operatingModeProvider);
    }

    @VisibleForTesting
    public ScreenWhisperRenderer(
            Context context,
            AccessController accessController,
            UUID componentId,
            ServiceInfo serviceInfo,
            SystemService.TargetUser user,
            Executor executor,
            Handler handler,
            OperatingModeProvider operatingModeProvider) {
        super(
                context,
                accessController,
                componentId,
                serviceInfo,
                user.getUserHandle(),
                executor,
                handler,
                operatingModeProvider);
        mUser = user;
    }

    /** Mints a surface that supports displaying a whisper. */
    public ContextSurface mintWhisperSurface() {
        return mintWhisperSurface(ActivityTaskManager.INVALID_TASK_ID);
    }

    /** Mints a surface that supports displaying a whisper with an associated task ID. */
    public ContextSurface mintWhisperSurface(int taskId) {
        return new ScreenWhisperSurface(getComponentId(), taskId);
    }

    /** Mints a surface for Screen Whisper Autofill. */
    public ContextSurface mintAutofillSurface(AutofillId autofillId, ActivityId activityId) {
        return new RemoteAutofillSurface(getComponentId(), autofillId, activityId);
    }

    @Override
    protected IScreenWhisperBridge getServiceWrapper(IBinder binder) {
        return IScreenWhisperBridge.Stub.asInterface(binder);
    }

    @Override
    public boolean isInterestedInInsight(ContextInsight insight) {
        // We only care about insights that have our surface, which is handled by the framework.
        return false;
    }

    @Override
    public void onHints(@NonNull Set<ContextHint> hints) {
        for (ContextHint hint : hints) {
            if (isConversationExitEvent(hint)) {
                dismissWhisper();
                break;
            }
        }
    }

    /** Dismisses any active whisper. */
    @VisibleForTesting
    void dismissWhisper() {
        runWithScopedBinder(
                (binder, opCallback) -> {
                    try {
                        binder.dismissWhisper();
                    } catch (RemoteException e) {
                        Slog.e(TAG, "Failed to call dismissWhisper", e);
                    } finally {
                        signalCompletionQuietly(opCallback);
                    }
                });
    }

    private static boolean isConversationExitEvent(ContextHint hint) {
        if (hint instanceof ConversationHint convHint) {
            return convHint.getConversationEvent()
                    instanceof ConversationEvent.ConversationExitEvent;
        }
        if (hint instanceof ContentCaptureConversationHint convHint) {
            return convHint.getConversationEvent()
                    instanceof ContentCaptureConversationEvent.ConversationExitEvent;
        }
        return false;
    }

    @Override
    public void render(
            @NonNull InsightRenderParams params, @NonNull ContextSurface contextSurface) {
        final ContextInsight insight = params.getInsight();
        if (contextSurface.getDestination().getDestinationSpec().getClass()
                .equals(ScreenWhisperDestinationSpec.class)) {
            if (!ScreenWhisperDestinationSpec.INSTANCE.validate(
                    HintConversionUtils.toApp(insight))) {
                Slog.w(TAG, "Dropping invalid Screen Whisper insight: " + insight);
                return;
            }
            final IScreenWhisperBridgeCallback clickCallback =
                    createBridgeCallback(insight, contextSurface);

            final int taskId =
                    contextSurface instanceof ScreenWhisperSurface whisperSurface
                            ? whisperSurface.getTaskId()
                            : ActivityTaskManager.INVALID_TASK_ID;
            reportInsightEvent(insight, InsightEvent.EVENT_SHOW);
            runWithScopedBinder(
                    (binder, opCallback) -> {
                        try {
                            binder.showWhisper(
                                    new ContextInsightWrapper(HintConversionUtils.toApp(insight)),
                                    taskId,
                                    clickCallback);
                        } catch (RemoteException e) {
                            Slog.e(TAG, "Failed to call showWhisper", e);
                        } finally {
                            signalCompletionQuietly(opCallback);
                        }
                    });
        } else if (contextSurface instanceof RemoteAutofillSurface autofillSurface) {
            if (!RemoteAutofillDestinationSpec.INSTANCE.validate(
                    HintConversionUtils.toApp(insight))) {
                Slog.w(TAG, "Dropping invalid Remote Autofill insight: " + insight);
                return;
            }
            final IScreenWhisperBridgeCallback clickCallback =
                    createBridgeCallback(insight, contextSurface);
            reportInsightEvent(insight, InsightEvent.EVENT_SHOW);
            runWithScopedBinder(
                    (binder, opCallback) -> {
                        try {
                            ActivityId activityId = autofillSurface.getActivityId();
                            binder.showRemoteAutofill(
                                    new ContextInsightWrapper(HintConversionUtils.toApp(insight)),
                                    autofillSurface.getAutofillId(),
                                    activityId.getToken(),
                                    activityId.getTaskId(),
                                    clickCallback);
                        } catch (RemoteException e) {
                            Slog.e(TAG, "Failed to call showRemoteAutofill", e);
                        } finally {
                            signalCompletionQuietly(opCallback);
                        }
                    });
        } else {
            Log.e(TAG, "Unrecognized Screen Whisper Surface");
        }
    }

    private IScreenWhisperBridgeCallback createBridgeCallback(
            @NonNull ContextInsight insight, @NonNull ContextSurface contextSurface) {
        return new IScreenWhisperBridgeCallback.Stub() {
            @Override
            @RequiresNoPermission
            public void onWhisperClicked() {
                reportInsightEvent(insight, InsightEvent.EVENT_USER_TAP);
                ScreenWhisperRenderer.this.onWhisperClicked(insight, contextSurface);
            }

            @Override
            @RequiresNoPermission
            public void onWhisperLongClicked() {
                reportInsightEvent(
                        insight,
                        InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED);
                reportInsightEvent(
                        insight,
                        InsightEvent.EVENT_USER_LONG_PRESS);
            }

            @Override
            @RequiresNoPermission
            public void onWhisperDismissed() {
                reportInsightEvent(insight, InsightEvent.EVENT_HIDE);
            }
        };
    }

    private void reportInsightEvent(ContextInsight insight, int eventType) {
        final PersonalContextManagerInternal internalService =
                LocalServices.getService(PersonalContextManagerInternal.class);
        if (internalService != null) {
            internalService.reportInsightEvent(
                    getUserHandle().getIdentifier(),
                    insight,
                    eventType);
        }
    }

    private void signalCompletionQuietly(IOpCallback callback) {
        try {
            callback.signalCompletion();
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to signal completion", e);
        }
    }

    /**
     * Handles a user click on a Screen Whisper insight.
     *
     * @param insight the insight that was clicked
     * @param contextSurface the surface context associated with the insight
     */
    public void onWhisperClicked(
            @NonNull ContextInsight insight,
            @NonNull ContextSurface contextSurface) {
        ContextInsight targetInsight = insight;
        if (insight instanceof ScreenWhisperInsight whisperInsight) {
            targetInsight = whisperInsight.getChildInsight();
        } else if (insight instanceof ScreenWhisperAutofillInsight autofillInsight) {
            targetInsight = autofillInsight.getChildInsight();
        }

        if (targetInsight instanceof PromptInsight promptInsight) {
            final PersonalContextManagerInternal internalService =
                    LocalServices.getService(PersonalContextManagerInternal.class);
            if (internalService == null) {
                Slog.e(TAG, "PersonalContextManagerInternal is null");
                return;
            }

            internalService.triggerPromptDisambiguation(
                    promptInsight,
                    selectedInsight -> {
                        if (selectedInsight != null) {
                            onWhisperClicked(selectedInsight, contextSurface);
                        }
                    },
                    getUserHandle().getIdentifier());
        } else if (targetInsight instanceof ActionableInsight actionableInsight) {
            final InsightActionDetails actionDetails = actionableInsight.getActionDetails();
            PendingIntent pendingIntent = null;
            if (actionDetails.getPendingIntent() != null) {
                pendingIntent = actionDetails.getPendingIntent();
            } else if (actionDetails.getRemoteAction() != null) {
                pendingIntent = actionDetails.getRemoteAction().getActionIntent();
            } else if (Flags.enablePersonalContextAppFunctionsSupport()
                    && actionDetails.getRemoteAppFunctionAction() != null) {
                executeAppFunctionAction(actionDetails.getRemoteAppFunctionAction().getRequest());
            }

            if (pendingIntent != null) {
                final ActivityOptions options = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
                try {
                    pendingIntent.send(
                            mContext,
                            0,
                            /* intent= */ null,
                            /* onFinished= */ null,
                            /* handler= */ null,
                            /* requiredPermission= */ null,
                            options.toBundle());
                } catch (PendingIntent.CanceledException e) {
                    Slog.e(TAG, "Failed to send pending intent", e);
                }
            }
        } else if (targetInsight instanceof DisplayInsight displayInsight) {
            if (contextSurface instanceof RemoteAutofillSurface autofillSurface) {
                final IAutoFillManager autoFillManager = IAutoFillManager.Stub.asInterface(
                        ServiceManager.getService(Context.AUTOFILL_SERVICE));
                if (autoFillManager != null) {
                    try {
                        final ActivityId activityId = autofillSurface.getActivityId();
                        autoFillManager.autofillRemoteApp(
                                activityId.getToken(),
                                activityId.getTaskId(),
                                autofillSurface.getAutofillId(),
                                AutofillValue.forText(displayInsight.getDetails().getTitle()),
                                getUserHandle().getIdentifier());
                    } catch (RemoteException e) {
                        Slog.e(TAG, "Failed to autofill remote app", e);
                    }
                }
            }
        }
    }

    private void executeAppFunctionAction(ExecuteAppFunctionRequest request) {
        final AppFunctionManager appFunctionManager =
                mContext.getSystemService(AppFunctionManager.class);
        final long identity = Binder.clearCallingIdentity();
        try {
            if (appFunctionManager != null) {
                appFunctionManager.executeAppFunction(
                        request,
                        mContext.getMainExecutor(),
                        new CancellationSignal(),
                        new OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException>() {
                            @Override
                            public void onResult(ExecuteAppFunctionResponse result) {
                                Slog.d(TAG, "AppFunction execution complete.");
                            }

                            @Override
                            public void onError(AppFunctionException e) {
                                Slog.e(TAG, "Error in executing AppFunction", e);
                            }
                        });
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
