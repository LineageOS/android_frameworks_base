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

package com.android.internal.app;

import static android.content.pm.PackageManager.FEATURE_PC;
import static android.hardware.devicestate.DeviceState.PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_INNER_PRIMARY;
import static android.hardware.devicestate.DeviceState.PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY;
import static android.hardware.devicestate.feature.flags.Flags.deviceStatePropertyMigration;
import static com.android.media.flags.Flags.enableShareCastInMediaChooserDialog;
import static com.android.media.flags.Flags.allowShareCastFoldablePhoneInMediaChooserDialog;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.hardware.devicestate.DeviceState;
import android.hardware.devicestate.DeviceStateManager;
import android.media.MediaRouter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import com.android.internal.R;

import java.util.Comparator;
import java.util.List;

public class MediaRouteChooserContentManager {
    /**
     * A delegate interface that a MediaRouteChooser UI should implement. It allows the content
     * manager to inform the UI of any UI changes that need to be made in response to content
     * updates.
     */
    public interface Delegate {
        /**
         * Dismiss the UI to transition to a different workflow.
         */
        void dismissView();

        /**
         * Returns true if the progress bar should be shown when the list view is empty.
         */
        boolean showProgressBarWhenEmpty();

        /** Returns whether the share cast button should be shown if the feature is enabled. */
        default boolean showShareCastButton() {
            return true;
        }
    }

    Context mContext;
    Delegate mDelegate;

    private final MediaRouter mRouter;
    private final MediaRouterCallback mCallback;

    private int mRouteTypes;
    private RouteAdapter mAdapter;
    private boolean mAttachedToWindow;
    private Button mShareCastButton;
    private boolean mShareCastFeatureEnabled;
    private String mShareCastPackage;
    private String mShareCastRouteId;
    private DeviceTypeChecker mDeviceTypeChecker;

    public MediaRouteChooserContentManager(Context context, Delegate delegate) {
        mContext = context;
        mDelegate = delegate;

        mRouter = context.getSystemService(MediaRouter.class);
        mCallback = new MediaRouterCallback();
        mAdapter = new RouteAdapter(mContext);
        mDeviceTypeChecker = new DeviceTypeChecker(mContext);
    }

    /**
     * Starts binding all the views (list view, empty view, etc.) using the
     * given container view.
     */
    public void bindViews(View containerView) {
        View emptyView = containerView.findViewById(android.R.id.empty);
        ListView listView = containerView.findViewById(R.id.media_route_list);
        listView.setAdapter(mAdapter);
        listView.setOnItemClickListener(mAdapter);
        listView.setEmptyView(emptyView);

        if (!mDelegate.showProgressBarWhenEmpty()) {
            containerView.findViewById(R.id.media_route_progress_bar).setVisibility(View.GONE);

            // Center the empty view when the progress bar is not shown.
            LinearLayout.LayoutParams params =
                    (LinearLayout.LayoutParams) emptyView.getLayoutParams();
            params.gravity = Gravity.CENTER;
            emptyView.setLayoutParams(params);
        }

        mShareCastButton = containerView.findViewById(R.id.media_route_cast_to_others_button);
        loadShareCastConfig();
    }

    private void loadShareCastConfig() {
        mShareCastPackage = mContext.getResources().getString(R.string.config_shareCastPackage);
        mShareCastRouteId = mContext.getResources().getString(R.string.config_shareCastRouteId);
        mShareCastFeatureEnabled =
                !TextUtils.isEmpty(mShareCastPackage) && !TextUtils.isEmpty(mShareCastRouteId);
    }

    /**
     * Called when this UI is attached to a window..
     */
    public void onAttachedToWindow() {
        mAttachedToWindow = true;
        mRouter.addCallback(mRouteTypes, mCallback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN);
        if (mShareCastButton != null) {
            mShareCastButton.setOnClickListener(
                v -> {
                    MediaRouter.RouteInfo route = getShareCastRoute();
                    if (route != null && route.isEnabled()) {
                        route.select();
                        mDelegate.dismissView();
                    }
                });
        }
        refreshRoutes();
    }

