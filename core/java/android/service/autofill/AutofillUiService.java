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

package android.service.autofill;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SdkConstant;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Base class for the Autofill UI service. UI services extend this class to handle
 * UI requests from the system server.
 *
 * <p>A service implementation must register the intent filter
 * {@code "android.service.autofill.AutofillUiService"} to be discovered by the system.
 *
 * <p>TODO(b/503626198): Require implementations to be protected with the signature-level
 * {@code android.permission.BIND_AUTOFILL_UI_SERVICE} permission (declared in a follow-up CL) so
 * that only the system can bind to it.
 */
@Hide
@FlaggedApi(Flags.FLAG_AUTOFILL_UI_DECOUPLING)
public abstract class AutofillUiService extends Service {
    /**
     * The {@link Intent} action the system uses to discover and bind to an
     * {@link AutofillUiService}. Implementations must declare this action in an
     * {@code <intent-filter>} of their service declaration in the manifest.
     */
    @SdkConstant(SdkConstant.SdkConstantType.SERVICE_ACTION)
    public static final String SERVICE_ACTION = "android.service.autofill.AutofillUiService";

    /** No UI type selected or applicable. */
    public static final int UI_TYPE_NONE = 0;

    /** Represents the classic dropdown popup style shown next to the focused anchor field. */
    public static final int UI_TYPE_DROPDOWN = 1;

    /** Represents the bottom sheet dialog UI shown for filling/credentials selection. */
    public static final int UI_TYPE_FILL_DIALOG = 2;

    /** Represents the system dialog UI prompting the user to save credentials/details. */
    public static final int UI_TYPE_SAVE_DIALOG = 3;

    /** Represents a system-level message shown to the user. */
    public static final int UI_TYPE_MESSAGE = 4;

    @Hide
    @IntDef(
            prefix = {"UI_TYPE_"},
            value = {
                UI_TYPE_NONE,
                UI_TYPE_DROPDOWN,
                UI_TYPE_FILL_DIALOG,
                UI_TYPE_SAVE_DIALOG,
                UI_TYPE_MESSAGE
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface UiType {}

    /** Returns a string representation of the given {@link UiType} value. */
    public static String uiTypeToString(@UiType int value) {
        return switch (value) {
            case UI_TYPE_NONE -> "UI_TYPE_NONE";
            case UI_TYPE_DROPDOWN -> "UI_TYPE_DROPDOWN";
            case UI_TYPE_FILL_DIALOG -> "UI_TYPE_FILL_DIALOG";
            case UI_TYPE_SAVE_DIALOG -> "UI_TYPE_SAVE_DIALOG";
            case UI_TYPE_MESSAGE -> "UI_TYPE_MESSAGE";
            default -> Integer.toHexString(value);
        };
    }

    private final AutofillUiServiceStub mStub = new AutofillUiServiceStub();

    @Override
    @Nullable
    public final IBinder onBind(@NonNull Intent intent) {
        if (SERVICE_ACTION.equals(intent.getAction())) {
            return mStub.asBinder();
        }
        return null;
    }

    /** Binder stub handling incoming calls from the system server. */
    private static final class AutofillUiServiceStub extends IAutofillUiService.Stub {
    }
}
