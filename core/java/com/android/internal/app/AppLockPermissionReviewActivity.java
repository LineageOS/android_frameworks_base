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

import static android.view.WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS;

import android.Manifest;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.transition.TransitionManager;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.internal.R;
import com.android.internal.widget.ResolverDrawerLayout;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
/**
 * An activity that reviews app permissions for photos, files, and messages access during the App
 * Lock setup.
 *
 * <p>This activity is launched by {@link AppLockActivity} using
 * {@link android.app.Activity#startActivityForResult(android.content.Intent, int)} with the
 * request code {@code REQUEST_CODE_APP_PERMISSION_REVIEW_DIALOG}. It is shown when a user is
 * locking an app that can access specific data, to make them aware of other applications that hold
 * the permission to access the same data on their device.
 *
 * <p>Upon completion, this activity returns {@link android.app.Activity#RESULT_OK} if the user
 * chooses to continue with the process, or {@link android.app.Activity#RESULT_CANCELED} if they
 * cancel. This result is then handled by
 * {@link AppLockActivity#onActivityResult(int, int, Intent)}.
 */
@Hide
public class AppLockPermissionReviewActivity extends Activity {

    private static final String TAG = "AppLockPermissionReview";
    private static final boolean DEBUG = Build.IS_DEBUGGABLE && Log.isLoggable(TAG, Log.DEBUG);
    private static final String SYSTEM_PACKAGE_NAME = "android";

    public static final String EXTRA_PERMISSION_REVIEW_TYPE =
            "android.intent.extra.app_lock_permission_review_type";
    public static final String EXTRA_SHOULD_FINISH_WITH_AFFINITY =
            "android.intent.extra.app_lock_should_finish_with_affinity";
    public static final int REVIEW_TYPE_INVALID = -1;
    public static final int REVIEW_TYPE_PHOTOS = 0;
    public static final int REVIEW_TYPE_FILES = 1;
    public static final int REVIEW_TYPE_MESSAGES = 2;

