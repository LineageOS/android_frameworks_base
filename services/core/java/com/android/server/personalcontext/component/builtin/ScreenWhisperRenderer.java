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
import android.app.TaskStackListener;
import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionManager;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.app.assist.ActivityId;
import android.app.personalcontext.IOpCallback;
import android.app.personalcontext.builtin.IScreenWhisperBridge;
import android.app.personalcontext.builtin.IScreenWhisperBridgeCallback;
import android.app.personalcontext.builtin.WhisperDismissReason;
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
import com.android.server.personalcontext.ActivityTaskInfo;
import com.android.server.personalcontext.ContextSurface;
import com.android.server.personalcontext.InsightRenderParams;
import com.android.server.personalcontext.OperatingModeProvider;
import com.android.server.personalcontext.PersonalContextManagerInternal;
import com.android.server.personalcontext.RemoteAutofillSurface;
import com.android.server.personalcontext.ScreenWhisperSurface;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.client.BaseServiceClientComponent;
import com.android.server.wm.ActivityAssistInfo;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.util.List;
import java.util.Objects;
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
        mExecutor = executor;
    }

    private final Executor mExecutor;
    private volatile ActivityTaskInfo mActiveActivityTask;
    private TaskStackListener mTaskStackListener;
    private ActivityTaskManagerInternal mAtmInternal;

    @Nullable
    private ActivityTaskManagerInternal getAtmInternal() {
        if (mAtmInternal == null) {
            mAtmInternal = LocalServices.getService(ActivityTaskManagerInternal.class);
        }
        return mAtmInternal;
    }

    private void setActiveActivityTask(ActivityTaskInfo activityTask) {
        mExecutor.execute(() -> {
            final ActivityTaskManagerInternal atmInternal = getAtmInternal();
            if (atmInternal == null) {
                return;
            }
            mActiveActivityTask = activityTask;
            if (mTaskStackListener == null) {
                mTaskStackListener =
                        new TaskStackListener() {
                            @Override
                            public void onTaskStackChanged() {
                                checkWhisperCondition();
                            }
                        };
                mTaskStackListener.setIsLocal();
                atmInternal.registerTaskStackListener(mTaskStackListener);
            }
        });
    }

    @VisibleForTesting
    @Nullable
    ActivityTaskInfo getActiveActivityTask() {
        return mActiveActivityTask;
    }

    @VisibleForTesting
    @Nullable
    TaskStackListener getTaskStackListener() {
        return mTaskStackListener;
    }

    private void clearActiveActivityTask() {
        mExecutor.execute(() -> {
            mActiveActivityTask = null;
            if (mTaskStackListener != null) {
                mAtmInternal.unregisterTaskStackListener(mTaskStackListener);
                mTaskStackListener = null;
            }
        });
    }

    @VisibleForTesting
    void checkWhisperCondition() {
        mExecutor.execute(() -> {
            if (mActiveActivityTask == null) {
                return;
            }
            final @Nullable @WhisperDismissReason Integer reason =
                    shouldDismiss(
                            mActiveActivityTask,
                            mAtmInternal.getTopVisibleActivities());
            if (reason != null) {
                Slog.i(TAG, "Whisper target is no longer visibly on top. Dismissing whisper with"
                        + " reason " + reason);
                dismissWhisper(reason);
            }
        });
    }

    @VisibleForTesting
    @Nullable
    @WhisperDismissReason
    Integer shouldDismiss(
            @NonNull ActivityTaskInfo activityTask,
            @NonNull List<ActivityAssistInfo> topActivities) {
        if (!activityTask.hasTarget()) {
            return null;
        }
        if (topActivities.isEmpty()) {
            return activityTask.getActivityId() != null
                    ? WhisperDismissReason.ACTIVITY_MOVEMENT
                    : WhisperDismissReason.TASK_CHANGE;
        }
        return shouldDismiss(
                activityTask.getActivityId(),
                activityTask.getTaskId(),
                topActivities);
    }

    @VisibleForTesting
    @Nullable
    @WhisperDismissReason
    Integer shouldDismiss(
            @Nullable ActivityId associatedActivityId,
            int associatedTaskId,
            @NonNull List<ActivityAssistInfo> topActivities) {
        if (topActivities.isEmpty()) {
            return associatedActivityId != null ? WhisperDismissReason.ACTIVITY_MOVEMENT : null;
        }
        final ActivityAssistInfo topActivity = topActivities.get(0);
        if (associatedTaskId != ActivityTaskManager.INVALID_TASK_ID
                && associatedTaskId != topActivity.getTaskId()) {
            return WhisperDismissReason.TASK_CHANGE;
        }
        if (associatedActivityId != null) {
            final IBinder shareableToken = topActivity.getShareableActivityToken();
            if (shareableToken == null
                    || !shareableToken.equals(associatedActivityId.getToken())) {
                return WhisperDismissReason.ACTIVITY_MOVEMENT;
            }
        }

        return null;
    }

    @VisibleForTesting
    boolean isVisiblyOnTop(
            @Nullable ActivityId associatedActivityId,
            int associatedTaskId,
            @NonNull List<ActivityAssistInfo> topActivities) {
        if (topActivities.isEmpty()) {
            return false;
        }
        return shouldDismiss(associatedActivityId, associatedTaskId, topActivities) == null;
    }

    @VisibleForTesting
    boolean shouldShow(@NonNull ActivityTaskInfo activityTask) {
        final ActivityTaskManagerInternal atmInternal = getAtmInternal();
        if (atmInternal == null) {
            return false;
        }
        return shouldDismiss(activityTask, atmInternal.getTopVisibleActivities()) == null;
    }

    /** Mints a surface that supports displaying a whisper with task and activity info. */
    public ContextSurface mintWhisperSurface(@NonNull ActivityTaskInfo activityTaskInfo) {
        Objects.requireNonNull(activityTaskInfo);
        return new ScreenWhisperSurface(getComponentId(), activityTaskInfo);
    }

    /** Mints a surface for Screen Whisper Autofill with task and activity info. */
    public ContextSurface mintAutofillSurface(
            @NonNull AutofillId autofillId, @NonNull ActivityTaskInfo activityTaskInfo) {
        Objects.requireNonNull(autofillId);
        Objects.requireNonNull(activityTaskInfo);
        return new RemoteAutofillSurface(getComponentId(), autofillId, activityTaskInfo);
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
                dismissWhisper(WhisperDismissReason.CONVERSATION_EXIT);
                break;
            }
        }
    }

    @Override
    public void release() {
        super.release();
        clearActiveActivityTask();
    }

    /** Dismisses any active whisper with a specific reason. */
    @VisibleForTesting
    void dismissWhisper(@WhisperDismissReason int reason) {
        clearActiveActivityTask();
        runWithScopedBinder(
                (binder, opCallback) -> {
                    try {
                        binder.dismissWhisper(reason);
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

        if (contextSurface instanceof ScreenWhisperSurface whisperSurface) {
            if (!ScreenWhisperDestinationSpec.INSTANCE.validate(
                    HintConversionUtils.toApp(insight))) {
                Slog.w(TAG, "Dropping invalid Screen Whisper insight: " + insight);
                return;
            }

            final ActivityTaskInfo activityTask = whisperSurface.getActivityTaskInfo();
            if (!shouldShow(activityTask)) {
                Slog.w(TAG, "Dropping Screen Whisper insight: target is not visibly on top. "
                        + "activity=" + activityTask.getActivityId()
                        + ", task=" + activityTask.getTaskId());
                return;
            }

            setActiveActivityTask(activityTask);

            final IScreenWhisperBridgeCallback clickCallback =
                    createBridgeCallback(insight, contextSurface, activityTask.getActivityId());

            reportInsightEvent(insight, InsightEvent.EVENT_SHOW);
            runWithScopedBinder(
                    (binder, opCallback) -> {
                        try {
                            binder.showWhisper(
                                    new ContextInsightWrapper(HintConversionUtils.toApp(insight)),
                                    activityTask.getTaskId(),
                                    clickCallback);
                        } catch (RemoteException e) {
                            Slog.e(TAG, "Failed to call showWhisper", e);
                            clearActiveActivityTask();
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

            final ActivityTaskInfo activityTask = autofillSurface.getActivityTaskInfo();
            if (!shouldShow(activityTask)) {
                Slog.w(TAG, "Dropping Remote Autofill insight: target is not visibly on top. "
                        + "activity=" + activityTask.getActivityId()
                        + ", task=" + activityTask.getTaskId());
                return;
            }

            setActiveActivityTask(activityTask);

            final IScreenWhisperBridgeCallback clickCallback =
                    createBridgeCallback(insight, contextSurface, activityTask.getActivityId());
            reportInsightEvent(insight, InsightEvent.EVENT_SHOW);
            runWithScopedBinder(
                    (binder, opCallback) -> {
                        try {
                            binder.showRemoteAutofill(
                                    new ContextInsightWrapper(HintConversionUtils.toApp(insight)),
                                    autofillSurface.getAutofillId(),
                                    activityTask.getActivityToken(),
                                    activityTask.getTaskId(),
                                    clickCallback);
                        } catch (RemoteException e) {
                            Slog.e(TAG, "Failed to call showRemoteAutofill", e);
                            clearActiveActivityTask();
                        } finally {
                            signalCompletionQuietly(opCallback);
                        }
                    });
        } else {
            Log.e(TAG, "Unrecognized Screen Whisper Surface: " + contextSurface);
        }
    }

    private IScreenWhisperBridgeCallback createBridgeCallback(
            @NonNull ContextInsight insight,
            @NonNull ContextSurface contextSurface,
            @Nullable ActivityId associatedActivityId) {
        return new IScreenWhisperBridgeCallback.Stub() {
            @Override
            @RequiresNoPermission
            public void onWhisperClicked() {
                reportInsightEvent(insight, InsightEvent.EVENT_USER_TAP);
                ScreenWhisperRenderer.this.onWhisperClicked(
                        insight, contextSurface, associatedActivityId);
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
                clearActiveActivityTask();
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
     * Handles a user click on a Screen Whisper insight with an associated activity ID.
     *
     * @param insight the insight that was clicked
     * @param contextSurface the surface context associated with the insight
     * @param associatedActivityId the activity ID associated with the surface, or null
     */
    public void onWhisperClicked(
            @NonNull ContextInsight insight,
            @NonNull ContextSurface contextSurface,
            @Nullable ActivityId associatedActivityId) {
        ActivityId activityId = associatedActivityId;
        if (activityId == null && mActiveActivityTask != null) {
            activityId = mActiveActivityTask.getActivityId();
        }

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

            final ActivityId finalActivityId = activityId;
            internalService.triggerPromptDisambiguation(
                    promptInsight,
                    selectedInsight -> {
                        if (selectedInsight != null) {
                            onWhisperClicked(selectedInsight, contextSurface, finalActivityId);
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
                if (autoFillManager != null && activityId != null) {
                    try {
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
