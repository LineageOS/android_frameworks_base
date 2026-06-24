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

package android.service.personalcontext.insight;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.os.Parcel;
import android.os.Parcelable;
import android.service.personalcontext.Flags;
import android.service.personalcontext.renderer.InsightRendererService;
import android.service.personalcontext.understander.ContextUnderstanderService;

import java.util.Objects;

/**
 * Represents an App Function execution request specified by {@link ContextUnderstanderService}
 * and fulfilled by {@link InsightRendererService} instances that live within trusted UI components
 * like SysUI & Recents.
 */
@SystemApi
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_APP_FUNCTIONS_SUPPORT)
public final class RemoteAppFunctionAction implements Parcelable {

    @NonNull private final ExecuteAppFunctionRequest mRequest;

    /**
     * Creates a new {@link RemoteAppFunctionAction}.
     *
     * @param request The underlying {@link ExecuteAppFunctionRequest} to be executed.
     */
    private RemoteAppFunctionAction(
            @NonNull ExecuteAppFunctionRequest request) {
        mRequest = Objects.requireNonNull(request, "request cannot be null");
    }

    private RemoteAppFunctionAction(@NonNull Parcel in) {
        mRequest = Objects.requireNonNull(in.readTypedObject(ExecuteAppFunctionRequest.CREATOR));
    }

    /** Returns the underlying {@link ExecuteAppFunctionRequest} to be executed. */
    @NonNull
    @SystemApi
    public ExecuteAppFunctionRequest getRequest() {
        return mRequest;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        RemoteAppFunctionAction that = (RemoteAppFunctionAction) o;
        return Objects.equals(
                        mRequest.getTargetPackageName(), that.mRequest.getTargetPackageName())
                && Objects.equals(
                        mRequest.getFunctionIdentifier(), that.mRequest.getFunctionIdentifier())
                && Objects.equals(mRequest.getParameters(), that.mRequest.getParameters());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mRequest.getTargetPackageName(),
                mRequest.getFunctionIdentifier(),
                mRequest.getParameters());
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mRequest, flags);
    }

    @NonNull
    public static final Creator<RemoteAppFunctionAction> CREATOR =
            new Creator<>() {
                @Override
                public RemoteAppFunctionAction createFromParcel(@NonNull Parcel in) {
                    return new RemoteAppFunctionAction(in);
                }

                @Override
                public RemoteAppFunctionAction[] newArray(int size) {
                    return new RemoteAppFunctionAction[size];
                }
            };

    /**
     * Builder for {@link RemoteAppFunctionAction}. All fields (request) are required to build
     * a valid {@link RemoteAppFunctionAction}. The builder will throw an
     * {@link IllegalStateException} if any field is missing when {@link #build()} is invoked.
     */
    @SystemApi
    @Hide
    @FlaggedApi(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_APP_FUNCTIONS_SUPPORT)
    public static final class Builder {
        @Nullable private ExecuteAppFunctionRequest mRequest;

        /**
         * Creates a new Builder.
         *
         * @param request The underlying {@link ExecuteAppFunctionRequest} to be executed.
         */
        @SystemApi
        public Builder(@NonNull ExecuteAppFunctionRequest request) {
            mRequest = Objects.requireNonNull(request, "request cannot be null");
        }

        /**
         * Builds the {@link RemoteAppFunctionAction}.
         */
        @NonNull
        @SystemApi
        public RemoteAppFunctionAction build() {
            if (mRequest == null) {
                throw new IllegalStateException("request is required");
            }
            return new RemoteAppFunctionAction(mRequest);
        }
    }
}