    @IntDef(prefix = {"REVIEW_TYPE_"}, value = {
            REVIEW_TYPE_PHOTOS,
            REVIEW_TYPE_FILES,
            REVIEW_TYPE_MESSAGES
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface ReviewType {}

    private static final SparseArray<ReviewTypeConfig> REVIEW_CONFIGS = new SparseArray<>();
    static {
        REVIEW_CONFIGS.put(REVIEW_TYPE_PHOTOS, new ReviewTypeConfig(
                new String[]{
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                        Manifest.permission.MANAGE_EXTERNAL_STORAGE
                },
                R.string.app_lock_permission_review_dialog_title_photos,
                R.string.app_lock_permission_review_dialog_subtitle_photos
        ));

        REVIEW_CONFIGS.put(REVIEW_TYPE_FILES, new ReviewTypeConfig(
                new String[]{Manifest.permission.MANAGE_EXTERNAL_STORAGE},
                R.string.app_lock_permission_review_dialog_title_files,
                R.string.app_lock_permission_review_dialog_subtitle_files
        ));

        REVIEW_CONFIGS.put(REVIEW_TYPE_MESSAGES, new ReviewTypeConfig(
                new String[]{
                        Manifest.permission.READ_SMS,
                        Manifest.permission.RECEIVE_SMS,
                        Manifest.permission.SEND_SMS,
                        Manifest.permission.RECEIVE_MMS,
                        Manifest.permission.RECEIVE_WAP_PUSH
                },
                R.string.app_lock_permission_review_dialog_title_messages,
                R.string.app_lock_permission_review_dialog_subtitle_messages
        ));
    }

    private final ExecutorService mBackgroundExecutor = Executors.newSingleThreadExecutor();
    private ViewTreeObserver.OnGlobalLayoutListener mGlobalLayoutListener;
    private ScrollView mScrollView;
    private AppLockMaxHeightRecyclerView mRecyclerView;
    private View mBottomSheetDivider;

    /**
     * Creates an {@link Intent} to launch {@link AppLockPermissionReviewActivity} with
     * {@code shouldFinishWithAffinity} defaulting to {@code true}, see
     * {@link #createIntent(String, int, boolean)} for more details.
     *
     * @param packageName The package name of the application the user intends to lock.
     * @param reviewType  The category of data access to review.
     */
    @Hide
    public static Intent createIntent(String packageName, @ReviewType int reviewType) {
        return createIntent(packageName, reviewType, /* shouldFinishWithAffinity = */ true);
    }

    /**
     * Creates an {@link Intent} to launch {@link AppLockPermissionReviewActivity} to show a
     * permission review sheet that lists applications which can access the data within the target
     * app before the user confirms enabling App Lock for the provided package.
     *
     * @param packageName              The package name of the application the user intends to lock.
     * @param reviewType               The category of data access to review.
     * @param shouldFinishWithAffinity Whether the activity should be finished with affinity upon
     *                                 back press or cancellation. Set to {@code true} when launched
     *                                 as part of the App Lock setup activity stack, or
     *                                 {@code false} when launched from within the Settings app.
     */
    @Hide
    public static Intent createIntent(String packageName, @ReviewType int reviewType,
            boolean shouldFinishWithAffinity) {
        AppLockActivity.enforceSystemOrRootUid();

        final Intent appLockPermissionReviewIntent = new Intent();
        appLockPermissionReviewIntent.setClassName(SYSTEM_PACKAGE_NAME,
                AppLockPermissionReviewActivity.class.getName());
        appLockPermissionReviewIntent.putExtra(Intent.EXTRA_PACKAGE_NAME, packageName);
        appLockPermissionReviewIntent.putExtra(EXTRA_PERMISSION_REVIEW_TYPE, reviewType);
        appLockPermissionReviewIntent.putExtra(
                EXTRA_SHOULD_FINISH_WITH_AFFINITY, shouldFinishWithAffinity);
        appLockPermissionReviewIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return appLockPermissionReviewIntent;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addSystemFlags(SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS);

        if (savedInstanceState != null) {
            return;
        }
        setContentView(R.layout.app_lock_permission_review_sheet);
        initialize();
    }

    /**
     * Called when a new permission review intent arrives while an instance is already at the top of
     * the stack.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        initialize();
    }

    private void initialize() {
        @ReviewType
        final int reviewType = getIntent().getIntExtra(EXTRA_PERMISSION_REVIEW_TYPE,
                REVIEW_TYPE_INVALID);
        final ReviewTypeConfig config = REVIEW_CONFIGS.get(reviewType);

        if (config == null) {
            if (DEBUG) {
                Slog.d(TAG, "Invalid review type or no config found for: " + reviewType);
            }
            finish();
            return;
        }

        // Updates the dialog title and subtitle based on the review type.
        ((TextView) findViewById(R.id.app_lock_permission_review_dialog_title))
                .setText(config.mTitleResId);
        ((TextView) findViewById(R.id.app_lock_permission_review_dialog_subtitle))
                .setText(config.mSubtitleResId);

        // Dismiss App Lock flow when the transparent background is tapped.
        final View rootLayout = findViewById(R.id.app_lock_activity_layout);
        if (rootLayout instanceof ResolverDrawerLayout) {
            ((ResolverDrawerLayout) rootLayout).setOnDismissListener(this::onBackPressed);
        } else {
            rootLayout.setOnClickListener(v -> onBackPressed());
        }

        // Set up the recycler view and its adapter.
        mRecyclerView = findViewById(R.id.app_lock_permission_review_app_list_recycler_view);
        final AppLockPermissionReviewAdapter appLockPermissionReviewAdapter =
                new AppLockPermissionReviewAdapter();
        mRecyclerView.setAdapter(appLockPermissionReviewAdapter);

        // Show the divider only when content is scrollable.
        if (mGlobalLayoutListener != null && mScrollView != null) {
            final ViewTreeObserver observer = mScrollView.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnGlobalLayoutListener(mGlobalLayoutListener);
            }
        }
        mScrollView = findViewById(R.id.app_lock_permission_review_scroll_view);
        mBottomSheetDivider = findViewById(R.id.app_lock_permission_review_bottom_sheet_divider);
        if (mScrollView != null && mRecyclerView != null && mBottomSheetDivider != null) {
            mGlobalLayoutListener = () -> {
                final boolean canParentScroll = mScrollView.canScrollVertically(/* direction= */ 1)
                        || mScrollView.canScrollVertically(/* direction= */ -1);
                final boolean canRecyclerScroll =
                        mRecyclerView.canScrollVertically(/* direction= */ 1)
                        || mRecyclerView.canScrollVertically(/* direction= */ -1);

                mScrollView.setVerticalScrollBarEnabled(canParentScroll);
                mRecyclerView.setVerticalScrollBarEnabled(canRecyclerScroll && !canParentScroll);
                mBottomSheetDivider.setVisibility(
                        canParentScroll || canRecyclerScroll ? View.VISIBLE : View.GONE);
            };
            mScrollView.getViewTreeObserver().addOnGlobalLayoutListener(mGlobalLayoutListener);
        } else {
            Slog.w(TAG, "mScrollView, mRecyclerView, or mBottomSheetDivider is null, cannot toggle "
                    + "divider visibility.");
        }

        findViewById(R.id.app_lock_permission_review_btn_cancel).setOnClickListener(v -> {
            onBackPressed();
        });

        final String packageToLock = getIntent().getStringExtra(Intent.EXTRA_PACKAGE_NAME);
        findViewById(R.id.app_lock_permission_review_btn_continue).setOnClickListener(v -> {
            final Intent resultData = new Intent();
            resultData.putExtra(Intent.EXTRA_PACKAGE_NAME, packageToLock);
            setResult(Activity.RESULT_OK, resultData);
            finish();
        });
        populateAppsList(appLockPermissionReviewAdapter, config, packageToLock);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Finish the activity if it is being stopped for reasons other than a config change (e.g.,
        // Home button).
        if (!isChangingConfigurations()) {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        if (getIntent().getBooleanExtra(EXTRA_SHOULD_FINISH_WITH_AFFINITY, /* defValue= */ true)) {
            // Use finishAffinity() to dismiss the entire AppLockActivity stack as a single unit.
            // This ensures a clean task-level exit transition and prevents the parent
            // activity from momentarily appearing (flickering) during dismissal.
            setResult(Activity.RESULT_CANCELED);
            finishAffinity();
        } else {
            final Intent resultData = new Intent();
            resultData.putExtra(Intent.EXTRA_PACKAGE_NAME,
                    getIntent().getStringExtra(Intent.EXTRA_PACKAGE_NAME));
            setResult(Activity.RESULT_CANCELED, resultData);
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mBackgroundExecutor.shutdownNow();
        if (mGlobalLayoutListener != null && mScrollView != null) {
            final ViewTreeObserver observer = mScrollView.getViewTreeObserver();
            if (observer.isAlive()) {
                observer.removeOnGlobalLayoutListener(mGlobalLayoutListener);
            }
            mGlobalLayoutListener = null;
        }
    }

    /** Populates the list of apps that hold the permissions currently being reviewed. */
    protected void populateAppsList(AppLockPermissionReviewAdapter appLockPermissionReviewAdapter,
            ReviewTypeConfig config, String packageToLock) {
        mBackgroundExecutor.execute(() -> {
            final List<AppWithPermissionInfo> appsWithPermissions =
                    getAppsWithPermissions(config, packageToLock);
            runOnUiThread(() -> updateUiWithAppList(appsWithPermissions,
                    appLockPermissionReviewAdapter, packageToLock));
        });
    }

    /** Returns a list of user-facing apps that hold the permissions currently being reviewed.  */
    protected List<AppWithPermissionInfo> getAppsWithPermissions(ReviewTypeConfig config,
            String packageToLock) {
        final PackageManager packageManager = getPackageManager();
        final List<AppWithPermissionInfo> appsWithPermissions = new ArrayList<>();

        final List<PackageInfo> packages = packageManager
                .getPackagesHoldingPermissions(config.mPermissions, /* flags= */ 0);
        for (PackageInfo packageInfo : packages) {
            if (!isUserFacingApp(packageManager, packageInfo.packageName, packageToLock)) {
                continue;
            }

            final ApplicationInfo appInfo = packageInfo.applicationInfo;
            if (appInfo != null) {
                final CharSequence packageLabel = packageManager.getApplicationLabel(appInfo);
                final Drawable appIcon = appInfo.loadIcon(packageManager);
                appsWithPermissions.add(new AppWithPermissionInfo(packageLabel, appIcon,
                        packageInfo.packageName));
            }
        }
        return appsWithPermissions;
    }

    /** Updates the RecyclerView with the list of apps and configures the UI. */
    protected void updateUiWithAppList(List<AppWithPermissionInfo> appsWithPermissions,
            AppLockPermissionReviewAdapter appLockPermissionReviewAdapter,
            String packageToLock) {
        if (isFinishing() || isDestroyed()) {
            return;
        }

        if (mRecyclerView == null) {
            mRecyclerView = findViewById(R.id.app_lock_permission_review_app_list_recycler_view);
        }

        // If onNewIntent() was delivered rapidly, initialize() will have created and set a new
        // adapter on the RecyclerView. Ignore stale callback results from previous async queries.
        if (mRecyclerView == null || mRecyclerView.getAdapter() != appLockPermissionReviewAdapter) {
            if (DEBUG) {
                Slog.d(TAG, "Ignoring stale app list result for previous review.");
            }
            return;
        }

        // If there are no apps with the permission being reviewed, we can just finish and return
        // RESULT_OK to continue the app lock setup.
        if (appsWithPermissions.isEmpty()) {
            final Intent resultData = new Intent();
            resultData.putExtra(Intent.EXTRA_PACKAGE_NAME, packageToLock);
            setResult(Activity.RESULT_OK, resultData);
            if (DEBUG) {
                Slog.d(TAG, "No app found holding the permission, skipping the permission review.");
            }
            finish();
            return;
        }
        final View viewAllButton = findViewById(R.id.app_lock_permission_review_btn_view_all);

        // Show a collapsed list with a "View all" button if there are more than 3 apps.
        if (appsWithPermissions.size() <= 3) {
            appLockPermissionReviewAdapter.updateData(appsWithPermissions);
            viewAllButton.setVisibility(View.GONE);
            return;
        }
        appLockPermissionReviewAdapter.updateData(appsWithPermissions.subList(0, 3));
        viewAllButton.setVisibility(View.VISIBLE);
        viewAllButton.setOnClickListener(v -> {

            if (mRecyclerView != null && mRecyclerView.getParent() instanceof ViewGroup) {
                TransitionManager.beginDelayedTransition((ViewGroup) mRecyclerView.getParent());
            }
            appLockPermissionReviewAdapter.updateData(appsWithPermissions);
            viewAllButton.setVisibility(View.GONE);
        });
    }

    /** Checks if an app is user-facing and should be shown in the list. */
    private boolean isUserFacingApp(PackageManager packageManager, String packageName,
            String packageToLock) {
        // Exclude the application that is being App Lock enabled from the review list.
        if (packageToLock != null && packageToLock.equals(packageName)) {
            return false;
        }

        // Filter out background services, widget-only apps, etc.
        final Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        intent.setPackage(packageName);
        final List<ResolveInfo> activities = packageManager.queryIntentActivities(intent,
                /* flags= */ 0);
        return activities != null && !activities.isEmpty();
    }

    /**
     * Data class that holds information for an application that holds the permissions currently
     * being reviewed. This information (label, icon, and package name) is used to populate the list
     * in the permission review sheet.
     */
    static class AppWithPermissionInfo {
        final CharSequence mAppName;
        final Drawable mAppIcon;
        final String mPackageName;

        AppWithPermissionInfo(CharSequence name, Drawable icon, String pkgName) {
            this.mAppName = name;
            this.mAppIcon = icon;
            this.mPackageName = pkgName;
        }
    }

    /**
     * Data class that holds configuration for a specific type of permission review.
     * This information (required permissions and UI resource IDs) is used to filter the application
     * list and populate the strings in the permission review sheet.
     */
    static final class ReviewTypeConfig {
        final String[] mPermissions;
        final int mTitleResId;
        final int mSubtitleResId;

        ReviewTypeConfig(String[] permissions, int titleResId, int subtitleResId) {
            this.mPermissions = permissions;
            this.mTitleResId = titleResId;
            this.mSubtitleResId = subtitleResId;
        }
    }
}
