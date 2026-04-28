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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

/**
 * Base class for fragments shown in {@link AutomatedAppLaunchWarningActivity}.
 */
public abstract class BaseAutomatedAppLaunchFragment extends DialogFragment {

    protected static final String TAG = "BaseAutomatedAppLaunch";

    protected static final String ARG_AGENT_PACKAGE_NAME = "argAgentPackageName";
    protected static final String ARG_TARGET = "argTarget";
    protected static final String ARG_RESULT_RECEIVER = "argResultReceiver";

    protected static final int REQUEST_CODE_LAUNCH_TARGET_INTENT = 1;

    protected String mAgentPackageName;
    protected IntentSender mTarget;
    protected ResultReceiver mResultReceiver;

    protected CharSequence mAgentAppLabel;
    protected Drawable mAgentAppIcon;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle args = getArguments();
        if (args != null) {
            mAgentPackageName = args.getString(ARG_AGENT_PACKAGE_NAME);
            mTarget = args.getParcelable(ARG_TARGET, IntentSender.class);
            mResultReceiver = args.getParcelable(ARG_RESULT_RECEIVER, ResultReceiver.class);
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
