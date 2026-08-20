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

package com.android.internal.app;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

import static com.google.common.truth.Truth.assertThat;

import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.ColorDrawable;
import android.os.Process;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;
import android.widget.ScrollView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.android.compatibility.common.util.DisableAnimationRule;
import com.android.internal.R;

import com.google.testing.junit.testparameterinjector.TestParameter;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Instrumentation tests for {@link AppLockPermissionReviewActivity}. This file tests the UI and
 * lifecycle behavior.
 *
 * <p>We can't test {@link AppLockPermissionReviewActivity} directly since it launches in a
 * separate process and {@link ActivityScenario} only supports testing in the main process, so
 * we're using {@link AppLockPermissionReviewActivityTest} that extends
 * {@link AppLockPermissionReviewActivity} for testing.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(TestParameterInjector.class)
@EnableFlags({Flags.FLAG_APP_LOCK_CORE})
public class AppLockPermissionReviewActivityTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule
    public final DisableAnimationRule mDisableAnimationRule = new DisableAnimationRule();
    @Rule
    public final MockitoRule mMockitoRule = MockitoJUnit.rule();

    private static final String TEST_PACKAGE_NAME = "com.android.test";
    private static final String TEST_APP_LABEL = "Test App";
    private static final String PACKAGE_TO_LOCK = "com.android.target_package";
    private static final String SYSTEM_PACKAGE_NAME = "android";
    private static final String APP_PHOTOS = "App_Photos";
    private static final String APP_FILES = "App_Files";
    private static final String APP_MESSAGES = "App_Messages";

    private static final String[] PHOTO_PERMISSIONS = new String[] {
        android.Manifest.permission.READ_MEDIA_IMAGES,
        android.Manifest.permission.READ_MEDIA_VIDEO,
        android.Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        android.Manifest.permission.MANAGE_EXTERNAL_STORAGE,
    };
    private static final String[] FILE_PERMISSIONS = new String[] {
            android.Manifest.permission.MANAGE_EXTERNAL_STORAGE,
    };
    private static final String[] MESSAGES_PERMISSIONS = new String[] {
            android.Manifest.permission.READ_SMS,
            android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.RECEIVE_MMS,
            android.Manifest.permission.RECEIVE_WAP_PUSH,
    };

    private final Context mContext = ApplicationProvider.getApplicationContext();
    private final Intent mDefaultIntent = createTestAppLockPermissionReviewIntent(
            PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);

    @Mock
    private PackageManager mPackageManager;
    @Mock
    private ApplicationInfo mApplicationInfo;
    @Mock
    private AppLockActivity.Injector mInjector;

    @Before
    public void setUp() throws Exception {
        AppLockActivity.setInjectorForTesting(mInjector);
        when(mInjector.getCallingUid()).thenReturn(Process.SYSTEM_UID);

        TestAppLockPermissionReviewActivity.sPackageManager = mPackageManager;

        when(mApplicationInfo.loadLabel(any(PackageManager.class))).thenReturn(TEST_APP_LABEL);
        when(mApplicationInfo.loadIcon(any(PackageManager.class))).thenReturn(new ColorDrawable());
        when(mPackageManager.getApplicationInfo(anyString(), anyInt()))
                .thenReturn(mApplicationInfo);
        when(mPackageManager.getApplicationLabel(any(ApplicationInfo.class)))
                .thenReturn(TEST_APP_LABEL);
    }

    @After
    public void tearDown() {
        AppLockActivity.setInjectorForTesting(null);
        TestAppLockPermissionReviewActivity.sPackageManager = null;
    }

    @Test
    public void createIntent_returnsCorrectIntent() {
        Intent intent = AppLockPermissionReviewActivity.createIntent(PACKAGE_TO_LOCK,
                AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);

        assertThat(intent).isNotNull();
        assertThat(intent.getComponent().getPackageName()).isEqualTo(SYSTEM_PACKAGE_NAME);
        assertThat(intent.getComponent().getClassName())
                .isEqualTo(AppLockPermissionReviewActivity.class.getName());
        assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo(PACKAGE_TO_LOCK);
        assertThat(intent.getIntExtra(AppLockPermissionReviewActivity.EXTRA_PERMISSION_REVIEW_TYPE,
                AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID))
                .isEqualTo(AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);
        assertThat(intent.getBooleanExtra(
                AppLockPermissionReviewActivity.EXTRA_SHOULD_FINISH_WITH_AFFINITY, false)).isTrue();
    }

    @Test
    public void createIntent_withCustomFinishWithAffinity_returnsCorrectIntent() {
        Intent intent = AppLockPermissionReviewActivity.createIntent(PACKAGE_TO_LOCK,
                AppLockPermissionReviewActivity.REVIEW_TYPE_FILES,
                /* shouldFinishWithAffinity= */ false);

        assertThat(intent).isNotNull();
        assertThat(intent.getComponent().getPackageName()).isEqualTo(SYSTEM_PACKAGE_NAME);
        assertThat(intent.getComponent().getClassName())
                .isEqualTo(AppLockPermissionReviewActivity.class.getName());
        assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo(PACKAGE_TO_LOCK);
        assertThat(intent.getIntExtra(AppLockPermissionReviewActivity.EXTRA_PERMISSION_REVIEW_TYPE,
                AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID))
                .isEqualTo(AppLockPermissionReviewActivity.REVIEW_TYPE_FILES);
        assertThat(intent.getBooleanExtra(
                AppLockPermissionReviewActivity.EXTRA_SHOULD_FINISH_WITH_AFFINITY, true)).isFalse();
    }

    @Test
    public void createIntent_calledByUnauthorizedUid_throwsSecurityException(
            @TestParameter(valuesProvider = AppLockActivityTest.UnauthorizedUidProvider.class)
            int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        assertThrows(SecurityException.class, () ->
                AppLockPermissionReviewActivity.createIntent(PACKAGE_TO_LOCK,
                        AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS));
    }

    @Test
    public void createIntent_calledByAuthorizedUid_doesNotThrowSecurityException(
            @TestParameter(valuesProvider = AppLockActivityTest.AuthorizedUidProvider.class)
            int callingUid) {
        when(mInjector.getCallingUid()).thenReturn(callingUid);

        AppLockPermissionReviewActivity.createIntent(PACKAGE_TO_LOCK,
                AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);
    }

    @Test
    public void launchActivity_withNoAppsWithPermission_finishesActivity() {
        when(mPackageManager.getPackagesHoldingPermissions(any(), anyInt()))
                .thenReturn(new ArrayList<>());

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @Test
    public void launchActivity_withInvalidReviewType_finishesActivity() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);
        final Intent invalidReviewTypeIntent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_INVALID);

        try (ActivityScenario<AppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(invalidReviewTypeIntent)) {
            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @Test
    public void launchActivity_withPhotosReviewType_showsPhotosSpecificStrings() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);
        final Intent photosPermissionReviewIntent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(photosPermissionReviewIntent)) {
            onView(withText(R.string.app_lock_permission_review_dialog_title_photos))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.app_lock_permission_review_dialog_subtitle_photos))
                    .check(matches(isDisplayed()));
        }
    }

    @Test
    public void launchActivity_withFilesReviewType_showsFilesSpecificStrings() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);
        final Intent filesPermissionReviewIntent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_FILES);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(filesPermissionReviewIntent)) {
            onView(withText(R.string.app_lock_permission_review_dialog_title_files))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.app_lock_permission_review_dialog_subtitle_files))
                    .check(matches(isDisplayed()));
        }
    }

    @Test
    public void launchActivity_withMessagesReviewType_showsMessagesSpecificStrings() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);
        final Intent messagesPermissionReviewIntent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_MESSAGES);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(messagesPermissionReviewIntent)) {
            onView(withText(R.string.app_lock_permission_review_dialog_title_messages))
                    .check(matches(isDisplayed()));
            onView(withText(R.string.app_lock_permission_review_dialog_subtitle_messages))
                    .check(matches(isDisplayed()));
        }
    }

    @Test
    public void launchActivity_withAppsWithPermission_showsPermissionReviewSheet() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withId(R.id.app_lock_permission_review_app_list_recycler_view))
                    .check(matches(isDisplayed()));
            onView(withText(TEST_APP_LABEL)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void launchActivity_onNewIntent_updatesUiForNewReviewType() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withText(R.string.app_lock_permission_review_dialog_title_photos))
                    .check(matches(isDisplayed()));

            final Intent filesIntent = createTestAppLockPermissionReviewIntent(
                    PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_FILES);
            scenario.onActivity(activity -> activity.onNewIntent(filesIntent));

            onView(withText(R.string.app_lock_permission_review_dialog_title_files))
                    .check(matches(isDisplayed()));
        }
    }

    @Test
    public void launchActivity_onNewIntent_updatesPackageFiltering() {
        setupMockPackagesForPermissions(PHOTO_PERMISSIONS, Arrays.asList(APP_PHOTOS, APP_FILES));

        final Intent firstIntent = createTestAppLockPermissionReviewIntent(
                APP_PHOTOS, AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(firstIntent)) {
            onView(withText(APP_FILES)).check(matches(isDisplayed()));
            onView(withText(APP_PHOTOS)).check(doesNotExist());

            final Intent secondIntent = createTestAppLockPermissionReviewIntent(
                    APP_FILES, AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);
            scenario.onActivity(activity -> activity.onNewIntent(secondIntent));

            onView(withText(APP_PHOTOS)).check(matches(isDisplayed()));
            onView(withText(APP_FILES)).check(doesNotExist());
        }
    }

    @Test
    public void updateUiWithAppList_withStaleAdapter_ignoresResultAndDoesNotFinish() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withText(TEST_APP_LABEL)).check(matches(isDisplayed()));

            scenario.onActivity(activity -> {
                final AppLockPermissionReviewAdapter staleAdapter =
                        new AppLockPermissionReviewAdapter();
                activity.updateUiWithAppList(
                        Collections.emptyList(), staleAdapter, /* packageToLock= */ null);
                assertThat(activity.isFinishing()).isFalse();
            });

            assertThat(scenario.getState()).isNotEqualTo(Lifecycle.State.DESTROYED);
            onView(withText(TEST_APP_LABEL)).check(matches(isDisplayed()));
        }
    }

    @Test
    public void clickContinueButton_returnsResultOkWithPackageName() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launchActivityForResult(mDefaultIntent)) {
            onView(withId(R.id.app_lock_permission_review_btn_continue)).perform(click());

            assertThat(scenario.getResult().getResultCode()).isEqualTo(Activity.RESULT_OK);
            assertThat(scenario.getResult().getResultData().getStringExtra(
                    Intent.EXTRA_PACKAGE_NAME)).isEqualTo(PACKAGE_TO_LOCK);
        }
    }

    @Test
    public void clickCancelButton_finishesActivity() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withId(R.id.app_lock_permission_review_btn_cancel)).perform(click());

            assertThat(scenario.getState()).isEqualTo(Lifecycle.State.DESTROYED);
        }
    }

    @Test
    public void onBackPressed_withFinishWithAffinityTrue_callsFinishAffinity() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);
        final Intent intent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);
        intent.putExtra(AppLockPermissionReviewActivity.EXTRA_SHOULD_FINISH_WITH_AFFINITY, true);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onBackPressed();

                // Verify that finishAffinity() is called when the extra is true.
                assertThat(activity.mFinishAffinityCalled).isTrue();
                assertThat(activity.mFinishCalled).isFalse();
            });
        }
    }

    @Test
    public void onBackPressed_withFinishWithAffinityFalse_callsFinishOnly() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ null);
        final Intent intent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);
        intent.putExtra(AppLockPermissionReviewActivity.EXTRA_SHOULD_FINISH_WITH_AFFINITY, false);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(intent)) {
            scenario.onActivity(activity -> {
                activity.onBackPressed();

                // Verify that only finish() is called when the extra is false.
                assertThat(activity.mFinishCalled).isTrue();
                assertThat(activity.mFinishAffinityCalled).isFalse();
            });
        }
    }

    @Test
    public void withMoreThanThreeApps_showsViewAllButtonAndExpands() {
        setupMockPackages(/* count= */ 5, /* extraPackageName= */ null);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withId(R.id.app_lock_permission_review_btn_view_all))
                    .check(matches(isDisplayed()));
            onView(withId(R.id.app_lock_permission_review_btn_view_all)).perform(scrollTo(),
                    click());
            onView(withId(R.id.app_lock_permission_review_btn_view_all))
                    .check(matches(not(isDisplayed())));
        }
    }

    @Test
    public void withMoreThanThreeApps_dividerAndScrollBarReflectScrollStateAfterExpand() {
        setupMockPackages(/* count= */ 4, /* extraPackageName= */ null);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withId(R.id.app_lock_permission_review_btn_view_all))
                    .check(matches(isDisplayed()));
            onView(withId(R.id.app_lock_permission_review_btn_view_all)).perform(scrollTo(),
                    click());
            onView(withId(R.id.app_lock_permission_review_btn_view_all))
                    .check(matches(not(isDisplayed())));

            final AtomicBoolean canScroll = new AtomicBoolean();
            scenario.onActivity(activity -> {
                final ScrollView scrollView = activity.findViewById(
                        R.id.app_lock_permission_review_scroll_view);
                final AppLockMaxHeightRecyclerView recyclerView = activity.findViewById(
                        R.id.app_lock_permission_review_app_list_recycler_view);

                final boolean canParentScroll = scrollView.canScrollVertically(/* direction= */ 1)
                        || scrollView.canScrollVertically(/* direction= */ -1);
                final boolean canRecyclerScroll =
                        recyclerView.canScrollVertically(/* direction= */ 1)
                        || recyclerView.canScrollVertically(/* direction= */ -1);
                canScroll.set(canParentScroll || canRecyclerScroll);

                // When 4 items are rendered after expansion, whether the list fits completely
                // within the screen boundaries depends on device viewport and display scaling.
                // Verify that scrollbar enablement accurately reflects the actual vertical overflow
                // state.
                if (canScroll.get()) {
                    final boolean isExactlyOneScrollBarEnabled =
                            scrollView.isVerticalScrollBarEnabled()
                            ^ recyclerView.isVerticalScrollBarEnabled();
                    assertThat(isExactlyOneScrollBarEnabled).isTrue();
                } else {
                    assertThat(scrollView.isVerticalScrollBarEnabled()).isFalse();
                    assertThat(recyclerView.isVerticalScrollBarEnabled()).isFalse();
                }
            });

            // Verify that divider visibility accurately reflects the actual vertical overflow
            // state.
            onView(withId(R.id.app_lock_permission_review_bottom_sheet_divider))
                    .check(matches(canScroll.get() ? isDisplayed() : not(isDisplayed())));
        }
    }

    @Test
    public void withManyApps_whenScrollable_dividerIsVisibleAfterExpand() {
        setupMockPackages(/* count= */ 30, /* extraPackageName= */ null);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withId(R.id.app_lock_permission_review_btn_view_all))
                    .check(matches(isDisplayed()));
            onView(withId(R.id.app_lock_permission_review_btn_view_all)).perform(scrollTo(),
                    click());
            onView(withId(R.id.app_lock_permission_review_btn_view_all))
                    .check(matches(not(isDisplayed())));

            scenario.onActivity(activity -> {
                final ScrollView scrollView = activity.findViewById(
                        R.id.app_lock_permission_review_scroll_view);
                final AppLockMaxHeightRecyclerView recyclerView = activity.findViewById(
                        R.id.app_lock_permission_review_app_list_recycler_view);

                // When 30 items are rendered, the content exceeds the available layout space and
                // becomes vertically scrollable. Exactly one of the containers (either the inner
                // RecyclerView or the parent ScrollView, depending on screen size and font scaling)
                // enables its scrollbar, preventing nested double scrollbars.
                final boolean isExactlyOneScrollBarEnabled = scrollView.isVerticalScrollBarEnabled()
                        ^ recyclerView.isVerticalScrollBarEnabled();
                assertThat(isExactlyOneScrollBarEnabled).isTrue();
            });

            // Verify that the divider is visible when content is vertically scrollable after
            // expansion.
            onView(withId(R.id.app_lock_permission_review_bottom_sheet_divider))
                    .check(matches(isDisplayed()));
        }
    }

    @Test
    public void packageToLock_isFilteredOutFromList() {
        setupMockPackages(/* count= */ 1, /* extraPackageName= */ PACKAGE_TO_LOCK);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(mDefaultIntent)) {
            onView(withText(TEST_APP_LABEL)).check(matches(isDisplayed()));
            onView(withText(PACKAGE_TO_LOCK)).check(doesNotExist());
        }
    }

    @Test
    public void launchPhotosReview_filtersOutAppsWithOnlyFilesOrMessagesPermissions() {
        setupMockPackagesForPhotosFilesAndMessages();

        final Intent photosPermissionReviewIntent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_PHOTOS);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(photosPermissionReviewIntent)) {
            onView(withText(APP_PHOTOS)).check(matches(isDisplayed()));
            onView(withText(APP_FILES)).check(doesNotExist());
            onView(withText(APP_MESSAGES)).check(doesNotExist());
        }
    }

    @Test
    public void launchFilesReview_filtersOutAppsWithOnlyPhotosOrMessagesPermissions() {
        setupMockPackagesForPhotosFilesAndMessages();

        final Intent filesPermissionReviewIntent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_FILES);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(filesPermissionReviewIntent)) {
            onView(withText(APP_FILES)).check(matches(isDisplayed()));
            onView(withText(APP_PHOTOS)).check(doesNotExist());
            onView(withText(APP_MESSAGES)).check(doesNotExist());
        }
    }

    @Test
    public void launchMessagesReview_filtersOutAppsWithOnlyPhotosOrFilesPermissions() {
        setupMockPackagesForPhotosFilesAndMessages();

        final Intent messagesPermissionReviewIntent = createTestAppLockPermissionReviewIntent(
                PACKAGE_TO_LOCK, AppLockPermissionReviewActivity.REVIEW_TYPE_MESSAGES);

        try (ActivityScenario<TestAppLockPermissionReviewActivity> scenario =
                ActivityScenario.launch(messagesPermissionReviewIntent)) {
            onView(withText(APP_MESSAGES)).check(matches(isDisplayed()));
            onView(withText(APP_PHOTOS)).check(doesNotExist());
            onView(withText(APP_FILES)).check(doesNotExist());
        }
    }

    private PackageInfo createPackageInfo(String packageName) {
        final PackageInfo packageInfo = new PackageInfo();
        packageInfo.packageName = packageName;
        packageInfo.applicationInfo = mApplicationInfo;
        return packageInfo;
    }

    private Intent createTestAppLockPermissionReviewIntent(String packageToLock, int reviewType) {
        final Intent intent = new Intent(mContext, TestAppLockPermissionReviewActivity.class);
        intent.putExtra(Intent.EXTRA_PACKAGE_NAME, packageToLock);
        intent.putExtra(AppLockPermissionReviewActivity.EXTRA_PERMISSION_REVIEW_TYPE, reviewType);
        return intent;
    }

    private void setupMockPackages(int count, String extraPackageName) {
        final List<PackageInfo> packages = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            packages.add(createPackageInfo(TEST_PACKAGE_NAME + i));
        }
        if (extraPackageName != null) {
            packages.add(createPackageInfo(extraPackageName));
        }

        when(mPackageManager.getPackagesHoldingPermissions(any(), anyInt())).thenReturn(packages);
        when(mPackageManager.checkPermission(anyString(), anyString()))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mPackageManager.queryIntentActivities(any(Intent.class), anyInt()))
                .thenReturn(Collections.singletonList(new ResolveInfo()));
    }

    private void setupMockPackagesForPhotosFilesAndMessages() {
        setupMockPackagesForPermissions(PHOTO_PERMISSIONS, Collections.singletonList(APP_PHOTOS));
        setupMockPackagesForPermissions(FILE_PERMISSIONS, Collections.singletonList(APP_FILES));
        setupMockPackagesForPermissions(MESSAGES_PERMISSIONS, Collections.singletonList(
                APP_MESSAGES));
    }

    private void setupMockPackagesForPermissions(String[] permissions, List<String> packageNames) {
        List<PackageInfo> packages = new ArrayList<>();
        for (String pkg : packageNames) {
            final PackageInfo packageInfo = new PackageInfo();
            packageInfo.packageName = pkg;
            packageInfo.applicationInfo = new ApplicationInfo();
            packageInfo.applicationInfo.packageName = pkg;
            packages.add(packageInfo);

            when(mPackageManager.getApplicationLabel(argThat(info -> info != null
                    && pkg.equals(info.packageName))))
                    .thenReturn(pkg);
        }
        when(mPackageManager.getPackagesHoldingPermissions(eq(permissions), anyInt()))
                .thenReturn(packages);
        when(mPackageManager.queryIntentActivities(argThat(intent ->
                intent != null && packageNames.contains(intent.getPackage())), anyInt()))
                .thenReturn(Collections.singletonList(new ResolveInfo()));
    }

    /**
     * A test-specific subclass of {@link AppLockPermissionReviewActivity}.
     *
     * <p><b>Visibility:</b> This class must be declared {@code public} so that the Android testing
     * framework can instantiate it.
     */
    public static class TestAppLockPermissionReviewActivity
            extends AppLockPermissionReviewActivity {
        static PackageManager sPackageManager;
        boolean mFinishAffinityCalled = false;
        boolean mFinishCalled = false;

        @Override
        public PackageManager getPackageManager() {
            return sPackageManager;
        }

        @Override
        public void finishAffinity() {
            mFinishAffinityCalled = true;
            super.finishAffinity();
        }

        @Override
        public void finish() {
            mFinishCalled = true;
            super.finish();
        }

        @Override
        public void onNewIntent(Intent intent) {
            super.onNewIntent(intent);
        }

        @Override
        public void updateUiWithAppList(List<AppWithPermissionInfo> appsWithPermissions,
                AppLockPermissionReviewAdapter appLockPermissionReviewAdapter,
                String packageToLock) {
            super.updateUiWithAppList(appsWithPermissions, appLockPermissionReviewAdapter,
                    packageToLock);
        }

        @Override
        protected void populateAppsList(
                AppLockPermissionReviewAdapter appLockPermissionReviewAdapter,
                        ReviewTypeConfig config, String packageToLock) {
            final List<AppWithPermissionInfo> appWithPermissionInfo =
                    getAppsWithPermissions(config, packageToLock);
            updateUiWithAppList(appWithPermissionInfo, appLockPermissionReviewAdapter,
                    packageToLock);
        }
    }
}