    /**
     * Called when this UI is detached from a window..
     */
    public void onDetachedFromWindow() {
        mAttachedToWindow = false;
        mRouter.removeCallback(mCallback);
        if (mShareCastButton != null) {
            mShareCastButton.setOnClickListener(null);
        }
    }

    /**
     * Gets the media route types for filtering the routes that the user can
     * select using the media route chooser dialog.
     *
     * @return The route types.
     */
    public int getRouteTypes() {
        return mRouteTypes;
    }

    /**
     * Sets the types of routes that will be shown in the media route chooser dialog
     * launched by this button.
     *
     * @param types The route types to match.
     */
    public void setRouteTypes(int types) {
        if (mRouteTypes != types) {
            mRouteTypes = types;

            if (mAttachedToWindow) {
                mRouter.removeCallback(mCallback);
                mRouter.addCallback(types, mCallback,
                        MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN);
            }

            refreshRoutes();
        }
    }

    /**
     * Refreshes the list of routes that are shown in the chooser dialog.
     */
    public void refreshRoutes() {
        if (mAttachedToWindow) {
            mAdapter.update();
            updateShareCastButton();
        }
    }

    /**
     * Returns true if the route should be included in the list.
     * <p>
     * The default implementation returns true for enabled non-default routes that
     * match the route types.  Subclasses can override this method to filter routes
     * differently.
     * </p>
     *
     * @param route The route to consider, never null.
     * @return True if the route should be included in the chooser dialog.
     */
    public boolean onFilterRoute(MediaRouter.RouteInfo route) {
        return !route.isDefault() && route.isEnabled() && route.matchesTypes(mRouteTypes);
    }

    private final class RouteAdapter extends ArrayAdapter<MediaRouter.RouteInfo>
            implements AdapterView.OnItemClickListener {
        private final LayoutInflater mInflater;

        RouteAdapter(Context context) {
            super(context, 0);
            mInflater = LayoutInflater.from(context);
        }

        public void update() {
            clear();
            final int count = mRouter.getRouteCount();
            for (int i = 0; i < count; i++) {
                MediaRouter.RouteInfo route = mRouter.getRouteAt(i);
                if (onFilterRoute(route) && !isShareCastRoute(route)) {
                    add(route);
                }
            }
            sort(RouteComparator.sInstance);
            notifyDataSetChanged();
        }

        @Override
        public boolean areAllItemsEnabled() {
            return false;
        }

        @Override
        public boolean isEnabled(int position) {
            return getItem(position).isEnabled();
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = mInflater.inflate(R.layout.media_route_list_item, parent, false);
            }
            MediaRouter.RouteInfo route = getItem(position);
            TextView text1 = view.findViewById(android.R.id.text1);
            TextView text2 = view.findViewById(android.R.id.text2);
            text1.setText(route.getName());
            CharSequence description = route.getDescription();
            if (TextUtils.isEmpty(description)) {
                text2.setVisibility(View.GONE);
                text2.setText("");
            } else {
                text2.setVisibility(View.VISIBLE);
                text2.setText(description);
            }
            view.setEnabled(route.isEnabled());
            return view;
        }

