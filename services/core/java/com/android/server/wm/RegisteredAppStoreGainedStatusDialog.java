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
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManagerInternal;
import android.net.Uri;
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
 * gains its silent-install capabilities.
 */
class RegisteredAppStoreGainedStatusDialog extends AppWarnings.BaseDialog {
    private static final String TAG = "RegisteredAppStoreGainedStatusDialog";

    RegisteredAppStoreGainedStatusDialog(final AppWarnings manager, Context context,
            String packageName, int userId) {
        super(manager, context, packageName, userId);

        final Context themedContext = new ContextThemeWrapper(mUiContext,
                R.style.Theme_DeviceDefault_Dialog_Alert_DayNight);
        final LayoutInflater inflater = LayoutInflater.from(themedContext);
        final View view = inflater.inflate(R.layout.ras_gained_dialog, null);

        final AlertDialog.Builder builder = new AlertDialog.Builder(themedContext)
                .setView(view);

        mDialog = builder.create();
        mDialog.create();

        setupDialogContent(view);

        final Window window = mDialog.getWindow();
        if (window != null) {
            window.setType(WindowManager.LayoutParams.TYPE_PHONE);
            window.getAttributes().setTitle("RegisteredAppStoreGainedStatusDialog");
        }
    }

    private void setupDialogContent(View view) {
        PackageManagerInternal pmi = LocalServices.getService(PackageManagerInternal.class);
        PackageInstaller.RegisteredAppStoreInfo info = pmi != null
                ? pmi.getRegisteredAppStoreInfo(mPackageName, mUserId) : null;

        // Developer managed reviews text
        TextView developerMessageView = view.findViewById(R.id.ras_dialog_developer_message);
        if (developerMessageView != null) {
            String developerName = info != null ? info.getDeveloperName() : null;
            if (TextUtils.isEmpty(developerName)) {
                developerMessageView.setText(mUiContext.getText(
                        R.string.ras_gained_detail_developer_generic));
            } else {
                developerMessageView.setText(mUiContext.getString(
                        R.string.ras_gained_detail_developer, developerName));
            }
        }

        // Learn more link
        TextView learnMoreView = view.findViewById(R.id.ras_dialog_learn_more_message);
        if (learnMoreView != null) {
            String helpUrl = mUiContext.getString(R.string.config_registeredAppStoreHelpUrl);
            if (!TextUtils.isEmpty(helpUrl)) {
                learnMoreView.setText(Html.fromHtml(
                        mUiContext.getString(R.string.ras_gained_detail_learn_more, helpUrl),
                        Html.FROM_HTML_MODE_COMPACT));
                learnMoreView.setMovementMethod(LinkMovementMethod.getInstance());
                learnMoreView.setVisibility(View.VISIBLE);
            } else {
                learnMoreView.setVisibility(View.GONE);
            }
        }

        // Terms and support link
        TextView termsView = view.findViewById(R.id.ras_dialog_terms_message);
        final Uri developerUri = info != null ? info.getDeveloperUri() : null;
        if (termsView != null && developerUri != null) {
            CharSequence rawTermsText = mUiContext.getText(R.string.ras_gained_detail_terms);
            SpannableString termsSpannable = new SpannableString(rawTermsText);
            termsSpannable.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    mDialog.dismiss();
                    launchUri(developerUri);
                }
            }, 0, termsSpannable.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            termsView.setText(termsSpannable);
            termsView.setMovementMethod(LinkMovementMethod.getInstance());
        } else if (termsView != null) {
            termsView.setVisibility(View.GONE);
        }

        // Close Action Button
        Button button = view.findViewById(R.id.ras_dialog_button);
        if (button != null) {
            button.setOnClickListener(v -> mDialog.dismiss());
        }

        // Cleanup state on dismiss
        mDialog.setOnDismissListener(dialog -> {
            PackageManagerInternal pmiService =
                    LocalServices.getService(PackageManagerInternal.class);
            if (pmiService != null) {
                pmiService.clearRegisteredAppStoreTransitionState(mPackageName, mUserId);
            }
        });
    }

    private void launchUri(@NonNull Uri uri) {
        final String scheme = uri.getScheme();
        if (scheme == null
                || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            Slog.e(TAG, "Refusing to launch non-HTTP(S) URI: " + uri);
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            mUiContext.startActivity(intent);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to launch URI: " + uri, e);
        }
    }
}
