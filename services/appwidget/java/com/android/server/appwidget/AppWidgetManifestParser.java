/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appwidget;

import static android.content.res.Resources.ID_NULL;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.os.Binder;
import android.os.UserHandle;
import android.util.AttributeSet;
import android.util.Slog;
import android.util.TypedValue;
import android.util.Xml;
import android.view.View;

import com.android.internal.R;
import com.android.server.appwidget.AppWidgetServiceImpl.ProviderId;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;

/** Parses XML meta-data from APK manifests into {@link AppWidgetProviderInfo} objects. */
class AppWidgetManifestParser {
    private static final String TAG = "AppWidgetManifestParser";

    private AppWidgetManifestParser() {}

    /** Parses {@link AppWidgetProviderInfo} from the APK manifest XML metadata. */
    @Nullable
    static AppWidgetProviderInfo parseAppWidgetProviderInfo(
            @NonNull Context context,
            @NonNull ProviderId providerId,
            @NonNull ActivityInfo activityInfo,
            @NonNull String metadataKey) {
        final PackageManager pm = context.getPackageManager();
        try (XmlResourceParser parser = activityInfo.loadXmlMetaData(pm, metadataKey)) {
            if (parser == null) {
                Slog.w(
                        TAG,
                        "No "
                                + metadataKey
                                + " meta-data for AppWidget provider '"
                                + providerId
                                + '\'');
                return null;
            }

            AttributeSet attrs = Xml.asAttributeSet(parser);

            int type;
            while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                    && type != XmlPullParser.START_TAG) {
                // drain whitespace, comments, etc.
            }

            String nodeName = parser.getName();
            if (!"appwidget-provider".equals(nodeName)) {
                Slog.w(
                        TAG,
                        "Meta-data does not start with appwidget-provider tag for"
                                + " AppWidget provider "
                                + providerId.componentName()
                                + " for user "
                                + providerId.uid());
                return null;
            }

            AppWidgetProviderInfo info = new AppWidgetProviderInfo();
            info.provider = providerId.componentName();
            info.providerInfo = activityInfo;

            final Resources resources;
            final long identity = Binder.clearCallingIdentity();
            try {
                final int userId = UserHandle.getUserId(providerId.uid());
                final ApplicationInfo app =
                        pm.getApplicationInfoAsUser(activityInfo.packageName, 0, userId);
                resources = pm.getResourcesForApplication(app);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }

            TypedArray sa = resources.obtainAttributes(attrs, R.styleable.AppWidgetProviderInfo);

            // These dimensions has to be resolved in the application's context.
            // We simply send back the raw complex data, which will be
            // converted to dp in {@link AppWidgetManager#getAppWidgetInfo}.
            TypedValue value = sa.peekValue(R.styleable.AppWidgetProviderInfo_minWidth);
            info.minWidth = value != null ? value.data : 0;
            value = sa.peekValue(R.styleable.AppWidgetProviderInfo_minHeight);
            info.minHeight = value != null ? value.data : 0;

            value = sa.peekValue(R.styleable.AppWidgetProviderInfo_minResizeWidth);
            info.minResizeWidth = value != null ? value.data : info.minWidth;
            value = sa.peekValue(R.styleable.AppWidgetProviderInfo_minResizeHeight);
            info.minResizeHeight = value != null ? value.data : info.minHeight;

            value = sa.peekValue(R.styleable.AppWidgetProviderInfo_maxResizeWidth);
            info.maxResizeWidth = value != null ? value.data : 0;
            value = sa.peekValue(R.styleable.AppWidgetProviderInfo_maxResizeHeight);
            info.maxResizeHeight = value != null ? value.data : 0;

            info.targetCellWidth = sa.getInt(R.styleable.AppWidgetProviderInfo_targetCellWidth, 0);
            info.targetCellHeight =
                    sa.getInt(R.styleable.AppWidgetProviderInfo_targetCellHeight, 0);

            info.updatePeriodMillis =
                    sa.getInt(R.styleable.AppWidgetProviderInfo_updatePeriodMillis, 0);
            info.initialLayout =
                    sa.getResourceId(R.styleable.AppWidgetProviderInfo_initialLayout, ID_NULL);
            info.initialKeyguardLayout =
                    sa.getResourceId(
                            R.styleable.AppWidgetProviderInfo_initialKeyguardLayout, ID_NULL);

            String className = sa.getString(R.styleable.AppWidgetProviderInfo_configure);
            if (className != null) {
                info.configure =
                        new ComponentName(providerId.componentName().getPackageName(), className);
            }
            info.label = activityInfo.loadLabel(pm).toString();
            info.icon = activityInfo.getIconResource();
            info.previewImage =
                    sa.getResourceId(R.styleable.AppWidgetProviderInfo_previewImage, ID_NULL);
            info.previewLayout =
                    sa.getResourceId(R.styleable.AppWidgetProviderInfo_previewLayout, ID_NULL);
            info.autoAdvanceViewId =
                    sa.getResourceId(
                            R.styleable.AppWidgetProviderInfo_autoAdvanceViewId, View.NO_ID);
            info.resizeMode =
                    sa.getInt(
                            R.styleable.AppWidgetProviderInfo_resizeMode,
                            AppWidgetProviderInfo.RESIZE_NONE);
            info.widgetCategory =
                    sa.getInt(
                            R.styleable.AppWidgetProviderInfo_widgetCategory,
                            AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
            info.widgetFeatures = sa.getInt(R.styleable.AppWidgetProviderInfo_widgetFeatures, 0);
            info.descriptionRes =
                    sa.getResourceId(R.styleable.AppWidgetProviderInfo_description, ID_NULL);
            sa.recycle();
            return info;
        } catch (IOException | PackageManager.NameNotFoundException | XmlPullParserException e) {
            // Ok to catch Exception here, because anything going wrong because
            // of what a client process passes to us should not be fatal for the
            // system process.
            Slog.w(
                    TAG,
                    "XML parsing failed for AppWidget provider "
                            + providerId.componentName()
                            + " for user "
                            + providerId.uid(),
                    e);
            return null;
        }
    }
}
