/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.companiondevicemanager;

import static android.companion.AssociationRequest.DEVICE_PROFILE_WATCH;
import static android.companion.CompanionDeviceManager.RESULT_INTERNAL_ERROR;
import static android.companion.CompanionDeviceManager.RESULT_SECURITY_ERROR;
import static android.companion.CompanionDeviceManager.RESULT_USER_REJECTED;
import static android.companion.CompanionResources.EXTRA_APPLICATION_CALLBACK;
import static android.companion.CompanionResources.EXTRA_ASSOCIATION;
import static android.companion.CompanionResources.EXTRA_ASSOCIATION_REQUEST;
import static android.companion.CompanionResources.EXTRA_FORCE_CANCEL_CONFIRMATION;
import static android.companion.CompanionResources.EXTRA_MAC_ADDRESS;
import static android.companion.CompanionResources.EXTRA_RESULT_RECEIVER;
import static android.companion.CompanionResources.RESULT_CODE_ASSOCIATION_APPROVED;
import static android.companion.CompanionResources.RESULT_CODE_ASSOCIATION_CREATED;
import static android.view.WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS;

import static com.android.companiondevicemanager.CompanionDeviceDiscoveryService.DiscoveryState;
import static com.android.companiondevicemanager.CompanionDeviceDiscoveryService.LOCK;
import static com.android.companiondevicemanager.CompanionDeviceDiscoveryService.sDiscoveryStarted;
import static com.android.companiondevicemanager.CompanionDeviceResources.PROFILE_ICONS;
import static com.android.companiondevicemanager.CompanionDeviceResources.PROFILE_NAMES;
import static com.android.companiondevicemanager.CompanionDeviceResources.PROFILE_NAMES_POSSESSIVE;
import static com.android.companiondevicemanager.CompanionDeviceResources.PROFILE_SUMMARIES;
import static com.android.companiondevicemanager.CompanionDeviceResources.PROFILE_TITLES;
import static com.android.companiondevicemanager.CompanionDeviceResources.SUPPORTED_PROFILES;
import static com.android.companiondevicemanager.CompanionDeviceResources.SUPPORTED_SELF_MANAGED_PROFILES;
import static com.android.companiondevicemanager.Utils.RESULT_CODE_TO_REASON;
import static com.android.companiondevicemanager.Utils.getApplicationLabel;
import static com.android.companiondevicemanager.Utils.getHtmlFromResources;
import static com.android.companiondevicemanager.Utils.getIcon;
import static com.android.companiondevicemanager.Utils.getImageColor;
import static com.android.companiondevicemanager.Utils.getVendorHeaderIcon;
import static com.android.companiondevicemanager.Utils.getVendorHeaderName;
import static com.android.companiondevicemanager.Utils.hasVendorIcon;
import static com.android.companiondevicemanager.Utils.prepareResultReceiverForIpc;

import static java.util.Objects.requireNonNull;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.StringRes;
import android.annotation.SuppressLint;
import android.companion.ActionResult;
import android.companion.AssociatedDevice;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceFilter;
import android.companion.IAssociationRequestCallback;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.BlendMode;
import android.graphics.BlendModeColorFilter;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.MacAddress;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.text.Spanned;
import android.util.Slog;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.android.internal.util.CollectionUtils;

import java.util.List;
import java.util.HashMap;
import java.util.Map;


/**
 *  A CompanionDevice activity response for showing the available
 *  nearby devices to be associated with.
 */
