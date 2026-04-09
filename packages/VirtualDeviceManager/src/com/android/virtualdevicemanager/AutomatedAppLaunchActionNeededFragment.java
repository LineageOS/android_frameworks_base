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

import android.app.Activity;
import android.app.Dialog;
import android.app.PendingIntent;
import android.content.IntentSender;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public class AutomatedAppLaunchActionNeededFragment extends BaseAutomatedAppLaunchFragment {

    private static final String ARG_PREVIEW_INTENT = "argPreviewIntent";

    private PendingIntent mPreviewIntent;

    static AutomatedAppLaunchActionNeededFragment newInstance(
            @NonNull String agentPackageName, @Nullable PendingIntent previewIntent,
            @NonNull ResultReceiver resultReceiver, @NonNull IntentSender target) {
        final var fragment = new AutomatedAppLaunchActionNeededFragment();
        final Bundle args = new Bundle();
        args.putString(ARG_AGENT_PACKAGE_NAME, agentPackageName);
        args.putParcelable(ARG_PREVIEW_INTENT, previewIntent);
        args.putParcelable(ARG_RESULT_RECEIVER, resultReceiver);
        args.putParcelable(ARG_TARGET, target);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Bundle args = getArguments();
        if (args != null) {
            mPreviewIntent = args.getParcelable(ARG_PREVIEW_INTENT, PendingIntent.class);
        }
    }

    @Override
    @NonNull
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Activity activity = requireActivity();
        View view = activity.getLayoutInflater()
                .inflate(R.layout.automated_app_launch_action_needed_dialog, null);

        view.findViewById(R.id.stop_task_button).setOnClickListener(this::onStop);

        Button openButton = view.findViewById(R.id.open_button);
        openButton.setText(requireActivity().getString(
                R.string.automated_app_launch_action_needed_open_button, mAgentAppLabel));
        openButton.setOnClickListener(this::onOpen);

        TextView titleView = view.findViewById(R.id.title);
        titleView.setText(
                requireActivity().getString(R.string.automated_app_launch_action_needed_title));
        TextView descriptionView = view.findViewById(R.id.description);

        descriptionView.setText(requireActivity().getString(
                R.string.automated_app_launch_action_needed_description, mAgentAppLabel));

        ImageView agentIconView = view.findViewById(R.id.agent_icon);
        agentIconView.setImageDrawable(mAgentAppIcon);

        Dialog dialog = new Dialog(activity);
        dialog.setContentView(view);
        return dialog;
    }

    private void onStop(View view) {
        onStopAutomation();
    }

    private void onOpen(View view) {
        try {
            mPreviewIntent.send();
        } catch (PendingIntent.CanceledException e) {
            Log.e(TAG, "Error while starting preview intent", e);
        }
        requireActivity().finish();
    }
}
