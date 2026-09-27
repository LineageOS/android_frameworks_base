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

package android.app.personalcontext.understander;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Response options for a prompt to enable/register a personal context understander.
 * {@link RegistrationResponse} takes in a {@link RegistrationRequest} at construction and is sent
 * via
 * {@link PersonalContextManager#respondToUnderstanderRegistrationRequest(RegistrationResponse)}.
 * The response field is used to declare the user's intent. {@link #RESPONSE_PROCEED} is used to
 * indicate the user wants to move forward with the registration process. {@link #RESPONSE_CANCEL}
 * indicates the user wants to cancel the flow.
 *
 * @see ContextUnderstanderService
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
public final class RegistrationResponse {

    @NonNull private final RegistrationRequest mRequest;
    private final @Response int mResponse;

    /**
     * Creates a new RegistrationResponse.
     */
    public RegistrationResponse(@NonNull RegistrationRequest request, @Response int response) {
        mRequest = Objects.requireNonNull(request);
        mResponse = response;
    }

    /**
     * Returns the RegistrationRequest associated with this response.
     */
    @NonNull
    public RegistrationRequest getRequest() {
        return mRequest;
    }

    /**
     * Returns the response code.
     */
    public @Response int getResponse() {
        return mResponse;
    }

    /**
     * Unknown response to an understander registration request.
     */
    public static final int RESPONSE_UNKNOWN = 0;

    /**
     * Proceed with registering the understander.
     */
    public static final int RESPONSE_PROCEED = 1;

    /**
     * Cancel the understander registration request.
     */
    public static final int RESPONSE_CANCEL = 2;

    /**
     * Response options to a prompt for enabling/registering a personal context understander.
     */
    @Hide
    @IntDef(prefix = {"RESPONSE_"}, value = {
            RESPONSE_UNKNOWN,
            RESPONSE_PROCEED,
            RESPONSE_CANCEL,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Response { }
}
