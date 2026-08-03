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

import static android.companion.CompanionResources.EXTRA_ASSOCIATION_ID;
import static android.companion.CompanionResources.EXTRA_DEVICE_PROFILE;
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
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.ResultReceiver;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * This activity manages the UI of companion device trust pairing confirmation for the responder.
 */
@SuppressLint("LongLogTag")
public class TrustPairingResponderActivity extends Activity {
    private static final String LOG_TAG = "CDM_TrustPairingResponderActivity";

    private String mPinCode;
    private int mAssociationId;
    private CharSequence mCompanionDeviceName;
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

        setContentView(R.layout.activity_trust_pairing_responder);

        TextView titleView = findViewById(R.id.title);
        TextView pinCodeView = findViewById(R.id.pin_code);
        Button allowButton = findViewById(R.id.btn_positive);
        Button disallowButton = findViewById(R.id.btn_negative);

        final Intent intent = getIntent();
        mPinCode = intent.getStringExtra(EXTRA_PIN_CODE);
        mAssociationId = intent.getIntExtra(EXTRA_ASSOCIATION_ID, -1);
        mCompanionDeviceName = intent.getCharSequenceExtra(EXTRA_REMOTE_DEVICE_NAME);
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
        requireNonNull(mCdmServiceReceiver);

        titleView.setText(getHtmlFromResources(this,
                R.string.trust_pairing_responder_title, mCompanionDeviceName));
        pinCodeView.setText(mPinCode);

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
    protected void onStop() {
        super.onStop();
        if (!mResultSent && !isChangingConfigurations()) {
            PowerManager pm = getSystemService(PowerManager.class);
            KeyguardManager km = getSystemService(KeyguardManager.class);
            if ((pm != null && !pm.isInteractive()) || (km != null && km.isKeyguardLocked())) {
                Log.i(LOG_TAG, "Screen non-interactive or Keyguard locked; keeping dialog alive.");
                return;
            }
            Log.i(LOG_TAG, "Dialog moved to background or stopped without result; "
                    + "cancelling trust pairing.");
            disallow();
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
        mCdmServiceReceiver.send(cdmResultCode, data);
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