        @Override
        public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
            MediaRouter.RouteInfo route = getItem(position);
            if (route.isEnabled()) {
                route.select();
                mDelegate.dismissView();
            }
        }
    }

    private void updateShareCastButton() {
        if (mShareCastButton != null) {
            if (mShareCastFeatureEnabled
                    && enableShareCastInMediaChooserDialog()
                    && mDelegate.showShareCastButton()
                    && mDeviceTypeChecker.isSupportedDeviceType()) {
                mShareCastButton.setVisibility(View.VISIBLE);
                mShareCastButton.setEnabled(getShareCastRoute() != null);
            } else {
                mShareCastButton.setVisibility(View.GONE);
            }
        }
    }

    private MediaRouter.RouteInfo getShareCastRoute() {
        if (!enableShareCastInMediaChooserDialog()) {
            return null;
        }
        final int count = mRouter.getRouteCount();
        for (int i = 0; i < count; i++) {
            MediaRouter.RouteInfo route = mRouter.getRouteAt(i);
            if (isShareCastRoute(route)) {
                return route;
            }
        }
        return null;
    }

    private boolean isShareCastRoute(MediaRouter.RouteInfo route) {
        if (!mShareCastFeatureEnabled) {
            return false;
        }

        String routeInfoId = route.getRouteId();
        if (TextUtils.isEmpty(routeInfoId)) {
            return false;
        } else {
            // Check if the route info ID contains the Share Cast package and Share Cast ID.
            return routeInfoId.startsWith(mShareCastPackage)
                    && routeInfoId.indexOf(mShareCastRouteId, mShareCastPackage.length()) >= 0;
        }
    }

    private static final class RouteComparator implements Comparator<MediaRouter.RouteInfo> {
        public static final RouteComparator sInstance = new RouteComparator();

        @Override
        public int compare(MediaRouter.RouteInfo lhs, MediaRouter.RouteInfo rhs) {
            return lhs.getName().toString().compareTo(rhs.getName().toString());
        }
    }

    private final class MediaRouterCallback extends MediaRouter.SimpleCallback {
        @Override
        public void onRouteAdded(MediaRouter router, MediaRouter.RouteInfo info) {
            refreshRoutes();
        }

        @Override
        public void onRouteRemoved(MediaRouter router, MediaRouter.RouteInfo info) {
            refreshRoutes();
        }

        @Override
        public void onRouteChanged(MediaRouter router, MediaRouter.RouteInfo info) {
            refreshRoutes();
        }

        @Override
        public void onRouteSelected(MediaRouter router, int type, MediaRouter.RouteInfo info) {
            mDelegate.dismissView();
        }
    }

    private static final class DeviceTypeChecker {
        private final Context context;
        private Boolean isSupportedDeviceType = null;

        private DeviceTypeChecker(Context context) {
            this.context = context;
        }

        private synchronized boolean isSupportedDeviceType() {
            if (isSupportedDeviceType == null) {
                isSupportedDeviceType = checkIsSupportedDeviceType();
            }
            return isSupportedDeviceType;
        }

        private boolean checkIsSupportedDeviceType() {
            // Tablet and Desktop are restricted in MVP scope. Foldables are only allowed
            // if the feature flag is enabled.
            return !isTablet()
                    && !isDesktop()
                    && (!isDeviceFoldable() || allowShareCastFoldablePhoneInMediaChooserDialog());
        }

        private boolean isDeviceFoldable() {
            Resources resources = context.getResources();
            DeviceStateManager deviceStateManager =
                    context.getSystemService(DeviceStateManager.class);
            if (deviceStateManager == null || resources == null) {
                return false;
            }
            if (deviceStatePropertyMigration()) {
                List<DeviceState> deviceStates = deviceStateManager.getSupportedDeviceStates();
                for (int i = 0; i < deviceStates.size(); i++) {
                    DeviceState state = deviceStates.get(i);
                    if (state.hasProperty(PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_OUTER_PRIMARY)
                            || state.hasProperty(
                                    PROPERTY_FOLDABLE_DISPLAY_CONFIGURATION_INNER_PRIMARY)) {
                        return true;
                    }
                }
                return false;
            } else {
                return resources.getIntArray(R.array.config_foldedDeviceStates).length != 0;
            }
        }

        private boolean isTablet() {
            // A Tablet is defined as a device with a screen width greater than 600dp and is not a
            // foldable device.
            boolean largeScreen =
                    context.getResources().getConfiguration().smallestScreenWidthDp >= 600;
            return largeScreen && !isDeviceFoldable();
        }

        private boolean isDesktop() {
            return context.getPackageManager().hasSystemFeature(FEATURE_PC);
        }
    }
}
