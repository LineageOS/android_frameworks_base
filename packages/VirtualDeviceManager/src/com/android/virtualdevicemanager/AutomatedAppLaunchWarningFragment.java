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

package com.android.virtualdevicemanager;

import static android.companion.virtual.computercontrol.ComputerControlSession.RESULT_STOP_AUTOMATION;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Dialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentSender;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

/**
 * App launch warning dialog shown in  {@link AutomatedAppLaunchWarningActivity}.
 */
public class AutomatedAppLaunchWarningFragment extends DialogFragment {

    protected static final String TAG = "AutomatedAppLaunchWarningFragment";

    protected static final String ARG_AGENT_PACKAGE_NAME = "argAgentPackageName";
    protected static final String ARG_TARGET_PACKAGE_NAME = "argTargetPackageName";
    protected static final String ARG_PREVIEW_INTENT = "argPreviewIntent";
    protected static final String ARG_TARGET = "argTarget";
    protected static final String ARG_RESULT_RECEIVER = "argResultReceiver";
    protected static final String ARG_IS_BLOCKED = "argIsBlocked";

    protected static final int REQUEST_CODE_LAUNCH_TARGET_INTENT = 1;

    protected String mAgentPackageName;
    protected String mTargetPackageName;
    protected PendingIntent mPreviewIntent;
    protected IntentSender mTarget;
    protected ResultReceiver mResultReceiver;
    protected boolean mIsBlocked;

    protected CharSequence mAgentAppLabel;
    protected Drawable mAgentAppIcon;
    protected CharSequence mTargetAppLabel;
    protected Drawable mTargetAppIcon;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle args = getArguments();
        if (args != null) {
            mAgentPackageName = args.getString(ARG_AGENT_PACKAGE_NAME);
            mTargetPackageName = args.getString(ARG_TARGET_PACKAGE_NAME);
            mPreviewIntent = args.getParcelable(ARG_PREVIEW_INTENT, PendingIntent.class);
            mTarget = args.getParcelable(ARG_TARGET, IntentSender.class);
            mResultReceiver = args.getParcelable(ARG_RESULT_RECEIVER, ResultReceiver.class);
            mIsBlocked = args.getBoolean(ARG_IS_BLOCKED, false);
        }

