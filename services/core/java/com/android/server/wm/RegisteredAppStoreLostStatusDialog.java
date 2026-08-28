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

package com.android.server.wm;

import android.annotation.NonNull;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManagerInternal;
import android.provider.Settings;
import android.text.Annotation;
import android.text.Html;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.util.Slog;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import com.android.internal.R;
import com.android.server.LocalServices;

/**
 * System-level warning dialog displayed on app start when a Registered App Store (RAS)
 * loses its silent-install capabilities.
 */
class RegisteredAppStoreLostStatusDialog extends AppWarnings.BaseDialog {
    private static final String TAG = "RegisteredAppStoreLostStatusDialog";

    private final boolean mHasInstallPermission;

    RegisteredAppStoreLostStatusDialog(final AppWarnings manager, Context context,
            String packageName, int userId, boolean hasInstallPermission) {
        super(manager, context, packageName, userId);
        mHasInstallPermission = hasInstallPermission;

        final Context themedContext = new ContextThemeWrapper(mUiContext,
                R.style.Theme_DeviceDefault_Dialog_Alert_DayNight);
        final LayoutInflater inflater = LayoutInflater.from(themedContext);
        final View view = inflater.inflate(R.layout.ras_lost_dialog, null);

        final AlertDialog.Builder builder = new AlertDialog.Builder(themedContext)
                .setView(view);

        mDialog = builder.create();
        mDialog.create();

        setupDialogContent(view);

        final Window window = mDialog.getWindow();
        if (window != null) {
            window.setType(WindowManager.LayoutParams.TYPE_PHONE);
            window.getAttributes().setTitle("RegisteredAppStoreLostStatusDialog");
        }
    }

    private void setupDialogContent(View view) {
        // Main Message with "Learn more" link
        TextView messageView = view.findViewById(R.id.ras_dialog_message);
        if (messageView != null) {
            String helpUrl = mUiContext.getString(R.string.config_registeredAppStoreHelpUrl);
            if (!TextUtils.isEmpty(helpUrl)) {
                messageView.setText(Html.fromHtml(
                        mUiContext.getString(R.string.ras_lost_dialog_message, helpUrl),
                        Html.FROM_HTML_MODE_COMPACT));
                messageView.setMovementMethod(LinkMovementMethod.getInstance());
            } else {
                messageView.setText(mUiContext.getText(
                        R.string.ras_lost_dialog_message_generic));
            }
        }

        // Keep in mind section & permission settings detail
        View keepInMindContainer = view.findViewById(R.id.ras_dialog_keep_in_mind_container);
        if (keepInMindContainer != null) {
            if (!mHasInstallPermission) {
                keepInMindContainer.setVisibility(View.GONE);
            } else {
                keepInMindContainer.setVisibility(View.VISIBLE);
                TextView settingsView = view.findViewById(R.id.ras_dialog_settings_message);
                if (settingsView != null) {
                    CharSequence rawSettingsText = mUiContext.getText(
                            R.string.ras_lost_detail_permission);
                    SpannableString settingsSpannable = new SpannableString(rawSettingsText);
                    Annotation[] annotations = settingsSpannable.getSpans(0,
                            settingsSpannable.length(), Annotation.class);
                    for (Annotation annotation : annotations) {
                        if ("settings_link".equals(annotation.getValue())) {
                            int start = settingsSpannable.getSpanStart(annotation);
                            int end = settingsSpannable.getSpanEnd(annotation);
                            settingsSpannable.setSpan(new ClickableSpan() {
                                @Override
                                public void onClick(@NonNull View widget) {
                                    mDialog.dismiss();
                                    launchSettings();
                                }
                            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                    }
                    settingsView.setText(settingsSpannable);
                    settingsView.setMovementMethod(LinkMovementMethod.getInstance());
                }
            }
        }

        // Close Action Button
        Button button = view.findViewById(R.id.ras_dialog_button);
        if (button != null) {
            button.setOnClickListener(v -> mDialog.dismiss());
        }

        // Cleanup state on dismiss
        mDialog.setOnDismissListener(dialog -> {
            PackageManagerInternal pmi = LocalServices.getService(PackageManagerInternal.class);
            if (pmi != null) {
                pmi.clearRegisteredAppStoreTransitionState(mPackageName, mUserId);
            }
        });
    }

    private void launchSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
            intent.setData(android.net.Uri.parse("package:" + mPackageName));
            mUiContext.startActivity(intent);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to launch settings", e);
        }
    }
}
