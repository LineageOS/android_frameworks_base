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

package com.android.wm.shell.apptoweb

import android.app.ActivityManager.RunningTaskInfo
import android.app.assist.AssistContent
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.SystemProperties
import android.os.UserHandle
import android.util.IndentingPrintWriter
import android.util.SparseArray
import androidx.core.net.toUri
import androidx.core.util.forEach
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.R
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTaskOrganizer.TaskVanishedListener
import com.android.wm.shell.apptoweb.data.AppToWebDatastoreRepository
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import java.io.PrintWriter
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * App-to-Web has the following features: transferring an app session to the web and transferring a
 * web session to the relevant app. To transfer an app session to the web, we utilize three
 * different [Uri]s:
 * 1. webUri: The web URI provided by the app using [AssistContent]
 * 2. capturedLink: The link used to open the app if app was opened by clicking on a link
 * 3. genericLink: The system provided link for the app
 *
 * In order to create the [Intent] to transfer the user from app to the web, the [Uri]s listed above
 * are checked in the given order and the first non-null link is used. When transferring from the
 * web to an app, the [Uri] must be provided by the browser application through [AssistContent].
 *
 * This Repository encapsulates the data stored for the App-to-Web feature for all tasks and creates
 * the intents used to open switch between an app or browser session.
 */
