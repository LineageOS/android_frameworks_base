/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.packageinstaller.v2.ui

import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.view.Window
import android.view.WindowManager
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresPermission
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.ViewModelProvider
import com.android.packageinstaller.R
import com.android.packageinstaller.PackageUtil.isThreeButtonScreenEnabled
import com.android.packageinstaller.v2.model.InstallAborted
import com.android.packageinstaller.v2.model.InstallFailed
import com.android.packageinstaller.v2.model.InstallRepository
import com.android.packageinstaller.v2.model.InstallStage
import com.android.packageinstaller.v2.model.InstallSuccess
import com.android.packageinstaller.v2.model.InstallUserActionRequired
import com.android.packageinstaller.v2.model.InstallInstalling
import com.android.packageinstaller.v2.model.PackageUtil
import com.android.packageinstaller.v2.model.PackageUtil.localLogv
import com.android.packageinstaller.v2.ui.fragments.InstallRestrictionFragment
import com.android.packageinstaller.v2.ui.fragments.InstallationFragment
import com.android.packageinstaller.v2.viewmodel.InstallViewModel
import com.android.packageinstaller.v2.viewmodel.InstallViewModelFactory

@RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA)
class InstallLaunch : FragmentActivity(), InstallActionListener {

    companion object {
        @JvmField val EXTRA_CALLING_PKG_UID =
            InstallLaunch::class.java.packageName + ".callingPkgUid"
        @JvmField val EXTRA_CALLING_PKG_NAME =
            InstallLaunch::class.java.packageName + ".callingPkgName"
        private val LOG_TAG = InstallLaunch::class.java.simpleName
        private const val TAG_DIALOG = "dialog"
        private const val TAG_INSTALLATION_DIALOG = "installation-dialog"
        private const val ARGS_SAVED_INTENT = "saved_intent"
    }

    /**
     * A collection of unknown sources listeners that are actively listening for app ops mode
     * changes
     */
    private val activeUnknownSourcesListeners: MutableList<UnknownSourcesListener> = ArrayList(1)
    private var installViewModel: InstallViewModel? = null
    private var installRepository: InstallRepository? = null
    private var fragmentManager: FragmentManager? = null
    private var appOpsManager: AppOpsManager? = null
    private lateinit var unknownAppsIntentLauncher: ActivityResultLauncher<Intent>

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addSystemFlags(WindowManager.LayoutParams.SYSTEM_FLAG_HIDE_NON_SYSTEM_OVERLAY_WINDOWS)
        requestWindowFeature(Window.FEATURE_NO_TITLE)

        // The base theme inherits a deviceDefault theme. Applying a material style on the base
        // theme to support the material design.
        if (PackageUtil.isMaterialDesignEnabled(this)) {
            Log.d(LOG_TAG, "Apply material design")
            theme.applyStyle(R.style.Theme_AlertDialogActivity_Material, /* force= */ true)
        }

        fragmentManager = supportFragmentManager
        appOpsManager = getSystemService(AppOpsManager::class.java)
        installRepository = InstallRepository(applicationContext)
        installViewModel = ViewModelProvider(
            this, InstallViewModelFactory(this.application, installRepository!!)
        )[InstallViewModel::class.java]

        val intent = intent
        val info = InstallRepository.CallerInfo(
            intent.getStringExtra(EXTRA_CALLING_PKG_NAME),
            intent.getIntExtra(EXTRA_CALLING_PKG_UID, Process.INVALID_UID)
        )

        var savedIntent: Intent? = null
        if (savedInstanceState != null) {
            savedIntent = savedInstanceState.getParcelable(ARGS_SAVED_INTENT, Intent::class.java)
        }
        if (!installViewModel!!.isPreprocessed || !intent.filterEquals(savedIntent)) {
            installViewModel!!.preprocessIntent(intent, info)
        }

        installViewModel!!.currentInstallStage.observe(this) { installStage: InstallStage ->
            onInstallStageChange(installStage)
        }

