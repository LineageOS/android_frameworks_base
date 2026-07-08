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

package com.android.companiondevicemanager;

import static android.companion.CompanionResources.EXTRA_APPLICATION_CALLBACK;
import static android.companion.CompanionResources.EXTRA_DEVICE_PROFILE;
import static android.companion.CompanionResources.EXTRA_ASSOCIATION_ID;
import static android.companion.CompanionResources.EXTRA_PIN_CODE;
import static android.companion.CompanionResources.EXTRA_REMOTE_DEVICE_NAME;
import static android.companion.CompanionResources.EXTRA_RESULT_RECEIVER;
import static android.companion.CompanionResources.RESULT_CODE_TRUST_PAIRING_APPROVED;
import static android.companion.CompanionResources.RESULT_CODE_TRUST_PAIRING_CANCELLED;
import static android.view.WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS;

import static com.android.companiondevicemanager.CompanionDeviceResources.PROFILE_ICONS;
import static com.android.companiondevicemanager.Utils.getHtmlFromResources;
import static com.android.companiondevicemanager.Utils.getIcon;

import static java.util.Objects.requireNonNull;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.companion.ITrustPairingCallback;
import android.content.Intent;
import android.os.Bundle;
import android.os.ResultReceiver;
import android.util.Log;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.view.View;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * This activity manages the UI of companion device trust pairing confirmation for the initiator.
 */
@SuppressLint("LongLogTag")
public class TrustPairingInitiatorActivity extends Activity {
    private static final String LOG_TAG = "CDM_TrustPairingInitiatorActivity";

    private String mPinCode;
    private int mAssociationId;
    private CharSequence mCompanionDeviceName;
    private ITrustPairingCallback mAppCallback;
    private ResultReceiver mCdmServiceReceiver;
    private boolean mResultSent;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (getIntent() != null && getIntent().getBooleanExtra("cancel", false)) {
            Log.i(LOG_TAG, "Receive cancel intent in onCreate, finishing.");
            mResultSent = true;
            finish();
            return;
        }

        Log.i(LOG_TAG, "Creating UI for trust pairing confirmation.");

        getWindow().addSystemFlags(SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS);

        setContentView(R.layout.activity_trust_pairing_initiator);

        TextView titleView = findViewById(R.id.title);
        TextView summaryView = findViewById(R.id.summary);
        TextView pinCodeView = findViewById(R.id.pin_code);
        Button allowButton = findViewById(R.id.btn_positive);
        Button disallowButton = findViewById(R.id.btn_negative);

        final Intent intent = getIntent();
        mPinCode = intent.getStringExtra(EXTRA_PIN_CODE);
        mAssociationId = intent.getIntExtra(EXTRA_ASSOCIATION_ID, -1);
        mCompanionDeviceName = intent.getCharSequenceExtra(EXTRA_REMOTE_DEVICE_NAME);
        String packageName = intent.getStringExtra(
                android.companion.CompanionResources.EXTRA_PACKAGE_NAME);
        int userId = intent.getIntExtra(android.companion.CompanionResources.EXTRA_USER_ID, 0);
        mAppCallback = ITrustPairingCallback.Stub.asInterface(
                intent.getExtras().getBinder(EXTRA_APPLICATION_CALLBACK));
        mCdmServiceReceiver = intent.getParcelableExtra(EXTRA_RESULT_RECEIVER,
                ResultReceiver.class);
        final String deviceProfile = intent.getStringExtra(EXTRA_DEVICE_PROFILE);
        ImageView profileIconView = findViewById(R.id.profile_icon);
        if (profileIconView != null) {
            if (PROFILE_ICONS.containsKey(deviceProfile)) {
                final Integer resId = PROFILE_ICONS.get(deviceProfile);
                if (resId != null) {
                    profileIconView.setImageDrawable(getIcon(this, resId));
                    profileIconView.setVisibility(View.VISIBLE);
                } else {
                    profileIconView.setVisibility(View.GONE);
                }
            } else {
                profileIconView.setVisibility(View.GONE);
            }
        }

