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

package android.app.privatecompute;

import static android.app.privatecompute.PccEgressException.ERROR_UNABLE_TO_DELIVER_REQUEST;
import static android.app.privatecompute.PccEgressException.ERROR_UNKNOWN;
import static android.app.privatecompute.flags.Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS;

import android.annotation.FlaggedApi;
import android.annotation.MainThread;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SdkConstant;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.OutcomeReceiver;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import java.util.Objects;

/**
 * Base Service to be implemented by the partner agent proxy process to receive egress queries from
 * a client running inside the Private Compute Core (PCC) sandbox.
 *
 * <p>To implement this service, you must extend this class and declare the service in your
 * AndroidManifest.xml with the intent action {@link #SERVICE_INTERFACE} and require the
 * {@code android.permission.BIND_PCC_EGRESS_SERVICE} permission to ensure only the system
 * can bind to it.
 */
@FlaggedApi(FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
public abstract class EgressReceiverService extends Service {
    private static final String TAG = "EgressReceiverService";

    /**
     * The Intent action that a partner egress receiver service must respond to. Add it to the
     * intent-filter of the service in your manifest.
     */
    @SdkConstant(SdkConstant.SdkConstantType.SERVICE_ACTION)
    public static final String SERVICE_INTERFACE =
            "android.app.privatecompute.EgressReceiverService";

    private final IBinder mBinder =
            new IEgressReceiver.Stub() {
                @Override
                public void requestReceived(EgressRequest request, IEgressCallback callback) {
                    if (callback == null) {
                        Log.e(TAG, "Callback is null, cannot proceed");
                        return;
                    }
                    if (request == null) {
                        try {
                            callback.onError(new PccEgressException(ERROR_UNKNOWN));
                        } catch (RemoteException re) {
                            Log.e(TAG, "Failed to return error callback on null request", re);
                        }
                        return;
                    }

                    getMainExecutor().execute(() -> {
                        try {
                            dispatchRequest(request, callback);
                        } catch (Exception e) {
                            try {
                                callback.onError(new PccEgressException(ERROR_UNKNOWN));
                            } catch (RemoteException re) {
                                Log.e(TAG, "Failed to return error callback", re);
                            }
                        }
                    });
                }
            };

    private void dispatchRequest(
            @NonNull EgressRequest<?> request, @NonNull IEgressCallback callback) {
        if (request instanceof AssistantQueryRequest assistantQueryRequest) {
            onQueryReceived(assistantQueryRequest, new EgressOutcomeReceiver<>(callback));
        } else {
            try {
                callback.onError(new PccEgressException(ERROR_UNKNOWN));
            } catch (RemoteException re) {
                Log.e(
                        TAG,
                        "Failed to return error callback on unsupported request",
                        re);
            }
        }
    }

    /**
     * Called when a query is received from a client running inside the Private Compute Core (PCC)
     * sandbox.
     *
     * <p>Note: This method is invoked on the main thread. Implementations should offload heavy work
     * to a background thread/executor to avoid blocking the main thread.
     *
     * @param request The {@link AssistantQueryRequest} containing the query payload.
     * @param callback The {@link OutcomeReceiver} to return the result or error.
     */
    @MainThread
    @FlaggedApi(FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void onQueryReceived(
            @NonNull AssistantQueryRequest request,
            @NonNull OutcomeReceiver<AssistantQueryResponse, PccEgressException> callback) {
        Objects.requireNonNull(request);
        Objects.requireNonNull(callback);
        callback.onError(new PccEgressException(ERROR_UNABLE_TO_DELIVER_REQUEST));
    }


    /**
     * Entry point for binding. This method is final to prevent overriding,
     * ensuring the system can securely route the AIDL binder.
     */
    @Override
    @Nullable
    public final IBinder onBind(@Nullable Intent intent) {
        if (Process.isPrivateComputeCoreUid(Process.myUid())) {
            throw new SecurityException(
                    "EgressReceiverService cannot run in a Private Compute Core UID");
        }
        if (intent != null && SERVICE_INTERFACE.equals(intent.getAction())) {
            return mBinder;
        }
        return null;
    }

    private static class EgressOutcomeReceiver<R extends EgressResponse>
            implements OutcomeReceiver<R, PccEgressException> {
        private final IEgressCallback mCallback;

        EgressOutcomeReceiver(IEgressCallback callback) {
            mCallback = callback;
        }

        @Override
        public void onResult(@NonNull R res) {
            Objects.requireNonNull(res);
            try {
                mCallback.onResult(res);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to deliver result", e);
            }
        }

        @Override
        public void onError(@NonNull PccEgressException ex) {
            Objects.requireNonNull(ex);
            try {
                mCallback.onError(ex);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to deliver error", e);
            }
        }
    }
}
