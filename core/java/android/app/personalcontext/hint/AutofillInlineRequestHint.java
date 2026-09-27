/*
 * Copyright 2026 The Android Open Source Project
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

package android.app.personalcontext.hint;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import static java.util.Objects.requireNonNull;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.assist.AssistStructure;
import android.app.personalcontext.Token;
import android.content.ComponentName;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.service.personalcontext.Flags;
import android.view.autofill.AutofillId;
import android.view.autofill.AutofillValue;
import android.view.autofill.IAugmentedAutofillManagerClient;
import android.view.inputmethod.InlineSuggestionsRequest;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * A hint representing an incoming request from the autofill framework for inline suggestions for
 * use by augmented autofill.
 *
 * <p>When regular autofill falls back to augmented autofill, the personal context system and the
 * registered {@link AugmentedAutofillService} both receive requests in parallel. This hint provides
 * the same information as the request to {@link AugmentedAutofillService#handleOnFillRequest} so
 * that personal context can also generate suggestions.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public class AutofillInlineRequestHint extends ContextHint {
    private static final String KEY_SESSION_ID = "session_id";
    private static final String KEY_TASK_ID = "task_id";
    private static final String KEY_REQUEST_TIMESTAMP = "request_timestamp";
    private static final String KEY_ACTIVITY_COMPONENT = "activity_component";
    private static final String KEY_FOCUSED_ID = "focused_id";
    private static final String KEY_AUTOFILL_VALUE = "autofill_value";
    private static final String KEY_INLINE_SUGGESTIONS_REQUEST = "inline_suggestions_request";
    private static final String KEY_AUGMENTED_AUTOFILL_MANAGER_CLIENT =
            "augmented_autofill_manager_client";
    private static final String KEY_SERVICE_COMPAT = "service_compat";

    private final int mSessionId;
    private final int mTaskId;
    private final long mRequestTimestampMillis;
    private final ComponentName mActivityComponent;
    private final AutofillId mFocusedId;
    @Nullable private final AutofillValue mAutofillValue;
    private final InlineSuggestionsRequest mInlineSuggestionsRequest;
    private final AugmentedAutofillProxy mAugmentedAutofillProxy;
    private final @NonNull Bundle mServiceCompat;

    @Hide
    AutofillInlineRequestHint(
            @NonNull ConstructorParams baseParams,
            int sessionId,
            int taskId,
            long requestTimestampMillis,
            @NonNull ComponentName activityComponent,
            @NonNull AutofillId focusedId,
            @Nullable AutofillValue autofillValue,
            @NonNull InlineSuggestionsRequest inlineSuggestionsRequest,
            @NonNull AugmentedAutofillProxy augmentedAutofillProxy,
            @NonNull Bundle serviceCompat) {
        super(baseParams);
        mSessionId = sessionId;
        mTaskId = taskId;
        mRequestTimestampMillis = requestTimestampMillis;
        mActivityComponent = requireNonNull(activityComponent);
        mFocusedId = requireNonNull(focusedId);
        mAutofillValue = autofillValue;
        mInlineSuggestionsRequest = requireNonNull(inlineSuggestionsRequest);
        mAugmentedAutofillProxy = requireNonNull(augmentedAutofillProxy);
        mServiceCompat = requireNonNull(serviceCompat);
    }

    /**
     * Creates an instance of {@link AugmentedAutofillProxy} wrapping the provided binder.
     *
     * @param binder the IBinder to interface with the augmented autofill service
     * @return a new {@link AugmentedAutofillProxy} instance
     */
    @Hide
    @NonNull
    public static AugmentedAutofillProxy createAugmentedAutofillProxy(
            @NonNull android.os.IBinder binder) {
        return new AugmentedAutofillProxyImpl(binder);
    }

    /** Internal constructor only for use by {@link ContextHint#createHintFromBundle(Bundle)}. */
    @Hide
    AutofillInlineRequestHint(@NonNull ConstructorParams baseParams, Bundle bundle) {
        super(baseParams);
        mSessionId = bundle.getInt(KEY_SESSION_ID);
        mTaskId = bundle.getInt(KEY_TASK_ID);
        mRequestTimestampMillis = bundle.getLong(KEY_REQUEST_TIMESTAMP);
        mActivityComponent =
                requireNonNull(bundle.getParcelable(KEY_ACTIVITY_COMPONENT, ComponentName.class));
        mFocusedId = requireNonNull(bundle.getParcelable(KEY_FOCUSED_ID, AutofillId.class));
        AutofillValue autofillValue = bundle.getParcelable(KEY_AUTOFILL_VALUE, AutofillValue.class);
        mAutofillValue = autofillValue;
        mInlineSuggestionsRequest =
                requireNonNull(
                        bundle.getParcelable(
                                KEY_INLINE_SUGGESTIONS_REQUEST, InlineSuggestionsRequest.class));
        mAugmentedAutofillProxy =
                new AugmentedAutofillProxyImpl(
                        requireNonNull(bundle.getBinder(KEY_AUGMENTED_AUTOFILL_MANAGER_CLIENT)));
        mServiceCompat = requireNonNull(bundle.getParcelable(KEY_SERVICE_COMPAT, Bundle.class));
    }

    /** Internal constructor only for use by {@link ContextHint#readFromParcel}. */
    @Hide
    AutofillInlineRequestHint(@NonNull ConstructorParams baseParams, @NonNull Parcel src) {
        this(
                baseParams,
                src.readInt(),
                src.readInt(),
                src.readLong(),
                requireNonNull(src.readParcelable(null, ComponentName.class)),
                requireNonNull(src.readParcelable(null, AutofillId.class)),
                src.readParcelable(null, AutofillValue.class),
                requireNonNull(src.readParcelable(null, InlineSuggestionsRequest.class)),
                new AugmentedAutofillProxyImpl(src.readStrongBinder()),
                requireNonNull(src.readBundle(Bundle.class.getClassLoader())));
    }

    /**
     * Creates a new {@link AutofillInlineRequestHint}.
     *
     * @param sessionId ID of the autofill session this request is associated with
     * @param taskId ID of the task of the activity associated with this request
     * @param requestTimestampMillis the timestamp of the request
     * @param activityComponent component name of the activity involved in autofill
     * @param focusedId ID for the node focused by autofill
     * @param autofillValue information on the view to be filled
     * @param inlineSuggestionsRequest request data for this hint
     * @param augmentedAutofillProxy the {@link IBinder} used for requesting information from
     *                               the augmented autofill service.
     */
    @Hide
    public AutofillInlineRequestHint(int sessionId,
            int taskId,
            long requestTimestampMillis,
            @NonNull ComponentName activityComponent,
            @NonNull AutofillId focusedId,
            @NonNull AutofillValue autofillValue,
            @NonNull InlineSuggestionsRequest inlineSuggestionsRequest,
            @NonNull IBinder augmentedAutofillProxy) {
        this(new ConstructorParams.Builder().build(),
                sessionId,
                taskId,
                requestTimestampMillis,
                activityComponent,
                focusedId,
                autofillValue,
                inlineSuggestionsRequest,
                new AugmentedAutofillProxyImpl(requireNonNull(augmentedAutofillProxy)),
                Bundle.EMPTY);
    }

    /**
     * Creates a new {@link AutofillInlineRequestHint}.
     *
     * @param sessionId ID of the autofill session this request is associated with
     * @param taskId ID of the task of the activity associated with this request
     * @param requestTimestampMillis the timestamp of the request in milliseconds since epoch
     * @param activityComponent component name of the activity involved in autofill
     * @param focusedId ID for the node focused by autofill
     * @param autofillValue information on the view to be filled
     * @param inlineSuggestionsRequest request data for this hint
     * @param augmentedAutofillProxy the {@link AugmentedAutofillProxy} used for
     *                               requesting information from the augmented autofill service.
     */
    @Hide
    public AutofillInlineRequestHint(int sessionId,
            int taskId,
            long requestTimestampMillis,
            @NonNull ComponentName activityComponent,
            @NonNull AutofillId focusedId,
            @NonNull AutofillValue autofillValue,
            @NonNull InlineSuggestionsRequest inlineSuggestionsRequest,
            @NonNull AugmentedAutofillProxy augmentedAutofillProxy) {
        this(new ConstructorParams.Builder().build(),
                sessionId,
                taskId,
                requestTimestampMillis,
                activityComponent,
                focusedId,
                autofillValue,
                inlineSuggestionsRequest,
                augmentedAutofillProxy,
                Bundle.EMPTY);
    }

    @Override
    void writeImplementationDataToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mSessionId);
        dest.writeInt(mTaskId);
        dest.writeLong(mRequestTimestampMillis);
        dest.writeParcelable(mActivityComponent, flags);
        dest.writeParcelable(mFocusedId, flags);
        dest.writeParcelable(mAutofillValue, flags);
        dest.writeParcelable(mInlineSuggestionsRequest, flags);
        dest.writeStrongBinder(mAugmentedAutofillProxy.asBinder());
        dest.writeBundle(mServiceCompat);
    }

    @Override
    @HintType
    int getHintType() {
        return HINT_TYPE_AUTOFILL_INLINE_REQUEST;
    }

    /** Returns compatibility data for the service. */
    @Hide
    @NonNull
    public Bundle getServiceCompat() {
        return mServiceCompat;
    }

    /**
     * Returns the autofill session ID this request is associated with. This is an internal ID used
     * by the renderer to identify what autofill session to associate a produced insight with.
     */
    public int getSessionId() {
        return mSessionId;
    }

    /**
     * Returns the task ID of the activity associated with this request.
     */
    public int getTaskId() {
        return mTaskId;
    }

    /**
     * Returns the timestamp of the request in milliseconds since epoch.
     */
    public long getRequestTimestampMillis() {
        return mRequestTimestampMillis;
    }

    /**
     * Returns the timestamp of the request.
     */
    @Hide
    @NonNull
    public java.time.Instant getRequestTimestamp() {
        return java.time.Instant.ofEpochMilli(mRequestTimestampMillis);
    }

    /**
     * Returns the component name of the activity involved in autofill.
     */
    @NonNull
    public ComponentName getActivityComponent() {
        return mActivityComponent;
    }

    /**
     * Returns the ID for the node focused by autofill.
     */
    @NonNull
    public AutofillId getFocusedId() {
        return mFocusedId;
    }

    /**
     * Returns information on the view to be filled.
     */
    @Nullable
    public AutofillValue getAutofillValue() {
        return mAutofillValue;
    }

    /**
     * Returns the request data for this hint.
     */
    @NonNull
    public InlineSuggestionsRequest getInlineSuggestionsRequest() {
        return mInlineSuggestionsRequest;
    }

    /**
     * Returns the proxy used for requesting information from the augmented autofill service.
     */
    @Hide
    @NonNull
    public AugmentedAutofillProxy getAugmentedAutofillProxy() {
        return mAugmentedAutofillProxy;
    }

    @Override
    @Hide
    @NonNull
    public void writeToSignatureParcel(@NonNull Parcel dest) {
        dest.writeInt(mSessionId);
        dest.writeLong(mRequestTimestampMillis);
        dest.writeParcelable(mActivityComponent, 0);
        dest.writeParcelable(mFocusedId, 0);
        dest.writeParcelable(mAutofillValue, 0);
        dest.writeParcelable(mInlineSuggestionsRequest, 0);
        dest.writeStrongBinder(mAugmentedAutofillProxy.asBinder());
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;
        final AutofillInlineRequestHint that = (AutofillInlineRequestHint) o;
        return mSessionId == that.mSessionId
                && mTaskId == that.mTaskId
                && mRequestTimestampMillis == that.mRequestTimestampMillis
                && Objects.equals(mActivityComponent, that.mActivityComponent)
                && Objects.equals(mFocusedId, that.mFocusedId)
                && Objects.equals(mAutofillValue, that.mAutofillValue)
                && Objects.equals(mInlineSuggestionsRequest, that.mInlineSuggestionsRequest)
                && Objects.equals(mAugmentedAutofillProxy.asBinder(),
                that.mAugmentedAutofillProxy.asBinder());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mSessionId,
                mTaskId,
                mRequestTimestampMillis,
                mActivityComponent,
                mFocusedId,
                mAutofillValue,
                mInlineSuggestionsRequest,
                mAugmentedAutofillProxy.asBinder());
    }

    @Override
    public String toString() {
        return "AutofillInlineRequestHint{"
                + "mSessionId="
                + mSessionId
                + ", mTaskId="
                + mTaskId
                + ", mRequestTimestampMillis="
                + mRequestTimestampMillis
                + ", mActivityComponent="
                + mActivityComponent
                + ", mFocusedId="
                + mFocusedId
                + ", mAutofillValue="
                + mAutofillValue
                + ", mInlineSuggestionsRequest="
                + mInlineSuggestionsRequest
                + ", mAugmentedAutofillProxy="
                + mAugmentedAutofillProxy
                + '}';
    }

    @NonNull
    @Override
    Bundle toBundleImpl() {
        Bundle bundle = new Bundle();
        bundle.putInt(KEY_SESSION_ID, mSessionId);
        bundle.putInt(KEY_TASK_ID, mTaskId);
        bundle.putLong(KEY_REQUEST_TIMESTAMP, mRequestTimestampMillis);
        bundle.putParcelable(KEY_ACTIVITY_COMPONENT, mActivityComponent);
        bundle.putParcelable(KEY_FOCUSED_ID, mFocusedId);
        bundle.putParcelable(KEY_AUTOFILL_VALUE, mAutofillValue);
        bundle.putParcelable(KEY_INLINE_SUGGESTIONS_REQUEST, mInlineSuggestionsRequest);
        bundle.putBinder(KEY_AUGMENTED_AUTOFILL_MANAGER_CLIENT, mAugmentedAutofillProxy.asBinder());
        bundle.putBundle(KEY_SERVICE_COMPAT, mServiceCompat);
        return bundle;
    }

    /**
     * Proxy for requesting information from the augmented autofill service.
     *
     * <p>This class wraps the {@link IAugmentedAutofillManagerClient} binder, which is provided to
     * the main {@link AugmentedAutofillService} directly when an augmented autofill request is
     * sent. This proxy is used by {@link PersonalContextManager} to fetch additional autofill
     * information.
     */
    private static final class AugmentedAutofillProxyImpl implements AugmentedAutofillProxy {
        private final IAugmentedAutofillManagerClient mClient;

        /**
         * Creates an instance of {@link AugmentedAutofillProxyImpl} with a raw {@link IBinder} of a
         * {@link IAugmentedAutofillManagerClient}.
         */
        private AugmentedAutofillProxyImpl(@NonNull IBinder binder) {
            mClient = IAugmentedAutofillManagerClient.Stub.asInterface(binder);
        }

        // TODO(b/491604658): change @NonNull to @Nullable
        @NonNull
        @Override
        public AssistStructure.ViewNode fetchFocusedViewNode(@NonNull AutofillId focusedId) {
            try {
                final AssistStructure.ViewNodeParcelable viewNodeParcelable =
                        mClient.getViewNodeParcelable(focusedId);
                if (viewNodeParcelable != null) {
                    return viewNodeParcelable.getViewNode();
                } else {
                    return null;
                }
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
        }

        @NonNull
        @Override
        public Rect fetchViewCoordinates(@NonNull AutofillId focusedId) {
            try {
                return mClient.getViewCoordinates(focusedId);
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
        }

        @NonNull
        @Override
        public IBinder asBinder() {
            return mClient.asBinder();
        }
    }

    /**
     * Builder used to create a {@link AutofillInlineRequestHint}.
     */
    @Hide
    public static final class Builder {
        private final ConstructorParams.Builder mBaseBuilder = new ConstructorParams.Builder();
        private int mSessionId;
        private int mTaskId;
        private final long mRequestTimestampMillis;
        private final ComponentName mActivityComponent;
        private final AutofillId mFocusedId;
        private AutofillValue mAutofillValue;
        private final InlineSuggestionsRequest mInlineSuggestionsRequest;
        private final AugmentedAutofillProxy mAugmentedAutofillProxy;
        private Bundle mServiceCompat = Bundle.EMPTY;

        /**
         * Creates an instance of {@link AutofillInlineRequestHint.Builder}.
         * @param sessionId ID of the autofill session this request is associated with
         * @param taskId ID of the task of the activity associated with this request
         * @param requestTimestampMillis the timestamp of the request in milliseconds since epoch
         * @param activityComponent component name of the activity involved in autofill
         * @param focusedId ID for the node focused by autofill
         * @param autofillValue information on the view to be filled
         * @param inlineSuggestionsRequest request data for this hint
         * @param augmentedAutofillProxy the {@link IBinder} used for requesting information from
         *                               the augmented autofill service.
         */
        public Builder(int sessionId,
                int taskId,
                long requestTimestampMillis,
                @NonNull ComponentName activityComponent,
                @NonNull AutofillId focusedId,
                @NonNull AutofillValue autofillValue,
                @NonNull InlineSuggestionsRequest inlineSuggestionsRequest,
                @NonNull IBinder augmentedAutofillProxy) {
            this(sessionId,
                    taskId,
                    requestTimestampMillis,
                    activityComponent,
                    focusedId,
                    autofillValue,
                    inlineSuggestionsRequest,
                    new AugmentedAutofillProxyImpl(requireNonNull(augmentedAutofillProxy)));
        }

        /**
         * Creates an instance of {@link AutofillInlineRequestHint.Builder}.
         *
         * @param sessionId ID of the autofill session this request is associated with
         * @param taskId ID of the task of the activity associated with this request
         * @param requestTimestampMillis the timestamp of the request in milliseconds since epoch
         * @param activityComponent component name of the activity involved in autofill
         * @param focusedId ID for the node focused by autofill
         * @param autofillValue information on the view to be filled
         * @param inlineSuggestionsRequest request data for this hint
         * @param augmentedAutofillProxy the {@link IAugmentedAutofillManagerClient} used for
         *                               requesting information from the augmented autofill service.
         */
        public Builder(int sessionId,
                int taskId,
                long requestTimestampMillis,
                @NonNull ComponentName activityComponent,
                @NonNull AutofillId focusedId,
                @NonNull AutofillValue autofillValue,
                @NonNull InlineSuggestionsRequest inlineSuggestionsRequest,
                @NonNull AugmentedAutofillProxy augmentedAutofillProxy) {
            mSessionId = sessionId;
            mTaskId = taskId;
            mRequestTimestampMillis = requestTimestampMillis;
            mActivityComponent = requireNonNull(activityComponent);
            mFocusedId = requireNonNull(focusedId);
            mAutofillValue = autofillValue;
            mInlineSuggestionsRequest = requireNonNull(inlineSuggestionsRequest);
            mAugmentedAutofillProxy  = requireNonNull(augmentedAutofillProxy);
        }

        /**
         * Adds a token to the resulting {@link AutofillInlineRequestHint}.
         *
         * @param token the token to add
         */
        @NonNull
        public Builder addToken(@NonNull Token token) {
            mBaseBuilder.addToken(token);
            return this;
        }

        /** Sets the compatibility bundle. */
        @Hide
        @NonNull
        public Builder setServiceCompat(@NonNull Bundle serviceCompat) {
            mServiceCompat = requireNonNull(serviceCompat);
            return this;
        }

        /** Returns the built {@link AutofillInlineRequestHint}. */
        @NonNull
        public AutofillInlineRequestHint build() {
            return new AutofillInlineRequestHint(
                    mBaseBuilder.build(),
                    mSessionId,
                    mTaskId,
                    mRequestTimestampMillis,
                    mActivityComponent,
                    mFocusedId,
                    mAutofillValue,
                    mInlineSuggestionsRequest,
                    mAugmentedAutofillProxy,
                    mServiceCompat);
        }
    }
}
