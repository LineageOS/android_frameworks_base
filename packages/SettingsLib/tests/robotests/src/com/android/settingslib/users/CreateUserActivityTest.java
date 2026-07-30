/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.settingslib.users;

import static com.android.settingslib.users.CreateUserActivity.EXTRA_IS_ADMIN;
import static com.android.settingslib.users.CreateUserActivity.EXTRA_USER_ICON_PATH;
import static com.android.settingslib.users.CreateUserActivity.EXTRA_USER_NAME;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.MotionEvent;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
public class CreateUserActivityTest {

    private static final String TEST_USER_NAME = "test_user";
    private static final String TEST_USER_ICON_PATH = "/test_path";
    private static final boolean TEST_IS_ADMIN = true;

    private Context mContext;
    private CreateUserActivity mCreateUserActivity;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.application;
        mCreateUserActivity = Robolectric.buildActivity(CreateUserActivity.class).setup().get();
    }

    /**
     * Verifies that {@link CreateUserActivity#createIntentForStart} correctly populates
     * the required intent extras.
     */
    @Test
    public void createIntentForStart_setsRequiredExtras() {
        // Arrange & Act
        Intent intent = CreateUserActivity.createIntentForStart(
                mContext,
                /* canCreateAdminUser= */ true,
                /* canEditUserInfo= */ false,
                "com.android.settings.files");

        // Assert
        assertThat(intent.getComponent().getClassName())
                .isEqualTo(CreateUserActivity.class.getName());
        assertThat(intent.getBooleanExtra("can_create_admin", false)).isTrue();
        assertThat(intent.getBooleanExtra("can_edit_user_info", true)).isFalse();
        assertThat(intent.getStringExtra("file_authority")).isEqualTo("com.android.settings.files");
    }

    /**
     * Verifies that when {@link CreateUserActivity} is created, the user setup dialog
     * is instantiated and displayed to the user.
     */
    @Test
    public void onCreate_createsAndShowsSetupUserDialog() {
        // Arrange
        Intent intent = CreateUserActivity.createIntentForStart(
                mContext,
                /* canCreateAdminUser= */ true,
                /* canEditUserInfo= */ true,
                "com.android.settings.files");

        // Act
        Robolectric.buildActivity(CreateUserActivity.class, intent)
                .setup();

        // Assert
        Dialog latestDialog = ShadowDialog.getLatestDialog();
        assertThat(latestDialog).isNotNull();
        assertThat(latestDialog.isShowing()).isTrue();
    }

    @Test
    public void startActivity_startsActivityForResult() {
        Intent activityIntent = CreateUserActivity.createIntentForStart(mContext, true, true, "");
        mCreateUserActivity.startActivity(activityIntent, null);

        assertThat(shadowOf(mCreateUserActivity).getNextStartedActivityForResult().intent)
                .isEqualTo(activityIntent);
    }

    @Test
    public void onTouchEvent_finishesActivityAndCancelsResult() {
        mCreateUserActivity.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 0, 0,
                0));

        assertThat(mCreateUserActivity.isFinishing()).isTrue();
        assertThat(shadowOf(mCreateUserActivity).getResultCode())
                .isEqualTo(Activity.RESULT_CANCELED);
    }

    @Test
    public void setSuccessResult_finishesActivityAndSetsSuccessResult() {
        Drawable mockDrawable = mock(Drawable.class);

        mCreateUserActivity.setSuccessResult(TEST_USER_NAME, mockDrawable, TEST_USER_ICON_PATH,
                TEST_IS_ADMIN);

        assertThat(mCreateUserActivity.isFinishing()).isTrue();
        assertThat(shadowOf(mCreateUserActivity).getResultCode()).isEqualTo(Activity.RESULT_OK);

        Intent resultIntent = shadowOf(mCreateUserActivity).getResultIntent();
        assertThat(resultIntent.getStringExtra(EXTRA_USER_NAME)).isEqualTo(TEST_USER_NAME);
        assertThat(resultIntent.getBooleanExtra(EXTRA_IS_ADMIN, false)).isEqualTo(TEST_IS_ADMIN);
        assertThat(resultIntent.getStringExtra(EXTRA_USER_ICON_PATH))
                .isEqualTo(TEST_USER_ICON_PATH);
    }

    @Test
    public void cancel_finishesActivityAndSetsCancelResult() {
        mCreateUserActivity.cancel();

        assertThat(mCreateUserActivity.isFinishing()).isTrue();
        assertThat(shadowOf(mCreateUserActivity).getResultCode())
                .isEqualTo(Activity.RESULT_CANCELED);
    }

    @Test
    public void onSaveInstanceState_savesDialogState() {
        Bundle outState = new Bundle();
        mCreateUserActivity.onSaveInstanceState(outState);

        CreateUserActivity restoredActivity =
                Robolectric.buildActivity(CreateUserActivity.class).setup(outState).get();

        assertThat(restoredActivity.mSetupUserDialog).isNotNull();
        assertThat(restoredActivity.mSetupUserDialog.isShowing()).isTrue();
    }
}
