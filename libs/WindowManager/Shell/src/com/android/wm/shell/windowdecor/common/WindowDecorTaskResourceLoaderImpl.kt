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
package com.android.wm.shell.windowdecor.common

import android.annotation.DimenRes
import android.app.ActivityManager.RunningTaskInfo
import android.app.ActivityManager.TaskDescription
import android.content.ContentProvider
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.NameNotFoundException
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.LocaleList
import android.os.UserHandle
import android.util.Slog
import androidx.core.graphics.drawable.toDrawable
import androidx.tracing.Trace
import com.android.internal.annotations.VisibleForTesting
import com.android.launcher3.icons.BaseIconFactory
import com.android.launcher3.icons.BaseIconFactory.Companion.MODE_DEFAULT
import com.android.launcher3.icons.IconProvider
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.common.ComponentUtils
import com.android.wm.shell.common.UserProfileContexts
import com.android.wm.shell.shared.annotations.ShellBackgroundThread
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.sysui.ShellCommandHandler
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import java.io.PrintWriter
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A utility and cache for window decoration UI resources. */
@ShellMainThread
class WindowDecorTaskResourceLoaderImpl(
    shellInit: ShellInit,
    private val shellController: ShellController,
    @ShellMainThread private val mainHandler: Handler,
    @ShellMainThread private val mainScope: CoroutineScope,
    @ShellMainThread private val mainImmediateDispatcher: CoroutineDispatcher,
    @ShellBackgroundThread private val bgDispatcher: CoroutineDispatcher,
    private val shellCommandHandler: ShellCommandHandler,
    private val userProfilesContexts: UserProfileContexts,
    private val iconProvider: IconProvider,
    private val headerIconFactory: BaseIconFactory,
    private val veilIconFactory: BaseIconFactory,
    private val taskDescriptionAllowlist: Array<String> = emptyArray(),
) : WindowDecorTaskResourceLoader {
    constructor(
        context: Context,
        shellInit: ShellInit,
        shellController: ShellController,
        mainHandler: Handler,
        mainScope: CoroutineScope,
        mainImmediateDispatcher: CoroutineDispatcher,
        bgDispatcher: CoroutineDispatcher,
        shellCommandHandler: ShellCommandHandler,
        userProfileContexts: UserProfileContexts,
    ) : this(
        shellInit,
        shellController,
        mainHandler,
        mainScope,
        mainImmediateDispatcher,
        bgDispatcher,
        shellCommandHandler,
        userProfileContexts,
        IconProvider(context),
        headerIconFactory = context.createIconFactory(R.dimen.desktop_mode_caption_icon_size),
        veilIconFactory = context.createIconFactory(R.dimen.desktop_mode_resize_veil_icon_size),
        taskDescriptionAllowlist =
            context.resources.getStringArray(R.array.config_windowDecorTaskDescriptionAllowlist),
    )

    /**
     * A map of task -> resources to prevent unnecessary binder calls and resource loading when
     * multiple window decorations need the same resources, for example, the app name or icon used
     * in the header and menu.
     */
    @VisibleForTesting val taskToResourceCache = HashMap<Int, AppResources>()
    /**
     * Keeps track of existing tasks with a window decoration. Useful to verify that requests to get
     * resources occur within the lifecycle of a window decoration, otherwise it'd be possible to
     * load a tasks resources into memory without a future signal to clean up the resource. See
     * [onWindowDecorClosed].
     */
    private val existingTasks = mutableSetOf<Int>()

    /**
     * A map of task -> localeList to keep track of the language of app name that's currently cached
     * in |taskToResourceCache|.
     */
    @VisibleForTesting val localeListOnCache = HashMap<Int, LocaleList>()

    /** A map of task -> in-flight loading data to deduplicate and cancel stale fetches. */
    private val inFlightDataToTask = HashMap<Int, InFlightJobData>()

    private data class InFlightJobData(
        val taskInfo: RunningTaskInfo,
        val job: Job,
        val callbacks: MutableList<(CharSequence, Bitmap) -> Unit> = mutableListOf(),
    )

    init {
        shellInit.addInitCallback(this::onInit, this)
    }

    private fun onInit() {
        shellCommandHandler.addDumpCallback(this::dump, this)
        shellController.addUserChangeListener(
            object : UserChangeListener {
                override fun onUserChanged(newUserId: Int, userContext: Context) {
                    // No need to hold on to resources for tasks of another profile.
                    taskToResourceCache.clear()
                    localeListOnCache.clear()
                    inFlightDataToTask.values.forEach { it.job.cancel() }
                    inFlightDataToTask.clear()
                }
            }
        )
    }

    override suspend fun getAppName(taskInfo: RunningTaskInfo): CharSequence =
        withContext(mainImmediateDispatcher) {
            suspendCoroutine { cont ->
                getAppName(taskInfo) { name -> cont.resumeWith(Result.success(name)) }
            }
        }

    override fun getAppName(taskInfo: RunningTaskInfo, callback: (CharSequence) -> Unit) {
        assertMainThread()
        checkWindowDecorExists(taskInfo)
        val cachedResources = taskToResourceCache[taskInfo.taskId]
        if (
            cachedResources != null && isCacheValid(cachedResources, taskInfo, checkLocales = true)
        ) {
            callback(cachedResources.appName)
            return
        }

        mainScope.launch {
            val resources = loadAppResources(taskInfo, loadBitmaps = false)
            if (resources.shouldCacheResult) {
                val existing = taskToResourceCache[taskInfo.taskId]
                taskToResourceCache[taskInfo.taskId] =
                    existing?.copy(appName = resources.appName) ?: resources
                localeListOnCache[taskInfo.taskId] = taskInfo.configuration.locales
            }
            callback(resources.appName)
        }
    }

    override suspend fun getNameAndHeaderIcon(
        taskInfo: RunningTaskInfo
    ): Pair<CharSequence, Bitmap> =
        withContext(mainImmediateDispatcher) {
            suspendCoroutine { cont ->
                getNameAndHeaderIcon(taskInfo) { name, headerIcon ->
                    cont.resumeWith(Result.success(Pair(name, headerIcon)))
                }
            }
        }

    override fun getNameAndHeaderIcon(
        taskInfo: RunningTaskInfo,
        callback: (CharSequence, Bitmap) -> Unit,
    ) {
        assertMainThread()
        checkWindowDecorExists(taskInfo)
        val cachedResources = taskToResourceCache[taskInfo.taskId]
        val valid =
            cachedResources?.appIcon != null &&
                isCacheValid(cachedResources, taskInfo, checkLocales = true)
        if (valid) {
            callback(
                cachedResources.appName,
                requireNotNull(cachedResources.appIcon) { "Expected cached appIcon to be non-null" },
            )
            return
        }

        loadAppResourcesInternal(taskInfo, callback)
    }

    override fun loadIfInvalid(
        taskInfo: RunningTaskInfo,
        callback: (CharSequence, Bitmap) -> Unit,
    ) {
        assertMainThread()
        checkWindowDecorExists(taskInfo)
        val cachedResources = taskToResourceCache[taskInfo.taskId]
        val valid =
            cachedResources != null && isCacheValid(cachedResources, taskInfo, checkLocales = true)
        if (valid) {
            return
        }

        loadAppResourcesInternal(taskInfo, callback)
    }

    private fun isInFlightRequestMatching(
        inFlightInfo: RunningTaskInfo,
        taskInfo: RunningTaskInfo,
    ): Boolean {
        if (inFlightInfo.configuration.densityDpi != taskInfo.configuration.densityDpi) return false
        if (inFlightInfo.configuration.locales != taskInfo.configuration.locales) return false
        if (shouldUseTaskDescription(taskInfo)) {
            if (Flags.enableDynamicWindowDecorTaskDescription()) {
                if (inFlightInfo.configuration.uiMode != taskInfo.configuration.uiMode) return false
                if (inFlightInfo.configuration.assetsSeq != taskInfo.configuration.assetsSeq) {
                    return false
                }
                return isTaskDescriptionMatching(
                    inFlightInfo.taskDescription,
                    taskInfo.taskDescription,
                )
            }
        }
        return true
    }

    private fun loadAppResourcesInternal(
        taskInfo: RunningTaskInfo,
        callback: (CharSequence, Bitmap) -> Unit,
    ) {
        val inFlight = inFlightDataToTask[taskInfo.taskId]
        if (
            inFlight != null &&
                inFlight.job.isActive &&
                isInFlightRequestMatching(inFlight.taskInfo, taskInfo)
        ) {
            inFlight.callbacks.add(callback)
            return
        }

        inFlight?.job?.cancel()
        val callbacks = inFlight?.callbacks ?: mutableListOf()
        callbacks.add(callback)

        val job = mainScope.launch {
            val resources = loadAppResources(taskInfo)
            if (resources.shouldCacheResult) {
                taskToResourceCache[taskInfo.taskId] = resources
            }
            localeListOnCache[taskInfo.taskId] = taskInfo.configuration.locales
            inFlightDataToTask.remove(taskInfo.taskId)
            callbacks.forEach { cb ->
                cb(
                    resources.appName,
                    requireNotNull(resources.appIcon) { "Expected loaded appIcon to be non-null" },
                )
            }
        }
        inFlightDataToTask[taskInfo.taskId] = InFlightJobData(taskInfo, job, callbacks)
    }

    override suspend fun getVeilIcon(taskInfo: RunningTaskInfo): Bitmap =
        withContext(mainImmediateDispatcher) {
            checkWindowDecorExists(taskInfo)
            val cachedResources = taskToResourceCache[taskInfo.taskId]
            if (
                cachedResources?.veilIcon != null &&
                    isCacheValid(cachedResources, taskInfo, checkLocales = false)
            ) {
                return@withContext cachedResources.veilIcon
            }
            val resources = loadAppResources(taskInfo)
            if (resources.shouldCacheResult) {
                taskToResourceCache[taskInfo.taskId] = resources
            }
            localeListOnCache[taskInfo.taskId] = taskInfo.getConfiguration().getLocales()
            return@withContext resources.veilIcon!!
        }

    override fun onWindowDecorCreated(taskInfo: RunningTaskInfo) {
        assertMainThread()
        existingTasks.add(taskInfo.taskId)
    }

    override fun onWindowDecorClosed(taskInfo: RunningTaskInfo) {
        assertMainThread()
        existingTasks.remove(taskInfo.taskId)
        taskToResourceCache.remove(taskInfo.taskId)
        localeListOnCache.remove(taskInfo.taskId)
        inFlightDataToTask.remove(taskInfo.taskId)?.job?.cancel()
    }

    /** Helper to check if task is in TaskDescription allowlist. */
    override fun shouldUseTaskDescription(taskInfo: RunningTaskInfo): Boolean {
        val basePackage = ComponentUtils.getPackageName(taskInfo)
        val topPackage = taskInfo.topActivity?.packageName ?: taskInfo.topActivityInfo?.packageName

        val isBaseAllowlisted =
            basePackage != null && taskDescriptionAllowlist.contains(basePackage)
        val isTopAllowlisted = topPackage != null && taskDescriptionAllowlist.contains(topPackage)

        return isBaseAllowlisted || isTopAllowlisted
    }

    private fun checkWindowDecorExists(taskInfo: RunningTaskInfo) {
        check(existingTasks.contains(taskInfo.taskId)) {
            "Attempt to obtain resource for non-existent decoration of Task=${taskInfo.taskId}"
        }
    }

    private fun isCacheValid(
        cached: AppResources,
        taskInfo: RunningTaskInfo,
        checkLocales: Boolean,
    ): Boolean {
        if (cached.densityDpi != taskInfo.configuration.densityDpi) return false
        if (
            checkLocales &&
                taskInfo.getConfiguration().getLocales() != localeListOnCache[taskInfo.taskId]
        ) {
            return false
        }
        if (shouldUseTaskDescription(taskInfo)) {
            if (Flags.enableDynamicWindowDecorTaskDescription()) {
                if (cached.uiMode != taskInfo.configuration.uiMode) return false
                if (cached.assetsSeq != taskInfo.configuration.assetsSeq) return false
                return isTaskDescriptionMatching(cached.taskDescription, taskInfo.taskDescription)
            }
            return true
        }
        return true
    }

    private fun getTaskDescriptionResources(
        taskContext: Context,
        taskInfo: RunningTaskInfo,
    ): TaskDescriptionResources {
        val td = taskInfo.taskDescription
        val rawIcon =
            if (Flags.enableDynamicWindowDecorTaskDescription()) {
                loadIconSafely(td?.getRawIcon(), taskInfo, taskContext)
            } else {
                null
            }
        val tdIcon =
            rawIcon
                ?: td?.inMemoryIcon?.toDrawable(taskContext.resources)
                ?: runCatching {
                        td?.iconFilename?.let {
                            TaskDescription.loadTaskDescriptionIcon(it, taskInfo.userId)
                        }
                    }
                    .getOrNull()
                    ?.toDrawable(taskContext.resources)
        val tdBadge =
            if (Flags.enableDynamicWindowDecorTaskDescription()) {
                loadIconSafely(td?.getBadge(), taskInfo, taskContext)
            } else {
                null
            }

        val hasIconSource =
            (Flags.enableDynamicWindowDecorTaskDescription() && td?.getRawIcon() != null) ||
                td?.inMemoryIcon != null ||
                td?.iconFilename != null
        val shouldCache = !hasIconSource || tdIcon != null

        return TaskDescriptionResources(td?.label, tdIcon, tdBadge, shouldCache)
    }

    private fun loadIconSafely(
        icon: Icon?,
        taskInfo: RunningTaskInfo,
        context: Context,
    ): Drawable? {
        if (icon == null || !isSafeIconForTask(icon, taskInfo, context)) return null
        return try {
            icon.loadDrawable(context)
        } catch (e: Resources.NotFoundException) {
            Slog.w(TAG, "Failed to load icon from TaskDescription", e)
            null
        } catch (e: SecurityException) {
            Slog.w(TAG, "SecurityException loading icon from TaskDescription", e)
            null
        } catch (e: IllegalArgumentException) {
            Slog.w(TAG, "IllegalArgumentException loading icon from TaskDescription", e)
            null
        } catch (e: NullPointerException) {
            Slog.w(TAG, "NullPointerException loading icon from TaskDescription", e)
            null
        }
    }

    private fun isSafeIconForTask(
        icon: Icon?,
        taskInfo: RunningTaskInfo,
        taskContext: Context,
    ): Boolean {
        if (icon == null) return false
        if (icon.type == Icon.TYPE_URI || icon.type == Icon.TYPE_URI_ADAPTIVE_BITMAP) {
            val uri = icon.uri ?: return false
            val uriUserId = ContentProvider.getUserIdFromUri(uri, taskInfo.userId)
            if (uriUserId != taskInfo.userId) {
                Slog.w(TAG, "Rejecting cross-user URI icon from TaskDescription: $uri")
                return false
            }
            val authority = ContentProvider.getAuthorityWithoutUserId(uri.authority) ?: return false
            val providerInfo = taskContext.packageManager.resolveContentProvider(authority, 0)
            val providerPackage = providerInfo?.packageName
            val basePackage = ComponentUtils.getPackageName(taskInfo)
            val topPackage =
                taskInfo.topActivity?.packageName ?: taskInfo.topActivityInfo?.packageName
            val isValidProvider =
                providerPackage != null &&
                    taskDescriptionAllowlist.contains(providerPackage) &&
                    (providerPackage == basePackage || providerPackage == topPackage)
            if (!isValidProvider) {
                Slog.w(
                    TAG,
                    "Rejecting URI icon: provider package ($providerPackage) is not an allowlisted " +
                        "package matching task ($basePackage / $topPackage)",
                )
                return false
            }
        }
        return true
    }

    private suspend fun loadAppResources(
        taskInfo: RunningTaskInfo,
        loadBitmaps: Boolean = true,
    ): AppResources =
        withContext(bgDispatcher) {
            Trace.beginSection("$TAG#loadAppResources")
            try {
                val userProfileContext = userProfilesContexts.getOrCreate(taskInfo.userId)
                val taskContext =
                    userProfileContext.createConfigurationContext(taskInfo.configuration)
                val pm = taskContext.packageManager
                val densityDpi = taskInfo.configuration.densityDpi
                val uiMode = taskInfo.configuration.uiMode
                val assetsSeq = taskInfo.configuration.assetsSeq
                val tdResources =
                    if (shouldUseTaskDescription(taskInfo)) {
                        getTaskDescriptionResources(taskContext, taskInfo)
                    } else {
                        null
                    }

                val activityInfo =
                    if (tdResources?.label == null || tdResources.icon == null) {
                        getActivityInfo(taskInfo, pm)
                    } else {
                        null
                    }

                val appName =
                    tdResources?.label
                        ?: if (Flags.useBaseIntentLabelForAppHeaderTitle()) {
                            activityInfo?.loadLabel(pm)
                        } else {
                            activityInfo?.let { pm.getApplicationLabel(it.applicationInfo) }
                        }
                        ?: ""

                if (!loadBitmaps) {
                    return@withContext AppResources(
                        appName = appName,
                        appIcon = null,
                        veilIcon = null,
                        densityDpi = densityDpi,
                        uiMode = uiMode,
                        assetsSeq = assetsSeq,
                        taskDescription = taskInfo.taskDescription,
                        shouldCacheResult = tdResources?.shouldCacheResult ?: true,
                    )
                }
                val appIconDrawable =
                    tdResources?.icon
                        ?: activityInfo?.let { iconProvider.getIcon(it, densityDpi) }
                        ?: pm.getDefaultActivityIcon()

                val badgedAppIconDrawable =
                    pm.getUserBadgedIcon(appIconDrawable, taskInfo.userHandle())
                val appIcon =
                    headerIconFactory.createScaledBitmap(badgedAppIconDrawable, MODE_DEFAULT)
                val veilIcon = veilIconFactory.createScaledBitmap(appIconDrawable, MODE_DEFAULT)

                // tdResources utilized here is only non-null for allowlisted apps. See
                // shouldUseTaskDescription for more info.
                if (tdResources?.badge != null) {
                    val badgeBitmap =
                        veilIconFactory.createScaledBitmap(tdResources.badge, MODE_DEFAULT).apply {
                            setHasMipMap(true)
                        }
                    badgeWithBitmap(appIcon, badgeBitmap)
                    badgeWithBitmap(veilIcon, badgeBitmap)
                }

                return@withContext AppResources(
                    appName = appName,
                    appIcon = appIcon,
                    veilIcon = veilIcon,
                    densityDpi = densityDpi,
                    uiMode = uiMode,
                    assetsSeq = assetsSeq,
                    taskDescription = taskInfo.taskDescription,
                    shouldCacheResult = tdResources?.shouldCacheResult ?: true,
                )
            } catch (e: NameNotFoundException) {
                Slog.e(TAG, "Failed to get app resources", e)
                return@withContext fallbackAppResources(taskInfo)
            } catch (e: SecurityException) {
                Slog.e(TAG, "SecurityException while loading app resources", e)
                return@withContext fallbackAppResources(taskInfo)
            } catch (e: IllegalStateException) {
                Slog.e(TAG, "IllegalStateException while loading app resources", e)
                return@withContext fallbackAppResources(taskInfo)
            } finally {
                Trace.endSection()
            }
        }

    private fun fallbackAppResources(taskInfo: RunningTaskInfo): AppResources {
        val densityDpi = taskInfo.configuration.densityDpi
        val uiMode = taskInfo.configuration.uiMode
        val assetsSeq = taskInfo.configuration.assetsSeq
        val pm = userProfilesContexts.getOrCreate(taskInfo.userId).packageManager
        val defaultIconDrawable = pm.getDefaultActivityIcon()
        val appIcon = headerIconFactory.createScaledBitmap(defaultIconDrawable, MODE_DEFAULT)
        val veilIcon = veilIconFactory.createScaledBitmap(defaultIconDrawable, MODE_DEFAULT)
        return AppResources(
            appName = "",
            appIcon = appIcon,
            veilIcon = veilIcon,
            densityDpi = densityDpi,
            uiMode = uiMode,
            assetsSeq = assetsSeq,
            taskDescription = null,
            shouldCacheResult = false,
        )
    }

    private fun getActivityInfo(taskInfo: RunningTaskInfo, pm: PackageManager): ActivityInfo {
        return pm.getActivityInfo(taskInfo.component(), /* flags= */ 0)
    }

    private fun assertMainThread() {
        check(mainHandler.looper.isCurrentThread) { "Method must be called on $mainHandler" }
    }

    private fun RunningTaskInfo.component() =
        baseIntent.component ?: throw NameNotFoundException("No component on the task ($this)")

    private fun RunningTaskInfo.userHandle() = UserHandle.of(userId)

    private fun badgeWithBitmap(target: Bitmap, badge: Bitmap) {
        val canvas = Canvas(target)
        val badgeSize = BaseIconFactory.getBadgeSizeForIconSize(target.width)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(
            badge,
            null,
            Rect(target.width - badgeSize, target.height - badgeSize, target.width, target.height),
            paint,
        )
    }

    private data class TaskDescriptionResources(
        val label: CharSequence?,
        val icon: Drawable?,
        val badge: Drawable?,
        val shouldCacheResult: Boolean,
    )

    data class AppResources(
        val appName: CharSequence,
        val appIcon: Bitmap? = null,
        val veilIcon: Bitmap? = null,
        val densityDpi: Int,
        val uiMode: Int = 0,
        val assetsSeq: Int = 0,
        val shouldCacheResult: Boolean = true,
        val taskDescription: TaskDescription? = null,
    )

    private fun dump(pw: PrintWriter, prefix: String) {
        val innerPrefix = "$prefix  "
        pw.println("${prefix}$TAG")
        pw.println(innerPrefix + "appResourceCache=$taskToResourceCache")
        pw.println(innerPrefix + "localeListOnCache=$localeListOnCache")
        pw.println(innerPrefix + "existingTasks=$existingTasks")
    }

    companion object {
        private const val TAG = "AppResourceProvider"

        /** Helper to check if two TaskDescriptions have matching resources (label, icon, badge). */
        @JvmStatic
        fun isTaskDescriptionMatching(
            cachedTd: TaskDescription?,
            newTd: TaskDescription?,
        ): Boolean {
            if (cachedTd === newTd) return true
            if (cachedTd == null || newTd == null) return false
            return cachedTd.label == newTd.label &&
                isIconSame(cachedTd.getRawIcon(), newTd.getRawIcon()) &&
                cachedTd.inMemoryIcon == newTd.inMemoryIcon &&
                cachedTd.iconFilename == newTd.iconFilename &&
                isIconSame(cachedTd.getBadge(), newTd.getBadge())
        }

        private fun isIconSame(icon1: Icon?, icon2: Icon?): Boolean =
            icon1 === icon2 || (icon1 != null && icon2 != null && icon1.sameAs(icon2))
    }
}

/** Creates an icon factory with the provided [dimensions]. */
fun Context.createIconFactory(@DimenRes dimensions: Int): BaseIconFactory {
    val densityDpi = resources.displayMetrics.densityDpi
    val iconSize = resources.getDimensionPixelSize(dimensions)
    return BaseIconFactory(this, densityDpi, iconSize)
}
