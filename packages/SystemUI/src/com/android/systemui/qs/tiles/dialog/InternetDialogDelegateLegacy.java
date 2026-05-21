/*
 * Copyright (C) 2021 The Android Open Source Project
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
package com.android.systemui.qs.tiles.dialog;

import static com.android.internal.telephony.flags.Flags.newSatelliteIcon;
import static com.android.settingslib.satellite.SatelliteDialogUtils.TYPE_IS_WIFI;
import static com.android.systemui.Prefs.Key.QS_HAS_TURNED_OFF_MOBILE_DATA;
import static com.android.systemui.qs.tiles.dialog.InternetDetailsContentController.MAX_WIFI_ENTRY_COUNT;
import static com.android.systemui.qs.tiles.dialog.InternetDetailsContentController.SATELLITE_NOT_STARTED;
import static com.android.systemui.qs.tiles.dialog.InternetDetailsContentController.SATELLITE_STARTED;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Trace;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyDisplayInfo;
import android.text.Html;
import android.text.Layout;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.util.Log;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewStub;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.MutableLiveData;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.internal.logging.UiEvent;
import com.android.internal.logging.UiEventLogger;
import com.android.settingslib.satellite.SatelliteDialogUtils;
import com.android.settingslib.wifi.WifiEnterpriseRestrictionUtils;
import com.android.systemui.Prefs;
import com.android.systemui.accessibility.floatingmenu.AnnotationLinkSpan;
import com.android.systemui.animation.DialogTransitionAnimator;
import com.android.systemui.dagger.qualifiers.Background;
import com.android.systemui.dagger.qualifiers.Main;
import com.android.systemui.qs.flags.QsDetailedView;
import com.android.systemui.qs.tiles.dialog.shared.model.EntryState;
import com.android.systemui.qs.tiles.dialog.shared.model.TroubleshootingState;
import com.android.systemui.qs.tiles.dialog.ui.viewmodel.TroubleshootingViewModel;
import com.android.systemui.res.R;
import com.android.systemui.retail.domain.interactor.RetailModeInteractor;
import com.android.systemui.shade.ShadeDisplayAware;
import com.android.systemui.shade.domain.interactor.ShadeDialogContextInteractor;
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor;
import com.android.systemui.statusbar.phone.SystemUIDialog;
import com.android.systemui.statusbar.policy.KeyguardStateController;
import com.android.systemui.user.data.repository.UserRepository;
import com.android.systemui.util.kotlin.JavaAdapter;
import com.android.wifitrackerlib.WifiEntry;

import dagger.assisted.Assisted;
import dagger.assisted.AssistedFactory;
import dagger.assisted.AssistedInject;

import kotlin.Unit;
import kotlin.coroutines.Continuation;

import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Job;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Dialog for showing mobile network, connected Wi-Fi network and Wi-Fi networks.
 *
 * DEPRECATED: This class is deprecated and will be removed in the future.
 * Do not make any changes to this file unless strictly necessary for legacy support.
 *
 * @deprecated Use {@link InternetDetailsContentManager} instead.
 */
