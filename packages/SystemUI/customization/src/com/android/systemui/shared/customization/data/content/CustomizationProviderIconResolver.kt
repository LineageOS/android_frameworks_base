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

package com.android.systemui.shared.customization.data.content

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri

/**
 * Resolves drawables for quick affordance icons from the system UI provider or target application
 * packages.
 */
class CustomizationProviderIconResolver(private val context: Context) {
    private val systemUiPackageName: String by lazy {
        context.packageManager
            .resolveContentProvider(CustomizationProviderContract.AUTHORITY, 0)
            ?.packageName ?: SYSTEM_UI_PACKAGE_NAME
    }

    @SuppressLint("UseCompatLoadingForDrawables")
    fun getAffordanceIcon(
        @DrawableRes iconResourceId: Int,
        iconPackageName: String?,
        tintColor: Int,
    ): Drawable {
        // Try loading from SystemUI provider (if package name is specified for app shortcuts)
        if (iconPackageName != null) {
            loadIconFromSystemUI(iconPackageName, iconResourceId)?.let {
                return it
            }
        }

        // Fall back to loading from package resources directly
        val packageName = iconPackageName ?: systemUiPackageName
        loadIconFromPackage(packageName, iconResourceId, tintColor)?.let {
            return it
        }

        // If no dynamic resource is available, fall back to static system resource
        return getFallbackIcon(tintColor)
    }

    private fun loadIconFromSystemUI(packageName: String, iconResourceId: Int): Drawable? {
        return try {
            val uri = "content://${CustomizationProviderContract.AUTHORITY}".toUri()
            val extras =
                Bundle().apply {
                    putString("package_name", packageName)
                    putInt("resource_id", iconResourceId)
                }
            val result = context.contentResolver.call(uri, "get_affordance_icon", null, extras)
            val bitmap = result?.getParcelable<android.graphics.Bitmap>("icon_bitmap")
            bitmap?.toDrawable(context.resources)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load icon from SystemUI call for package=$packageName", e)
            null
        }
    }

    private fun loadIconFromPackage(
        packageName: String,
        iconResourceId: Int,
        tintColor: Int,
    ): Drawable? {
        val resolvedPackage =
            if (packageName == SYSTEM_UI_PACKAGE_NAME) {
                systemUiPackageName
            } else {
                packageName
            }
        val targetPackage =
            if (resolvedPackage == "android" || isSystemNamespace(iconResourceId)) {
                "android"
            } else {
                resolvedPackage
            }
        return try {
            val resources = context.packageManager.getResourcesForApplication(targetPackage)
            resources.getDrawable(iconResourceId, context.theme).apply { setTint(tintColor) }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load icon from package resources: package=$targetPackage", e)
            null
        }
    }

    private fun getFallbackIcon(tintColor: Int): Drawable {
        return try {
            context.getDrawable(android.R.drawable.sym_def_app_icon)!!.apply { setTint(tintColor) }
        } catch (e: Exception) {
            Log.e(TAG, "System resource fallback icon loading failed", e)
            Color.TRANSPARENT.toDrawable()
        }
    }

    /**
     * System app icons can use system resources. For example, android.R.drawable.ic_menu_camera for
     * the Camera app.
     *
     * Android Resource IDs are structured like PPTTNNNN, (for example 0x01080037 for
     * ic_menu_camera). "PP" in the structure is the namespace. The "0x01" namespace means it's a
     * system resource.
     */
    private fun isSystemNamespace(iconResourceId: Int): Boolean {
        val namespace = iconResourceId ushr NAMESPACE_SHIFT
        return namespace == SYSTEM_NAMESPACE
    }

    companion object {
        private const val TAG = "CustomizationProviderIconResolver"
        private const val SYSTEM_UI_PACKAGE_NAME = "com.android.systemui"
        // Bit shift required to get to the position of the resource namespace
        private const val NAMESPACE_SHIFT = 24
        // Fixed namespace reserved for system resources
        private const val SYSTEM_NAMESPACE = 0x01
    }
}
