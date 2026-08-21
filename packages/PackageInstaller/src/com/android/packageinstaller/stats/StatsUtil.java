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

package com.android.packageinstaller.stats;

import androidx.annotation.IntDef;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public class StatsUtil {

    public static final int PIA_INSTALL_STAGE_UNKNOWN = 0;
    public static final int PIA_INSTALL_STAGE_STAGING = 1;
    public static final int PIA_INSTALL_STAGE_READY = 2;
    public static final int PIA_INSTALL_STAGE_USER_ACTION_REQUIRED = 3;
    public static final int PIA_INSTALL_STAGE_INSTALLING = 4;
    public static final int PIA_INSTALL_STAGE_SUCCESS = 5;
    public static final int PIA_INSTALL_STAGE_FAILED = 6;
    public static final int PIA_INSTALL_STAGE_VERIFICATION_CONFIRMATION_REQUIRED = 7;
    public static final int PIA_INSTALL_STAGE_VERIFICATION_FAILURE = 8;
    public static final int PIA_INSTALL_STAGE_INSTALL_UNKNOWN_APP_THREE_BUTTON_DIALOG_SCREEN = 9;
    public static final int PIA_INSTALL_STAGE_REGISTERED_APP_STORE_CONFIRMATION_SCREEN = 10;
    public static final int PIA_INSTALL_ABORTED_SCREEN = 11;
    public static final int PIA_INSTALL_STAGE_ANONYMOUS_APP_SCREEN = 12;
    public static final int PIA_INSTALL_STAGE_INSTALL_CONFIRMATION = 13;
    public static final int PIA_INSTALL_UNKNOWN_SOURCE_SCREEN = 14;
    public static final int PIA_INSTALL_STAGE_REGISTERED_APP_STORE_SUCCESS_SCREEN = 15;
    public static final int PIA_INSTALL_STAGE_REGISTERED_APP_STORE_FAILED_SCREEN = 16;
    public static final int PIA_UPDATE_STAGE_VERIFICATION_CONFIRMATION_REQUIRED = 17;

    /** The status of encoding fetch. */
    @IntDef(
            value = {
                    PIA_INSTALL_STAGE_UNKNOWN,
                    PIA_INSTALL_STAGE_STAGING,
                    PIA_INSTALL_STAGE_READY,
                    PIA_INSTALL_STAGE_USER_ACTION_REQUIRED,
                    PIA_INSTALL_STAGE_INSTALLING,
                    PIA_INSTALL_STAGE_SUCCESS,
                    PIA_INSTALL_STAGE_FAILED,
                    PIA_INSTALL_STAGE_VERIFICATION_CONFIRMATION_REQUIRED,
                    PIA_INSTALL_STAGE_VERIFICATION_FAILURE,
                    PIA_INSTALL_STAGE_INSTALL_UNKNOWN_APP_THREE_BUTTON_DIALOG_SCREEN,
                    PIA_INSTALL_STAGE_REGISTERED_APP_STORE_CONFIRMATION_SCREEN,
                    PIA_INSTALL_ABORTED_SCREEN,
                    PIA_INSTALL_STAGE_ANONYMOUS_APP_SCREEN,
                    PIA_INSTALL_STAGE_INSTALL_CONFIRMATION,
                    PIA_INSTALL_UNKNOWN_SOURCE_SCREEN,
                    PIA_INSTALL_STAGE_REGISTERED_APP_STORE_SUCCESS_SCREEN,
                    PIA_INSTALL_STAGE_REGISTERED_APP_STORE_FAILED_SCREEN,
                    PIA_UPDATE_STAGE_VERIFICATION_CONFIRMATION_REQUIRED
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface PiaInstallStage {}

    public static final int ACTION_UNSPECIFIED = 0;
    public static final int ACTION_NEGATIVE = 1;
    public static final int ACTION_NEUTRAL = 2;
    public static final int ACTION_POSITIVE = 3;
    public static final int ACTION_DISMISSED = 4;

    @IntDef(
            value = {
                    ACTION_UNSPECIFIED,
                    ACTION_NEGATIVE,
                    ACTION_NEUTRAL,
                    ACTION_POSITIVE,
                    ACTION_DISMISSED
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface PiaDialogAction {}

}