class AppToWebRepositoryImpl(
    private val context: Context,
    private val assistContentRequester: AssistContentRequester,
    private val genericLinksParser: AppToWebGenericLinksParser,
    private val appToWebDatastoreRepository: AppToWebDatastoreRepository,
    @ShellMainThread private val mainCoroutineScope: CoroutineScope,
    @ShellBackgroundThread private val bgCoroutineScope: CoroutineScope,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val launcherApps: LauncherApps,
    shellInit: ShellInit,
    shellController: ShellController,
    shellCommandHandler: ShellCommandHandler,
) : TaskVanishedListener, AppToWebRepository {
    private val appToWebShellCommandHandler = AppToWebShellCommandHandler(this, shellController)

    private val appToWebDataByTask = SparseArray<TaskAppToWebData>()
    private val firstRunPromptTargetPackageByTaskId = SparseArray<String>()
    private val firstRunPromptShownByTaskId = mutableSetOf<Int>()
    private val firstRunPromptSuppressedByTaskId = mutableSetOf<Int>()
    private val firstRunPromptAckedPackagesByUserId: MutableMap<Int, MutableSet<String>> =
        mutableMapOf()

    private val launcherAppsCallback =
        object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) {
                val userId = user.identifier
                val packageRemoved =
                    firstRunPromptAckedPackagesByUserId[userId]?.remove(packageName)
                if (packageRemoved == true) {
                    persistFirstRunPromptAckedPackages()
                }
            }

            override fun onPackageAdded(packageName: String, user: UserHandle) {}

            override fun onPackageChanged(packageName: String, user: UserHandle) {}

            override fun onPackagesAvailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) {}

            override fun onPackagesUnavailable(
                packageNames: Array<out String>,
                user: UserHandle,
                replacing: Boolean,
            ) {
                if (replacing) {
                    return
                }
                val userId = user.identifier
                var packageRemoved = false
                packageNames.forEach { packageName ->
                    if (firstRunPromptAckedPackagesByUserId[userId]?.remove(packageName) == true) {
                        packageRemoved = true
                    }
                }
                if (packageRemoved) {
                    persistFirstRunPromptAckedPackages()
                }
            }
        }

    init {
        shellInit.addInitCallback(::onInit, this)
        shellCommandHandler.addCommandCallback("apptoweb", appToWebShellCommandHandler, this)
    }

    private fun onInit() {
        shellTaskOrganizer.addTaskVanishedListener(this)

        if (isFirstRunPromptSupportedOnDevice()) {
            launcherApps.registerCallback(launcherAppsCallback)
            mainCoroutineScope.launch {
                val appToWebProto = appToWebDatastoreRepository.getAppToWebProto() ?: return@launch
                appToWebProto.appToWebRepoByUserMap.forEach { (userId, userRepo) ->
                    firstRunPromptAckedPackagesByUserId[userId] =
                        userRepo.firstRunPromptAckedPackagesList.toMutableSet()
                }
            }
        }
    }

    override fun onTaskVanished(taskInfo: RunningTaskInfo) {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "Task %d is vanishing. Removing task data from repository",
            taskInfo.taskId,
        )
        appToWebDataByTask.remove(taskInfo.taskId)
        firstRunPromptTargetPackageByTaskId.remove(taskInfo.taskId)
        firstRunPromptShownByTaskId.remove(taskInfo.taskId)
        firstRunPromptSuppressedByTaskId.remove(taskInfo.taskId)
    }

    /** Sets the captured link for the given task if a new link is provided. */
    override fun setCapturedLink(taskId: Int, link: Uri, timeStamp: Long) {
        val taskData = getOrCreateTaskData(taskId)
        if (taskData.capturedLink?.timeStamp == timeStamp) return
        taskData.capturedLink = CapturedLink(link, timeStamp)
    }

    /**
     * Checks if [capturedLink] is available (non-null and has not been used) for the given task to
     * use for switching to browser session.
     */
    override fun isCapturedLinkAvailable(taskId: Int): Boolean {
        val taskData = getOrCreateTaskData(taskId)
        val link = taskData.capturedLink ?: return false
        return !link.used
    }

    /** Sets the captured link as used for the given task. */
    override fun onCapturedLinkUsed(taskId: Int) {
        val taskData = getOrCreateTaskData(taskId)
        taskData.capturedLink?.setUsed()
    }

    /**
     * Records the timestamp of the most recent request to show the App-to-Web education for the
     * given task and returns [true] if new request is received.
     */
    override fun updateAppToWebEducationRequestTimestamp(
        taskId: Int,
        latestOpenInBrowserEducationTimestamp: Long,
    ): Boolean {
        val taskData = getOrCreateTaskData(taskId)
        if (
            latestOpenInBrowserEducationTimestamp == 0L ||
                (latestOpenInBrowserEducationTimestamp == taskData.educationRequestTimestamp)
        ) {
            return false
        }
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "Updating education request timestamp with timestamp %d for task %d",
            latestOpenInBrowserEducationTimestamp,
            taskId,
        )
        taskData.educationRequestTimestamp = latestOpenInBrowserEducationTimestamp
        return true
    }

    /** Returns true if browser application and [Uri] are available for the given task. */
    override suspend fun isBrowserSessionAvailable(taskInfo: RunningTaskInfo): Boolean {
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "Checking for valid browser session for task %d",
            taskInfo.taskId,
        )
        // If no browser application is available, return false
        context.packageManager.getDefaultBrowserPackageNameAsUser(taskInfo.userId) ?: return false

        if (isCapturedLinkAvailable(taskInfo.taskId) || getGenericLink(taskInfo) != null) {
            return true
        }
        val assistContent = assistContentRequester.requestAssistContent(taskInfo.taskId)
        return assistContent?.getSessionWebUri() != null
    }

    /**
     * Retrieves the latest webUri and genericLink for the given task. If the task requesting the
     * intent [isBrowserApp], intent is created to switch to application if link was provided by
     * browser app and a relevant application exists to host the app. Otherwise, returns intent to
     * switch to browser if webUri, capturedLink, or genericLink is available.
     *
     * Note that the capturedLink should be updated separately using [setCapturedLink]
     */
    override suspend fun getAppToWebIntent(
        taskInfo: RunningTaskInfo,
        isBrowserApp: Boolean,
    ): Intent? {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "Updating browser links for task %d", taskInfo.taskId)
        val assistContent = assistContentRequester.requestAssistContent(taskInfo.taskId)
        val webUri = assistContent?.getSessionWebUri()
        return if (isBrowserApp) {
            getAppIntent(taskInfo, webUri)
        } else {
            getBrowserIntent(taskInfo, webUri, getGenericLink(taskInfo))
        }
    }

    override fun shouldShowFirstRunPrompt(taskInfo: RunningTaskInfo): Boolean {
        if (!isFirstRunPromptSupportedOnDevice()) {
            return false
        }
        if (taskInfo.capturedLink == null) {
            // No captured link, so no prompt.
            return false
        }
        if (isFirstRunPromptShown(taskInfo)) {
            // The prompt is already shown on the task.
            ProtoLog.d(WM_SHELL_DESKTOP_MODE, "Prompt already shown for task %d", taskInfo.taskId)
            return false
        }
        val flags = taskInfo.baseIntent?.flags
        if (flags != null && flags.and(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER) != 0) {
            // The intent sender explicitly prefers non-browser.
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "Intent sender prefers non-browser for task %d",
                taskInfo.taskId,
            )
            return false
        }

        // 1. Check if the prompt was previously suppressed for this task.
        // This handles trampoline cases where the base activity briefly switches to a non-browser
        // after being a browser. We check this first to save work resolving packages.
        if (firstRunPromptSuppressedByTaskId.contains(taskInfo.taskId)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "Prompt suppressed for task %d as a browser app has ever been on the base",
                taskInfo.taskId,
            )
            return false
        }

        // 2. Check if the current base activity is a browser.
        // If it is, we don't show the prompt, and we record the task ID to suppress future prompts.
        val basePackageName = taskInfo.baseActivity?.packageName ?: return false
        if (isBrowserApp(context, basePackageName, taskInfo.userId)) {
            // Browser apps are not the target.
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "Browser app %s is not the target for task %d (base)",
                basePackageName,
                taskInfo.taskId,
            )
            firstRunPromptSuppressedByTaskId.add(taskInfo.taskId)
            return false
        }

        // 3. Check if the current top activity is a browser.
        // The base might be a non-browser, but the top could be a browser (e.g., CCT).
        // We shouldn't show the prompt here either, but we don't permanently suppress the task.
        val topPackageName = taskInfo.topActivity?.packageName ?: return false
        if (isBrowserApp(context, topPackageName, taskInfo.userId)) {
            // Browser apps are not the target.
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "Browser app %s is not the target for task %d (top)",
                topPackageName,
                taskInfo.taskId,
            )
            return false
        }
        if (ALWAYS_SHOW_APP_TO_WEB_FIRST_RUN_PROMPT_FOR_TESTING) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "Debug option enabled. Always showing prompt for task %d",
                taskInfo.taskId,
            )
            return true
        }
        val everAcked =
            firstRunPromptAckedPackagesByUserId[taskInfo.userId]?.contains(topPackageName) ?: false
        if (everAcked) {
            // The prompt has been acknowledged before.
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "Prompt already acknowledged for task %d",
                taskInfo.taskId,
            )
            return false
        }
        if (isPackageInFirstRunPromptExemptList(topPackageName)) {
            ProtoLog.d(
                WM_SHELL_DESKTOP_MODE,
                "Package %s is in the exempt list for task %d",
                topPackageName,
                taskInfo.taskId,
            )
            return false
        }
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "Showing prompt for task %s, topPackageName=%s",
            taskInfo,
            topPackageName,
        )
        firstRunPromptTargetPackageByTaskId.put(taskInfo.taskId, topPackageName)
        return true
    }

    private fun isFirstRunPromptSupportedOnDevice(): Boolean =
        context.resources.getBoolean(R.bool.config_appToWebActivePrompting) ||
            ALWAYS_SHOW_APP_TO_WEB_FIRST_RUN_PROMPT_FOR_TESTING

    private fun isPackageInFirstRunPromptExemptList(packageName: String): Boolean =
        packageName in
            context.resources.getStringArray(R.array.config_appToWebFirstRunPromptExemptPackages)

    override fun isFirstRunPromptShown(taskInfo: RunningTaskInfo): Boolean {
        return firstRunPromptShownByTaskId.contains(taskInfo.taskId)
    }

    override fun onFirstRunPromptShown(taskInfo: RunningTaskInfo) {
        firstRunPromptShownByTaskId.add(taskInfo.taskId)
    }

    override fun onFirstRunPromptAcked(taskInfo: RunningTaskInfo) {
        val packageName =
            firstRunPromptTargetPackageByTaskId.get(taskInfo.taskId)
                ?: taskInfo.topActivity?.packageName
                ?: return
        ProtoLog.d(
            WM_SHELL_DESKTOP_MODE,
            "First run prompt acknowledged for task %s, package=%s",
            taskInfo,
            packageName,
        )
        firstRunPromptAckedPackagesByUserId.putIfAbsent(taskInfo.userId, mutableSetOf())
        checkNotNull(firstRunPromptAckedPackagesByUserId[taskInfo.userId]) {
                "firstRunPromptAckedPackagesByUserId must be non-null for userId ${taskInfo.userId}"
            }
            .add(packageName)
        persistFirstRunPromptAckedPackages()
    }

    override fun clearFirstRunPromptAckedPackages(userId: Int, packageName: String) {
        firstRunPromptAckedPackagesByUserId[userId]?.remove(packageName)
        persistFirstRunPromptAckedPackages()
    }

    override fun clearAllFirstRunPromptAckedPackages(userId: Int) {
        firstRunPromptAckedPackagesByUserId[userId]?.clear()
        persistFirstRunPromptAckedPackages()
    }

    private fun persistFirstRunPromptAckedPackages() {
        bgCoroutineScope.launch {
            try {
                appToWebDatastoreRepository.updateFirstRunPromptAckedPackages(
                    firstRunPromptAckedPackagesByUserId
                )
            } catch (exception: Exception) {
                ProtoLog.e(
                    WM_SHELL_DESKTOP_MODE,
                    "An exception occurred while updating the app-to-web repository \n%s",
                    exception.stackTraceToString(),
                )
            }
        }
    }

    private suspend fun AssistContentRequester.requestAssistContent(taskId: Int): AssistContent? =
        suspendCoroutine { continuation ->
            requestAssistContent(taskId) { continuation.resumeWith(Result.success(it)) }
        }

    /** Returns the browser link associated with the given application if available. */
    private fun getBrowserIntent(
        taskInfo: RunningTaskInfo,
        webUri: Uri?,
        genericLink: Uri?,
    ): Intent? {
        val taskData = getOrCreateTaskData(taskInfo.taskId)
        val browserLink =
            webUri
                ?: if (isCapturedLinkAvailable(taskInfo.taskId)) {
                    taskData.capturedLink?.uri
                } else {
                    genericLink
                }
                ?: return null
        return getBrowserIntent(browserLink, context.packageManager, taskInfo.userId)
    }

    private fun getAppIntent(taskInfo: RunningTaskInfo, webUri: Uri?): Intent? {
        webUri ?: return null
        return getAppIntent(
            uri = webUri,
            packageManager = context.packageManager,
            userId = taskInfo.userId,
        )
    }

    private fun getGenericLink(taskInfo: RunningTaskInfo): Uri? {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "Updating generic link for task %d", taskInfo.taskId)
        val baseActivity = taskInfo.baseActivity ?: return null
        return genericLinksParser.getGenericLink(baseActivity.packageName)?.toUri()
    }

    private fun getOrCreateTaskData(taskId: Int) =
        appToWebDataByTask[taskId] ?: TaskAppToWebData().also { appToWebDataByTask[taskId] = it }

    /** Dumps the repository's current state. */
    fun dump(originalWriter: PrintWriter, prefix: String) {
        val pw = IndentingPrintWriter(originalWriter, " ", prefix)
        pw.increaseIndent()
        appToWebDataByTask.forEach { key, value ->
            pw.println("AppToWebRepository for task#$key")
            pw.increaseIndent()
            pw.println("CapturedLink=${value.capturedLink}")
            pw.println("EducationRequestTimestamp=${value.educationRequestTimestamp}")
            pw.decreaseIndent()
        }
    }

    private data class TaskAppToWebData(
        var capturedLink: CapturedLink? = null,
        var educationRequestTimestamp: Long = 0L,
    )

    /** Encapsulates data associated with a captured link. */
    private data class CapturedLink(val uri: Uri, val timeStamp: Long) {

        /** Signifies if captured link has already been used, making it invalid. */
        var used = false

        /** Sets the captured link as used. */
        fun setUsed() {
            used = true
        }
    }

    companion object {
        private const val TAG = "AppToWebRepository"

        private val ALWAYS_SHOW_APP_TO_WEB_FIRST_RUN_PROMPT_FOR_TESTING =
            SystemProperties.getBoolean(
                "persist.wm.debug.always_show_app_to_web_first_run_prompt_for_testing",
                false,
            )
    }
}