@Deprecated
public class InternetDialogDelegateLegacy implements
        SystemUIDialog.Delegate,
        InternetDetailsContentController.InternetDialogCallback {
    private static final String TAG = "InternetDialog";
    private static final boolean DEBUG = Log.isLoggable(TAG, Log.DEBUG);

    private static final String ABOVE_STATUS_BAR = "above_status_bar";
    private static final String CAN_CONFIG_MOBILE_DATA = "can_config_mobile_data";
    private static final String CAN_CONFIG_WIFI = "can_config_wifi";

    static final int MAX_NETWORK_COUNT = 4;

    private final Handler mHandler;
    private final Executor mBackgroundExecutor;
    private final DialogTransitionAnimator mDialogTransitionAnimator;
    private final boolean mAboveStatusBar;
    private final SystemUIDialog.Factory mSystemUIDialogFactory;
    private final ShadeDialogContextInteractor mShadeDialogContextInteractor;

    @VisibleForTesting
    protected InternetAdapter mAdapter;
    @VisibleForTesting
    protected View mDialogView;
    @VisibleForTesting
    protected boolean mCanConfigWifi;

    private final InternetDialogManager mInternetDialogManager;
    @Nullable
    private AlertDialog mAlertDialog;
    private final UiEventLogger mUiEventLogger;
    private final InternetDetailsContentController mInternetDetailsContentController;
    private TextView mInternetDialogTitle;
    private TextView mInternetDialogSubTitle;
    private View mDivider;
    private ProgressBar mProgressBar;
    private LinearLayout mConnectedWifListLayout;
    private LinearLayout mMobileNetworkLayout;
    private LinearLayout mSecondaryMobileNetworkLayout;
    private LinearLayout mTurnWifiOnLayout;
    private LinearLayout mEthernetLayout;
    private TextView mWifiToggleTitleText;
    private LinearLayout mWifiScanNotifyLayout;
    private TextView mWifiScanNotifyText;
    private LinearLayout mSeeAllLayout;
    private RecyclerView mWifiRecyclerView;
    private ImageView mConnectedWifiIcon;
    private ImageView mWifiSettingsIcon;
    private TextView mConnectedWifiTitleText;
    private TextView mConnectedWifiSummaryText;
    private ImageView mSignalIcon;
    private TextView mMobileTitleText;
    private TextView mMobileSummaryText;
    private TextView mAirplaneModeSummaryText;
    private Switch mMobileDataToggle;
    private View mMobileToggleDivider;
    private Switch mWiFiToggle;
    private Button mDoneButton;

    @VisibleForTesting
    protected Button mShareWifiButton;
    private Button mAirplaneModeButton;
    private Drawable mBackgroundOn;
    private final KeyguardStateController mKeyguard;
    @Nullable
    private Drawable mBackgroundOff = null;
    private int mDefaultDataSubId;
    private final boolean mCanConfigMobileData;
    private final boolean mCanChangeWifiState;
    // Wi-Fi entries
    private int mWifiNetworkHeight;
    @Nullable
    @VisibleForTesting
    protected WifiEntry mConnectedWifiEntry;
    @VisibleForTesting
    protected int mWifiEntriesCount;
    @VisibleForTesting
    protected boolean mHasMoreWifiEntries;

    // Wi-Fi scanning progress bar
    protected boolean mIsProgressBarVisible;
    private SystemUIDialog mDialog;
    private final CoroutineScope mCoroutineScope;
    @Nullable
    private Job mClickJob;

    // These are to reduce the UI janky frame duration. b/323286540
    private LifecycleRegistry mLifecycleRegistry;
    @VisibleForTesting
    LifecycleOwner mLifecycleOwner;
    @VisibleForTesting
    MutableLiveData<InternetContent> mDataInternetContent = new MutableLiveData<>();

    private TextView mMobileTroubleshootingEntry;
    private TroubleshootingViewModel mTroubleshootingViewModel;
    private Job mTroubleshootingJob;
    private final JavaAdapter mJavaAdapter;

    @AssistedFactory
    public interface Factory {
        InternetDialogDelegateLegacy create(
                @Assisted(ABOVE_STATUS_BAR) boolean aboveStatusBar,
                @Assisted(CAN_CONFIG_MOBILE_DATA) boolean canConfigMobileData,
                @Assisted(CAN_CONFIG_WIFI) boolean canConfigWifi,
                @Assisted CoroutineScope coroutineScope);
    }

    @AssistedInject
    public InternetDialogDelegateLegacy(
            @ShadeDisplayAware Context context,
            InternetDialogManager internetDialogManager,
            InternetDetailsContentController internetDetailsContentController,
            @Assisted(CAN_CONFIG_MOBILE_DATA) boolean canConfigMobileData,
            @Assisted(CAN_CONFIG_WIFI) boolean canConfigWifi,
            @Assisted(ABOVE_STATUS_BAR) boolean aboveStatusBar,
            @Assisted CoroutineScope coroutineScope,
            UiEventLogger uiEventLogger,
            DialogTransitionAnimator dialogTransitionAnimator,
            @Main Handler handler,
            @Background Executor executor,
            KeyguardStateController keyguardStateController,
            SystemUIDialog.Factory systemUIDialogFactory,
            ShadeDialogContextInteractor shadeDialogContextInteractor,
            ShadeModeInteractor shadeModeInteractor,
            RetailModeInteractor retailModeInteractor,
            UserRepository userRepository,
            TroubleshootingViewModel.Factory troubleshootingViewModelFactory,
            JavaAdapter javaAdapter) {
        // TODO (b/393628355): remove this after the details view is supported for single shade.
        if (shadeModeInteractor.isDualShade() && !retailModeInteractor.isInRetailMode()) {
            // If `QsDetailedView` is enabled, it should show the details view.
            // Will still show the dialog if it's not dual shade mode, or it's in retail mode.
            QsDetailedView.assertInLegacyMode();
        }

        mAboveStatusBar = aboveStatusBar;
        mSystemUIDialogFactory = systemUIDialogFactory;
        mShadeDialogContextInteractor = shadeDialogContextInteractor;
        if (DEBUG) {
            Log.d(TAG, "Init InternetDialog");
        }

        // Save the context that is wrapped with our theme.
        mHandler = handler;
        mBackgroundExecutor = executor;
        mInternetDialogManager = internetDialogManager;
        mInternetDetailsContentController = internetDetailsContentController;
        mDefaultDataSubId = mInternetDetailsContentController.getDefaultDataSubscriptionId();
        mCanConfigMobileData = canConfigMobileData;
        mCanConfigWifi = canConfigWifi;
        mCanChangeWifiState = WifiEnterpriseRestrictionUtils.isChangeWifiStateAllowed(context);
        mKeyguard = keyguardStateController;
        mCoroutineScope = coroutineScope;
        mUiEventLogger = uiEventLogger;
        mDialogTransitionAnimator = dialogTransitionAnimator;
        mTroubleshootingViewModel = troubleshootingViewModelFactory.create();
        mAdapter = new InternetAdapter(
                mInternetDetailsContentController,
                coroutineScope,
                false,
                userRepository,
                mTroubleshootingViewModel);
        mJavaAdapter = javaAdapter;
    }

    @Override
    public SystemUIDialog createDialog() {
        SystemUIDialog dialog = mSystemUIDialogFactory.create(this,
                mShadeDialogContextInteractor.getContext());
        if (!mAboveStatusBar) {
            dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        }

        if (mDialog != null) {
            mDialog.dismiss();
        }
        mDialog = dialog;
        mLifecycleOwner = new LifecycleOwner() {
            @NonNull
            @Override
            public Lifecycle getLifecycle() {
                return mLifecycleRegistry;
            }
        };
        mLifecycleRegistry = new LifecycleRegistry(mLifecycleOwner);

        return dialog;
    }

    @Override
    public void onCreate(SystemUIDialog dialog, Bundle savedInstanceState) {
        if (DEBUG) {
            Log.d(TAG, "onCreate");
        }
        Context context = dialog.getContext();
        mUiEventLogger.log(InternetDialogEvent.INTERNET_DIALOG_SHOW);
        mDialogView = LayoutInflater.from(context).inflate(
                R.layout.internet_connectivity_dialog, null);
        mDialogView.setAccessibilityPaneTitle(
                context.getText(R.string.accessibility_desc_quick_settings));
        final Window window = dialog.getWindow();
        window.setContentView(mDialogView);

        window.setWindowAnimations(R.style.Animation_InternetDialog);

        mWifiNetworkHeight = context.getResources()
                .getDimensionPixelSize(R.dimen.internet_dialog_wifi_network_height);
        mLifecycleRegistry.setCurrentState(Lifecycle.State.CREATED);
        mDataInternetContent.observe(
                mLifecycleOwner, (internetContent) -> updateDialogUI(internetContent));
        mInternetDialogTitle = mDialogView.requireViewById(R.id.internet_dialog_title);
        mInternetDialogSubTitle = mDialogView.requireViewById(R.id.internet_dialog_subtitle);
        mDivider = mDialogView.requireViewById(R.id.divider);
        mProgressBar = mDialogView.requireViewById(R.id.wifi_searching_progress);
        mEthernetLayout = mDialogView.requireViewById(R.id.ethernet_layout);
        mMobileNetworkLayout = mDialogView.requireViewById(R.id.mobile_network_layout);
        mTurnWifiOnLayout = mDialogView.requireViewById(R.id.turn_on_wifi_layout);
        mWifiToggleTitleText = mDialogView.requireViewById(R.id.wifi_toggle_title);
        mWifiScanNotifyLayout = mDialogView.requireViewById(R.id.wifi_scan_notify_layout);
        mWifiScanNotifyText = mDialogView.requireViewById(R.id.wifi_scan_notify_text);
        mConnectedWifListLayout = mDialogView.requireViewById(R.id.wifi_connected_layout);
        mConnectedWifiIcon = mDialogView.requireViewById(R.id.wifi_connected_icon);
        mConnectedWifiTitleText = mDialogView.requireViewById(R.id.wifi_connected_title);
        mConnectedWifiSummaryText = mDialogView.requireViewById(R.id.wifi_connected_summary);
        mWifiSettingsIcon = mDialogView.requireViewById(R.id.wifi_settings_icon);
        mWifiRecyclerView = mDialogView.requireViewById(R.id.wifi_list_layout);
        mSeeAllLayout = mDialogView.requireViewById(R.id.see_all_layout);
        mDoneButton = mDialogView.requireViewById(R.id.done_button);
        mShareWifiButton = mDialogView.requireViewById(R.id.share_wifi_button);
        mAirplaneModeButton = mDialogView.requireViewById(R.id.apm_button);
        mSignalIcon = mDialogView.requireViewById(R.id.signal_icon);
        mMobileTitleText = mDialogView.requireViewById(R.id.mobile_title);
        mMobileSummaryText = mDialogView.requireViewById(R.id.mobile_summary);
        mAirplaneModeSummaryText = mDialogView.requireViewById(R.id.airplane_mode_summary);
        mMobileToggleDivider = mDialogView.requireViewById(R.id.mobile_toggle_divider);
        mMobileDataToggle = mDialogView.requireViewById(R.id.mobile_toggle);
        mWiFiToggle = mDialogView.requireViewById(R.id.wifi_toggle);
        mBackgroundOn = context.getDrawable(R.drawable.settingslib_switch_bar_bg_on);
        mInternetDialogTitle.setText(getDialogTitleText());
        mInternetDialogTitle.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        mBackgroundOff = context.getDrawable(R.drawable.internet_dialog_selected_effect);
        setOnClickListener(dialog);
        mTurnWifiOnLayout.setBackground(null);
        mAirplaneModeButton.setVisibility(
                mInternetDetailsContentController.isAirplaneModeEnabled() ? View.VISIBLE
                        : View.GONE);
        mWifiRecyclerView.setLayoutManager(new LinearLayoutManager(context));
        mWifiRecyclerView.setAdapter(mAdapter);

        updateDialogUI(getWifiNetworkContent());
        mMobileTroubleshootingEntry =
                mDialogView.requireViewById(R.id.mobile_troubleshooting_entry);
    }

    @Override
    public void onStart(SystemUIDialog dialog) {
        if (DEBUG) {
            Log.d(TAG, "onStart");
        }

        mLifecycleRegistry.setCurrentState(Lifecycle.State.RESUMED);

        mInternetDetailsContentController.onStart(this, mCanConfigWifi, mCoroutineScope);
        if (!mCanConfigWifi) {
            hideWifiViews();
        }
        initializeTroubleshooting();
    }

    @VisibleForTesting
    void hideWifiViews() {
        setProgressBarVisible(false);
        mTurnWifiOnLayout.setVisibility(View.GONE);
        mConnectedWifListLayout.setVisibility(View.GONE);
        mWifiRecyclerView.setVisibility(View.GONE);
        mSeeAllLayout.setVisibility(View.GONE);
        mShareWifiButton.setVisibility(View.GONE);
    }

    @Override
    public void onStop(SystemUIDialog dialog) {
        if (DEBUG) {
            Log.d(TAG, "onStop");
        }
        mLifecycleRegistry.setCurrentState(Lifecycle.State.DESTROYED);
        mMobileNetworkLayout.setOnClickListener(null);
        mConnectedWifListLayout.setOnClickListener(null);
        if (mSecondaryMobileNetworkLayout != null) {
            mSecondaryMobileNetworkLayout.setOnClickListener(null);
        }
        mSeeAllLayout.setOnClickListener(null);
        mWiFiToggle.setOnCheckedChangeListener(null);
        mDoneButton.setOnClickListener(null);
        mShareWifiButton.setOnClickListener(null);
        mAirplaneModeButton.setOnClickListener(null);
        mInternetDetailsContentController.onStop();
        mInternetDialogManager.destroyDialog();
        if (com.android.settings.flags.Flags.receiveTroubleshootingMessageOnInternetDialog()) {
            mMobileTroubleshootingEntry.setOnClickListener(null);
            mTroubleshootingJob.cancel(null);
            Trace.endAsyncSection(TAG + "#initializeTroubleshootingUi", 0);
        }
    }

    @Override
    public void dismissDialog() {
        if (DEBUG) {
            Log.d(TAG, "dismissDialog");
        }
        mInternetDialogManager.destroyDialog();
        if (mDialog != null) {
            mDialog.dismiss();
            mDialog = null;
        }
    }

    /**
     * Update the internet dialog when receiving the callback.
     *
     * @param shouldUpdateMobileNetwork {@code true} for update the mobile network layout,
     *                                  otherwise {@code false}.
     */
    void updateDialog(boolean shouldUpdateMobileNetwork) {
        mBackgroundExecutor.execute(() -> {
            mDataInternetContent.postValue(getInternetContent(shouldUpdateMobileNetwork));
        });
    }

    private void updateDialogUI(InternetContent internetContent) {
        if (DEBUG) {
            Log.d(TAG, "updateDialog ");
        }

        mInternetDialogTitle.setText(internetContent.mInternetDialogTitleString);
        mInternetDialogSubTitle.setText(internetContent.mInternetDialogSubTitle);
        if (!internetContent.mIsWifiEnabled) {
            setProgressBarVisible(false);
        }
        mAirplaneModeButton.setVisibility(
                internetContent.mIsAirplaneModeEnabled ? View.VISIBLE : View.GONE);

        updateEthernet(internetContent);
        setMobileDataLayout(internetContent);

        if (!mCanConfigWifi) {
            return;
        }
        updateWifiToggle(internetContent);
        updateConnectedWifi(internetContent);
        updateWifiListAndSeeAll(internetContent);
        updateWifiScanNotify(internetContent);
    }

    private InternetContent getInternetContent(boolean shouldUpdateMobileNetwork) {
        InternetContent internetContent = new InternetContent();
        internetContent.mShouldUpdateMobileNetwork = shouldUpdateMobileNetwork;
        internetContent.mInternetDialogTitleString = getDialogTitleText();
        internetContent.mInternetDialogSubTitle = getSubtitleText();
        if (shouldUpdateMobileNetwork) {
            internetContent.mActiveNetworkIsCellular =
                    mInternetDetailsContentController.activeNetworkIsCellular();
            internetContent.mIsCarrierNetworkActive =
                    mInternetDetailsContentController.isCarrierNetworkActive();
        }
        internetContent.mIsAirplaneModeEnabled =
                mInternetDetailsContentController.isAirplaneModeEnabled();
        internetContent.mHasEthernet = mInternetDetailsContentController.hasEthernet();
        internetContent.mIsWifiEnabled = mInternetDetailsContentController.isWifiEnabled();
        internetContent.mHasActiveSubIdOnDds =
                mInternetDetailsContentController.hasActiveSubIdOnDds();
        internetContent.mIsDeviceLocked = mInternetDetailsContentController.isDeviceLocked();
        internetContent.mIsWifiScanEnabled = mInternetDetailsContentController.isWifiScanEnabled();
        internetContent.mActiveAutoSwitchNonDdsSubId =
                mInternetDetailsContentController.getActiveAutoSwitchNonDdsSubId();
        internetContent.mActiveDataSubId =
                mInternetDetailsContentController.getActiveDataSubId();
        internetContent.mCurrentSatelliteState =
                mInternetDetailsContentController.getCurrentSatelliteState();
        internetContent.mDefaultSubSignalStrengthIcon =
                mInternetDetailsContentController.getSignalStrengthDrawable(mDefaultDataSubId);

        return internetContent;
    }

    private InternetContent getWifiNetworkContent() {
        InternetContent internetContent = new InternetContent();
        internetContent.mInternetDialogTitleString = getDialogTitleText();
        internetContent.mInternetDialogSubTitle = getSubtitleText();
        internetContent.mIsWifiEnabled = mInternetDetailsContentController.isWifiEnabled();
        internetContent.mIsDeviceLocked = mInternetDetailsContentController.isDeviceLocked();
        return internetContent;
    }

    private String satelliteSummary(Context context, String strConnected) {
        final String strSat = context.getString(com.android.internal.R.string.satellite_indicator);
        return context.getString(
                com.android.settingslib.R.string.preference_summary_default_combination,
                strConnected,
                strSat
                );
    }

    private void setOnClickListener(SystemUIDialog dialog) {
        mMobileNetworkLayout.setOnClickListener(v -> {
            int autoSwitchNonDdsSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
            if (mDataInternetContent.getValue() != null) {
                autoSwitchNonDdsSubId =
                        mDataInternetContent.getValue().mActiveAutoSwitchNonDdsSubId;
            }
            if (autoSwitchNonDdsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                showTurnOffAutoDataSwitchDialog(dialog, autoSwitchNonDdsSubId);
            }
            mInternetDetailsContentController.connectCarrierNetwork();
        });
        mMobileDataToggle.setOnClickListener(v -> {
            boolean isChecked = mMobileDataToggle.isChecked();
            if (!isChecked && shouldShowMobileDialog()) {
                mMobileDataToggle.setChecked(true);
                showTurnOffMobileDialog(dialog);
            } else if (mInternetDetailsContentController.isMobileDataEnabled() != isChecked) {
                mInternetDetailsContentController.setMobileDataEnabled(
                        dialog.getContext(), mDefaultDataSubId, isChecked, false);
            }
        });
        mConnectedWifListLayout.setOnClickListener(this::onClickConnectedWifi);
        mSeeAllLayout.setOnClickListener(this::onClickSeeMoreButton);
        mWiFiToggle.setOnClickListener(v -> {
            handleWifiToggleClicked(mWiFiToggle.isChecked());
        });
        mDoneButton.setOnClickListener(v -> dialog.dismiss());
        mShareWifiButton.setOnClickListener(v -> {
            if (mInternetDetailsContentController.mayLaunchShareWifiSettings(mConnectedWifiEntry,
                    v)) {
                mUiEventLogger.log(InternetDialogEvent.SHARE_WIFI_QS_BUTTON_CLICKED);
            }
        });
        mAirplaneModeButton.setOnClickListener(v -> {
            mInternetDetailsContentController.setAirplaneModeDisabled();
        });
    }

    private void initializeTroubleshooting() {
        if (!com.android.settings.flags.Flags.receiveTroubleshootingMessageOnInternetDialog()) {
            return;
        }
        Trace.beginAsyncSection(TAG + "#initializeTroubleshootingUi", 0);

        mMobileTroubleshootingEntry.setOnClickListener(v -> {
            mInternetDetailsContentController.startActivity(
                    mTroubleshootingViewModel
                            .getMobileTroubleshootingPageIntent(mDefaultDataSubId), v);
        });

        mTroubleshootingJob = mJavaAdapter.callSuspend(
                (Unit arg, Continuation<? super Unit> continuation) ->
                        mTroubleshootingViewModel.activate(continuation),
                Unit.INSTANCE,
                (result) -> Unit.INSTANCE,
                (cancellationException) -> Unit.INSTANCE,
                (throwable) -> Unit.INSTANCE
        );
        mJavaAdapter.alwaysCollectFlow(
                mTroubleshootingViewModel.getUiState(),
                this::handleUiStateChange
        );
    }

    private void handleUiStateChange(TroubleshootingState state) {
        mAdapter.notifyDataSetChanged();
        updateTroubleshootingUi(mMobileTroubleshootingEntry, state.mobileState);
    }

    private void updateTroubleshootingUi(TextView view, EntryState state) {
        if (view == null) return;
        boolean shouldShow = state instanceof EntryState.Data data && data.isVisible();
        if (shouldShow) {
            EntryState.Data data = (EntryState.Data) state;
            view.setText(data.getTitle());
            view.setVisibility(View.VISIBLE);
        } else {
            view.setVisibility(View.GONE);
        }
    }

    private void handleWifiToggleClicked(boolean isChecked) {
        if (mClickJob != null && !mClickJob.isCompleted()) {
            return;
        }
        mClickJob = SatelliteDialogUtils.mayStartSatelliteWarningDialog(
                mDialog.getContext(), mCoroutineScope, TYPE_IS_WIFI, isAllowClick -> {
                    if (isAllowClick) {
                        setWifiEnable(isChecked);
                    } else {
                        mWiFiToggle.setChecked(!isChecked);
                    }
                    return null;
                });
    }

    private void setWifiEnable(boolean isChecked) {
        if (mInternetDetailsContentController.isWifiEnabled() == isChecked) {
            return;
        }
        mInternetDetailsContentController.setWifiEnabled(isChecked);
    }

    @MainThread
    private void updateEthernet(InternetContent internetContent) {
        mEthernetLayout.setVisibility(
                internetContent.mHasEthernet ? View.VISIBLE : View.GONE);
    }

    private void setMobileDataLayout(InternetContent internetContent) {
        if (!internetContent.mShouldUpdateMobileNetwork || mDialog == null) {
            return;
        }
        setMobileDataLayout(mDialog, internetContent);
    }

    private void setMobileDataLayout(SystemUIDialog dialog, InternetContent internetContent) {
        Context context = dialog.getContext();
        boolean isNetworkConnected =
                internetContent.mActiveNetworkIsCellular
                        || internetContent.mIsCarrierNetworkActive;
        // 1. Mobile network should be gone if airplane mode ON or the list of active
        //    subscriptionId is null.
        // 2. Carrier network should be gone if airplane mode ON and Wi-Fi is OFF.
        if (DEBUG) {
            Log.d(TAG, "setMobileDataLayout, isCarrierNetworkActive = "
                    + internetContent.mIsCarrierNetworkActive);
        }
        if (mMobileTitleText.getText().isEmpty()) {
            mMobileNetworkLayout.setVisibility(View.GONE);
        }
        if (!internetContent.mHasActiveSubIdOnDds && (!internetContent.mIsWifiEnabled
                || !internetContent.mIsCarrierNetworkActive)) {
            mMobileNetworkLayout.setVisibility(View.GONE);
            if (mSecondaryMobileNetworkLayout != null) {
                mSecondaryMobileNetworkLayout.setVisibility(View.GONE);
            }
        } else {
            mMobileNetworkLayout.setVisibility(View.VISIBLE);
            if (internetContent.mCurrentSatelliteState > SATELLITE_NOT_STARTED) {
                mMobileTitleText.setText(R.string.satellite_network_title_text);
                mMobileDataToggle.setVisibility(View.INVISIBLE);
                mMobileToggleDivider.setVisibility(View.INVISIBLE);
                mMobileSummaryText.setText("");
                if (internetContent.mCurrentSatelliteState
                        == InternetDetailsContentController.SATELLITE_CONNECTED) {
                    String summary = context.getString(R.string.mobile_data_connection_active);
                    if (newSatelliteIcon()) {
                        mMobileSummaryText.setText(satelliteSummary(context, summary));
                    } else {
                        mMobileSummaryText.setText(summary);
                    }
                    mMobileSummaryText.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
                    mMobileSummaryText.setVisibility(View.VISIBLE);
                } else {
                    mMobileSummaryText.setVisibility(View.GONE);
                }
                Drawable drawable = context.getResources()
                        .getDrawable(internetContent.mCurrentSatelliteState > SATELLITE_STARTED
                                ? R.drawable.ic_satellite_connected_2
                                : R.drawable.ic_satellite_not_connected);
                drawable.setTint(context.getColor(R.color.connected_network_primary_color));
                mSignalIcon.setImageDrawable(drawable);
            } else {
                mMobileDataToggle.setChecked(
                        mInternetDetailsContentController.isMobileDataEnabled());
                mMobileTitleText.setText(getMobileNetworkTitle(mDefaultDataSubId));
                int activeDataSubId = internetContent.mActiveDataSubId;
                int autoSwitchNonDdsSubId = internetContent.mActiveAutoSwitchNonDdsSubId;
                Log.d(TAG, "setMobileDataLayout(), activeDataSubId: " + activeDataSubId
                        + ", mDefaultDataSubId:" + mDefaultDataSubId
                        + ", autoSwitchNonDdsSubId: " + autoSwitchNonDdsSubId);

                // SIM Display Logic for Dual SIM Scenarios
                // There are three case of two SIMs:
                // 1. Standard: Displays the Active Data SIM only (DDS SIM is the same as active
                //    data SIM)
                // 2. Automatic data switching Enabled & Non-DDS is active data:
                //    Displays DDS SIM and non-DDS SIM.
                //    - DDS SIM: Displays "Poor connection."
                //    - Non-DDS SIM: Displays "Temporarily connected."
                // 3. CBRS SIMs set (Non-DDS CBRS SIM is active data):
                //    Displays the Active Data SIM only
                boolean useActiveDataSubId =
                        activeDataSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID
                                && autoSwitchNonDdsSubId
                                == SubscriptionManager.INVALID_SUBSCRIPTION_ID;
                mBackgroundExecutor.execute(() -> {
                    String summary = getMobileNetworkSummary(
                            useActiveDataSubId ? activeDataSubId : mDefaultDataSubId);
                    mHandler.post(() -> {
                        if (!TextUtils.isEmpty(summary)) {
                            mMobileSummaryText.setText(
                                    Html.fromHtml(summary, Html.FROM_HTML_MODE_LEGACY));
                            mMobileSummaryText.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
                            mMobileSummaryText.setVisibility(View.VISIBLE);
                        } else {
                            mMobileSummaryText.setVisibility(View.GONE);
                        }
                    });
                });
                mSignalIcon.setImageDrawable(internetContent.mDefaultSubSignalStrengthIcon);

                mMobileDataToggle.setVisibility(
                        mCanConfigMobileData ? View.VISIBLE : View.INVISIBLE);
                mMobileToggleDivider.setVisibility(
                        mCanConfigMobileData ? View.VISIBLE : View.INVISIBLE);
                int primaryColor = isNetworkConnected
                        ? R.color.connected_network_primary_color
                        : R.color.disconnected_network_primary_color;
                mMobileToggleDivider.setBackgroundColor(context.getColor(primaryColor));
                // Display the info for the non-DDS if it's actively being used

                int nonDdsVisibility = autoSwitchNonDdsSubId
                        != SubscriptionManager.INVALID_SUBSCRIPTION_ID ? View.VISIBLE : View.GONE;

                int secondaryRes = isNetworkConnected
                        ? R.style.TextAppearance_InternetDialog_Secondary_Active
                        : R.style.TextAppearance_InternetDialog_Secondary;
                if (nonDdsVisibility == View.VISIBLE) {
                    // non DDS is the currently active sub, set primary visual for it
                    ViewStub stub = mDialogView.findViewById(R.id.secondary_mobile_network_stub);
                    if (stub != null) {
                        stub.inflate();
                    }
                    mSecondaryMobileNetworkLayout = mDialogView.findViewById(
                            R.id.secondary_mobile_network_layout);
                    if (mCanConfigMobileData) {
                        mSecondaryMobileNetworkLayout.setOnClickListener(
                                this::onClickConnectedSecondarySub);
                    }
                    mSecondaryMobileNetworkLayout.setBackground(mBackgroundOn);

                    TextView mSecondaryMobileTitleText = mDialogView.requireViewById(
                            R.id.secondary_mobile_title);
                    mSecondaryMobileTitleText.setText(getMobileNetworkTitle(autoSwitchNonDdsSubId));
                    mSecondaryMobileTitleText.setTextAppearance(
                            R.style.TextAppearance_InternetDialog_Active);

                    TextView mSecondaryMobileSummaryText =
                            mDialogView.requireViewById(R.id.secondary_mobile_summary);
                    mBackgroundExecutor.execute(() -> {
                        String summary = getMobileNetworkSummary(autoSwitchNonDdsSubId);
                        mHandler.post(() -> {
                            if (!TextUtils.isEmpty(summary)) {
                                mSecondaryMobileSummaryText.setText(
                                        Html.fromHtml(summary, Html.FROM_HTML_MODE_LEGACY));
                                mSecondaryMobileSummaryText.setBreakStrategy(
                                        Layout.BREAK_STRATEGY_SIMPLE);
                                mSecondaryMobileSummaryText.setTextAppearance(
                                        R.style.TextAppearance_InternetDialog_Active);
                            }
                        });
                    });
                    ImageView mSecondarySignalIcon =
                            mDialogView.requireViewById(R.id.secondary_signal_icon);
                    mBackgroundExecutor.execute(() -> {
                        Drawable drawable = getSignalStrengthDrawable(autoSwitchNonDdsSubId);
                        mHandler.post(() -> {
                            mSecondarySignalIcon.setImageDrawable(drawable);
                        });
                    });

                    ImageView mSecondaryMobileSettingsIcon =
                            mDialogView.requireViewById(R.id.secondary_settings_icon);
                    mSecondaryMobileSettingsIcon.setColorFilter(
                            context.getColor(R.color.connected_network_primary_color));
                    mSecondaryMobileSettingsIcon.setVisibility(mCanConfigMobileData
                            ? View.VISIBLE : View.INVISIBLE);

                    // set secondary visual for default data sub
                    mMobileNetworkLayout.setBackground(mBackgroundOff);
                    mMobileTitleText.setTextAppearance(R.style.TextAppearance_InternetDialog);
                    mMobileSummaryText.setTextAppearance(
                            R.style.TextAppearance_InternetDialog_Secondary);
                    mSignalIcon.setColorFilter(
                            context.getColor(
                                    R.color.connected_network_secondary_color));
                } else {
                    mMobileNetworkLayout.setBackground(
                            isNetworkConnected ? mBackgroundOn : mBackgroundOff);
                    mMobileTitleText.setTextAppearance(isNetworkConnected
                            ?
                            R.style.TextAppearance_InternetDialog_Active
                            : R.style.TextAppearance_InternetDialog);
                    mMobileSummaryText.setTextAppearance(secondaryRes);
                }

                if (mSecondaryMobileNetworkLayout != null) {
                    mSecondaryMobileNetworkLayout.setVisibility(nonDdsVisibility);
                }

                // Set airplane mode to the summary for carrier network
                if (internetContent.mIsAirplaneModeEnabled) {
                    mAirplaneModeSummaryText.setVisibility(View.VISIBLE);
                    mAirplaneModeSummaryText.setText(
                            context.getText(R.string.airplane_mode));
                    mAirplaneModeSummaryText.setTextAppearance(secondaryRes);
                } else {
                    mAirplaneModeSummaryText.setVisibility(View.GONE);
                }
            }
        }
    }

    @MainThread
    private void updateWifiToggle(InternetContent internetContent) {
        if (mWiFiToggle.isChecked() != internetContent.mIsWifiEnabled) {
            mWiFiToggle.setChecked(internetContent.mIsWifiEnabled);
        }
        if (internetContent.mIsDeviceLocked) {
            mWifiToggleTitleText.setTextAppearance((mConnectedWifiEntry != null)
                    ? R.style.TextAppearance_InternetDialog_Active
                    : R.style.TextAppearance_InternetDialog);
        }
        mTurnWifiOnLayout.setBackground(
                (internetContent.mIsDeviceLocked && mConnectedWifiEntry != null) ? mBackgroundOn
                        : null);

        if (!mCanChangeWifiState && mWiFiToggle.isEnabled()) {
            mWiFiToggle.setEnabled(false);
            mWifiToggleTitleText.setEnabled(false);
            final TextView summaryText = mDialogView.requireViewById(R.id.wifi_toggle_summary);
            summaryText.setEnabled(false);
            summaryText.setVisibility(View.VISIBLE);
        }
    }

    @MainThread
    private void updateConnectedWifi(InternetContent internetContent) {
        if (mDialog == null || !internetContent.mIsWifiEnabled || mConnectedWifiEntry == null
                || internetContent.mIsDeviceLocked) {
            mConnectedWifListLayout.setVisibility(View.GONE);
            mShareWifiButton.setVisibility(View.GONE);
            return;
        }
        mConnectedWifListLayout.setVisibility(View.VISIBLE);
        mConnectedWifiTitleText.setText(mConnectedWifiEntry.getTitle());
        mConnectedWifiSummaryText.setText(mConnectedWifiEntry.getSummary(false));
        mConnectedWifiIcon.setImageDrawable(
                mInternetDetailsContentController.getInternetWifiDrawable(mConnectedWifiEntry));
        mWifiSettingsIcon.setColorFilter(
                mDialog.getContext().getColor(R.color.connected_network_primary_color));
        if (mSecondaryMobileNetworkLayout != null) {
            mSecondaryMobileNetworkLayout.setVisibility(View.GONE);
        }
    }

    @MainThread
    private void updateWifiListAndSeeAll(InternetContent internetContent) {
        if (!internetContent.mIsWifiEnabled || internetContent.mIsDeviceLocked) {
            mWifiRecyclerView.setVisibility(View.GONE);
            mSeeAllLayout.setVisibility(View.GONE);
            return;
        }
        final int wifiListMaxCount = getWifiListMaxCount();
        if (mAdapter.getItemCount() > wifiListMaxCount) {
            mHasMoreWifiEntries = true;
        }
        mAdapter.setMaxEntriesCount(wifiListMaxCount);
        final int wifiListMinHeight = mWifiNetworkHeight * wifiListMaxCount;
        if (mWifiRecyclerView.getMinimumHeight() != wifiListMinHeight) {
            mWifiRecyclerView.setMinimumHeight(wifiListMinHeight);
        }
        mWifiRecyclerView.setVisibility(View.VISIBLE);
        InternetDetailsContentManager
                .updateWifiContentDescription(mWifiRecyclerView, mAdapter.getItemCount());
        mSeeAllLayout.setVisibility(mHasMoreWifiEntries ? View.VISIBLE : View.INVISIBLE);
    }

    @VisibleForTesting
    @MainThread
    int getWifiListMaxCount() {
        // Use the maximum count of networks to calculate the remaining count for Wi-Fi networks.
        int count = MAX_NETWORK_COUNT;
        if (mEthernetLayout.getVisibility() == View.VISIBLE) {
            count -= 1;
        }
        if (mMobileNetworkLayout.getVisibility() == View.VISIBLE) {
            count -= 1;
        }

        // If the remaining count is greater than the maximum count of the Wi-Fi network, the
        // maximum count of the Wi-Fi network is used.
        if (count > MAX_WIFI_ENTRY_COUNT) {
            count = MAX_WIFI_ENTRY_COUNT;
        }
        if (mConnectedWifListLayout.getVisibility() == View.VISIBLE) {
            count -= 1;
        }
        return count;
    }

    @MainThread
    private void updateWifiScanNotify(InternetContent internetContent) {
        if (mDialog == null || internetContent.mIsWifiEnabled
                || !internetContent.mIsWifiScanEnabled
                || internetContent.mIsDeviceLocked) {
            mWifiScanNotifyLayout.setVisibility(View.GONE);
            return;
        }
        if (TextUtils.isEmpty(mWifiScanNotifyText.getText())) {
            final AnnotationLinkSpan.LinkInfo linkInfo = new AnnotationLinkSpan.LinkInfo(
                    AnnotationLinkSpan.LinkInfo.DEFAULT_ANNOTATION,
                    mInternetDetailsContentController::launchWifiScanningSetting);
            mWifiScanNotifyText.setText(AnnotationLinkSpan.linkify(
                    mDialog.getContext().getText(R.string.wifi_scan_notify_message), linkInfo));
            mWifiScanNotifyText.setMovementMethod(LinkMovementMethod.getInstance());
        }
        mWifiScanNotifyLayout.setVisibility(View.VISIBLE);
    }

    void onClickConnectedWifi(View view) {
        if (mConnectedWifiEntry == null) {
            return;
        }
        if (mConnectedWifiEntry.canSignIn()) {
            mInternetDetailsContentController.launchSignIn(mConnectedWifiEntry);
        } else {
            mInternetDetailsContentController.launchWifiDetailsSetting(mConnectedWifiEntry.getKey(),
                    view);
        }
    }

    /** For DSDS auto data switch **/
    void onClickConnectedSecondarySub(View view) {
        mInternetDetailsContentController.launchMobileNetworkSettings(view);
    }

    void onClickSeeMoreButton(View view) {
        mInternetDetailsContentController.launchNetworkSetting(view);
    }

    CharSequence getDialogTitleText() {
        return mInternetDetailsContentController.getDialogTitleText();
    }

    @Nullable
    CharSequence getSubtitleText() {
        return mInternetDetailsContentController.getSubtitleText(mIsProgressBarVisible);
    }

    private Drawable getSignalStrengthDrawable(int subId) {
        return mInternetDetailsContentController.getSignalStrengthDrawable(subId);
    }

    CharSequence getMobileNetworkTitle(int subId) {
        return mInternetDetailsContentController.getMobileNetworkTitle(subId);
    }

    String getMobileNetworkSummary(int subId) {
        return mInternetDetailsContentController.getMobileNetworkSummary(subId);
    }

    private void setProgressBarVisible(boolean visible) {
        if (mIsProgressBarVisible == visible) {
            return;
        }
        mIsProgressBarVisible = visible;
        mProgressBar.setVisibility(visible ? View.VISIBLE : View.GONE);
        mProgressBar.setIndeterminate(visible);
        mDivider.setVisibility(visible ? View.GONE : View.VISIBLE);
        mInternetDialogSubTitle.setText(getSubtitleText());
    }

    private boolean shouldShowMobileDialog() {
        if (mDialog == null) {
            return false;
        }
        boolean flag = Prefs.getBoolean(mDialog.getContext(), QS_HAS_TURNED_OFF_MOBILE_DATA,
                false);
        if (mInternetDetailsContentController.isMobileDataEnabled() && !flag) {
            return true;
        }
        return false;
    }

    private void showTurnOffMobileDialog(SystemUIDialog dialog) {
        Context context = dialog.getContext();
        CharSequence carrierName = getMobileNetworkTitle(mDefaultDataSubId);
        boolean isInService = mInternetDetailsContentController.isVoiceStateInService(
                mDefaultDataSubId);
        if (TextUtils.isEmpty(carrierName) || !isInService) {
            carrierName = context.getString(R.string.mobile_data_disable_message_default_carrier);
        }
        mAlertDialog = new AlertDialog.Builder(context)
                .setTitle(R.string.mobile_data_disable_title)
                .setMessage(context.getString(R.string.mobile_data_disable_message, carrierName))
                .setNegativeButton(android.R.string.cancel, (d, w) -> {
                })
                .setPositiveButton(
                        com.android.internal.R.string.alert_windows_notification_turn_off_action,
                        (d, w) -> {
                            mInternetDetailsContentController.setMobileDataEnabled(context,
                                    mDefaultDataSubId, false, false);
                            mMobileDataToggle.setChecked(false);
                            Prefs.putBoolean(context, QS_HAS_TURNED_OFF_MOBILE_DATA, true);
                        })
                .create();
        mAlertDialog.getWindow().setType(WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG);
        SystemUIDialog.setShowForAllUsers(mAlertDialog, true);
        SystemUIDialog.registerDismissListener(mAlertDialog);
        SystemUIDialog.setWindowOnTop(mAlertDialog, mKeyguard.isShowing());
        mDialogTransitionAnimator.showFromDialog(mAlertDialog, dialog, null, false);
    }

    private void showTurnOffAutoDataSwitchDialog(SystemUIDialog dialog, int subId) {
        Context context = dialog.getContext();
        CharSequence carrierName = getMobileNetworkTitle(mDefaultDataSubId);
        if (TextUtils.isEmpty(carrierName)) {
            carrierName = context.getString(R.string.mobile_data_disable_message_default_carrier);
        }
        mAlertDialog = new AlertDialog.Builder(context)
                .setTitle(context.getString(R.string.auto_data_switch_disable_title, carrierName))
                .setMessage(R.string.auto_data_switch_disable_message)
                .setNegativeButton(R.string.auto_data_switch_dialog_negative_button,
                        (d, w) -> {
                        })
                .setPositiveButton(R.string.auto_data_switch_dialog_positive_button,
                        (d, w) -> {
                            mInternetDetailsContentController
                                    .setAutoDataSwitchMobileDataPolicy(subId, false);
                            if (mSecondaryMobileNetworkLayout != null) {
                                mSecondaryMobileNetworkLayout.setVisibility(View.GONE);
                            }
                        })
                .create();
        mAlertDialog.getWindow().setType(WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG);
        SystemUIDialog.setShowForAllUsers(mAlertDialog, true);
        SystemUIDialog.registerDismissListener(mAlertDialog);
        SystemUIDialog.setWindowOnTop(mAlertDialog, mKeyguard.isShowing());
        mDialogTransitionAnimator.showFromDialog(mAlertDialog, dialog, null, false);
    }

    @Override
    public void onRefreshCarrierInfo() {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    public void onSimStateChanged() {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    @WorkerThread
    public void onCapabilitiesChanged(Network network, NetworkCapabilities networkCapabilities) {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    @WorkerThread
    public void onLost(Network network) {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    public void onSubscriptionsChanged(int defaultDataSubId) {
        mDefaultDataSubId = defaultDataSubId;
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    public void onUserMobileDataStateChanged(boolean enabled) {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    public void onServiceStateChanged(ServiceState serviceState) {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    @WorkerThread
    public void onDataConnectionStateChanged(int state, int networkType) {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    public void onSignalStrengthsChanged(SignalStrength signalStrength) {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    public void onDisplayInfoChanged(TelephonyDisplayInfo telephonyDisplayInfo) {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    public void onCarrierNetworkChange(boolean active) {

        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    @WorkerThread
    public void onAccessPointsChanged(@Nullable List<WifiEntry> wifiEntries,
            @Nullable WifiEntry connectedEntry, boolean hasMoreWifiEntries) {
        // Should update the carrier network layout when it is connected under airplane mode ON.
        boolean shouldUpdateCarrierNetwork = mMobileNetworkLayout.getVisibility() == View.VISIBLE
                && mInternetDetailsContentController.isAirplaneModeEnabled();
        boolean hasConnectedEntryChanged = !Objects.equals(connectedEntry, mConnectedWifiEntry);
        // Determine if a share Wi-Fi intent is available for the newly connected entry.
        boolean canShareWifi = hasConnectedEntryChanged && connectedEntry != null
                && mInternetDetailsContentController.getConfiguratorQrCodeGeneratorIntentOrNull(
                connectedEntry) != null;
        mHandler.post(() -> {
            mConnectedWifiEntry = connectedEntry;
            mWifiEntriesCount = wifiEntries == null ? 0 : wifiEntries.size();
            mHasMoreWifiEntries = hasMoreWifiEntries;
            updateDialog(shouldUpdateCarrierNetwork /* shouldUpdateMobileNetwork */);
            if (hasConnectedEntryChanged) {
                mShareWifiButton.setVisibility(canShareWifi ? View.VISIBLE : View.GONE);
            }
            mAdapter.setWifiEntries(wifiEntries, mWifiEntriesCount);
            mAdapter.notifyDataSetChanged();
        });
    }

    @Override
    public void onWifiScan(boolean isScan) {
        setProgressBarVisible(isScan);
    }

    @Override
    public void onSatelliteModemStateChanged(int state) {
        updateDialog(true /* shouldUpdateMobileNetwork */);
    }

    @Override
    public void onWindowFocusChanged(SystemUIDialog dialog, boolean hasFocus) {
        if (mAlertDialog != null && !mAlertDialog.isShowing()) {
            if (!hasFocus && dialog.isShowing()) {
                dialog.dismiss();
            }
        }
    }

    public enum InternetDialogEvent implements UiEventLogger.UiEventEnum {
        @UiEvent(doc = "The Internet dialog became visible on the screen.")
        INTERNET_DIALOG_SHOW(843),

        @UiEvent(doc = "The share wifi button is clicked.")
        SHARE_WIFI_QS_BUTTON_CLICKED(1462);

        private final int mId;

        InternetDialogEvent(int id) {
            mId = id;
        }

        @Override
        public int getId() {
            return mId;
        }
    }

    @VisibleForTesting
    static class InternetContent {
        CharSequence mInternetDialogTitleString = "";
        CharSequence mInternetDialogSubTitle = "";
        boolean mIsAirplaneModeEnabled = false;
        boolean mHasEthernet = false;
        boolean mShouldUpdateMobileNetwork = false;
        boolean mActiveNetworkIsCellular = false;
        boolean mIsCarrierNetworkActive = false;
        boolean mIsWifiEnabled = false;
        boolean mHasActiveSubIdOnDds = false;
        boolean mIsDeviceLocked = false;
        boolean mIsWifiScanEnabled = false;
        int mActiveAutoSwitchNonDdsSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        int mActiveDataSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID;
        int mCurrentSatelliteState = SATELLITE_NOT_STARTED;

        Drawable mDefaultSubSignalStrengthIcon = null;
    }
}
