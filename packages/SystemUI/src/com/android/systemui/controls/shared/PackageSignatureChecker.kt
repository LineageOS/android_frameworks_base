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

package com.android.systemui.controls.shared

import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.android.systemui.res.R

/**
 * Interface for verifying authenticity of a package.
 *
 * Used for verifying that packages in the preferred list have a signature that matches the expected
 * one (in the case of not pre-installed packages).
 */
interface PackageSignatureChecker {
    /**
     * Verifies the signature of [packageInfo].
     *
     * Returns `false` if the installed package does not match the expected signature. Packages that
     * are verified or that can be safely ignored should return `true`.
     *
     * The [packageInfo] should be obtained using [PackageManager.getPackageInfoAsUser], using the
     * flag [PackageManager.GET_SIGNING_CERTIFICATES] so it will contain the signing information.
     *
     * [ControlsServiceInfo.dummyPackageInfo] should always be verified as `true` as they are the
     * default value for the cases where it's not necessary to fetch information (for example, not
     * preferred packages).
     */
    fun isPackageSignatureVerified(packageInfo: PackageInfo): Boolean
}

/** Implementors should overwrite this method to filter out (return `false`) */
object PackageSignatureCheckerImpl : PackageSignatureChecker {
    /**
     * Implementors should overwrite this method to filter out (return `false`) packages that:
     * * are in the list of preferred packages ([R.array.config_controlsPreferredPackages]), and
     * * the signature does not match an expected signature.
     *
     * By default, this method returns `true` always so as not to break existing clients.
     */
    override fun isPackageSignatureVerified(packageInfo: PackageInfo): Boolean {
        return true
    }
}