        PackageManager packageManager = requireActivity().getPackageManager();
        try {
            final ApplicationInfo agentAppInfo = packageManager.getApplicationInfo(
                    mAgentPackageName, PackageManager.ApplicationInfoFlags.of(0));
            mAgentAppLabel = packageManager.getApplicationLabel(agentAppInfo);
            mAgentAppIcon = packageManager.getApplicationIcon(agentAppInfo);
        } catch (PackageManager.NameNotFoundException e) {
            Log.e(TAG, "Agent package not found: " + mAgentPackageName, e);
            requireActivity().finish();
            return;
        }
        if (mTargetPackageName != null) {
            try {
                final ApplicationInfo targetAppInfo = packageManager.getApplicationInfo(
                        mTargetPackageName, PackageManager.ApplicationInfoFlags.of(0));
                mTargetAppLabel = packageManager.getApplicationLabel(targetAppInfo);
                mTargetAppIcon = packageManager.getApplicationIcon(targetAppInfo);
            } catch (PackageManager.NameNotFoundException e) {
                Log.e(TAG, "Target package not found: " + mTargetPackageName, e);
                requireActivity().finish();
            }
        }
    }

    @Override
    @NonNull
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Activity activity = requireActivity();
        View view = activity.getLayoutInflater()
                .inflate(R.layout.automated_app_launch_warning_activity_dialog, null);

        view.findViewById(R.id.stop_button).setOnClickListener(this::onStopButtonClicked);
        view.findViewById(R.id.wait_button).setOnClickListener(v -> getDialog().cancel());
        Button openButton = view.findViewById(R.id.open_button);

        TextView titleView = view.findViewById(R.id.title);
        TextView descriptionView = view.findViewById(R.id.description);

        if (mIsBlocked) {
            titleView.setText(requireActivity().getString(
                    R.string.automated_app_launch_action_needed_title));
            descriptionView.setText(requireActivity().getString(
                    R.string.automated_app_launch_action_needed_description, mAgentAppLabel));
            openButton.setText(requireActivity().getString(
                    R.string.automated_app_launch_action_needed_open_button, mAgentAppLabel));
        } else {
            titleView.setText(requireActivity().getString(
                    R.string.automated_app_launch_warning_dialog_title, mAgentAppLabel,
                    mTargetAppLabel));
            descriptionView.setText(requireActivity().getString(
                    R.string.automated_app_launch_warning_dialog_description, mAgentAppLabel,
                    mTargetAppLabel));
            openButton.setText(requireActivity().getString(
                    R.string.automated_app_launch_warning_dialog_view_progress));
        }

        if (mPreviewIntent != null) {
            openButton.setOnClickListener(this::onPreviewButtonClicked);
            openButton.setEnabled(true);
        } else {
            openButton.setEnabled(false);
        }

        setupDialogIcons(view);

        Dialog dialog = new Dialog(activity);
        dialog.setContentView(view);
        return dialog;
    }

    protected void setupDialogIcons(View view) {
        ImageView agentIconView = view.findViewById(R.id.agent_icon);
        View doubleIconContainer = view.findViewById(R.id.double_icon_container);
        if (android.companion.virtualdevice.flags.Flags.computerControlPerAppConsentV2()
                && mTargetAppIcon != null) {
            agentIconView.setVisibility(View.GONE);
            doubleIconContainer.setVisibility(View.VISIBLE);

            ImageView doubleIconAgent = view.findViewById(R.id.double_icon_agent);
            ImageView doubleIconTarget = view.findViewById(R.id.double_icon_target);

            doubleIconAgent.setImageDrawable(mAgentAppIcon);
            doubleIconTarget.setImageDrawable(mTargetAppIcon);
        } else {
            agentIconView.setVisibility(View.VISIBLE);
            doubleIconContainer.setVisibility(View.GONE);
            agentIconView.setImageDrawable(mAgentAppIcon);
        }
    }

    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        requireActivity().finish();
    }

    protected void onStopAutomation() {
        // Make sure that the target app is no longer considered as automated so the launch of the
        // original intent is not intercepted again.
        // TODO(b/477164279): Make this synchronous
        mResultReceiver.send(RESULT_STOP_AUTOMATION, null);

        final Bundle options = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle();
        try {
            startIntentSenderForResult(
                    mTarget, REQUEST_CODE_LAUNCH_TARGET_INTENT, null, 0, 0, 0, options);
        } catch (IntentSender.SendIntentException e) {
            Log.e(TAG, "Error while starting intent " + mTarget, e);
            requireActivity().finish();
        }
    }

    protected void onStopButtonClicked(View view) {
        onStopAutomation();
    }

    protected void onPreviewButtonClicked(View view) {
        if (mPreviewIntent != null) {
            try {
                mPreviewIntent.send();
            } catch (PendingIntent.CanceledException e) {
                Log.e(TAG, "Error while starting preview intent", e);
            }
        }
        requireActivity().finish();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_CODE_LAUNCH_TARGET_INTENT) {
            // Close the session if the launch was successful.
            // Force RESULT_OK to ensure the session is closed with USER_INITIATED reason,
            // as startIntentSenderForResult may return RESULT_CANCELED for new task launches
            // even if successful.
            mResultReceiver.send(Activity.RESULT_OK, null);
            requireActivity().finish();
        }
    }

    static AutomatedAppLaunchWarningFragment newInstance(
            @NonNull String agentPackageName, @NonNull String targetPackageName,
            @Nullable PendingIntent previewIntent, boolean isBlocked,
            @NonNull ResultReceiver resultReceiver, @NonNull IntentSender target) {
        final var fragment = new AutomatedAppLaunchWarningFragment();
        final Bundle args = new Bundle();
        args.putString(ARG_AGENT_PACKAGE_NAME, agentPackageName);
        args.putString(ARG_TARGET_PACKAGE_NAME, targetPackageName);
        args.putParcelable(ARG_PREVIEW_INTENT, previewIntent);
        args.putParcelable(ARG_RESULT_RECEIVER, resultReceiver);
        args.putParcelable(ARG_TARGET, target);
        args.putBoolean(ARG_IS_BLOCKED, isBlocked);
        fragment.setArguments(args);
        return fragment;
    }

    static void startIntentSender(@NonNull Context context, @NonNull IntentSender target) {
        final Bundle activityOptions = ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle();
        try {
            target.sendIntent(context, 0, null, null, activityOptions, null, null);
        } catch (IntentSender.SendIntentException e) {
            Log.e(TAG, "Error while starting intent " + target, e);
        }
    }
}
