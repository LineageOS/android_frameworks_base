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
package android.service.contentcapture;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SdkConstant;
import android.annotation.SystemApi;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.RemoteException;
import android.util.Log;
import java.util.List;

/**
 * Base class for a service that provides configuration allowlist and rules for Content Capture
 * processing.
 *
 * <p>The package implementing this service must be listed in the system configuration
 * {@code config_contentCaptureProcessingConfigurationProviders}.
 *
 * <p>To extend this class, developers need to add an {@code <intent-filter>} to their {@code
 * AndroidManifest.xml} to receive system Intents. The declaration must require the {@link
 * android.Manifest.permission#BIND_CONTENT_CAPTURE_PROCESSING_CONFIGURATION_PROVIDER} permission
 * and include the {@link #SERVICE_INTERFACE} action. For example:
 *
 * <pre>{@code
 * <service android:name=".MyContentCaptureProcessingConfigurationProviderService"
 *          android:permission="android.permission.BIND_CONTENT_CAPTURE_PROCESSING_CONFIGURATION_PROVIDER">
 *     <intent-filter>
 *         <action android:name="android.service.contentcapture.ContentCaptureProcessingConfigurationProviderService" />
 *     </intent-filter>
 * </service>
 * }</pre>
 */
@SystemApi
@FlaggedApi(android.view.contentcapture.flags.Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public abstract class ContentCaptureProcessingConfigurationProviderService extends Service {
    private static final String TAG = "ContentCaptureConfProvider";

    /**
     * The {@link Intent} that must be declared as handled by the service.
     *
     * <p>To be supported, the service must also require the {@link
     * android.Manifest.permission#BIND_CONTENT_CAPTURE_SERVICE} permission so that other
     * applications can not abuse it.
     */
    @SdkConstant(SdkConstant.SdkConstantType.SERVICE_ACTION)
    public static final String SERVICE_INTERFACE =
            "android.service.contentcapture.ContentCaptureProcessingConfigurationProviderService";

    private final IContentCaptureProcessingConfigurationProvider.Stub mBinder =
            new ContentCaptureProcessingConfigurationProviderBinder();

    @Nullable
    @Override
    public IBinder onBind(@Nullable Intent intent) {
        if (SERVICE_INTERFACE.equals(intent.getAction())) {
            return mBinder;
        }
        Log.w(TAG, "Incorrect intent action during binding: " + intent.getAction());
        return null;
    }

    /** Called by the system to retrieve the current allowlist of packages/components. */
    @NonNull
    public abstract List<ContentCaptureAllowlistEntry> onGetAllowlist();

    /** Called by the system to retrieve the current processing rules. */
    @NonNull
    public abstract List<ContentCaptureProcessingRule> onGetRules();

    private final class ContentCaptureProcessingConfigurationProviderBinder
            extends IContentCaptureProcessingConfigurationProvider.Stub {
        @Override
        public void requestAllowlist(IContentCaptureProcessingConfigurationCallback callback) {
            List<ContentCaptureAllowlistEntry> allowlist;
            try {
                allowlist = onGetAllowlist();
            } catch (Exception e) {
                Log.e(TAG, "Failed to retrieve allowlist", e);
                try {
                    callback.onAllowlistRetrieveFailed();
                } catch (RemoteException re) {
                    Log.w(TAG, "Failed to send error callback for allowlist", re);
                }
                return;
            }

            try {
                callback.onAllowlistRetrieved(allowlist);
            } catch (RemoteException e) {
                Log.w(TAG, "Failed to send allowlist retrieved callback", e);
            }
        }

        @Override
        public void requestRules(IContentCaptureProcessingConfigurationCallback callback) {
            List<ContentCaptureProcessingRule> rules;
            try {
                rules = onGetRules();
            } catch (Exception e) {
                Log.e(TAG, "Failed to retrieve rules", e);
                try {
                    callback.onRulesRetrieveFailed();
                } catch (RemoteException re) {
                    Log.w(TAG, "Failed to send error callback for rules", re);
                }
                return;
            }

            try {
                callback.onRulesRetrieved(rules);
            } catch (RemoteException e) {
                Log.w(TAG, "Failed to send rules retrieved callback", e);
            }
        }
    }
}
