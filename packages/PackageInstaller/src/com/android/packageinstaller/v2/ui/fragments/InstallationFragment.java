/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.packageinstaller.v2.ui.fragments;

import static android.content.pm.PackageInstaller.DEVELOPER_VERIFICATION_POLICY_BLOCK_FAIL_CLOSED;
import static android.content.pm.PackageInstaller.DeveloperVerificationUserConfirmationInfo.DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_DEVELOPER_BLOCKED;
import static android.content.pm.PackageInstaller.DeveloperVerificationUserConfirmationInfo.DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_NETWORK_UNAVAILABLE;
import static android.content.pm.PackageInstaller.DeveloperVerificationUserConfirmationInfo.DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_UNKNOWN;

import static com.android.packageinstaller.PackageUtil.isThreeButtonScreenEnabled;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_ABORTED_SCREEN;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_ANONYMOUS_APP_SCREEN;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_FAILED;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_INSTALL_CONFIRMATION;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_INSTALL_UNKNOWN_APP_THREE_BUTTON_DIALOG_SCREEN;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_REGISTERED_APP_STORE_CONFIRMATION_SCREEN;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_REGISTERED_APP_STORE_FAILED_SCREEN;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_REGISTERED_APP_STORE_SUCCESS_SCREEN;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_STAGING;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_SUCCESS;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_VERIFICATION_CONFIRMATION_REQUIRED;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_STAGE_VERIFICATION_FAILURE;
import static com.android.packageinstaller.stats.StatsUtil.PIA_INSTALL_UNKNOWN_SOURCE_SCREEN;
import static com.android.packageinstaller.stats.StatsUtil.PIA_UPDATE_STAGE_VERIFICATION_CONFIRMATION_REQUIRED;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.ResolveInfo;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Annotation;
import android.text.Html;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.URLSpan;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;

import com.android.packageinstaller.R;
import com.android.packageinstaller.stats.StatsUtil;
import com.android.packageinstaller.v2.model.InstallAborted;
import com.android.packageinstaller.v2.model.InstallFailed;
import com.android.packageinstaller.v2.model.InstallInstalling;
import com.android.packageinstaller.v2.model.InstallStage;
import com.android.packageinstaller.v2.model.InstallSuccess;
import com.android.packageinstaller.v2.model.InstallUserActionRequired;
import com.android.packageinstaller.v2.model.InstallVerificationFailure;
import com.android.packageinstaller.v2.ui.InstallActionListener;
import com.android.packageinstaller.v2.ui.UiUtil;
import com.android.packageinstaller.v2.viewmodel.InstallViewModel;

import java.util.List;

/**
 * The dialogFragment to handle the installation.
 */
public class InstallationFragment extends DialogFragment {

    public static final String LOG_TAG = InstallationFragment.class.getSimpleName();
    @NonNull
    private InstallActionListener mInstallActionListener;
    @NonNull
    private Dialog mDialog;

    private ImageView mAppIcon = null;
    private TextView mAppLabelTextView = null;
    private View mAppSnippet = null;
    private View mAppSnippetWithDevName = null;
    private ImageView mAppIconWithDevName = null;
    private TextView mAppLabelTextViewWithDevName = null;
    private TextView mAppDevNameTextViewWithDevName = null;
    private TextView mCustomMessageTextView = null;
    private View mCustomViewPanel = null;
    private ProgressBar mProgressBar = null;
    private ProgressBar mIndeterminateProgressBar = null;
    private View mProgressBarContainer = null;
    private View mTitleTemplate = null;
    private View mMoreDetailsClickableLayout = null;
    private View mMoreDetailsExpandedLayout = null;
    private boolean mIsMoreDetailsExpanded = false;
    private View mButtonPanel = null;

    private TextView mInstallWithoutVerifyingTextView = null;
    private TextView mMoreDetailsExpandedTextView = null;

    private boolean mIsRegisteredAppStoreUI = false;

    private TextView mInstallTitle = null;
    private Button mPositiveButtonOnRegisteredAppStoreUI = null;
    private Button mNegativeButtonOnRegisteredAppStoreUI = null;
    private View mRegisteredAppStoreFeaturesList = null;
    private TextView mRegisteredAppStorePermText = null;
    private TextView mRegisteredAppStoreReviewsText = null;

    private TextView mLearnMoreLink = null;
    private TextView mSeeStoreTermsLink = null;
    private View mStoreInformationLayout = null;
    private View mAppInformationCard = null;
    private View mDivider1 = null;
    private View mDivider2 = null;
    private View mThreeButtonUnknownSourceButtonGroup = null;
    private Button mButtonAlwaysAllow = null;
    private Button mButtonAllowOnce = null;
    private Button mButtonDontAllow = null;
    private TextView mThreeButtonUnknownSourceTitle = null;
    private View mThreeButtonUnknownSourceHeader = null;
    private ImageView mThreeButtonUnknownSourceHeaderIcon = null;


    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        mInstallActionListener = (InstallActionListener) context;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        final InstallStage installStage = getCurrentInstallStage();
        Log.i(LOG_TAG, "onCreateDialog installStage: "
                + installStage.getClass().getSimpleName()
                + " | stageCode: " + installStage.getStageCode());

        // Registered app store UI are displayed from as a bottom sheet dialog, different from other
        // cases where an alert dialog is displayed
        if (installStage instanceof InstallInstalling) {
            mIsRegisteredAppStoreUI = ((InstallInstalling) installStage)
                    .isInstallingRegisteredAppStore();
        } else if (installStage instanceof InstallUserActionRequired) {
            InstallUserActionRequired userActionRequired =
                    (InstallUserActionRequired) installStage;
            mIsRegisteredAppStoreUI = userActionRequired.isInstallingRegisteredAppStore()
                    && userActionRequired.getActionReason()
                            != InstallUserActionRequired
                                    .USER_ACTION_REASON_VERIFICATION_CONFIRMATION;
        } else if (installStage instanceof InstallSuccess) {
            mIsRegisteredAppStoreUI = ((InstallSuccess) installStage)
                    .isInstallingRegisteredAppStore();
        } else if (installStage instanceof InstallFailed) {
            mIsRegisteredAppStoreUI = ((InstallFailed) installStage)
                    .isInstallingRegisteredAppStore();
        }
        Context layoutContext = mIsRegisteredAppStoreUI
                ? new ContextThemeWrapper(
                        requireContext(), R.style.Theme_PackageInstaller_BottomSheetDialog)
                : requireContext();
        // There is no root view here. Ok to pass null view root
        @SuppressWarnings("InflateParams")
        View dialogView = LayoutInflater.from(layoutContext).inflate(
                UiUtil.getInstallationLayoutResId(layoutContext, mIsRegisteredAppStoreUI),
                null);
        mAppSnippet = dialogView.findViewById(R.id.app_snippet);
        if (mAppSnippet != null) {
            mAppIcon = mAppSnippet.findViewById(R.id.app_icon);
            mAppLabelTextView = mAppSnippet.findViewById(R.id.app_label);
        }