        requireNonNull(mPinCode);
        requireNonNull(mAppCallback);
        requireNonNull(mCdmServiceReceiver);

        CharSequence appLabel = packageName;
        try {
            if (packageName != null) {
                appLabel = Utils.getApplicationLabel(this, packageName, userId);
            }
        } catch (Exception e) {
            Log.e(LOG_TAG, "Failed to get application label for " + packageName, e);
        }
        if (appLabel == null) {
            appLabel = "";
        }

        titleView.setText(getHtmlFromResources(this,
                R.string.trust_pairing_initiator_title, appLabel, mCompanionDeviceName));
        summaryView.setText(getHtmlFromResources(this, R.string.trust_pairing_initiator_summary));
        pinCodeView.setText(mPinCode);

        RecyclerView trustTypeListRecyclerView = findViewById(R.id.trust_type_list);
        View borderBottom = findViewById(R.id.border_bottom);
        int[] trustTypes = intent.getIntArrayExtra(
                android.companion.CompanionResources.EXTRA_TRUST_TYPES);
        if (trustTypes != null && trustTypes.length > 0) {
            List<Integer> trustTypeList = new ArrayList<>();
            for (int t : trustTypes) {
                trustTypeList.add(t);
            }
            trustTypeListRecyclerView.setLayoutManager(new LinearLayoutManager(this));
            TrustTypeListAdapter adapter = new TrustTypeListAdapter(this);
            adapter.setTrustTypes(trustTypeList);
            trustTypeListRecyclerView.setAdapter(adapter);
            trustTypeListRecyclerView.setVisibility(View.VISIBLE);
            if (borderBottom != null) {
                borderBottom.setVisibility(View.VISIBLE);
            }
        } else {
            trustTypeListRecyclerView.setVisibility(View.GONE);
            if (borderBottom != null) {
                borderBottom.setVisibility(View.GONE);
            }
        }

        allowButton.setOnClickListener(v -> allow());
        disallowButton.setOnClickListener(v -> disallow());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent != null && intent.getBooleanExtra("cancel", false)) {
            Log.i(LOG_TAG, "Receive cancel intent in onNewIntent, finishing.");
            mResultSent = true;
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isFinishing() && !mResultSent) {
            Log.i(LOG_TAG, "Dialog dismissed by clicking outside or back button; "
                    + "cancelling trust pairing.");
            sendDataToReceiver(RESULT_CODE_TRUST_PAIRING_CANCELLED);
        }
    }

    private void allow() {
        Log.i(LOG_TAG, "allow()");
        sendDataToReceiver(RESULT_CODE_TRUST_PAIRING_APPROVED);
        setResultAndFinish(RESULT_CODE_TRUST_PAIRING_APPROVED);
    }

    private void disallow() {
        Log.i(LOG_TAG, "disallow()");
        sendDataToReceiver(RESULT_CODE_TRUST_PAIRING_CANCELLED);
        setResultAndFinish(RESULT_CODE_TRUST_PAIRING_CANCELLED);
    }

    private void sendDataToReceiver(int cdmResultCode) {
        if (mResultSent) {
            return;
        }
        mResultSent = true;

        if (mCdmServiceReceiver == null) {
            return;
        }

        Bundle data = new Bundle();
        data.putInt(EXTRA_ASSOCIATION_ID, mAssociationId);
        if (mAppCallback != null) {
            data.putBinder(EXTRA_APPLICATION_CALLBACK, mAppCallback.asBinder());
        }
        mCdmServiceReceiver.send(cdmResultCode, mAppCallback != null ? data : null);
    }

    private void setResultAndFinish(int cdmResultCode) {
        setResult(cdmResultCode == RESULT_CODE_TRUST_PAIRING_APPROVED
                ? RESULT_OK : RESULT_CANCELED);
        finish();
    }

    @Override
    public void onProvideAssistContent(android.app.assist.AssistContent outContent) {
        super.onProvideAssistContent(outContent);
        outContent.setDefaultIntent(new Intent());
    }
}