@SuppressLint("LongLogTag")
public class CompanionAssociationActivity extends FragmentActivity implements
        CompanionVendorHelperDialogFragment.CompanionVendorHelperDialogListener {
    private static final String TAG = "CDM_CompanionDeviceActivity";

    private static final Map<Integer, String> RESULT_CODE_TO_STRING = buildResultCodeToStringMap();

    private static Map<Integer, String> buildResultCodeToStringMap() {
        Map<Integer, String> result = new HashMap<>();
        result.put(ActionResult.RESULT_ACTIVATED, "RESULT_ACTIVATED");
        result.put(ActionResult.RESULT_DEACTIVATED, "RESULT_DEACTIVATED");
        result.put(ActionResult.RESULT_FAILED_TO_ACTIVATE, "RESULT_FAILED_TO_ACTIVATE");
        return result;
    }

    private AssociationRequest mRequest;
    private IAssociationRequestCallback mAppCallback;
    private ResultReceiver mCdmServiceReceiver;

    // Present for application's name.
    private CharSequence mAppLabel;

    // Always present widgets.
    private TextView mTitle;
    private TextView mSummary;

    // Present for single device and multiple device only.
    private ImageView mProfileIcon;
    // Present for self managed association only;
    private ImageView mDeviceIcon;
    private CharSequence mDeviceName;

    // Only present for selfManaged devices.
    private ImageView mVendorHeaderImage;
    private TextView mVendorHeaderName;
    private ImageButton mVendorHeaderButton;

    // Message to be displayed when device hasn't been discovered for a certain duration
    private TextView mTimeoutMessage;

    // Horizontal progress indicator is always shown as long as the scanner is searching for devices
    private ProgressBar mProgressBar;

    // Present for self-managed association requests and "single-device" regular association
    // regular.
    private Button mButtonAllow;
    private Button mButtonNotAllow;
    private Button mButtonCancelScan;

    // Bottom border for permissions list and device list. The progress bar acts as the top border.
    private View mBorderBottom;

    private LinearLayout mAssociationConfirmationDialog;
    // Contains device list, permission list and top/bottom borders.
    private ConstraintLayout mConstraintList;
    // Only present for self-managed association requests.
    private RelativeLayout mVendorHeader;
    // A linearLayout for mButtonCancelScan, user will press this layout instead
    // of the button for accessibility.
    private LinearLayout mCancelScanLayout;

    // The recycler view is only shown for multiple-device regular association request, after
    // at least one matching device is found.
    private @Nullable RecyclerView mDeviceListRecyclerView;
    private @Nullable DeviceListAdapter mDeviceAdapter;

    // The recycler view is shown for non-null profile association request.
    private @Nullable RecyclerView mPermissionListRecyclerView;
    private @Nullable PermissionListAdapter mPermissionListAdapter;

    // The flag used to prevent double taps, that may lead to sending several requests for creating
    // an association to CDM.
    private boolean mApproved;
    private boolean mCancelled;
    // Indicates user has completely scrolled through the permissions list.
    private boolean mIsPermissionsListScrolledToBottom;
    // A reference to the device selected by the user, to be sent back to the application via
    // onActivityResult() after the association is created.
    private @Nullable DeviceFilterPair<?> mSelectedDevice;

    private boolean mEnterAnimationCompleted = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        boolean forceCancelDialog = getIntent().getBooleanExtra(EXTRA_FORCE_CANCEL_CONFIRMATION,
                false);
        if (forceCancelDialog) {
            Slog.i(TAG, "The confirmation does not exist, skipping the cancel request");
            finish();
            return;
        }

        if (savedInstanceState != null) {
            mEnterAnimationCompleted = true;
        }

        final Intent intent = getIntent();
        mRequest = intent.getParcelableExtra(EXTRA_ASSOCIATION_REQUEST, AssociationRequest.class);
        mAppCallback = IAssociationRequestCallback.Stub.asInterface(
                intent.getExtras().getBinder(EXTRA_APPLICATION_CALLBACK));
        mCdmServiceReceiver = intent.getParcelableExtra(EXTRA_RESULT_RECEIVER,
                ResultReceiver.class);

        if (mRequest == null || mAppCallback == null || mCdmServiceReceiver == null) {
            Slog.e(TAG, "A required extra is missing, skipping the request.");
            finish();
            return;
        }

        getWindow().addSystemFlags(SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS);
    }

    @Override
    public void onEnterAnimationComplete() {
        super.onEnterAnimationComplete();
        mEnterAnimationCompleted = true;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!mEnterAnimationCompleted) {
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onStart() {
        super.onStart();

        // Start discovery services if needed.
        if (!mRequest.isSelfManaged()) {
            boolean started = CompanionDeviceDiscoveryService.startForRequest(this, mRequest);
            if (!started) {
                return;
            }
            // TODO(b/217749191): Create the ViewModel for the LiveData
            CompanionDeviceDiscoveryService.getDiscoveryState().observe(
                    /* LifeCycleOwner */ this, this::onDiscoveryStateChanged);
        }
        // Init UI.
        initUI();
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);

        // Force cancels the CDM dialog if this activity receives another intent with
        // EXTRA_FORCE_CANCEL_CONFIRMATION.
        boolean forCancelDialog = intent.getBooleanExtra(EXTRA_FORCE_CANCEL_CONFIRMATION, false);
        if (forCancelDialog) {
            Slog.i(TAG, "Cancelling the user confirmation");
            cancel(RESULT_CANCELED, null);
            return;
        }

        // Handle another incoming request (while we are not done with the original - mRequest -
        // yet). We can only "process" one request at a time.
        final IAssociationRequestCallback appCallback = IAssociationRequestCallback.Stub
                .asInterface(intent.getExtras().getBinder(EXTRA_APPLICATION_CALLBACK));

        if (appCallback == null) {
            return;
        }

        try {
            appCallback.onFailure(
                    RESULT_SECURITY_ERROR, "More than one AssociationRequests are processing.");
        } catch (RemoteException ignore) {
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        // TODO: handle config changes without cancelling.
        if (!isDone()) {
            cancel(RESULT_CANCELED, null); // will finish()
        }
    }

    private void initUI() {
        Slog.d(TAG, "initUI(), request=" + mRequest);

        final String packageName = mRequest.getPackageName();
        final int userId = mRequest.getUserId();
        final CharSequence appLabel;

        try {
            appLabel = getApplicationLabel(this, packageName, userId);
        } catch (PackageManager.NameNotFoundException e) {
            Slog.w(TAG, "Package u" + userId + "/" + packageName + " not found.");

            CompanionDeviceDiscoveryService.stop(this);
            setResultAndFinish(null, RESULT_INTERNAL_ERROR);
            return;
        }

        setContentView(R.layout.activity_confirmation);

        mAppLabel = appLabel;

        mConstraintList = findViewById(R.id.constraint_list);
        mAssociationConfirmationDialog = findViewById(R.id.association_confirmation);
        mVendorHeader = findViewById(R.id.vendor_header);

        mBorderBottom = findViewById(R.id.border_bottom);

        mTitle = findViewById(R.id.title);
        mSummary = findViewById(R.id.summary);

        mProfileIcon = findViewById(R.id.profile_icon);

        mVendorHeaderImage = findViewById(R.id.vendor_header_image);
        mVendorHeaderName = findViewById(R.id.vendor_header_name);
        mVendorHeaderButton = findViewById(R.id.vendor_header_button);

        mDeviceIcon = findViewById(R.id.device_icon);
        mDeviceName = mRequest.getDisplayName();

        mTimeoutMessage = findViewById(R.id.timeout_message);
        mDeviceListRecyclerView = findViewById(R.id.device_list);

        mProgressBar = findViewById(R.id.progress_bar);
        mProgressBar.getIndeterminateDrawable().clearColorFilter();

        mPermissionListRecyclerView = findViewById(R.id.permission_list);
        mPermissionListAdapter = new PermissionListAdapter(this);

        mButtonAllow = findViewById(R.id.btn_positive);
        mButtonNotAllow = findViewById(R.id.btn_negative);
        mButtonCancelScan = findViewById(R.id.btn_negative_multiple_devices);
        mCancelScanLayout = findViewById(R.id.negative_multiple_devices_layout);

        mButtonAllow.setOnClickListener(this::onPositiveButtonClick);
        mButtonNotAllow.setOnClickListener(this::onNegativeButtonClick);
        mCancelScanLayout.setOnClickListener(this::onNegativeButtonClick);

        mVendorHeaderButton.setOnClickListener(this::onShowHelperDialog);

        if (mRequest.isSelfManaged()) {
            initUiForSelfManagedAssociation();
        } else {
            initUiForDeviceDiscovery();
        }
    }

    private void onDiscoveryStateChanged(DiscoveryState newState) {
        switch (newState) {
            case IN_PROGRESS: {
                mTimeoutMessage.setVisibility(View.GONE);
                mProgressBar.setIndeterminate(true);
                break;
            }
            case IN_PROGRESS_EXTENDED: {
                final String deviceType = getString(R.string.device_type);
                final String discoveryType = getString(getDiscoveryMethod());
                final String profile = getString(PROFILE_NAMES_POSSESSIVE
                        .get(mRequest.getDeviceProfile()));
                final Spanned message = getHtmlFromResources(this,
                        R.string.message_discovery_soft_timeout,
                        deviceType, discoveryType, profile);
                mTimeoutMessage.setText(message);
                mTimeoutMessage.setVisibility(View.VISIBLE);
                break;
            }
            case FINISHED_STOPPED: {
                if (CompanionDeviceDiscoveryService.getScanResult().getValue().isEmpty()) {
                    // If the scan times out, do NOT close the activity automatically and let the
                    // user manually cancel the flow.
                    stopDiscovery();
                    mTimeoutMessage.setText(getString(R.string.message_discovery_hard_timeout));
                    mTimeoutMessage.setVisibility(View.VISIBLE);
                }
                mProgressBar.setIndeterminate(false);
                break;
            }
        }
    }

    @StringRes
    private int getDiscoveryMethod() {
        // If no filter was given or at least one bluetooth filter was provided, then
        // display message for Bluetooth.
        // If filter is _only_ for Wi-Fi devices, then display message for Wi-Fi.
        // e.g. "Make sure Bluetooth is on" vs "Make sure Wi-Fi is on"
        boolean hasBluetooth = false;
        boolean hasWifi = false;
        for (DeviceFilter<?> filter : mRequest.getDeviceFilters()) {
            if (filter.getMediumType() == DeviceFilter.MEDIUM_TYPE_BLUETOOTH
                    || filter.getMediumType() == DeviceFilter.MEDIUM_TYPE_BLUETOOTH_LE) {
                hasBluetooth = true;
            } else if (filter.getMediumType() == DeviceFilter.MEDIUM_TYPE_WIFI) {
                hasWifi = true;
            }
        }
        if (hasBluetooth == hasWifi) {
            return R.string.discovery_mixed;
        } else if (hasBluetooth) {
            return R.string.discovery_bluetooth;
        } else {
            return R.string.discovery_wifi;
        }
    }

    private void onUserSelectedDevice(@NonNull DeviceFilterPair<?> selectedDevice) {
        final MacAddress macAddress = selectedDevice.getMacAddress();
        mRequest.setDisplayName(selectedDevice.getDisplayName());
        mRequest.setAssociatedDevice(new AssociatedDevice(selectedDevice.getDevice()));
        onAssociationApproved(macAddress);
    }

    private void onAssociationApproved(@Nullable MacAddress macAddress) {
        if (isDone()) {
            Slog.w(TAG, "Already done: " + (mApproved ? "Approved" : "Cancelled"));
            return;
        }
        mApproved = true;

        Slog.i(TAG, "onAssociationApproved() macAddress=" + macAddress);

        if (!mRequest.isSelfManaged()) {
            requireNonNull(macAddress);
            CompanionDeviceDiscoveryService.stop(this);
        }

        final Bundle data = new Bundle();
        data.putParcelable(EXTRA_ASSOCIATION_REQUEST, mRequest);
        data.putBinder(EXTRA_APPLICATION_CALLBACK, mAppCallback.asBinder());
        if (macAddress != null) {
            data.putParcelable(EXTRA_MAC_ADDRESS, macAddress);
        }

        data.putParcelable(EXTRA_RESULT_RECEIVER,
                prepareResultReceiverForIpc(mOnAssociationCreatedReceiver));

        mCdmServiceReceiver.send(RESULT_CODE_ASSOCIATION_APPROVED, data);
    }

    private void cancel(int errorCode, @Nullable CharSequence error) {
        if (isDone()) {
            Slog.w(TAG, "Already done: " + (mApproved ? "Approved" : "Cancelled"));
            return;
        }
        mCancelled = true;

        // Stop discovery service if it was used.
        stopDiscovery();

        // First send callback to the app directly...
        try {
            CharSequence errorMessage = error != null
                    ? error : RESULT_CODE_TO_REASON.get(errorCode);
            mAppCallback.onFailure(errorCode, errorMessage);
        } catch (RemoteException ignore) {
        }

        // ... then set result and finish ("sending" onActivityResult()).
        setResultAndFinish(null, errorCode);
    }

    private void stopDiscovery() {
        if (mRequest == null || mRequest.isSelfManaged()) {
            return;
        }

        synchronized (LOCK) {
            if (sDiscoveryStarted) {
                CompanionDeviceDiscoveryService.stop(this);
            }
        }
    }

    private void setResultAndFinish(@Nullable AssociationInfo association, int resultCode) {
        Slog.i(TAG, "setResultAndFinish(), association="
                + (association == null ? "null" : association)
                + ", resultCode=" + resultCodeToString(resultCode));

        final Intent data = new Intent();
        if (association != null) {
            data.putExtra(CompanionDeviceManager.EXTRA_ASSOCIATION, association);
            if (!association.isSelfManaged()) {
                data.putExtra(CompanionDeviceManager.EXTRA_DEVICE, mSelectedDevice.getDevice());
            }
        }
        setResult(resultCode, data);

        finish();
    }

    private static String resultCodeToString(int resultCode) {
        String result = RESULT_CODE_TO_STRING.get(resultCode);
        if (result != null) {
            return result;
        }
        return "UNKNOWN(" + resultCode + ")";
    }

    private void initUiForSelfManagedAssociation() {
        Slog.d(TAG, "initUiForSelfManagedAssociation()");

        final String deviceProfile = mRequest.getDeviceProfile();
        final String packageName = mRequest.getPackageName();
        final int userId = mRequest.getUserId();
        final Drawable vendorIcon;
        final CharSequence vendorName;
        final Spanned title;
        final Icon deviceIcon = mRequest.getDeviceIcon();

        if (!SUPPORTED_SELF_MANAGED_PROFILES.contains(deviceProfile)) {
            throw new RuntimeException("Unsupported profile " + deviceProfile);
        }

        try {
            vendorIcon = getVendorHeaderIcon(this, packageName, userId);
            vendorName = getVendorHeaderName(this, packageName, userId);
            mVendorHeaderImage.setImageDrawable(vendorIcon);
            if (hasVendorIcon(this, packageName, userId)) {
                int color = getImageColor(this);
                mVendorHeaderImage.setColorFilter(getResources().getColor(color, /* Theme= */null));
            }
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Package u" + userId + "/" + packageName + " not found.");
            cancel(RESULT_INTERNAL_ERROR, e.getMessage());
            return;
        }

        title = getHtmlFromResources(this, PROFILE_TITLES.get(deviceProfile), mAppLabel,
                getString(R.string.device_type), mDeviceName);

        if (deviceIcon != null) {
            mDeviceIcon.setImageIcon(deviceIcon);
            mDeviceIcon.setVisibility(View.VISIBLE);
        }

        if (PROFILE_SUMMARIES.containsKey(deviceProfile)) {
            mSummary.setText(getSummary(String.valueOf(mDeviceName)));
        } else {
            mSummary.setVisibility(View.GONE);
        }

        setupPermissionList(mRequest.getRequestedPerms());

        mTitle.setText(title);
        mVendorHeaderName.setText(vendorName);
        mVendorHeader.setVisibility(View.VISIBLE);
        mProfileIcon.setVisibility(View.GONE);
        mDeviceListRecyclerView.setVisibility(View.GONE);
        mTimeoutMessage.setVisibility(View.GONE);
        mProgressBar.setVisibility(View.GONE);
        mBorderBottom.setVisibility(View.GONE);
        mTitle.post(() -> mTitle.performAccessibilityAction(
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
    }

    private void initUiForDeviceDiscovery() {
        Slog.d(TAG, "initUiForDeviceDiscovery() "
                + "single-device=" + mRequest.isSingleDevice()
                + ", profile=" + mRequest.getDeviceProfile());

        final Drawable profileIcon;
        final Spanned title;
        final String deviceProfile = mRequest.getDeviceProfile();

        if (!SUPPORTED_PROFILES.contains(deviceProfile)) {
            throw new RuntimeException("Unsupported profile " + deviceProfile);
        }

        profileIcon = getIcon(this, PROFILE_ICONS.get(deviceProfile));

        if (mRequest.isSingleDevice()) {
            title = getHtmlFromResources(this,
                    R.string.single_device_title, getString(PROFILE_NAMES.get(deviceProfile)));
        } else if (deviceProfile == null) {
            title = getHtmlFromResources(this, R.string.chooser_title_non_profile, mAppLabel);
        } else {
            title = getHtmlFromResources(this,
                    R.string.chooser_title, getString(PROFILE_NAMES.get(deviceProfile)));
        }

        mTitle.setText(title);
        mProfileIcon.setImageDrawable(profileIcon);

        if (mRequest.isSingleDevice()) {
            mBorderBottom.setVisibility(View.GONE);
            CompanionDeviceDiscoveryService.getScanResult().observe(this, deviceFilterPairs -> {
                if (deviceFilterPairs.isEmpty()) {
                    return;
                }
                mSelectedDevice = requireNonNull(deviceFilterPairs.get(0));
                updateUiForAssociationConsent();
            });
        } else {
            mDeviceAdapter = new DeviceListAdapter(this, this::onDeviceClicked);
            mDeviceListRecyclerView.setAdapter(mDeviceAdapter);
            mDeviceListRecyclerView.setLayoutManager(new LinearLayoutManager(this));

            CompanionDeviceDiscoveryService.getScanResult().observe(this, deviceFilterPairs -> {
                if (deviceFilterPairs.size() >= 1) {
                    // Dismiss the timeout message once there's at least one device found.
                    mTimeoutMessage.setText(null);

                    // Update profile-less cancel scan button to read "Don't allow" to indicate
                    // that selecting a device implies user consent.
                    if (deviceProfile == null) {
                        mButtonCancelScan.setText(R.string.consent_no);
                    }
                }

                mDeviceAdapter.setDevices(deviceFilterPairs);
            });

            mDeviceListRecyclerView.setVisibility(View.VISIBLE);
        }

        // Set accessibility action for mCancelScanLayout (wraps mButtonCancelScan) for TalkBack.
        mButtonCancelScan.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
            }
        });


        mSummary.setVisibility(View.GONE);
        mButtonAllow.setVisibility(View.GONE);
        mButtonNotAllow.setVisibility(View.GONE);

        mTimeoutMessage.setVisibility(View.VISIBLE);
        mButtonCancelScan.setVisibility(View.VISIBLE);
        mCancelScanLayout.setVisibility(View.VISIBLE);
        mConstraintList.setVisibility(View.VISIBLE);
    }

    private void onDeviceClicked(int position) {
        final DeviceFilterPair<?> selectedDevice = mDeviceAdapter.getItem(position);
        // To prevent double tap on the selected device.
        if (mSelectedDevice != null) {
            Slog.w(TAG, "Already selected.");
            return;
        }
        // Delay highlighting the selected item by posting to the main thread.
        // This helps avoid flicker in the user consent dialog after device selection.
        new Handler(
                Looper.getMainLooper()).post(() -> mDeviceAdapter.setSelectedPosition(position));

        mSelectedDevice = requireNonNull(selectedDevice);

        Slog.d(TAG, "onDeviceClicked(): " + mSelectedDevice.toShortString());
        // The permission consent dialog should not be displayed if it's a isSkipPrompt(true)
        // AssociationRequest or when there is no device profile available
        // for the multiple devices dialog.
        // See AssociationRequestsProcessor#mayAssociateWithoutPrompt.
        final String deviceProfile = mRequest.getDeviceProfile();
        final boolean hasPermissions = !CollectionUtils.isEmpty(mRequest.getRequestedPerms());
        if ((deviceProfile == null && !hasPermissions) || mRequest.isSkipPrompt()) {
            onUserSelectedDevice(mSelectedDevice);
            return;
        }
        // The permission consent dialog should be displayed for the multiple device
        // dialog if a device profile exists.
        updateUiForAssociationConsent();
    }

    private void updateUiForAssociationConsent() {
        // No need to show permission consent dialog if it is a isSkipPrompt(true)
        // AssociationRequest. See AssociationRequestsProcessor#mayAssociateWithoutPrompt.
        if (mRequest.isSkipPrompt()) {
            Slog.d(TAG, "Skipping the permission consent dialog.");
            onUserSelectedDevice(mSelectedDevice);
            return;
        }

        mAssociationConfirmationDialog.setVisibility(View.VISIBLE);

        mProgressBar.setIndeterminate(false); // Keep as border but remove animation
        mBorderBottom.setVisibility(View.VISIBLE);
        mTimeoutMessage.setVisibility(View.GONE);
        mDeviceListRecyclerView.setVisibility(View.GONE);
        mCancelScanLayout.setVisibility(View.GONE);

        final String deviceProfile = mRequest.getDeviceProfile();
        final String remoteDeviceName = mSelectedDevice.getDisplayName();
        final Spanned title = getHtmlFromResources(
                this, PROFILE_TITLES.get(deviceProfile), mAppLabel, remoteDeviceName,
                getString(R.string.device_type));

        if (deviceProfile == null && mRequest.isSingleDevice()) {
            if (mRequest.getRequestedPerms() == null)  {
                mConstraintList.setVisibility(View.GONE);
            } else {
                setupPermissionList(mRequest.getRequestedPerms());
            }
        } else {
            setupPermissionList(mRequest.getRequestedPerms());
        }

        mTitle.setText(title);
        mSummary.setText(getSummary(remoteDeviceName));

        mSummary.setVisibility(View.VISIBLE);
        mButtonAllow.setVisibility(View.VISIBLE);
        mButtonNotAllow.setVisibility(View.VISIBLE);
        mTitle.post(() -> mTitle.performAccessibilityAction(
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null));
    }

    private Spanned getSummary(String deviceName) {
        final String deviceProfile = mRequest.getDeviceProfile();

        if (mRequest.isSelfManaged()) {
            return getHtmlFromResources(this, PROFILE_SUMMARIES.get(deviceProfile),
                    mAppLabel, getString(R.string.device_type), mDeviceName);
        }

        if (mRequest.isRemoteAiAgentSupported()) {
            if (deviceProfile == null && mRequest.getExtraPermissions().isEmpty()) {
                return getHtmlFromResources(this,
                        R.string.summary_generic_with_remote_ai_capability, deviceName,
                        getString(R.string.device_type));
            } else {
                return getHtmlFromResources(this,
                        R.string.summary_with_permissions_and_remote_ai_capability, deviceName,
                        getString(R.string.device_type));
            }
        }

        if (deviceProfile == null && mRequest.isSingleDevice()) {
            final int summaryResourceIdNonProfile =
                    CollectionUtils.isEmpty(mRequest.getExtraPermissions())
                            ? PROFILE_SUMMARIES.get(null)
                            : PROFILE_SUMMARIES.get(DEVICE_PROFILE_WATCH);
            return getHtmlFromResources(
                    this, summaryResourceIdNonProfile, getString(R.string.device_type));
        } else {
            return getHtmlFromResources(
                    this, PROFILE_SUMMARIES.get(deviceProfile), getString(R.string.device_type),
                    mAppLabel, deviceName);
        }
    }

    private void onPositiveButtonClick(View v) {
        Slog.d(TAG, "onPositiveButtonClick()");
        // Scroll the permission list when a user presses the `Allow` button.
        if (mPermissionListRecyclerView != null
                && mPermissionListRecyclerView.isVisibleToUser()
                && !mIsPermissionsListScrolledToBottom) {
            LinearLayoutManager layoutManager =
                    (LinearLayoutManager) mPermissionListRecyclerView.getLayoutManager();
            if (layoutManager == null) return;

            int lastVisibleItemPosition = layoutManager.findLastVisibleItemPosition();
            int firstVisibleItemPosition = layoutManager.findFirstVisibleItemPosition();
            if (lastVisibleItemPosition == -1 || firstVisibleItemPosition == -1) {
                return;
            }
            int scrollOffset = lastVisibleItemPosition - firstVisibleItemPosition;
            int numItems = mPermissionListRecyclerView.getAdapter().getItemCount();

            // Calculate the next scroll position with the offset
            int nextScrollPosition = Math.min(
                    lastVisibleItemPosition + scrollOffset + 1, numItems - 1);
            mPermissionListRecyclerView.smoothScrollToPosition(nextScrollPosition);

            return;
        }
        // Disable the button, to prevent more clicks.
        v.setEnabled(false);

        // Approved the association creation if the list is scrolled to the bottom.
        if (mRequest.isSelfManaged()) {
            onAssociationApproved(null);
        } else {
            onUserSelectedDevice(mSelectedDevice);
        }
    }

    private void onNegativeButtonClick(View v) {
        Slog.d(TAG, "onNegativeButtonClick()");

        // Disable the button, to prevent more clicks.
        v.setEnabled(false);

        cancel(RESULT_USER_REJECTED, null);
    }

    private void onShowHelperDialog(View view) {
        FragmentManager fragmentManager = getSupportFragmentManager();
        CompanionVendorHelperDialogFragment fragmentDialog =
                CompanionVendorHelperDialogFragment.newInstance(mRequest);

        mAssociationConfirmationDialog.setVisibility(View.INVISIBLE);

        fragmentDialog.show(fragmentManager, CompanionVendorHelperDialogFragment.TAG);
    }

    private boolean isDone() {
        return mApproved || mCancelled;
    }

    // Set up the mPermissionListRecyclerView, including set up the adapter,
    // initiate the layoutManager for the recyclerview, add listeners for monitoring the scrolling
    // and when mPermissionListRecyclerView is fully populated.
    // Lastly, disable the Allow and Don't allow buttons.
    private void setupPermissionList(List<Integer> perms) {
        if (CollectionUtils.isEmpty(perms)) {
            return;
        }
        mPermissionListAdapter.setPermissionType(perms);
        mPermissionListAdapter.setAppLabel(mAppLabel);
        mPermissionListAdapter.setDeviceName(mDeviceName);
        mPermissionListRecyclerView.setAdapter(mPermissionListAdapter);
        mPermissionListRecyclerView.setLayoutManager(new LinearLayoutManager(this));

        disableButtons();

        LinearLayoutManager permissionListLayoutManager =
                (LinearLayoutManager) mPermissionListRecyclerView
                        .getLayoutManager();

        // Enable buttons once users scroll down to the bottom of the permission list.
        mPermissionListRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                enableAllowButtonIfNeeded(permissionListLayoutManager);
            }
        });
        // Enable buttons if last item in the permission list is visible to the users when
        // mPermissionListRecyclerView is fully populated.
        mPermissionListRecyclerView.getViewTreeObserver().addOnGlobalLayoutListener(
                new ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        enableAllowButtonIfNeeded(permissionListLayoutManager);
                        mPermissionListRecyclerView.getViewTreeObserver()
                                .removeOnGlobalLayoutListener(this);
                    }
                });

        mConstraintList.setVisibility(View.VISIBLE);
        mPermissionListRecyclerView.setVisibility(View.VISIBLE);
    }

    // Enable the Allow button if the last element in the PermissionListRecyclerView is reached.
    private void enableAllowButtonIfNeeded(LinearLayoutManager layoutManager) {
        int lastVisibleItemPosition =
                layoutManager.findLastVisibleItemPosition();
        int numItems = mPermissionListRecyclerView.getAdapter().getItemCount();

        if (lastVisibleItemPosition >= numItems - 1) {
            enableButtons();
        }
    }

    // 1. Disable and grey out the Don't allow button if the last permission in the
    // permission list is not visible to the users.
    // 2. Remove the text for Allow button.
    // 3. Set the background that includes the downward arrow icon.
    private void disableButtons() {
        mButtonAllow.setText("");
        mButtonAllow.setBackgroundResource(R.drawable.btn_positive_button_with_arrow);
        mButtonAllow.setContentDescription("");
        mButtonAllow.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setContentDescription(getString(R.string.downward_arrow));
                info.addAction(
                        new AccessibilityNodeInfo.AccessibilityAction(
                                AccessibilityNodeInfo.ACTION_CLICK,
                                getString(R.string.downward_arrow_action)
                        )
                );
            }
        });

        mButtonNotAllow.setEnabled(false);
        mButtonNotAllow.setTextColor(
                getResources().getColor(android.R.color.system_neutral1_400, null));
        mButtonNotAllow.getBackground().setColorFilter(
                (new BlendModeColorFilter(Color.LTGRAY,  BlendMode.DARKEN)));
    }
    // 1.Enable and restore the color for the Allow and Don't allow buttons if the
    // last permission in the permission list is visible to the users.
    // 2. Re-set the background for the Allow button which remove the downward arrow icon.
    private void enableButtons() {
        mButtonAllow.setText(R.string.consent_yes);
        mButtonAllow.setBackgroundResource(R.drawable.btn_positive_button);
        mButtonAllow.setContentDescription(getString(R.string.consent_yes));
        mButtonAllow.setAccessibilityDelegate(null);

        mButtonNotAllow.setEnabled(true);
        mButtonNotAllow.getBackground().setColorFilter(null);
        mButtonNotAllow.setTextColor(
                getResources().getColor(android.R.color.system_neutral1_900, null));

        mIsPermissionsListScrolledToBottom = true;
    }

    private final ResultReceiver mOnAssociationCreatedReceiver =
            new ResultReceiver(Handler.getMain()) {
                @Override
                protected void onReceiveResult(int resultCode, Bundle data) {
                    if (resultCode == RESULT_CODE_ASSOCIATION_CREATED) {
                        final AssociationInfo association = data.getParcelable(
                                EXTRA_ASSOCIATION, AssociationInfo.class);
                        requireNonNull(association);
                        setResultAndFinish(association, CompanionDeviceManager.RESULT_OK);
                    } else {
                        setResultAndFinish(null, resultCode);
                    }
                }
            };

    @Override
    public void onShowHelperDialogFailed(CharSequence errorMessage) {
        cancel(RESULT_INTERNAL_ERROR, errorMessage);
    }

    @Override
    public void onHelperDialogDismissed() {
        mAssociationConfirmationDialog.setVisibility(View.VISIBLE);
    }

    @Override
    public void onProvideAssistContent(android.app.assist.AssistContent outContent) {
        super.onProvideAssistContent(outContent);
        outContent.setDefaultIntent(new Intent());
    }
}