        mAppSnippetWithDevName = dialogView.findViewById(R.id.app_snippet_with_dev_name);
        if (mAppSnippetWithDevName != null) {
            mAppIconWithDevName = mAppSnippetWithDevName.findViewById(R.id.app_icon);
            mAppLabelTextViewWithDevName = mAppSnippetWithDevName.findViewById(R.id.app_label);
            mAppDevNameTextViewWithDevName = mAppSnippetWithDevName.findViewById(R.id.dev_name);
        }
        mTitleTemplate =
                dialogView.findViewById(UiUtil.getAlertDialogTitleTemplateId(requireContext()));
        mCustomViewPanel = dialogView.requireViewById(R.id.custom_view_panel);
        mIndeterminateProgressBar = dialogView.requireViewById(R.id.indeterminate_progress_bar);
        mProgressBar = dialogView.requireViewById(R.id.progress_bar);
        mProgressBarContainer = dialogView.findViewById(R.id.progress_bar_container);
        mCustomMessageTextView = dialogView.requireViewById(R.id.custom_message);
        mCustomMessageTextView.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        mMoreDetailsClickableLayout = dialogView.requireViewById(
                R.id.more_details_clickable_layout);
        mMoreDetailsExpandedLayout = dialogView.requireViewById(
                R.id.more_details_expanded_layout);
        mInstallWithoutVerifyingTextView = dialogView.requireViewById(
                R.id.install_without_verifying_text);
        mMoreDetailsExpandedTextView = dialogView.requireViewById(R.id.more_details_expanded_text);
        // The following elements will be present only if mIsRegisteredAppStoreUI is true
        if (mIsRegisteredAppStoreUI) {
            mInstallTitle = dialogView.requireViewById(R.id.install_title);
            mPositiveButtonOnRegisteredAppStoreUI = dialogView.requireViewById(
                    R.id.button_positive);
            mNegativeButtonOnRegisteredAppStoreUI = dialogView.requireViewById(
                    R.id.button_negative);
            mRegisteredAppStoreFeaturesList = dialogView.requireViewById(
                    R.id.registered_app_store_features_list);
            mRegisteredAppStorePermText = dialogView.requireViewById(
                    R.id.registered_app_store_perm_text);
            mRegisteredAppStoreReviewsText = dialogView.requireViewById(
                    R.id.registered_app_store_reviews_text);
            mLearnMoreLink = dialogView.requireViewById(R.id.learn_more_link);
            mSeeStoreTermsLink = dialogView.findViewById(R.id.see_store_terms_link);
            mStoreInformationLayout = dialogView.requireViewById(R.id.store_information_layout);
            mAppInformationCard = dialogView.findViewById(R.id.app_information_card);
            mDivider1 = dialogView.requireViewById(R.id.divider_1);
            mDivider2 = dialogView.requireViewById(R.id.divider_2);
        }
        // Three button screen is not shown if it's a registered app store
        if (!mIsRegisteredAppStoreUI && isThreeButtonScreenEnabled(requireContext())) {
            mButtonAlwaysAllow = dialogView.requireViewById(R.id.button_always_allow);
            mButtonDontAllow = dialogView.requireViewById(R.id.button_dont_allow);
            mButtonAllowOnce = dialogView.requireViewById(R.id.button_allow_once);
            mThreeButtonUnknownSourceButtonGroup =
                    dialogView.requireViewById(R.id.three_button_unknown_source_button_group);
            mThreeButtonUnknownSourceHeader =
                    dialogView.findViewById(R.id.three_button_unknown_source_header);
            mThreeButtonUnknownSourceHeaderIcon =
                    dialogView.findViewById(R.id.three_button_unknown_source_icon);
            mThreeButtonUnknownSourceTitle =
                    dialogView.findViewById(R.id.three_button_unknown_source_title);
        }

