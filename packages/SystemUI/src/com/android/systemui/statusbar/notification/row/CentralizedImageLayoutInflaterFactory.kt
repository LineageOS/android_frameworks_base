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

package com.android.systemui.statusbar.notification.row

import android.content.Context
import android.content.pm.PackageManager
import android.util.AttributeSet
import android.util.Log
import android.view.View
import com.android.systemui.notifications.content.centralizedimageloader.CellState
import com.android.systemui.notifications.content.centralizedimageloader.CentralizedImageLoader
import com.android.systemui.notifications.content.centralizedimageloader.CentralizedImageLoaderFlag
import com.android.systemui.notifications.content.centralizedimageloader.CentralizedNotificationDrawableConsumer
import com.android.systemui.notifications.content.centralizedimageloader.CentralizedNotificationIconManager
import com.android.systemui.notifications.content.centralizedimageloader.ImageLocation
import com.android.systemui.notifications.content.centralizedimageloader.NotificationBigPictureNotificationImageView
import com.android.systemui.notifications.content.centralizedimageloader.NotificationCachingIconView
import com.android.systemui.notifications.content.centralizedimageloader.NotificationImageView
import com.android.systemui.notifications.content.centralizedimageloader.RedactionState
import com.android.systemui.notifications.content.centralizedimageloader.TemplateSlot
import com.android.systemui.statusbar.notification.row.NotificationRowContentBinder.InflationFlag
import com.android.systemui.util.Compile
import javax.inject.Inject

private const val TAG = "CentralizedImageLayoutInflaterFactory"
private val DEBUG = Compile.IS_DEBUG

/**
 * A factory that intercepts inflation of notification image-related views and replaces them with
 * their SystemUI-specific implementations for centralized loading.
 */
class CentralizedImageLayoutInflaterFactory
@Inject
constructor(private val loader: CentralizedImageLoader) : NotifRemoteViewsFactory {

    override fun instantiate(
        row: ExpandableNotificationRow,
        @InflationFlag layoutType: Int,
        parent: View?,
        name: String,
        context: Context,
        attrs: AttributeSet,
    ): View? {
        if (CentralizedImageLoaderFlag.isUnexpectedlyInLegacyMode()) {
            return null
        }

        if (DEBUG) {
            Log.v(TAG, "instantiate: $name")
        }

        val sbn = row.entryAdapter.sbn ?: return null

        val id =
            attrs.getAttributeResourceValue(
                "http://schemas.android.com/apk/res/android",
                "id",
                View.NO_ID,
            )
        if (id !in SUPPORTED_IDS) return null

        val view =
            when (name) {
                "ImageView",
                "android.widget.ImageView" -> NotificationImageView(context, attrs)

                "com.android.internal.widget.CachingIconView" ->
                    NotificationCachingIconView(context, attrs)

                "com.android.internal.widget.BigPictureNotificationImageView" ->
                    NotificationBigPictureNotificationImageView(context, attrs)

                else -> null
            }

        val notificationImageView = view as? CentralizedNotificationDrawableConsumer ?: return null

        val templateSlot = TemplateSlot.resolve(view)
        val (cellState, redactionState) = resolveStates(layoutType)

        val packageContext =
            try {
                context.createPackageContextAsUser(sbn.packageName, 0, sbn.user)
            } catch (e: PackageManager.NameNotFoundException) {
                context
            }

        val iconManager =
            CentralizedNotificationIconManager(context = packageContext, loader = loader)

        notificationImageView.imageLocation =
            ImageLocation(
                notificationKey = sbn.key,
                cellState = cellState,
                redactionState = redactionState,
                templateSlot = templateSlot,
            )
        notificationImageView.setIconManager(iconManager)

        return view
    }

    private fun resolveStates(@InflationFlag layoutType: Int): Pair<CellState, RedactionState> {
        return when (layoutType) {
            NotificationRowContentBinder.FLAG_CONTENT_VIEW_PUBLIC ->
                Pair(CellState.Collapsed, RedactionState.RedactedPublic)
            NotificationRowContentBinder.FLAG_CONTENT_VIEW_CONTRACTED ->
                Pair(CellState.Collapsed, RedactionState.UnredactedPrivate)
            NotificationRowContentBinder.FLAG_CONTENT_VIEW_EXPANDED ->
                Pair(CellState.Expanded, RedactionState.UnredactedPrivate)
            NotificationRowContentBinder.FLAG_CONTENT_VIEW_HEADS_UP ->
                Pair(CellState.HeadsUp, RedactionState.UnredactedPrivate)
            NotificationRowContentBinder.FLAG_CONTENT_VIEW_SINGLE_LINE ->
                Pair(CellState.SingleLine, RedactionState.UnredactedPrivate)
            else -> Pair(CellState.Collapsed, RedactionState.UnredactedPrivate)
        }
    }

    companion object {
        private val SUPPORTED_IDS =
            setOf(com.android.internal.R.id.right_icon, com.android.internal.R.id.big_picture)
    }
}