        // Used to launch intent for Settings, to manage "install unknown apps" permission
        unknownAppsIntentLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                // Reattempt installation on coming back from Settings, after toggling
                // "install unknown apps" permission
                installViewModel!!.reattemptInstall()
            }
    }

    /**
     * Main controller of the UI. This method shows relevant dialogs based on the install stage
     */
    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private fun onInstallStageChange(installStage: InstallStage) {
        when (installStage.stageCode) {
            InstallStage.STAGE_STAGING -> {
                showInstallationDialog()
                installViewModel!!.stagingProgress.observe(this) { progress: Int ->
                    getInstallationFragment()?.setProgress(progress)
                }
            }

            InstallStage.STAGE_ABORTED -> {
                val aborted = installStage as InstallAborted
                when (aborted.abortReason) {
                    InstallAborted.ABORT_REASON_DONE,
                    InstallAborted.ABORT_REASON_INTERNAL_ERROR,
                        -> {
                        if (aborted.errorDialogType == InstallAborted.DLG_PACKAGE_ERROR) {
                            showInstallationDialog()
                        } else {
                            setResult(aborted.activityResultCode, aborted.resultIntent, true)
                        }
                    }

                    InstallAborted.ABORT_REASON_POLICY -> showRestrictionDialog(aborted)
                    InstallAborted.ABORT_REASON_ECM_RESTRICTED -> {
                        if (isThreeButtonScreenEnabled(applicationContext)) {
                            showRestrictionDialog(aborted)
                        } else {
                            setResult(RESULT_CANCELED, null, true)
                        }
                    }
                    else -> setResult(RESULT_CANCELED, null, true)
                }
            }

            InstallStage.STAGE_USER_ACTION_REQUIRED -> {
                val uar = installStage as InstallUserActionRequired
                when (uar.actionReason) {
                    InstallUserActionRequired.USER_ACTION_REASON_ANONYMOUS_SOURCE,
                    InstallUserActionRequired.USER_ACTION_REASON_INSTALL_CONFIRMATION,
                    InstallUserActionRequired.USER_ACTION_REASON_UNKNOWN_SOURCE,
                    InstallUserActionRequired.USER_ACTION_REASON_VERIFICATION_CONFIRMATION -> {
                        showInstallationDialog()
                    }
                }
            }

            InstallStage.STAGE_INSTALLING -> {
                showInstallationDialog()
            }

            InstallStage.STAGE_SUCCESS -> {
                val success = installStage as InstallSuccess
                if (success.shouldReturnResult) {
                    val successIntent = success.resultIntent
                    setResult(RESULT_OK, successIntent, true)
                } else {
                    showInstallationDialog()
                }
            }

            InstallStage.STAGE_FAILED -> {
                val failed = installStage as InstallFailed
                if (failed.shouldReturnResult) {
                    val failureIntent = failed.resultIntent
                    setResult(RESULT_FIRST_USER, failureIntent, true)
                } else {
                    showInstallationDialog()
                }
            }

            InstallStage.STAGE_VERIFICATION_FAILURE -> {
                showInstallationDialog()
            }

            else -> {
                Log.d(LOG_TAG, "Unimplemented stage: " + installStage.stageCode)
                showDialogInner(null)
            }
        }
    }

    private fun showRestrictionDialog(aborted: InstallAborted) {
        val restriction = aborted.message
        val restrictedDialogIntent = aborted.resultIntent
        var shouldFinish: Boolean = false

        // If the restrictedDialogIntent is not null then the restriction was set by either Admin or
        // by Enhanced Confirmation Manager, we will show the restrictedDialogIntent which will have
        // the correct dialog intent.
        // Otherwise, then show the system dialog.
        if (restrictedDialogIntent != null) {
            if (localLogv) {
                Log.i(LOG_TAG, "Installation is restricted , starting $restrictedDialogIntent")
            }
            startActivity(restrictedDialogIntent)
            // Finish the package installer app since the next dialog will not be shown by this app
            shouldFinish = true
        } else {
            if (localLogv) {
                Log.i(LOG_TAG, "Restriction set by system: $restriction")
            }
            val blockedByPolicyDialog = createDevicePolicyRestrictionDialog(restriction)
            // Don't finish the package installer app since the next dialog
            // will be shown by this app
            shouldFinish = blockedByPolicyDialog == null
            showDialogInner(blockedByPolicyDialog)
        }
        setResult(RESULT_CANCELED, null, shouldFinish)
    }

    /**
     * Create a new dialog based on the install restriction enforced.
     *
     * @param restriction The restriction to create the dialog for
     * @return The dialog
     */
    private fun createDevicePolicyRestrictionDialog(restriction: String?): DialogFragment? {
        if (localLogv) {
            Log.i(LOG_TAG, "createDialog($restriction)")
        }
        return when (restriction) {
            UserManager.DISALLOW_INSTALL_APPS ->
                InstallRestrictionFragment.newInstance(
                    R.string.message_no_install_apps_restriction)

            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY ->
                InstallRestrictionFragment.newInstance(
                    R.string.message_no_install_unknown_apps_restriction)

            else -> null
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private fun showInstallationDialog() {
        val currentStage = installViewModel!!.currentInstallStage.value
        var existingFragment = getInstallationFragment()

        val isVerificationConfirmationStage = currentStage is InstallUserActionRequired
                && currentStage.actionReason ==
                InstallUserActionRequired.USER_ACTION_REASON_VERIFICATION_CONFIRMATION

        val isRegisteredAppStoreStage = when (currentStage) {
            is InstallInstalling -> currentStage.isInstallingRegisteredAppStore
            is InstallUserActionRequired -> currentStage.isInstallingRegisteredAppStore
                    && !isVerificationConfirmationStage
            is InstallSuccess -> currentStage.isInstallingRegisteredAppStore
            is InstallFailed -> currentStage.isInstallingRegisteredAppStore
            else -> false
        }

        Log.i(LOG_TAG, "showInstallationDialog stage: ${currentStage?.javaClass?.simpleName}, " +
                "isRegisteredAppStoreStage: $isRegisteredAppStoreStage, " +
                "isVerificationConfirmationStage: $isVerificationConfirmationStage, " +
                "existingFragment: ${existingFragment != null}, " +
                "isRegisteredAppStoreUI: ${existingFragment?.isRegisteredAppStoreUI()}")

        // Recreate the fragment when transitioning between different dialog presentations:
        // 1. Transitioning to a Registered App Store UI (e.g. from early staging, or when
        //    returning to InstallInstalling after developer verification) when the current
        //    fragment is an AlertDialog.
        // 2. Transitioning to Developer Verification UI when the current fragment is a BottomSheet
        //    (since developer verification confirmation requires an AlertDialog layout).
        if (existingFragment != null && (
            (isRegisteredAppStoreStage && !existingFragment.isRegisteredAppStoreUI())
            || (isVerificationConfirmationStage && existingFragment.isRegisteredAppStoreUI())
        )) {
            val targetUi = if (isVerificationConfirmationStage) {
                "Developer Verification"
            } else {
                "Registered App Store"
            }
            Log.i(LOG_TAG, "Recreating fragment for $targetUi UI")
            existingFragment.dismissAllowingStateLoss()
            fragmentManager!!.executePendingTransactions()
            existingFragment = null
            // Fall through to re-create new fragment below
        }

        val fragment = existingFragment ?: InstallationFragment()
        fragment.updateUI()
        showDialogInner(fragment, TAG_INSTALLATION_DIALOG)
    }

    /**
     * Replace any visible dialog by the dialog returned by InstallRepository with the tag
     * TAG_DIALOG.
     *
     * @param newDialog The new dialog to display
     */
    private fun showDialogInner(newDialog: DialogFragment?) {
        showDialogInner(newDialog, TAG_DIALOG)
    }

    private fun showDialogInner(newDialog: DialogFragment?, tag: String) {
        var currentTag: String? = null
        if (tag == TAG_INSTALLATION_DIALOG) {
            if (getInstallationFragment() != null) {
                return
            }
            currentTag = TAG_DIALOG
        } else {
            currentTag = TAG_INSTALLATION_DIALOG
        }

        val currentDialog = fragmentManager!!.findFragmentByTag(currentTag)
        if (currentDialog is DialogFragment) {
            currentDialog.dismissAllowingStateLoss()
        }
        newDialog?.show(fragmentManager!!, tag)
    }

    private fun getInstallationFragment(): InstallationFragment? {
        return (fragmentManager!!.findFragmentByTag(TAG_INSTALLATION_DIALOG)
            ?: return null) as InstallationFragment?
    }

    fun setResult(resultCode: Int, data: Intent?, shouldFinish: Boolean) {
        super.setResult(resultCode, data)
        if (resultCode != RESULT_OK) {
            // Let callers know that the install was cancelled
            installViewModel!!.cleanupInstall()
        }
        if (shouldFinish) {
            finish()
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    override fun onPositiveResponse(reasonCode: Int) {
        if (localLogv) {
            Log.d(LOG_TAG, "Positive button clicked. ReasonCode: $reasonCode")
        }
        when (reasonCode) {
            InstallUserActionRequired.USER_ACTION_REASON_ANONYMOUS_SOURCE ->
                installViewModel!!.forcedSkipSourceCheck()
            InstallUserActionRequired.USER_ACTION_REASON_INSTALL_CONFIRMATION ->
                installViewModel!!.initiateInstall()
            InstallUserActionRequired.USER_ACTION_REASON_VERIFICATION_CONFIRMATION ->
                installViewModel!!.onPositiveVerificationUserResponse()
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    override fun onNegativeResponse(stageCode: Int) {
        if (localLogv) {
            Log.d(LOG_TAG, "Negative button clicked. StageCode: $stageCode")
        }
        var resultCode = RESULT_CANCELED
        var shouldFinish = true
        when (stageCode) {
            InstallStage.STAGE_USER_ACTION_REQUIRED -> installViewModel!!.cleanupInstall()
            InstallStage.STAGE_STAGING -> installViewModel!!.abortStaging()
            InstallStage.STAGE_VERIFICATION_CONFIRMATION_REQUIRED -> {
                // Developer verification requested user action and user has declined to continue
                // the installation. Don't abandon the session. Let the installation fail through.
                resultCode = RESULT_OK
                installViewModel!!.onNegativeVerificationUserResponse()
                // Don't finish the activity at this time, it shows App not installed dialog later
                shouldFinish = false
            }
            InstallStage.STAGE_VERIFICATION_FAILURE -> {
                resultCode = RESULT_OK
            }
        }
        setResult(resultCode, null, shouldFinish)
    }

    override fun onNegativeResponse(resultCode: Int, data: Intent?) {
        if (localLogv) {
            Log.d(LOG_TAG, "Negative button clicked. resultCode: $resultCode; Intent: $data")
        }
        setResult(resultCode, data, true)
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    override fun onRetryResponse() {
        installViewModel!!.onRetryVerificationUserResponse()
    }

    override fun sendUnknownAppsIntent(sourcePackageName: String, shouldRegisterListener: Boolean) {
        if (localLogv) {
            Log.d(LOG_TAG, "Launching unknown-apps settings intent for $sourcePackageName")
        }
        val settingsIntent = Intent()
        settingsIntent.setAction(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
        val packageUri = Uri.parse("package:$sourcePackageName")
        settingsIntent.setData(packageUri)
        settingsIntent.setFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
        try {
            if (shouldRegisterListener) {
                registerAppOpChangeListener(
                    UnknownSourcesListener(sourcePackageName), sourcePackageName
                )
            }
            unknownAppsIntentLauncher.launch(settingsIntent)
        } catch (exc: ActivityNotFoundException) {
            Log.e(
                LOG_TAG, "Settings activity not found for action: "
                    + Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
            )
        }
    }

    @RequiresPermission("android.permission.ALLOW_TEMPORARY_INSTALL_UNKNOWN_SOURCES")
    override fun onAllowOnceForUnknownSources() {
        installViewModel?.onUserClickAllowOnceForUnknownSources()
    }

    @RequiresPermission("android.permission.MANAGE_APP_OPS_MODES")
    override fun onAlwaysAllowInstallForUnknownSource() {
        installViewModel?.onUserClickAllowInstallForUnknownApp()
    }

    override fun openInstalledApp(intent: Intent?) {
        if (localLogv) {
            Log.d(LOG_TAG, "Opening $intent")
        }
        setResult(RESULT_OK, intent, true)
        if (intent != null && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            startActivity(intent)
        }
    }

    override fun sendManageAppsIntent() {
        val intent = Intent("android.intent.action.MANAGE_PACKAGE_STORAGE")
        startActivity(intent)
        setResult(RESULT_FIRST_USER, null, true)
    }

    private fun registerAppOpChangeListener(listener: UnknownSourcesListener, packageName: String) {
        appOpsManager!!.startWatchingMode(
            AppOpsManager.OPSTR_REQUEST_INSTALL_PACKAGES,
            packageName,
            listener
        )
        activeUnknownSourcesListeners.add(listener)
    }

    private fun unregisterAppOpChangeListener(listener: UnknownSourcesListener) {
        activeUnknownSourcesListeners.remove(listener)
        appOpsManager!!.stopWatchingMode(listener)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putParcelable(ARGS_SAVED_INTENT, intent)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        super.onDestroy()
        while (activeUnknownSourcesListeners.isNotEmpty()) {
            unregisterAppOpChangeListener(activeUnknownSourcesListeners[0])
        }
    }

    private inner class UnknownSourcesListener(private val mOriginatingPackage: String) :
        AppOpsManager.OnOpChangedListener {
        override fun onOpChanged(op: String, packageName: String) {
            if (mOriginatingPackage != packageName) {
                return
            }
            unregisterAppOpChangeListener(this)
            activeUnknownSourcesListeners.remove(this)
            if (isDestroyed) {
                return
            }
            Handler(Looper.getMainLooper()).postDelayed({
                if (!isDestroyed) {
                    // Relaunch Pia to continue installation.
                    startActivity(
                        intent.putExtra(
                            InstallRepository.EXTRA_STAGED_SESSION_ID,
                            installViewModel!!.stagedSessionId
                        )
                    )

                    // If the userId of the root of activity stack is different from current userId,
                    // starting Pia again lead to duplicate instances of the app in the stack.
                    // As such, finish the old instance. Old Pia is finished even if the userId of
                    // the root is the same, since there is no way to determine the difference in
                    // userIds.
                    finish()
                }
            }, 500)
        }
    }
}