        String title = getString(R.string.title_install_staging);
        mDialog = UiUtil.getInstallationDialog(requireContext(), title, dialogView,
                R.string.button_install, R.string.button_cancel,
                /* positiveBtnListener= */ null,
                (dialog, which) -> {
                    mInstallActionListener.onNegativeResponse(installStage.getStageCode());
                }, mIsRegisteredAppStoreUI);
        return mDialog;
    }

    private InstallStage getCurrentInstallStage() {
        return new ViewModelProvider(requireActivity()).get(InstallViewModel.class)
                .getCurrentInstallStage().getValue();
    }

    private void logDialogAction(int stageCode, @StatsUtil.PiaDialogAction int action) {
        InstallViewModel viewModel =
                new ViewModelProvider(requireActivity()).get(InstallViewModel.class);
        viewModel.logDialogAction(stageCode, action);
    }

    private void startRecordingLatencyNextStage(int stageCode) {
        InstallViewModel viewModel =
                new ViewModelProvider(requireActivity()).get(InstallViewModel.class);
        viewModel.startRecordingNextStage(stageCode);
    }


    @Override
    public void onCancel(@NonNull DialogInterface dialog) {
        super.onCancel(dialog);
        mInstallActionListener.onNegativeResponse(getCurrentInstallStage().getStageCode());
    }

    @Override
    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    public void onStart() {
        super.onStart();
        updateUI();
    }

    @Override
    public void onPause() {
        super.onPause();
        // This prevents tapjacking since an overlay activity started in front of Pia will
        // cause Pia to be paused.
        Button button = UiUtil.getAlertDialogPositiveButton(mDialog);
        // If the button is not clickable, don't need to set enabled to false
        if (button != null && button.isClickable()) {
            button.setEnabled(false);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        Button button = UiUtil.getAlertDialogPositiveButton(mDialog);
        if (button != null) {
            button.setEnabled(true);
        }
    }

    /**
     * Update the UI based on the current install stage
     */
    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    public void updateUI() {
        if (!isAdded()) {
            return;
        }

        // Get the current install stage
        final InstallStage installStage = getCurrentInstallStage();
        Log.i(LOG_TAG, "updateUI " + LOG_TAG + "\n" + installStage.getStageCode());

        this.setCancelable(true);

        // When A11y is enabled, if there are no buttons in some cases E.g. installing,
        // the button panel should not be focused without any descriptions. Set the button
        // panel is not focusable to avoid it being focused.
        if (mButtonPanel == null) {
            if (mIsRegisteredAppStoreUI) {
                mButtonPanel = mDialog.requireViewById(R.id.button_panel);
            } else {
                mButtonPanel = mDialog.requireViewById(
                        UiUtil.getAlertDialogButtonPanelId(requireContext()));
            }
            mButtonPanel.setFocusable(false);
        }

        // show the title and reset the paddings of the custom message textview
        if (mTitleTemplate != null) {
            mTitleTemplate.setVisibility(View.VISIBLE);
            mCustomMessageTextView.setPadding(0, 0, 0, 0);
        }

        if (mButtonPanel != null) {
            mButtonPanel.setVisibility(View.VISIBLE);
        }

        // hide the more details layout by default
        mMoreDetailsClickableLayout.setVisibility(View.GONE);
        mMoreDetailsExpandedLayout.setVisibility(View.GONE);

        // Reset the paddings of the custom view panel
        final int paddingHorizontal = mCustomViewPanel.getPaddingStart();
        final int paddingTop = mCustomViewPanel.getPaddingTop();
        final int paddingBottom = mIsRegisteredAppStoreUI
                ? getResources().getDimensionPixelOffset(
                        R.dimen.bottom_sheet_custom_view_padding_bottom)
                : getResources().getDimensionPixelOffset(
                        R.dimen.alert_dialog_inner_padding);
        mCustomViewPanel.setPadding(paddingHorizontal, paddingTop,
                paddingHorizontal, paddingBottom);

        // Reset the movement method to avoid unexpected issue
        mCustomMessageTextView.setMovementMethod(null);

        // Hide the three buttons for User action unknown sources
        if (mThreeButtonUnknownSourceButtonGroup != null) {
            mThreeButtonUnknownSourceButtonGroup.setVisibility(View.GONE);
        }
        if (mThreeButtonUnknownSourceHeader != null) {
            mThreeButtonUnknownSourceHeader.setVisibility(View.GONE);
        }

        switch (installStage.getStageCode()) {
            case InstallStage.STAGE_ABORTED -> {
                updateInstallAbortedUI(mDialog, (InstallAborted) installStage);
            }
            case InstallStage.STAGE_FAILED -> {
                updateInstallFailedUI(mDialog, (InstallFailed) installStage);
            }
            case InstallStage.STAGE_INSTALLING -> {
                updateInstallInstallingUI(mDialog, (InstallInstalling) installStage);
            }
            case InstallStage.STAGE_STAGING -> {
                updateInstallStagingUI(mDialog);
            }
            case InstallStage.STAGE_SUCCESS -> {
                updateInstallSuccessUI(mDialog, (InstallSuccess) installStage);
            }
            case InstallStage.STAGE_USER_ACTION_REQUIRED -> {
                updateUserActionRequiredUI(mDialog, (InstallUserActionRequired) installStage);
            }
            case InstallStage.STAGE_VERIFICATION_FAILURE -> {
                updateVerificationFailureUI(mDialog, (InstallVerificationFailure) installStage);
            }
        }

        UiUtil.updateButtonBarLayoutIfNeeded(requireContext(), mDialog);
    }

    private void updateInstallAbortedUI(Dialog dialog, InstallAborted installStage) {
        startRecordingLatencyNextStage(PIA_INSTALL_ABORTED_SCREEN);
        mAppSnippet.setVisibility(View.GONE);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);

        mCustomMessageTextView.setVisibility(View.VISIBLE);

        // Set the message
        mCustomMessageTextView.setText(R.string.message_parse_failed);

        // Set the title
        dialog.setTitle(R.string.title_cant_install_app);

        // Hide the positive button
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            positiveButton.setVisibility(View.GONE);
        }

        // Set the negative button and the listener
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            UiUtil.applyOutlinedButtonStyle(requireContext(), negativeButton);
            negativeButton.setText(R.string.button_close);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_ABORTED_SCREEN, StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(
                        installStage.getActivityResultCode(), installStage.getResultIntent());
            });
        }
    }

    private void updateInstallFailedUI(Dialog dialog, InstallFailed installStage) {
        if (mIsRegisteredAppStoreUI) {
            updateInstallRegisteredAppStoreFailedUI(installStage);
            return;
        }
        startRecordingLatencyNextStage(PIA_INSTALL_STAGE_FAILED);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);

        mAppSnippet.setVisibility(View.VISIBLE);
        mCustomMessageTextView.setVisibility(View.VISIBLE);

        Log.i(LOG_TAG, "Installation status code: " + installStage.getLegacyCode());

        // Set the app icon and label
        mAppIcon.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextView.setText(installStage.getAppLabel());

        // Sometimes the A11y focus is on the button E.g. ADI. We should align the other cases.
        // Request the A11y focus on the app label.
        mAppLabelTextView.post(() -> mAppLabelTextView.performAccessibilityAction(
                    AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));

        int titleResId = R.string.title_install_failed_not_installed;
        String positiveButtonText = null;
        View.OnClickListener positiveButtonListener = null;

        switch (installStage.getLegacyCode()) {
            case PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_blocked);
                titleResId = R.string.title_install_failed_blocked;
            }
            case PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_conflict);
                titleResId = R.string.title_cant_install_app;
            }
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_incompatible);
                titleResId = R.string.title_install_failed_incompatible;
            }
            case PackageInstaller.STATUS_FAILURE_INVALID -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_invalid);
                titleResId = R.string.title_cant_install_app;
            }
            case PackageInstaller.STATUS_FAILURE_STORAGE -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_less_storage);
                titleResId = R.string.title_install_failed_less_storage;
                positiveButtonText = getString(R.string.button_manage_apps);
                positiveButtonListener = (view) -> {
                    logDialogAction(PIA_INSTALL_STAGE_FAILED, StatsUtil.ACTION_POSITIVE);
                    // Set clickable of the button to false to avoid the user clicks it
                    // more than once quickly
                    view.setClickable(false);
                    mInstallActionListener.sendManageAppsIntent();
                };
            }
            default -> {
                mCustomMessageTextView.setVisibility(View.GONE);
            }
        }

        // Set the title
        dialog.setTitle(titleResId);

        // Set the positive button and set the listener if needed
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            if (positiveButtonText == null) {
                positiveButton.setVisibility(View.GONE);
            } else {
                positiveButton.setVisibility(View.VISIBLE);
                UiUtil.applyFilledButtonStyle(requireContext(), positiveButton);
                positiveButton.setText(positiveButtonText);
                positiveButton.setFilterTouchesWhenObscured(true);
                positiveButton.setOnClickListener(positiveButtonListener);
            }
        }

        // Set the negative button and set the listener
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            UiUtil.applyOutlinedButtonStyle(requireContext(), negativeButton);
            negativeButton.setText(R.string.button_close);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_STAGE_FAILED, StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(installStage.getStageCode());
            });
        }
    }

    private void updateInstallInstallingUI(Dialog dialog, InstallInstalling installStage) {
        mCustomMessageTextView.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);

        mAppSnippet.setVisibility(View.VISIBLE);
        mIndeterminateProgressBar.setVisibility(View.VISIBLE);
        if (mProgressBarContainer != null) {
            mProgressBarContainer.setVisibility(View.VISIBLE);
        }

        // Update the padding of the custom view panel
        final int paddingHorizontal = mCustomViewPanel.getPaddingStart();
        final int paddingTop = mCustomViewPanel.getPaddingTop();
        final int paddingBottom = 0;
        mCustomViewPanel.setPadding(paddingHorizontal, paddingTop,
                paddingHorizontal, paddingBottom);

        // Set the app icon, label and progress bar

        mAppIcon.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextView.setText(installStage.getAppLabel());

        // Set the title
        final int titleResId = installStage.isAppUpdating()
                ? R.string.title_updating : R.string.title_installing;

        if (mIsRegisteredAppStoreUI) {
            mAppSnippet.setVisibility(View.VISIBLE);
            if (mAppSnippetWithDevName != null) {
                mAppSnippetWithDevName.setVisibility(View.GONE);
            }
            mInstallTitle.setText(titleResId);

            // Hide registered app store specific views
            if (mRegisteredAppStoreFeaturesList != null) {
                mRegisteredAppStoreFeaturesList.setVisibility(View.GONE);
            }
            if (mStoreInformationLayout != null) {
                mStoreInformationLayout.setVisibility(View.GONE);
            }
            if (mDivider1 != null) {
                mDivider1.setVisibility(View.GONE);
            }
            if (mDivider2 != null) {
                mDivider2.setVisibility(View.GONE);
            }
            if (mAppInformationCard != null) {
                mAppInformationCard.setBackgroundResource(R.drawable.bottom_sheet_card_background);
            }

            // Hide bottom sheet buttons
            if (mButtonPanel != null) {
                mButtonPanel.setVisibility(View.GONE);
            }
            if (mPositiveButtonOnRegisteredAppStoreUI != null) {
                mPositiveButtonOnRegisteredAppStoreUI.setVisibility(View.GONE);
            }
            if (mNegativeButtonOnRegisteredAppStoreUI != null) {
                mNegativeButtonOnRegisteredAppStoreUI.setVisibility(View.GONE);
            }
        } else {
            dialog.setTitle(titleResId);

            // Hide the buttons
            Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
            if (positiveButton != null) {
                positiveButton.setVisibility(View.GONE);
            }
            Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
            if (negativeButton != null) {
                negativeButton.setVisibility(View.GONE);
            }
        }

        // Cancelable is false
        this.setCancelable(false);
    }

    private void updateInstallStagingUI(@NonNull Dialog dialog) {
        mAppSnippet.setVisibility(View.GONE);
        mCustomMessageTextView.setVisibility(View.GONE);
        mIndeterminateProgressBar.setVisibility(View.GONE);

        mProgressBar.setVisibility(View.VISIBLE);

        // Set the title
        dialog.setTitle(R.string.title_install_staging);

        // Set the progress bar
        mProgressBar.setProgress(0);

        // Hide the positive button
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            positiveButton.setVisibility(View.GONE);
        }

        // Set the negative button
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            UiUtil.applyOutlinedButtonStyle(requireContext(), negativeButton);
            negativeButton.setText(R.string.button_cancel);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_STAGE_STAGING, StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(InstallStage.STAGE_STAGING);
            });
        }

        this.setCancelable(false);
    }

    private void updateInstallSuccessUI(Dialog dialog, InstallSuccess installStage) {
        if (mIsRegisteredAppStoreUI) {
            // If we're installing a registered app store, there is a different UI that needs
            // to be displayed for the install success.
            updateInstallRegisteredAppStoreSuccessUI(dialog, installStage);
            return;
        }
        mCustomMessageTextView.setVisibility(View.GONE);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);

        mAppSnippet.setVisibility(View.VISIBLE);

        // Set the app icon and label
        mAppIcon.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextView.setText(installStage.getAppLabel());

        // Set the title
        final int titleResId = installStage.isAppUpdating()
                ? R.string.title_updated : R.string.title_installed;
        dialog.setTitle(titleResId);

        // If there is an activity entry, show the positive button
        final Intent resultIntent = installStage.getResultIntent();
        boolean hasEntry = false;
        if (resultIntent != null) {
            final List<ResolveInfo> list =
                    requireContext().getPackageManager().queryIntentActivities(resultIntent, 0);
            if (!list.isEmpty()) {
                hasEntry = true;
            }
        }

        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            if (hasEntry) {
                positiveButton.setVisibility(View.VISIBLE);
                UiUtil.applyFilledButtonStyle(requireContext(), positiveButton);
                positiveButton.setText(R.string.button_open);
                positiveButton.setOnClickListener(view -> {
                    logDialogAction(PIA_INSTALL_STAGE_SUCCESS, StatsUtil.ACTION_POSITIVE);
                    Log.i(LOG_TAG, "Finished installing and launching "
                            + installStage.getAppLabel());
                    // Set clickable of the button to false to avoid the user clicks it
                    // more than once quickly
                    view.setClickable(false);
                    mInstallActionListener.openInstalledApp(resultIntent);
                });
            } else {
                positiveButton.setVisibility(View.GONE);
            }
        }

        // Show the Done button
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            UiUtil.applyOutlinedButtonStyle(requireContext(), negativeButton);
            negativeButton.setText(R.string.button_done);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_STAGE_SUCCESS, StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(installStage.getStageCode());
            });
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private void updateUserActionRequiredUI(Dialog dialog, InstallUserActionRequired installStage) {
        switch (installStage.getActionReason()) {
            case InstallUserActionRequired.USER_ACTION_REASON_INSTALL_CONFIRMATION -> {
                if (installStage.getRegisteredAppStoreInfo() != null) {
                    // If we're installing a registered app store, there is a different UI
                    // that needs to be displayed for user confirmation.
                    updateInstallRegisteredAppStoreConfirmationUI(dialog, installStage);
                } else {
                    updateInstallConfirmationUI(dialog, installStage);
                }
            }
            case InstallUserActionRequired.USER_ACTION_REASON_UNKNOWN_SOURCE -> {
                updateUnknownSourceUI(dialog, installStage);
            }
            case InstallUserActionRequired.USER_ACTION_REASON_ANONYMOUS_SOURCE -> {
                updateAnonymousSourceUI(dialog, installStage);
            }
            case InstallUserActionRequired.USER_ACTION_REASON_VERIFICATION_CONFIRMATION -> {
                updateVerificationConfirmationUI(dialog, installStage);
            }
        }
    }

    private void updateUnknownSourceUI(Dialog dialog, InstallUserActionRequired installStage) {
        if (isThreeButtonScreenEnabled(requireContext())) {
            updateUnknownSourceThreeButton(dialog, installStage);
            return;
        }
        startRecordingLatencyNextStage(PIA_INSTALL_UNKNOWN_SOURCE_SCREEN);

        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);

        mAppSnippet.setVisibility(View.VISIBLE);
        mCustomMessageTextView.setVisibility(View.VISIBLE);

        // Set the app icon and label
        mAppIcon.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextView.setText(installStage.getAppLabel());

        // Set the title and the message
        dialog.setTitle(R.string.title_unknown_source_blocked);
        mCustomMessageTextView.setText(R.string.message_external_source_blocked);

        // Set the button be a text button and set the listener
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            positiveButton.setVisibility(View.VISIBLE);
            UiUtil.applyTextButtonStyle(requireContext(), positiveButton);
            positiveButton.setText(R.string.external_sources_settings);
            positiveButton.setFilterTouchesWhenObscured(true);
            positiveButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_UNKNOWN_SOURCE_SCREEN, StatsUtil.ACTION_POSITIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.sendUnknownAppsIntent(
                        installStage.getUnknownSourcePackageName(), true);
            });
        }

        // Set the button be a text button and set the listener
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            UiUtil.applyTextButtonStyle(requireContext(), negativeButton);
            negativeButton.setText(R.string.button_cancel);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_UNKNOWN_SOURCE_SCREEN, StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(installStage.getStageCode());
            });
        }
    }

    private void updateUnknownSourceThreeButton(
            Dialog dialog, InstallUserActionRequired installStage) {
        startRecordingLatencyNextStage(
                PIA_INSTALL_STAGE_INSTALL_UNKNOWN_APP_THREE_BUTTON_DIALOG_SCREEN);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);
        // Hide standard horizontal app snippet
        mAppSnippet.setVisibility(View.GONE);
        mCustomMessageTextView.setVisibility(View.VISIBLE);
        // Hide the standard negative/cancel button
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.GONE);
        }
        // Hide the standard positive button
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            positiveButton.setVisibility(View.GONE);
        }
        if (mButtonPanel != null) {
            mButtonPanel.setVisibility(View.GONE);
        }

        mTitleTemplate =
                dialog.findViewById(UiUtil.getAlertDialogTitleTemplateId(requireContext()));
        if (mTitleTemplate != null) {
            mTitleTemplate.setVisibility(View.GONE);
        }


        // Find and populate the custom centered XML header
        if (mThreeButtonUnknownSourceHeader != null) {
            mThreeButtonUnknownSourceHeader.setVisibility(View.VISIBLE);
            mThreeButtonUnknownSourceTitle.setVisibility(View.VISIBLE);
            mThreeButtonUnknownSourceHeaderIcon.setVisibility(View.VISIBLE);

            String titleString = getString(
                    R.string.title_three_button_unknown_source,
                    TextUtils.htmlEncode(installStage.getAppLabel()));
            mThreeButtonUnknownSourceTitle.setText(
                    Html.fromHtml(titleString, Html.FROM_HTML_MODE_LEGACY));
        }

        String settings = getString(R.string.button_settings_inline);
        String message = getString(R.string.message_three_button_unknown_source, settings);
        SpannableString spannable = new SpannableString(message);
        int start = message.lastIndexOf(settings);
        if (start != -1) {
            int end = start + settings.length();
            spannable.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    // Set clickable of the button to false to avoid the user clicks it more than
                    // once quickly.
                    widget.setClickable(false);
                    mInstallActionListener.sendUnknownAppsIntent(
                            installStage.getUnknownSourcePackageName(), false);
                }

                @Override
                public void updateDrawState(@NonNull TextPaint ds) {
                    super.updateDrawState(ds);
                    ds.setColor(requireContext().getColor(R.color.onSurfaceVariantColor));
                }
            }, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        mCustomMessageTextView.setText(spannable);
        mCustomMessageTextView.setMovementMethod(LinkMovementMethod.getInstance());

        if (mThreeButtonUnknownSourceButtonGroup != null) {
            mThreeButtonUnknownSourceButtonGroup.setVisibility(View.VISIBLE);
        }
        mButtonAlwaysAllow.setVisibility(View.VISIBLE);
        mButtonAlwaysAllow.setFilterTouchesWhenObscured(true);
        UiUtil.applyFilledButtonStyle(requireContext(), mButtonAlwaysAllow);
        mButtonAlwaysAllow.setOnClickListener(view -> {
            logDialogAction(
                    PIA_INSTALL_STAGE_INSTALL_UNKNOWN_APP_THREE_BUTTON_DIALOG_SCREEN,
                    StatsUtil.ACTION_POSITIVE);
            view.setClickable(false);
            mInstallActionListener.onAlwaysAllowInstallForUnknownSource();
        });

        mButtonAllowOnce.setVisibility(View.VISIBLE);
        mButtonAllowOnce.setFilterTouchesWhenObscured(true);
        UiUtil.applyFilledButtonStyle(requireContext(), mButtonAllowOnce);
        mButtonAllowOnce.setOnClickListener(view -> {
            logDialogAction(
                    PIA_INSTALL_STAGE_INSTALL_UNKNOWN_APP_THREE_BUTTON_DIALOG_SCREEN,
                    StatsUtil.ACTION_NEUTRAL);
            view.setClickable(false);
            mInstallActionListener.onAllowOnceForUnknownSources();
        });

        mButtonDontAllow.setVisibility(View.VISIBLE);
        mButtonDontAllow.setFilterTouchesWhenObscured(true);
        UiUtil.applyFilledButtonStyle(requireContext(), mButtonDontAllow);
        mButtonDontAllow.setOnClickListener(view -> {
            logDialogAction(
                    PIA_INSTALL_STAGE_INSTALL_UNKNOWN_APP_THREE_BUTTON_DIALOG_SCREEN,
                    StatsUtil.ACTION_NEGATIVE);
            view.setClickable(false);
            mInstallActionListener.onNegativeResponse(installStage.getStageCode());
        });
    }

    private void updateAnonymousSourceUI(Dialog dialog, InstallUserActionRequired installStage) {
        startRecordingLatencyNextStage(PIA_INSTALL_STAGE_ANONYMOUS_APP_SCREEN);

        mAppSnippet.setVisibility(View.GONE);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);

        mCustomMessageTextView.setVisibility(View.VISIBLE);

        // Hide the title and set the message
        mCustomMessageTextView.setText(R.string.message_anonymous_source_warning);
        dialog.setTitle("");
        mTitleTemplate =
                dialog.findViewById(UiUtil.getAlertDialogTitleTemplateId(requireContext()));
        if (mTitleTemplate != null) {
            mTitleTemplate.setVisibility(View.GONE);
            final int expectedSpace =
                    getResources().getDimensionPixelOffset(R.dimen.alert_dialog_inner_padding);
            final int currentSpace =
                    getResources().getDimensionPixelOffset(R.dimen.dialog_inter_element_margin);
            mCustomMessageTextView.setPadding(0, expectedSpace - currentSpace, 0, 0);
        }

        // Set the button be a text button and set the listener
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            positiveButton.setVisibility(View.VISIBLE);
            UiUtil.applyTextButtonStyle(requireContext(), positiveButton);
            positiveButton.setText(R.string.button_continue);
            positiveButton.setFilterTouchesWhenObscured(true);
            positiveButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_STAGE_ANONYMOUS_APP_SCREEN, StatsUtil.ACTION_POSITIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onPositiveResponse(
                        InstallUserActionRequired.USER_ACTION_REASON_ANONYMOUS_SOURCE);
            });
        }

        // Set the button be a text button and set the listener
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            UiUtil.applyTextButtonStyle(requireContext(), negativeButton);
            negativeButton.setText(R.string.button_cancel);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_STAGE_ANONYMOUS_APP_SCREEN, StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(installStage.getStageCode());
            });
        }
    }

    private void updateInstallConfirmationUI(Dialog dialog,
            InstallUserActionRequired installStage) {
        startRecordingLatencyNextStage(PIA_INSTALL_STAGE_INSTALL_CONFIRMATION);
        mCustomMessageTextView.setVisibility(View.GONE);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);

        mAppSnippet.setVisibility(View.VISIBLE);

        // Set the app icon and label
        mAppIcon.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextView.setText(installStage.getAppLabel());

        // Set the title and the message
        String title = null;
        int positiveBtnTextRes = 0;
        boolean isUpdateOwnerShip = false;
        if (installStage.isAppUpdating()) {
            final String existingUpdateOwnerLabel =
                    installStage.getExistingUpdateOwnerLabel(requireContext());
            final String requestedUpdateOwnerLabel =
                    installStage.getRequestedUpdateOwnerLabel(requireContext());
            if (existingUpdateOwnerLabel != null && requestedUpdateOwnerLabel != null) {
                isUpdateOwnerShip = true;
                title = getString(R.string.title_update_ownership_change,
                        requestedUpdateOwnerLabel);
                positiveBtnTextRes = R.string.button_update_anyway;
                mCustomMessageTextView.setVisibility(View.VISIBLE);
                String updateOwnerString = getString(R.string.message_update_owner_change,
                        existingUpdateOwnerLabel);
                mCustomMessageTextView.setText(
                        Html.fromHtml(updateOwnerString, Html.FROM_HTML_MODE_LEGACY));
            } else {
                title = getString(R.string.title_update);
                positiveBtnTextRes = R.string.button_update;
            }
        } else {
            title = getString(R.string.title_install);
            positiveBtnTextRes = R.string.button_install;
        }
        dialog.setTitle(title);

        // Set the button and the listener
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            positiveButton.setVisibility(View.VISIBLE);
            if (isUpdateOwnerShip) {
                UiUtil.applyTextButtonStyle(requireContext(), positiveButton);
            } else {
                UiUtil.applyFilledButtonStyle(requireContext(), positiveButton);
            }
            positiveButton.setText(positiveBtnTextRes);
            positiveButton.setFilterTouchesWhenObscured(true);
            positiveButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_STAGE_INSTALL_CONFIRMATION, StatsUtil.ACTION_POSITIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onPositiveResponse(
                        InstallUserActionRequired.USER_ACTION_REASON_INSTALL_CONFIRMATION);
            });
        }

        // Set the button and the listener
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            if (isUpdateOwnerShip) {
                UiUtil.applyTextButtonStyle(requireContext(), negativeButton);
            } else {
                UiUtil.applyOutlinedButtonStyle(requireContext(), negativeButton);
            }
            negativeButton.setText(R.string.button_cancel);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_STAGE_INSTALL_CONFIRMATION, StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(installStage.getStageCode());
            });
        }
    }

    private void updateInstallRegisteredAppStoreConfirmationUI(Dialog dialog,
            InstallUserActionRequired installStage) {
        startRecordingLatencyNextStage(PIA_INSTALL_STAGE_REGISTERED_APP_STORE_CONFIRMATION_SCREEN);
        mCustomMessageTextView.setVisibility(View.GONE);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);

        mAppSnippet.setVisibility(View.GONE);
        if (mAppSnippetWithDevName != null) {
            mAppSnippetWithDevName.setVisibility(View.VISIBLE);
        }
        mAppIconWithDevName.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextViewWithDevName.setText(installStage.getAppLabel());

        String devName = installStage.getDeveloperName();
        if (devName != null) {
            devName = devName.replace("\\", "").trim();
        }
        if (mAppDevNameTextViewWithDevName != null) {
            if (devName != null && !devName.isEmpty()) {
                mAppDevNameTextViewWithDevName.setText(devName);
                mAppDevNameTextViewWithDevName.setVisibility(View.VISIBLE);
            } else {
                mAppDevNameTextViewWithDevName.setVisibility(View.GONE);
            }
        }

        final int titleResId = installStage.isAppUpdating()
                ? R.string.title_registered_app_store_update_confirmation
                : R.string.title_registered_app_store_confirmation;
        mInstallTitle.setText(titleResId);

        // Show new registered app store UI elements
        mRegisteredAppStoreFeaturesList.setVisibility(View.VISIBLE);
        if (mRegisteredAppStorePermText != null) {
            final int permTextResId = installStage.isAppUpdating()
                    ? R.string.registered_app_store_perm_install_manage_update
                    : R.string.registered_app_store_perm_install_manage;
            mRegisteredAppStorePermText.setText(permTextResId);
        }
        if (mDivider1 != null) {
            mDivider1.setVisibility(View.VISIBLE);
        }
        if (mAppInformationCard != null) {
            mAppInformationCard.setBackgroundResource(
                    R.drawable.bottom_sheet_card_top_section_background);
        }
        if (mProgressBarContainer != null) {
            mProgressBarContainer.setVisibility(View.GONE);
        }
        if (mButtonPanel != null) {
            mButtonPanel.setVisibility(View.VISIBLE);
        }

        // Set text for reviews managed item
        if (devName != null && !devName.isEmpty()) {
            mRegisteredAppStoreReviewsText.setText(
                    getString(R.string.registered_app_store_reviews_managed, devName));
        } else {
            mRegisteredAppStoreReviewsText.setText(
                    R.string.registered_app_store_reviews_managed_no_dev_name);
        }

        // Format links with primary accent color
        int primaryColor = requireContext().getColor(R.color.primaryColor);

        boolean isLearnMoreVisible = false;
        if (mLearnMoreLink != null) {
            String learnMoreLink = getRegisteredAppStoreHelpUrl();
            if (!TextUtils.isEmpty(learnMoreLink)) {
                CharSequence aboutText = requireContext().getText(
                        R.string.registered_app_store_about_registered_stores);
                SpannableStringBuilder learnMoreSpannable = new SpannableStringBuilder(aboutText);
                Annotation[] annotations = learnMoreSpannable.getSpans(0,
                        learnMoreSpannable.length(), Annotation.class);
                for (Annotation annotation : annotations) {
                    if ("link".equals(annotation.getValue())) {
                        int start = learnMoreSpannable.getSpanStart(annotation);
                        int end = learnMoreSpannable.getSpanEnd(annotation);
                        learnMoreSpannable.setSpan(new URLSpan(learnMoreLink),
                                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        learnMoreSpannable.setSpan(new ForegroundColorSpan(primaryColor),
                                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                mLearnMoreLink.setText(learnMoreSpannable);
                mLearnMoreLink.setMovementMethod(LinkMovementMethod.getInstance());
                mLearnMoreLink.setVisibility(View.VISIBLE);
                isLearnMoreVisible = true;
            } else {
                mLearnMoreLink.setVisibility(View.GONE);
            }
        }

        boolean isSeeTermsVisible = false;
        if (mSeeStoreTermsLink != null) {
            if (installStage.getLink() != null) {
                mSeeStoreTermsLink.setVisibility(View.VISIBLE);
                mSeeStoreTermsLink.setText(R.string.see_store_terms_policies_support);
                mSeeStoreTermsLink.setTextColor(primaryColor);
                mSeeStoreTermsLink.setPaintFlags(
                        mSeeStoreTermsLink.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
                mSeeStoreTermsLink.setOnClickListener(v -> {
                    Intent intent = new Intent(Intent.ACTION_VIEW,
                            Uri.parse(installStage.getLink().toString()));
                    startActivity(intent);
                });
                isSeeTermsVisible = true;
            } else {
                mSeeStoreTermsLink.setVisibility(View.GONE);
            }
        }

        // The store information section is shown if either Learn more URL or developer URL is
        // available, or both are available.
        boolean hasStoreInformation = isLearnMoreVisible || isSeeTermsVisible;
        if (mStoreInformationLayout != null) {
            mStoreInformationLayout.setVisibility(
                    hasStoreInformation ? View.VISIBLE : View.GONE);
        }
        if (mDivider2 != null) {
            mDivider2.setVisibility(
                    hasStoreInformation ? View.VISIBLE : View.GONE);
        }
        if (mRegisteredAppStoreFeaturesList != null) {
            mRegisteredAppStoreFeaturesList.setBackgroundResource(
                    hasStoreInformation
                            ? R.drawable.bottom_sheet_card_section_background
                            : R.drawable.bottom_sheet_card_bottom_section_background);
        }

        final int positiveBtnTextRes = installStage.isAppUpdating()
                ? R.string.button_update : R.string.button_install;
        mPositiveButtonOnRegisteredAppStoreUI.setText(positiveBtnTextRes);
        UiUtil.applyFilledButtonStyle(requireContext(), mPositiveButtonOnRegisteredAppStoreUI);
        mPositiveButtonOnRegisteredAppStoreUI.setFilterTouchesWhenObscured(true);
        mPositiveButtonOnRegisteredAppStoreUI.setOnClickListener(view -> {
            logDialogAction(
                    PIA_INSTALL_STAGE_REGISTERED_APP_STORE_CONFIRMATION_SCREEN,
                    StatsUtil.ACTION_POSITIVE);
            view.setClickable(false);
            mInstallActionListener.onPositiveResponse(
                    InstallUserActionRequired.USER_ACTION_REASON_INSTALL_CONFIRMATION);
        });

        mNegativeButtonOnRegisteredAppStoreUI.setText(R.string.button_cancel);
        UiUtil.applyOutlinedButtonStyle(requireContext(),
                mNegativeButtonOnRegisteredAppStoreUI);
        mNegativeButtonOnRegisteredAppStoreUI.setOnClickListener(view -> {
            logDialogAction(
                    PIA_INSTALL_STAGE_REGISTERED_APP_STORE_CONFIRMATION_SCREEN,
                    StatsUtil.ACTION_NEGATIVE);
            view.setClickable(false);
            mInstallActionListener.onNegativeResponse(installStage.getStageCode());
        });
    }

    private void updateInstallRegisteredAppStoreSuccessUI(Dialog dialog,
            InstallSuccess installStage) {
        startRecordingLatencyNextStage(PIA_INSTALL_STAGE_REGISTERED_APP_STORE_SUCCESS_SCREEN);
        mCustomMessageTextView.setVisibility(View.GONE);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);
        if (mProgressBarContainer != null) {
            mProgressBarContainer.setVisibility(View.GONE);
        }
        if (mButtonPanel != null) {
            mButtonPanel.setVisibility(View.VISIBLE);
        }

        mAppSnippet.setVisibility(View.VISIBLE);
        if (mAppSnippetWithDevName != null) {
            mAppSnippetWithDevName.setVisibility(View.GONE);
        }
        mAppIcon.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextView.setText(installStage.getAppLabel());

        if (mRegisteredAppStoreFeaturesList != null) {
            mRegisteredAppStoreFeaturesList.setVisibility(View.GONE);
        }
        if (mStoreInformationLayout != null) {
            mStoreInformationLayout.setVisibility(View.GONE);
        }
        if (mDivider1 != null) {
            mDivider1.setVisibility(View.GONE);
        }
        if (mDivider2 != null) {
            mDivider2.setVisibility(View.GONE);
        }
        if (mAppInformationCard != null) {
            mAppInformationCard.setBackgroundResource(R.drawable.bottom_sheet_card_background);
        }

        // Set the title
        final int titleResId = installStage.isAppUpdating()
                ? R.string.title_store_updated : R.string.title_store_installed;
        mInstallTitle.setText(titleResId);

        // If there is an activity entry, show the positive button
        final Intent resultIntent = installStage.getResultIntent();
        boolean hasEntry = false;
        if (resultIntent != null) {
            final List<ResolveInfo> list =
                    requireContext().getPackageManager().queryIntentActivities(resultIntent, 0);
            if (!list.isEmpty()) {
                hasEntry = true;
            }
        }

        if (hasEntry) {
            mPositiveButtonOnRegisteredAppStoreUI.setVisibility(View.VISIBLE);
            mPositiveButtonOnRegisteredAppStoreUI.setText(R.string.button_open);
            UiUtil.applyFilledButtonStyle(requireContext(),
                    mPositiveButtonOnRegisteredAppStoreUI);
            mPositiveButtonOnRegisteredAppStoreUI.setOnClickListener(view -> {
                logDialogAction(
                        PIA_INSTALL_STAGE_REGISTERED_APP_STORE_SUCCESS_SCREEN,
                        StatsUtil.ACTION_POSITIVE);
                Log.i(LOG_TAG, "Finished installing and launching "
                        + installStage.getAppLabel());
                view.setClickable(false);
                mInstallActionListener.openInstalledApp(resultIntent);
            });
        } else {
            mPositiveButtonOnRegisteredAppStoreUI.setVisibility(View.GONE);
        }

        mNegativeButtonOnRegisteredAppStoreUI.setVisibility(View.VISIBLE);
        mNegativeButtonOnRegisteredAppStoreUI.setText(R.string.done);
        UiUtil.applyOutlinedButtonStyle(requireContext(),
                mNegativeButtonOnRegisteredAppStoreUI);
        mNegativeButtonOnRegisteredAppStoreUI.setOnClickListener(view -> {
            logDialogAction(
                    PIA_INSTALL_STAGE_REGISTERED_APP_STORE_SUCCESS_SCREEN,
                    StatsUtil.ACTION_NEGATIVE);
            view.setClickable(false);
            mInstallActionListener.onNegativeResponse(installStage.getStageCode());
        });
    }

    private void updateInstallRegisteredAppStoreFailedUI(InstallFailed installStage) {
        startRecordingLatencyNextStage(PIA_INSTALL_STAGE_REGISTERED_APP_STORE_FAILED_SCREEN);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);
        if (mProgressBarContainer != null) {
            mProgressBarContainer.setVisibility(View.GONE);
        }
        if (mButtonPanel != null) {
            mButtonPanel.setVisibility(View.VISIBLE);
        }

        mAppSnippet.setVisibility(View.VISIBLE);
        if (mAppSnippetWithDevName != null) {
            mAppSnippetWithDevName.setVisibility(View.GONE);
        }
        mAppIcon.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextView.setText(installStage.getAppLabel());

        if (mRegisteredAppStoreFeaturesList != null) {
            mRegisteredAppStoreFeaturesList.setVisibility(View.GONE);
        }
        if (mStoreInformationLayout != null) {
            mStoreInformationLayout.setVisibility(View.GONE);
        }
        if (mDivider1 != null) {
            mDivider1.setVisibility(View.GONE);
        }
        if (mDivider2 != null) {
            mDivider2.setVisibility(View.GONE);
        }
        if (mAppInformationCard != null) {
            mAppInformationCard.setBackgroundResource(R.drawable.bottom_sheet_card_background);
        }

        mCustomMessageTextView.setVisibility(View.VISIBLE);

        Log.i(LOG_TAG, "Installation status code: " + installStage.getLegacyCode());

        int titleResId = installStage.isAppUpdating()
                ? R.string.title_store_failed_not_updated
                : R.string.title_store_failed_not_installed;
        String positiveButtonText = null;
        View.OnClickListener positiveButtonListener = null;

        switch (installStage.getLegacyCode()) {
            case PackageInstaller.STATUS_FAILURE_BLOCKED -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_blocked);
                titleResId = R.string.title_install_failed_blocked;
            }
            case PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_conflict);
                titleResId = R.string.title_cant_install_app;
            }
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_incompatible);
                titleResId = R.string.title_install_failed_incompatible;
            }
            case PackageInstaller.STATUS_FAILURE_INVALID -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_invalid);
                titleResId = R.string.title_cant_install_app;
            }
            case PackageInstaller.STATUS_FAILURE_STORAGE -> {
                mCustomMessageTextView.setText(R.string.message_install_failed_less_storage);
                titleResId = R.string.title_install_failed_less_storage;
                positiveButtonText = getString(R.string.button_manage_apps);
                positiveButtonListener = (view) -> {
                    logDialogAction(
                            PIA_INSTALL_STAGE_REGISTERED_APP_STORE_FAILED_SCREEN,
                            StatsUtil.ACTION_POSITIVE);
                    view.setClickable(false);
                    mInstallActionListener.sendManageAppsIntent();
                };
            }
            default -> {
                mCustomMessageTextView.setVisibility(View.GONE);
            }
        }

        mInstallTitle.setText(titleResId);

        if (positiveButtonText == null) {
            if (mPositiveButtonOnRegisteredAppStoreUI != null) {
                mPositiveButtonOnRegisteredAppStoreUI.setVisibility(View.GONE);
            }
        } else {
            if (mPositiveButtonOnRegisteredAppStoreUI != null) {
                mPositiveButtonOnRegisteredAppStoreUI.setVisibility(View.VISIBLE);
                UiUtil.applyFilledButtonStyle(requireContext(),
                        mPositiveButtonOnRegisteredAppStoreUI);
                mPositiveButtonOnRegisteredAppStoreUI.setText(positiveButtonText);
                mPositiveButtonOnRegisteredAppStoreUI.setFilterTouchesWhenObscured(true);
                mPositiveButtonOnRegisteredAppStoreUI.setOnClickListener(positiveButtonListener);
            }
        }

        if (mNegativeButtonOnRegisteredAppStoreUI != null) {
            mNegativeButtonOnRegisteredAppStoreUI.setVisibility(View.VISIBLE);
            mNegativeButtonOnRegisteredAppStoreUI.setText(R.string.button_close);
            UiUtil.applyOutlinedButtonStyle(requireContext(),
                    mNegativeButtonOnRegisteredAppStoreUI);
            mNegativeButtonOnRegisteredAppStoreUI.setOnClickListener(view -> {
                logDialogAction(
                        PIA_INSTALL_STAGE_REGISTERED_APP_STORE_FAILED_SCREEN,
                        StatsUtil.ACTION_NEGATIVE);
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(installStage.getStageCode());
            });
        }
    }


    /**
     * Set the progress of the progress bar
     */
    public void setProgress(int progress) {
        if (mProgressBar != null) {
            mProgressBar.setProgress(progress);
        }
    }

    private void updateVerificationFailureUI(Dialog dialog,
            InstallVerificationFailure installStage) {
        startRecordingLatencyNextStage(PIA_INSTALL_STAGE_VERIFICATION_FAILURE);
        mAppSnippet.setVisibility(View.GONE);
        mCustomMessageTextView.setVisibility(View.VISIBLE);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);
        // Disable clicking outside of the dialog
        this.setCancelable(false);

        final int verificationUserActionNeededReason = installStage.getFailureReason();
        // For failure case, use strings for policy DEVELOPER_VERIFICATION_POLICY_BLOCK_FAIL_CLOSED
        final int verificationPolicy = DEVELOPER_VERIFICATION_POLICY_BLOCK_FAIL_CLOSED;

        // Set title and main message
        int titleResId = getVerificationConfirmationTitleResourceId(
                verificationUserActionNeededReason);
        int msgResId = getVerificationConfirmationMessageResourceId(
                verificationUserActionNeededReason, verificationPolicy,
                installStage.isAppUpdating());
        dialog.setTitle(titleResId);
        mCustomMessageTextView.setText(
                Html.fromHtml(getString(msgResId), Html.FROM_HTML_MODE_LEGACY));
        mCustomMessageTextView.setMovementMethod(LinkMovementMethod.getInstance());

        // Set negative button
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            negativeButton.setText(R.string.ok);
            negativeButton.setFilterTouchesWhenObscured(true);
            UiUtil.applyOutlinedButtonStyle(requireContext(), negativeButton);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(PIA_INSTALL_STAGE_VERIFICATION_FAILURE, StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onNegativeResponse(installStage.getStageCode());
            });
        }

        // Hide the positive button
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            positiveButton.setVisibility(View.GONE);
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private void updateVerificationConfirmationUI(Dialog dialog,
            InstallUserActionRequired installStage) {
        startRecordingLatencyNextStage(PIA_UPDATE_STAGE_VERIFICATION_CONFIRMATION_REQUIRED);
        mAppSnippet.setVisibility(View.VISIBLE);
        mCustomMessageTextView.setVisibility(View.VISIBLE);
        mIndeterminateProgressBar.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);
        // Disable clicking outside of the dialog
        this.setCancelable(false);

        mAppIcon.setImageDrawable(installStage.getAppIcon());
        mAppLabelTextView.setText(installStage.getAppLabel());

        PackageInstaller.DeveloperVerificationUserConfirmationInfo verificationInfo =
                installStage.getVerificationInfo();
        assert verificationInfo != null;
        int verificationUserActionNeededReason = verificationInfo.getUserActionNeededReason();
        int verificationPolicy = verificationInfo.getVerificationPolicy();

        // Set title and main message
        int titleResId = getVerificationConfirmationTitleResourceId(
                verificationUserActionNeededReason);
        int msgResId = getVerificationConfirmationMessageResourceId(
                verificationUserActionNeededReason, verificationPolicy,
                installStage.isAppUpdating());
        dialog.setTitle(titleResId);
        mCustomMessageTextView.setText(
                Html.fromHtml(getString(msgResId), Html.FROM_HTML_MODE_LEGACY));
        mCustomMessageTextView.setMovementMethod(LinkMovementMethod.getInstance());

        // Set negative button
        Button negativeButton = UiUtil.getAlertDialogNegativeButton(dialog);
        if (negativeButton != null) {
            negativeButton.setVisibility(View.VISIBLE);
            negativeButton.setText(R.string.ok);
            negativeButton.setFilterTouchesWhenObscured(true);
            UiUtil.applyOutlinedButtonStyle(requireContext(), negativeButton);
            negativeButton.setOnClickListener(view -> {
                logDialogAction(
                        PIA_INSTALL_STAGE_VERIFICATION_CONFIRMATION_REQUIRED,
                        StatsUtil.ACTION_NEGATIVE);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                // Don't use installStage.getStageCode() here because it can be
                // STAGE_USER_ACTION_REQUIRED if the installation is triggered by Pia itself.
                mInstallActionListener.onNegativeResponse(
                        InstallStage.STAGE_VERIFICATION_CONFIRMATION_REQUIRED);
            });
        }
        // Normally the positive button is hidden.
        Button positiveButton = UiUtil.getAlertDialogPositiveButton(dialog);
        if (positiveButton != null) {
            positiveButton.setVisibility(View.GONE);
        }
        // Sometimes there is a retry button. The user can choose to retry the verification if the
        // previously attempt has failed with a network error and the verification policy is closed.
        // In that case, the positive button displays OK and negative button displays Retry.
        if (isVerificationRetryAllowed(verificationUserActionNeededReason, verificationPolicy)) {
            if (positiveButton != null) {
                positiveButton.setVisibility(View.VISIBLE);
                positiveButton.setText(R.string.ok);
                UiUtil.applyFilledButtonStyle(requireContext(), positiveButton);
                // Notice, even though it's a "positive" button, it still gives a negative response
                // because it means abort the verification.
                positiveButton.setOnClickListener(view -> {
                    logDialogAction(
                            PIA_UPDATE_STAGE_VERIFICATION_CONFIRMATION_REQUIRED,
                            StatsUtil.ACTION_POSITIVE);
                    // Set clickable of the button to false to avoid the user clicks it
                    // more than once quickly
                    view.setClickable(false);
                    // Don't use installStage.getStageCode() here because it can be
                    // STAGE_USER_ACTION_REQUIRED if the installation is triggered by Pia itself.
                    mInstallActionListener.onNegativeResponse(
                            InstallStage.STAGE_VERIFICATION_CONFIRMATION_REQUIRED);
                });
            }
            if (negativeButton != null) {
                negativeButton.setVisibility(View.VISIBLE);
                negativeButton.setText(R.string.button_retry);
                negativeButton.setFilterTouchesWhenObscured(true);
                UiUtil.applyOutlinedButtonStyle(requireContext(), negativeButton);
                negativeButton.setOnClickListener(view -> {
                    logDialogAction(
                            PIA_UPDATE_STAGE_VERIFICATION_CONFIRMATION_REQUIRED,
                            StatsUtil.ACTION_NEGATIVE);
                    // Set clickable of the button to false to avoid the user clicks it
                    // more than once quickly
                    view.setClickable(false);
                    mInstallActionListener.onRetryResponse();
                });
            }
        } else if (isVerificationBypassAllowed(verificationUserActionNeededReason,
                verificationPolicy)) {
            if (installStage.isAppUpdating()) {
                mMoreDetailsExpandedTextView.setText(
                        R.string.more_details_expanded_update_summary);
                mInstallWithoutVerifyingTextView.setText(R.string.update_without_verifying);
            }
            mInstallWithoutVerifyingTextView.setTypeface(
                    mInstallWithoutVerifyingTextView.getTypeface(), Typeface.BOLD);
            mInstallWithoutVerifyingTextView.setOnClickListener(view -> {
                logDialogAction(
                        PIA_UPDATE_STAGE_VERIFICATION_CONFIRMATION_REQUIRED,
                        StatsUtil.ACTION_NEUTRAL);
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mInstallActionListener.onPositiveResponse(
                        InstallUserActionRequired.USER_ACTION_REASON_VERIFICATION_CONFIRMATION);
            });

            if (mIsMoreDetailsExpanded) {
                mMoreDetailsExpandedLayout.setVisibility(View.VISIBLE);
                mMoreDetailsClickableLayout.setVisibility(View.GONE);
            } else {
                mMoreDetailsClickableLayout.setVisibility(View.VISIBLE);
                mMoreDetailsExpandedLayout.setVisibility(View.GONE);
            }

            mMoreDetailsClickableLayout.setOnClickListener(view -> {
                // Set clickable of the button to false to avoid the user clicks it
                // more than once quickly
                view.setClickable(false);
                mIsMoreDetailsExpanded = true;
                mMoreDetailsClickableLayout.setVisibility(View.GONE);
                mMoreDetailsExpandedLayout.setVisibility(View.VISIBLE);
            });
        }
    }

    private int getVerificationConfirmationTitleResourceId(int verificationUserActionNeededReason) {
        return switch (verificationUserActionNeededReason) {
            case DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_UNKNOWN ->
                    R.string.cannot_install_verification_unavailable_title;

            case DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_NETWORK_UNAVAILABLE ->
                    R.string.cannot_install_verification_no_internet_title;

            default -> R.string.cannot_install_app_blocked_title;
        };
    }

    private int getVerificationConfirmationMessageResourceId(
            int verificationUserActionNeededReason, int verificationPolicy, boolean isAppUpdating) {
        return switch (verificationUserActionNeededReason) {
            case DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_UNKNOWN -> {
                if (verificationPolicy == DEVELOPER_VERIFICATION_POLICY_BLOCK_FAIL_CLOSED) {
                    yield isAppUpdating
                            ? R.string.cannot_update_verification_unavailable_fail_closed_summary
                            : R.string.cannot_install_verification_unavailable_fail_closed_summary;
                } else {
                    yield isAppUpdating
                            ? R.string.cannot_update_verification_unavailable_summary
                            : R.string.cannot_install_verification_unavailable_summary;
                }
            }

            case DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_NETWORK_UNAVAILABLE ->
                    isAppUpdating
                        ? R.string.cannot_update_verification_no_internet_summary
                        : R.string.cannot_install_verification_no_internet_summary;

            default ->
                isAppUpdating
                        ? R.string.cannot_update_app_blocked_summary
                        : R.string.cannot_install_app_blocked_summary;
        };
    }

    /**
     * Returns whether the user can choose to bypass the verification result and force installation,
     * based on the verification policy and the reason for user action.
     */
    public static boolean isVerificationBypassAllowed(
            int verificationUserActionNeededReason, int verificationPolicy) {
        return switch (verificationUserActionNeededReason) {
            case DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_DEVELOPER_BLOCKED -> false;

            case DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_NETWORK_UNAVAILABLE,
                 DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_UNKNOWN ->
                // Only disallow bypass if policy is closed.
                    verificationPolicy != DEVELOPER_VERIFICATION_POLICY_BLOCK_FAIL_CLOSED;

            default -> {
                Log.e(LOG_TAG, "Unknown user action needed reason: "
                        + verificationUserActionNeededReason);
                yield false;
            }
        };
    }

    private static boolean isVerificationRetryAllowed(
            int verificationUserActionNeededReason, int verificationPolicy) {
        return verificationPolicy == DEVELOPER_VERIFICATION_POLICY_BLOCK_FAIL_CLOSED
                && verificationUserActionNeededReason
                == DEVELOPER_VERIFICATION_USER_ACTION_NEEDED_REASON_NETWORK_UNAVAILABLE;
    }

    // TODO(b/550478008): Expose config_registeredAppStoreHelpUrl as a proper API instead of loading
    // hidden resource dynamically.
    @Nullable
    private String getRegisteredAppStoreHelpUrl() {
        try {
            Context context = getContext();
            if (context == null) {
                return null;
            }
            int resId = context.getResources().getIdentifier(
                    "config_registeredAppStoreHelpUrl", "string", "android");
            if (resId != 0) {
                String helpUrl = context.getString(resId);
                if (!TextUtils.isEmpty(helpUrl)) {
                    return helpUrl;
                }
            }
        } catch (Exception e) {
            Log.e(LOG_TAG, "Failed to load config_registeredAppStoreHelpUrl", e);
        }
        return null;
    }

    public boolean isRegisteredAppStoreUI() {
        return mIsRegisteredAppStoreUI;
    }
}
