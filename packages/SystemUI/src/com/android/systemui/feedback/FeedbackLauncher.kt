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

package com.android.systemui.feedback

import android.app.ActivityTaskManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.Display
import androidx.annotation.WorkerThread
import androidx.core.content.FileProvider
import com.android.internal.annotations.VisibleForTesting
import com.android.systemui.Flags
import com.android.systemui.broadcast.BroadcastSender
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.display.data.repository.FocusedDisplayRepository
import com.android.systemui.screenshot.ImageCapture
import com.android.systemui.settings.UserTracker
import com.android.systemui.shade.ShadeDisplayAware
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executor
import javax.inject.Inject

/**
 * Handles resolving and launching the feedback activity or falling back to feedback broadcast. Also
 * handles capturing multi-display screenshots and granting read URI permissions to the resolved
 * system feedback handler.
 */
@SysUISingleton
class FeedbackLauncher
@Inject
constructor(
    @ShadeDisplayAware private val context: Context,
    private val packageManager: PackageManager,
    private val displayManager: DisplayManager,
    private val imageCapture: ImageCapture,
    private val userTracker: UserTracker,
    private val broadcastSender: BroadcastSender,
    @Background private val backgroundExecutor: Executor,
    private val focusedDisplayRepository: FocusedDisplayRepository,
) {
    /** Finds the target system feedback activity component, if any. */
    @WorkerThread
    fun getFeedbackActivityComponent(): ComponentName? {
        val activities =
            packageManager.queryIntentActivitiesAsUser(
                FEEDBACK_INTENT,
                PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
                userTracker.userId,
            )
        for (resolveInfo in activities) {
            // Verify that target application belongs to a system package (FLAG_SYSTEM) to avoid
            // hidden framework APIs and prevent non-system intent hijacking.
            val info = resolveInfo.activityInfo
            if (info?.applicationInfo != null && info.applicationInfo.isSystemApp) {
                return ComponentName(info.packageName, info.name)
            }
        }
        return null
    }

    /** Finds the target legacy feedback receiver component, if any. */
    @WorkerThread
    fun getFeedbackReceiverComponent(): ComponentName? {
        val receivers =
            packageManager.queryBroadcastReceiversAsUser(
                FEEDBACK_INTENT,
                PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE,
                userTracker.userId,
            )
        for (resolveInfo in receivers) {
            // Verify that target application belongs to a system package (FLAG_SYSTEM) to avoid
            // hidden framework APIs and prevent non-system intent hijacking.
            val info = resolveInfo.activityInfo
            if (info?.applicationInfo != null && info.applicationInfo.isSystemApp) {
                val component = ComponentName(info.packageName, info.name)
                if (!isFeedbackReceiver(component)) {
                    return component
                }
            }
        }
        return null
    }

    /** Executes the feedback launch flow (activity with screenshots, or broadcast fallback). */
    @JvmOverloads
    fun launchFeedback(fallbackReceiver: ComponentName?, onComplete: Runnable? = null) {
        backgroundExecutor.execute {
            try {
                executeFeedbackLaunchInternal(fallbackReceiver)
            } finally {
                onComplete?.run()
            }
        }
    }

    @WorkerThread
    private fun executeFeedbackLaunchInternal(fallbackReceiver: ComponentName?) {
        if (!Flags.globalActionsFeedbackActivityScreenshot()) {
            Log.i(
                TAG,
                "globalActionsFeedbackActivityScreenshot flag disabled; falling back to broadcast.",
            )
            sendLegacyFeedbackBroadcast(fallbackReceiver)
            return
        }

        val targetActivity = getFeedbackActivityComponent()
        if (targetActivity == null) {
            Log.w(TAG, "No activity found for feedback intent; falling back to broadcast.")
            sendLegacyFeedbackBroadcast(fallbackReceiver)
            return
        }
        val feedbackDir = File(context.applicationContext.cacheDir, FEEDBACK_SCREENSHOTS_DIR)
        val screenshotUris = captureScreenshots(feedbackDir)
        val intent = prepareFeedbackIntent(targetActivity, screenshotUris)
        try {
            context.applicationContext.startActivityAsUser(intent, userTracker.userHandle)
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Failed to launch feedback activity: $targetActivity", e)
            sendLegacyFeedbackBroadcast(fallbackReceiver)
        }
    }

    /** Sends the legacy feedback broadcast if fallbackReceiver is available. */
    fun sendLegacyFeedbackBroadcast(receiver: ComponentName?) {
        if (receiver != null && !isFeedbackReceiver(receiver)) {
            val intent =
                Intent(FEEDBACK_INTENT)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .setComponent(receiver)
            broadcastSender.sendBroadcastAsUser(intent, userTracker.userHandle)
        } else {
            Log.e(TAG, "No receiver found for legacy feedback broadcast")
        }
    }

    private fun isFeedbackReceiver(component: ComponentName): Boolean {
        return component.packageName == context.packageName &&
            component.className == FeedbackReceiver::class.java.name
    }

    /**
     * Prepares the feedback intent targeting the specified activity with screenshot URIs attached.
     */
    @VisibleForTesting
    fun prepareFeedbackIntent(targetActivity: ComponentName, screenshotUris: List<Uri>): Intent {
        val intent =
            Intent(FEEDBACK_INTENT)
                .setComponent(targetActivity)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

        if (screenshotUris.isNotEmpty()) {
            var clipData: ClipData? = null
            for (uri in screenshotUris) {
                if (clipData == null) {
                    clipData =
                        ClipData.newUri(
                            context.applicationContext.contentResolver,
                            FEEDBACK_SCREENSHOTS_DIR,
                            uri,
                        )
                } else {
                    clipData.addItem(ClipData.Item(uri))
                }
            }
            intent.clipData = clipData
            intent.prepareToLeaveUser(context.applicationContext.userId)
        }
        return intent
    }

    /** Captures screenshots across active displays. */
    @WorkerThread
    fun captureScreenshots(feedbackDir: File): List<Uri> {
        val screenshotUris = mutableListOf<Uri>()
        val displays = displayManager.displays ?: emptyArray()
        // Retrieves the active/focused display ID so its screenshot can be placed first in the
        // list. Falls back to the default display.
        val activeDisplayId = resolveActiveDisplayId()

        cleanupStaleScreenshots(feedbackDir)
        feedbackDir.mkdirs()

        for (display in displays) {
            if (display == null || display.state != Display.STATE_ON) continue
            val displayId = display.displayId
            val uri = captureDisplayScreenshotUri(displayId, feedbackDir)
            if (uri != null) {
                if (displayId == activeDisplayId) {
                    screenshotUris.add(0, uri)
                } else {
                    screenshotUris.add(uri)
                }
            }
        }
        Log.i(TAG, "Captured ${screenshotUris.size} screenshot(s) for feedback intent")
        return screenshotUris
    }

    @WorkerThread
    fun resolveActiveDisplayId(): Int {
        val focusedTaskDisplayId =
            try {
                ActivityTaskManager.getService().focusedRootTaskInfo?.displayId
            } catch (e: Exception) {
                Log.w(TAG, "Failed to query focused root task info from ActivityTaskManager", e)
                null
            }
        return focusedTaskDisplayId
            ?: focusedDisplayRepository.focusedDisplayId.value
            ?: context.display?.displayId
            ?: Display.DEFAULT_DISPLAY
    }

    @WorkerThread
    private fun captureDisplayScreenshotUri(displayId: Int, feedbackDir: File): Uri? {
        val bitmap = imageCapture.captureDisplay(displayId)
        if (bitmap == null) {
            Log.w(TAG, "Failed to capture screenshot bitmap for display $displayId")
            return null
        }

        var screenshotFile: File? = null
        var success = false
        try {
            screenshotFile =
                File.createTempFile("feedback_screenshot_${displayId}_", ".jpg", feedbackDir)
            FileOutputStream(screenshotFile).use { fos ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 80, fos)) {
                    Log.e(TAG, "Failed to compress feedback screenshot for display $displayId")
                    return null
                }
            }

            val uri =
                FileProvider.getUriForFile(
                    context.applicationContext,
                    FILEPROVIDER_AUTHORITY,
                    screenshotFile,
                )
            success = true
            return uri
        } catch (e: IOException) {
            Log.e(TAG, "Failed to write feedback screenshot for display $displayId", e)
            return null
        } finally {
            bitmap.recycle()
            if (screenshotFile != null && !success) {
                screenshotFile.delete()
            }
        }
    }

    companion object {
        private const val TAG = "FeedbackLauncher"

        @JvmField val FEEDBACK_INTENT: Intent = Intent(Settings.ACTION_REQUEST_FEEDBACK)

        const val FILEPROVIDER_AUTHORITY: String = "com.android.systemui.fileprovider"
        const val FEEDBACK_SCREENSHOTS_DIR: String = "feedback_screenshots"

        // Timeout (10 minutes) after which temporary feedback screenshots are cleaned up
        // as stale.
        const val STALE_SCREENSHOT_TIMEOUT_MS: Long = 10 * 60 * 1000L

        @JvmStatic
        @WorkerThread
        fun cleanupStaleScreenshots(feedbackDir: File) {
            if (!feedbackDir.exists() || !feedbackDir.isDirectory) return
            val files = feedbackDir.listFiles() ?: return
            val now = System.currentTimeMillis()
            for (file in files) {
                if (now - file.lastModified() > STALE_SCREENSHOT_TIMEOUT_MS) {
                    file.delete()
                }
            }
        }
    }
}
