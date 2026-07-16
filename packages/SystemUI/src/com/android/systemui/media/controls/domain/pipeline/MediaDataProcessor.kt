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

package com.android.systemui.media.controls.domain.pipeline

import android.annotation.MainThread
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.MediaDescription
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import android.util.Log
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.app.tracing.traceSection
import com.android.internal.logging.InstanceId
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.systemui.CoreStartable
import com.android.systemui.broadcast.BroadcastDispatcher
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.dump.DumpManager
import com.android.systemui.media.controls.data.repository.MediaDataRepository
import com.android.systemui.media.controls.domain.pipeline.MediaDataManager.Companion.isMediaNotification
import com.android.systemui.media.controls.domain.pipeline.interactor.MediaCarouselInteractor
import com.android.systemui.media.controls.domain.resume.ResumeMediaBrowser
import com.android.systemui.media.controls.shared.MediaLogger
import com.android.systemui.media.controls.shared.getActiveTimestamp
import com.android.systemui.media.controls.shared.isSameMediaData
import com.android.systemui.media.controls.shared.model.MediaAction
import com.android.systemui.media.controls.shared.model.MediaButton
import com.android.systemui.media.controls.shared.model.MediaData
import com.android.systemui.media.controls.ui.view.MediaViewHolder
import com.android.systemui.media.controls.util.MediaControllerFactory
import com.android.systemui.media.controls.util.MediaFlags
import com.android.systemui.media.controls.util.MediaUiEventLogger
import com.android.systemui.media.remedia.data.model.MediaDataUtils.isPlayingState
import com.android.systemui.media.remedia.shared.flag.MediaControlsInComposeFlag
import com.android.systemui.res.R
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.util.Assert
import com.android.systemui.util.Utils
import com.android.systemui.util.concurrency.DelayableExecutor
import com.android.systemui.util.concurrency.ThreadFactory
import com.android.systemui.util.time.SystemClock
import java.io.PrintWriter
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

private const val TAG = "MediaDataProcessor"
private const val DEBUG = true

/** Processes all media data fields and encapsulates logic for managing media data entries. */
@SysUISingleton
class MediaDataProcessor(
    private val context: Context,
    @Application private val applicationScope: CoroutineScope,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Background private val backgroundExecutor: Executor,
    @Main private val foregroundExecutor: DelayableExecutor,
    @Main private val mainDispatcher: CoroutineDispatcher,
    private val mediaControllerFactory: MediaControllerFactory,
    private val broadcastDispatcher: BroadcastDispatcher,
    private val dumpManager: DumpManager,
    private var useMediaResumption: Boolean,
    private val useQsMediaPlayer: Boolean,
    private val systemClock: SystemClock,
    private val mediaFlags: MediaFlags,
    private val logger: MediaUiEventLogger,
    private val keyguardUpdateMonitor: KeyguardUpdateMonitor,
    private val mediaDataRepository: MediaDataRepository,
    private val mediaDataLoader: dagger.Lazy<MediaDataLoader>,
    private val mediaLogger: MediaLogger,
) : CoreStartable {

    companion object {
        // Maximum number of actions allowed in compact view
        @JvmField val MAX_COMPACT_ACTIONS = 3

        /**
         * Maximum number of actions allowed in expanded view. Number must match with the size of
         * [MediaViewHolder.genericButtonIds]
         */
        @JvmField val MAX_NOTIFICATION_ACTIONS = 5
    }

    private val themeText =
        com.android.settingslib.Utils.getColorAttr(
                context,
                com.android.internal.R.attr.textColorPrimary,
            )
            .defaultColor

    // Internal listeners are part of the internal pipeline. External listeners (those registered
    // with [MediaDeviceManager.addListener]) receive events after they have propagated through
    // the internal pipeline.
    // Another way to think of the distinction between internal and external listeners is the
    // following. Internal listeners are listeners that MediaDataProcessor depends on, and external
    // listeners are listeners that depend on MediaDataProcessor.
    private val internalListeners: MutableSet<Listener> = mutableSetOf()

    @Inject
    constructor(
        context: Context,
        @Application applicationScope: CoroutineScope,
        @Background backgroundDispatcher: CoroutineDispatcher,
        threadFactory: ThreadFactory,
        @Main foregroundExecutor: DelayableExecutor,
        @Main mainDispatcher: CoroutineDispatcher,
        mediaControllerFactory: MediaControllerFactory,
        dumpManager: DumpManager,
        broadcastDispatcher: BroadcastDispatcher,
        clock: SystemClock,
        mediaFlags: MediaFlags,
        logger: MediaUiEventLogger,
        keyguardUpdateMonitor: KeyguardUpdateMonitor,
        mediaDataRepository: MediaDataRepository,
        mediaDataLoader: dagger.Lazy<MediaDataLoader>,
        mediaLogger: MediaLogger,
    ) : this(
        context,
        applicationScope,
        backgroundDispatcher,
        // Loading bitmap for UMO background can take longer time, so it cannot run on the default
        // background thread. Use a custom thread for media.
        threadFactory.buildExecutorOnNewThread(TAG),
        foregroundExecutor,
        mainDispatcher,
        mediaControllerFactory,
        broadcastDispatcher,
        dumpManager,
        Utils.useMediaResumption(context),
        Utils.useQsMediaPlayer(context),
        clock,
        mediaFlags,
        logger,
        keyguardUpdateMonitor,
        mediaDataRepository,
        mediaDataLoader,
        mediaLogger,
    )

    private val appChangeReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_PACKAGES_SUSPENDED -> {
                        val packages = intent.getStringArrayExtra(Intent.EXTRA_CHANGED_PACKAGE_LIST)
                        packages?.forEach { removeAllForPackage(it) }
                    }
                    Intent.ACTION_PACKAGE_REMOVED,
                    Intent.ACTION_PACKAGE_RESTARTED -> {
                        intent.data?.encodedSchemeSpecificPart?.let { removeAllForPackage(it) }
                    }
                }
            }
        }

    override fun start() {
        if (!SceneContainerFlag.isEnabled && !MediaControlsInComposeFlag.isEnabled) {
            return
        }

        dumpManager.registerNormalDumpable(TAG, this)

        val suspendFilter = IntentFilter(Intent.ACTION_PACKAGES_SUSPENDED)
        broadcastDispatcher.registerReceiver(appChangeReceiver, suspendFilter, null, UserHandle.ALL)

        val uninstallFilter =
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_RESTARTED)
                addDataScheme("package")
            }
        // BroadcastDispatcher does not allow filters with data schemes
        context.registerReceiver(appChangeReceiver, uninstallFilter)
    }

    fun destroy() {
        context.unregisterReceiver(appChangeReceiver)
        internalListeners.clear()
    }

    fun onNotificationAdded(key: String, sbn: StatusBarNotification) {
        if (useQsMediaPlayer && isMediaNotification(sbn)) {
            var isNewlyActiveEntry = false
            var isConvertingToActive = false
            Assert.isMainThread()
            val oldKey = findExistingEntry(key, sbn.packageName)
            if (oldKey == null) {
                val instanceId = logger.getNewInstanceId()
                val temp =
                    MediaData()
                        .copy(
                            packageName = sbn.packageName,
                            instanceId = instanceId,
                            createdTimestampMillis = systemClock.currentTimeMillis(),
                        )
                mediaDataRepository.addMediaEntry(key, temp)
                isNewlyActiveEntry = true
            } else if (oldKey != key) {
                // Resume -> active conversion; move to new key
                val oldData = mediaDataRepository.removeMediaEntry(oldKey)!!
                isNewlyActiveEntry = true
                isConvertingToActive = true
                mediaDataRepository.addMediaEntry(key, oldData)
            }
            loadMediaData(key, sbn, oldKey, isNewlyActiveEntry, isConvertingToActive)
        } else {
            onNotificationRemoved(key)
        }
    }

    private fun removeAllForPackage(packageName: String) {
        Assert.isMainThread()
        val toRemove =
            mediaDataRepository.mediaEntries.value.filter { it.value.packageName == packageName }
        toRemove.forEach { removeEntry(it.key) }
    }

    fun setResumeAction(key: String, action: Runnable?) {
        mediaDataRepository.mediaEntries.value.get(key)?.let {
            it.resumeAction = action
            it.hasCheckedForResume = true
        }
    }

    fun addResumptionControls(
        userId: Int,
        desc: MediaDescription,
        action: Runnable,
        token: MediaSession.Token,
        appName: String,
        appIntent: PendingIntent,
        packageName: String,
    ) {
        // Resume controls don't have a notification key, so store by package name instead
        if (!mediaDataRepository.mediaEntries.value.containsKey(packageName)) {
            val instanceId = logger.getNewInstanceId()
            val appUid =
                try {
                    context.packageManager.getApplicationInfo(packageName, 0).uid
                } catch (e: PackageManager.NameNotFoundException) {
                    Log.w(TAG, "Could not get app UID for $packageName", e)
                    Process.INVALID_UID
                }

            val resumeData =
                MediaData()
                    .copy(
                        packageName = packageName,
                        resumeAction = action,
                        hasCheckedForResume = true,
                        instanceId = instanceId,
                        appUid = appUid,
                        createdTimestampMillis = systemClock.currentTimeMillis(),
                    )
            mediaDataRepository.addMediaEntry(packageName, resumeData)
            logSingleVsMultipleMediaAdded(appUid, packageName, instanceId)
            logger.logResumeMediaAdded(appUid, packageName, instanceId)
        }
        applicationScope.launch {
            loadMediaDataForResumption(userId, desc, action, token, appName, appIntent, packageName)
        }
    }

    /**
     * Check if there is an existing entry that matches the key or package name. Returns the key
     * that matches, or null if not found.
     */
    private fun findExistingEntry(key: String, packageName: String): String? {
        val mediaEntries = mediaDataRepository.mediaEntries.value
        if (mediaEntries.containsKey(key)) {
            return key
        }
        // Check if we already had a resume player
        if (mediaEntries.containsKey(packageName)) {
            return packageName
        }
        return null
    }

    private fun loadMediaData(
        key: String,
        sbn: StatusBarNotification,
        oldKey: String?,
        isNewlyActiveEntry: Boolean = false,
        isConvertingToActive: Boolean = false,
    ) {
        applicationScope.launch {
            loadMediaDataWithLoader(key, sbn, oldKey, isNewlyActiveEntry, isConvertingToActive)
        }
    }

    /** Add a listener for internal events. */
    fun addInternalListener(listener: Listener) = internalListeners.add(listener)

    /**
     * Notify internal listeners of media loaded event.
     *
     * External listeners registered with [MediaCarouselInteractor.addListener] will be notified
     * after the event propagates through the internal listener pipeline.
     */
    private fun notifyMediaDataLoaded(key: String, oldKey: String?, info: MediaData) {
        internalListeners.forEach { it.onMediaDataLoaded(key, oldKey, info) }
    }

    /**
     * Notify internal listeners of media removed event.
     *
     * External listeners registered with [MediaCarouselInteractor.addListener] will be notified
     * after the event propagates through the internal listener pipeline.
     */
    private fun notifyMediaDataRemoved(key: String, userInitiated: Boolean = false) {
        internalListeners.forEach { it.onMediaDataRemoved(key, userInitiated) }
    }

    /**
     * Called whenever the player has been paused or stopped for a while, or swiped from QQS. This
     * will make the player not active anymore, hiding it from QQS and Keyguard.
     *
     * @see MediaData.active
     */
    fun setInactive(key: String, timedOut: Boolean, forceUpdate: Boolean = false) {
        mediaDataRepository.mediaEntries.value[key]?.let {
            if (timedOut && !forceUpdate) {
                // Only log this event when media expires on its own
                logger.logMediaTimeout(it.appUid, it.packageName, it.instanceId)
            }
            if (it.active == !timedOut && !forceUpdate) {
                if (it.resumption) {
                    if (DEBUG) Log.d(TAG, "timing out resume player $key")
                    dismissMediaData(key, delayMs = 0L, userInitiated = false)
                }
                return
            }
            // Update last active if media was still active.
            if (it.active) {
                it.lastActive = getActiveTimestamp(systemClock)
            }
            it.active = !timedOut
            if (DEBUG) Log.d(TAG, "Updating $key timedOut: $timedOut")
            onMediaDataLoaded(key, key, it)
        }
    }

    /**
     * Called whenever the player has been paused or stopped for a while, or swiped from QQS/Gone.
     * This will hide the player from QQS and Keyguard.
     *
     * @see MediaData.active
     */
    fun setInactive(
        instanceId: InstanceId,
        timedOut: Boolean,
        forceUpdate: Boolean = false,
    ): Boolean {
        val mediaEntries = mediaDataRepository.mediaEntries.value
        val filteredEntries = mediaEntries.filter { (_, data) -> data.instanceId == instanceId }
        return if (filteredEntries.isNotEmpty()) {
            setInactive(filteredEntries.keys.first(), timedOut, forceUpdate)
            true
        } else {
            false
        }
    }

    /** Called when the player's [PlaybackState] has been updated with new actions and/or state */
    internal fun updateState(key: String, state: PlaybackState) {
        mediaDataRepository.mediaEntries.value[key]?.let {
            applicationScope.launch {
                withContext(backgroundDispatcher) {
                    val token = it.token
                    if (token == null) {
                        if (DEBUG) Log.d(TAG, "State updated, but token was null")
                        return@withContext
                    }
                    val actions =
                        createActionsFromState(
                            it.packageName,
                            mediaControllerFactory.create(token),
                            UserHandle(it.userId),
                        )

                    if (DEBUG) Log.d(TAG, "State updated outside of notification")
                    withContext(mainDispatcher) {
                        // Control buttons
                        // If flag is enabled and controller has a PlaybackState,
                        // create actions from session info
                        // otherwise, no need to update semantic actions.
                        mediaDataRepository.mediaEntries.value[key]?.let { recentData ->
                            val data =
                                if (actions != null) {
                                    recentData.copy(
                                        semanticActions = actions,
                                        isPlaying = isPlayingState(state.state),
                                        lastActive = getActiveTimestamp(systemClock),
                                    )
                                } else {
                                    recentData.copy(
                                        isPlaying = isPlayingState(state.state),
                                        lastActive = getActiveTimestamp(systemClock),
                                    )
                                }
                            onMediaDataLoaded(key, key, data)
                        }
                    }
                }
            }
        }
    }

    private fun removeEntry(key: String, logEvent: Boolean = true, userInitiated: Boolean = false) {
        mediaDataRepository.removeMediaEntry(key)?.let {
            if (logEvent) {
                logger.logMediaRemoved(it.appUid, it.packageName, it.instanceId)
            }
        }
        notifyMediaDataRemoved(key, userInitiated)
    }

    /** Dismiss a media entry. Returns false if the key was not found. */
    fun dismissMediaData(key: String, delayMs: Long, userInitiated: Boolean): Boolean {
        val existed = mediaDataRepository.mediaEntries.value[key] != null
        backgroundExecutor.execute {
            mediaDataRepository.mediaEntries.value[key]?.let { mediaData ->
                if (mediaData.isLocalSession()) {
                    mediaData.token?.let {
                        val mediaController = mediaControllerFactory.create(it)
                        mediaController.transportControls.stop()
                    }
                }
            }
        }
        foregroundExecutor.executeDelayed(
            { removeEntry(key, userInitiated = userInitiated) },
            delayMs,
        )
        return existed
    }

    /** Dismiss a media entry. Returns false if the corresponding key was not found. */
    fun dismissMediaData(instanceId: InstanceId, delayMs: Long, userInitiated: Boolean): Boolean {
        val mediaEntries = mediaDataRepository.mediaEntries.value
        val filteredEntries = mediaEntries.filter { (_, data) -> data.instanceId == instanceId }
        return if (filteredEntries.isNotEmpty()) {
            dismissMediaData(filteredEntries.keys.first(), delayMs, userInitiated)
        } else {
            false
        }
    }

    private suspend fun loadMediaDataForResumption(
        userId: Int,
        desc: MediaDescription,
        resumeAction: Runnable,
        token: MediaSession.Token,
        appName: String,
        appIntent: PendingIntent,
        packageName: String,
    ) =
        withContext(backgroundDispatcher) {
            val lastActive = getActiveTimestamp(systemClock)
            val currentEntry = mediaDataRepository.mediaEntries.value[packageName]
            val createdTimestampMillis = currentEntry?.createdTimestampMillis ?: 0L
            val result =
                mediaDataLoader
                    .get()
                    .loadMediaDataForResumption(
                        userId,
                        desc,
                        resumeAction,
                        currentEntry,
                        token,
                        appName,
                        appIntent,
                        packageName,
                    )
            if (result == null || desc.title.isNullOrBlank()) {
                Log.d(TAG, "No MediaData result for resumption")
                mediaDataRepository.removeMediaEntry(packageName)
                return@withContext
            }

            val instanceId = currentEntry?.instanceId ?: logger.getNewInstanceId()
            withContext(mainDispatcher) {
                onMediaDataLoaded(
                    packageName,
                    null,
                    MediaData(
                        userId = userId,
                        initialized = true,
                        app = result.appName,
                        appIcon = null,
                        artist = result.artist,
                        song = result.song,
                        artwork = result.artworkIcon,
                        actions = result.actionIcons,
                        actionsToShowInCompact = result.actionsToShowInCompact,
                        semanticActions = result.semanticActions,
                        packageName = packageName,
                        token = result.token,
                        clickIntent = result.clickIntent,
                        device = result.device,
                        active = false,
                        resumeAction = resumeAction,
                        resumption = true,
                        notificationKey = packageName,
                        hasCheckedForResume = true,
                        lastActive = lastActive,
                        createdTimestampMillis = createdTimestampMillis,
                        instanceId = instanceId,
                        appUid = result.appUid,
                        isExplicit = result.isExplicit,
                        resumeProgress = result.resumeProgress,
                    ),
                )
            }
        }

    private suspend fun loadMediaDataWithLoader(
        key: String,
        sbn: StatusBarNotification,
        oldKey: String?,
        isNewlyActiveEntry: Boolean = false,
        isConvertingToActive: Boolean = false,
    ) =
        withContext(backgroundDispatcher) {
            val lastActive = getActiveTimestamp(systemClock)
            val result = mediaDataLoader.get().loadMediaData(key, sbn, isConvertingToActive)
            if (result == null) {
                Log.d(TAG, "No result from loadMediaData")
                return@withContext
            }

            val mediaController = mediaControllerFactory.create(result.token!!)
            val oldEntry = mediaDataRepository.mediaEntries.value[key]
            val instanceId = oldEntry?.instanceId ?: logger.getNewInstanceId()
            val createdTimestampMillis = oldEntry?.createdTimestampMillis ?: 0L
            val resumeAction: Runnable? = oldEntry?.resumeAction
            val hasCheckedForResume = oldEntry?.hasCheckedForResume == true
            val active = oldEntry?.active ?: true

            val mediaData =
                MediaData(
                    userId = sbn.normalizedUserId,
                    initialized = true,
                    app = result.appName,
                    appIcon = result.appIcon,
                    artist = result.artist,
                    song = result.song,
                    artwork = result.artworkIcon,
                    actions = result.actionIcons,
                    actionsToShowInCompact = result.actionsToShowInCompact,
                    semanticActions = result.semanticActions,
                    packageName = sbn.packageName,
                    token = result.token,
                    clickIntent = result.clickIntent,
                    device = result.device,
                    active = active,
                    resumeAction = resumeAction,
                    playbackLocation = result.playbackLocation,
                    notificationKey = key,
                    hasCheckedForResume = hasCheckedForResume,
                    isPlaying = result.isPlaying,
                    isClearable = !sbn.isOngoing,
                    lastActive = lastActive,
                    createdTimestampMillis = createdTimestampMillis,
                    instanceId = instanceId,
                    appUid = result.appUid,
                    isExplicit = result.isExplicit,
                )

            if (isSameMediaData(context, mediaController, mediaData, oldEntry)) {
                mediaLogger.logDuplicateMediaNotification(key)
                return@withContext
            }

            // We need to log the correct media added.
            if (isNewlyActiveEntry) {
                logSingleVsMultipleMediaAdded(result.appUid, sbn.packageName, instanceId)
                logger.logActiveMediaAdded(
                    result.appUid,
                    sbn.packageName,
                    instanceId,
                    result.playbackLocation,
                )
            } else if (result.playbackLocation != oldEntry?.playbackLocation) {
                logger.logPlaybackLocationChange(
                    result.appUid,
                    sbn.packageName,
                    instanceId,
                    result.playbackLocation,
                )
            }

            withContext(mainDispatcher) { onMediaDataLoaded(key, oldKey, mediaData) }
        }

    private fun logSingleVsMultipleMediaAdded(
        appUid: Int,
        packageName: String,
        instanceId: InstanceId,
    ) {
        if (mediaDataRepository.mediaEntries.value.size == 1) {
            logger.logSingleMediaPlayerInCarousel(appUid, packageName, instanceId)
        } else if (mediaDataRepository.mediaEntries.value.size == 2) {
            // Since this method is only called when there is a new media session added.
            // logging needed once there is more than one media session in carousel.
            logger.logMultipleMediaPlayersInCarousel(appUid, packageName, instanceId)
        }
    }

    /**
     * Generates action button info for this media session based on the PlaybackState
     *
     * @param packageName Package name for the media app
     * @param controller MediaController for the current session
     * @return a Pair consisting of a list of media actions, and a list of ints representing which
     *
     * ```
     *      of those actions should be shown in the compact player
     * ```
     */
    private fun createActionsFromState(
        packageName: String,
        controller: MediaController,
        user: UserHandle,
    ): MediaButton? {
        if (!mediaFlags.areMediaSessionActionsEnabled(packageName, user)) {
            return null
        }
        return createActionsFromState(context, packageName, controller, user.identifier)
    }

    private fun getResumeMediaAction(action: Runnable): MediaAction {
        val iconId = R.drawable.ic_media_play_button
        return MediaAction(
            Icon.createWithResource(context, iconId).setTint(themeText).loadDrawable(context),
            action,
            context.getString(R.string.controls_media_button_play),
            context.getDrawable(R.drawable.ic_media_play_button_container),
        )
    }

    @MainThread
    fun onMediaDataLoaded(key: String, oldKey: String?, data: MediaData) =
        traceSection("MediaDataProcessor#onMediaDataLoaded") {
            Assert.isMainThread()
            if (mediaDataRepository.mediaEntries.value.containsKey(key)) {
                // Otherwise this was removed already
                mediaDataRepository.addMediaEntry(key, data)
                notifyMediaDataLoaded(key, oldKey, data)
            }
        }

    fun onNotificationRemoved(key: String) {
        Assert.isMainThread()
        val removed = mediaDataRepository.removeMediaEntry(key) ?: return
        if (keyguardUpdateMonitor.isUserInLockdown(removed.userId)) {
            logger.logMediaRemoved(removed.appUid, removed.packageName, removed.instanceId)
            // Mark as not userInitiated so that NotificationManagerService does not remove
            notifyMediaDataRemoved(key, userInitiated = false)
        } else if (isAbleToResume(removed)) {
            convertToResumePlayer(key, removed)
        } else {
            notifyMediaDataRemoved(key)
            logger.logMediaRemoved(removed.appUid, removed.packageName, removed.instanceId)
        }
    }

    internal fun onSessionDestroyed(key: String) {
        if (DEBUG) Log.d(TAG, "session destroyed for $key")
        val entry = mediaDataRepository.removeMediaEntry(key) ?: return
        // Clear token since the session is no longer valid
        val updated = entry.copy(token = null)
        handlePossibleRemoval(key, updated)
    }

    private fun isAbleToResume(data: MediaData): Boolean {
        val isEligibleForResume = data.isLocalSession()
        return useMediaResumption && data.resumeAction != null && isEligibleForResume
    }

    /**
     * Convert to resume state if the player is no longer valid and active, then notify listeners
     * that the data was updated. Does not convert to resume state if the player is still valid, or
     * if it was removed before becoming inactive. (Assumes that [removed] was removed from
     * [mediaDataRepository.mediaEntries] state before this function was called)
     */
    private fun handlePossibleRemoval(key: String, removed: MediaData) {
        val hasSession = removed.token != null
        if (hasSession && removed.semanticActions != null) {
            // The app was using session actions, and the session is still valid: keep player
            if (DEBUG) Log.d(TAG, "Notification removed but using session actions $key")
            mediaDataRepository.addMediaEntry(key, removed)
            notifyMediaDataLoaded(key, key, removed)
        } else if (removed.semanticActions == null) {
            // The app was using notification actions, and notif wasn't removed yet: keep player
            if (DEBUG) Log.d(TAG, "Session destroyed but using notification actions $key")
            mediaDataRepository.addMediaEntry(key, removed)
            notifyMediaDataLoaded(key, key, removed)
        } else if (removed.active && !isAbleToResume(removed)) {
            // This player was still active - it didn't last long enough to time out,
            // and its app doesn't normally support resume: remove
            if (DEBUG) Log.d(TAG, "Removing still-active player $key")
            notifyMediaDataRemoved(key)
            logger.logMediaRemoved(removed.appUid, removed.packageName, removed.instanceId)
        } else if (isAbleToResume(removed)) {
            // Convert to resume
            if (DEBUG) {
                Log.d(TAG, "Session ($hasSession) gone for inactive player $key")
            }
            convertToResumePlayer(key, removed)
        } else {
            // Retaining players flag is off and app doesn't support resume: remove player.
            if (DEBUG) Log.d(TAG, "Removing player $key")
            notifyMediaDataRemoved(key)
            logger.logMediaRemoved(removed.appUid, removed.packageName, removed.instanceId)
        }
    }

    /** Set the given [MediaData] as a resume state player and notify listeners */
    private fun convertToResumePlayer(key: String, data: MediaData) {
        if (DEBUG) Log.d(TAG, "Converting $key to resume")
        // Resumption controls must have a title.
        if (data.song.isNullOrBlank()) {
            Log.e(TAG, "Description incomplete")
            notifyMediaDataRemoved(key)
            logger.logMediaRemoved(data.appUid, data.packageName, data.instanceId)
            return
        }
        // Move to resume key (aka package name) if that key doesn't already exist.
        val resumeAction = data.resumeAction?.let { getResumeMediaAction(it) }
        val actions = resumeAction?.let { listOf(resumeAction) } ?: emptyList()
        val launcherIntent =
            context.packageManager.getLaunchIntentForPackage(data.packageName)?.let {
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
            }
        val lastActive =
            if (data.active) {
                getActiveTimestamp(systemClock)
            } else {
                data.lastActive
            }
        val updated =
            data.copy(
                appIcon = null,
                device = null,
                token = null,
                actions = listOf(),
                semanticActions = MediaButton(playOrPause = resumeAction),
                actionsToShowInCompact = listOf(0),
                active = false,
                resumption = true,
                isPlaying = false,
                isClearable = true,
                clickIntent = launcherIntent,
                lastActive = lastActive,
            )
        val pkg = data.packageName
        val migrate = mediaDataRepository.addMediaEntry(pkg, updated) == null
        // Notify listeners of "new" controls when migrating or removed and update when not
        Log.d(TAG, "migrating? $migrate from $key -> $pkg")
        if (migrate) {
            notifyMediaDataLoaded(key = pkg, oldKey = key, info = updated)
        } else {
            // Since packageName is used for the key of the resumption controls, it is
            // possible that another notification has already been reused for the resumption
            // controls of this package. In this case, rather than renaming this player as
            // packageName, just remove it and then send a update to the existing resumption
            // controls.
            notifyMediaDataRemoved(key)
            notifyMediaDataLoaded(key = pkg, oldKey = pkg, info = updated)
        }
        logger.logActiveConvertedToResume(updated.appUid, pkg, updated.instanceId)

        // Limit total number of resume controls
        val resumeEntries =
            mediaDataRepository.mediaEntries.value.filter { (_, data) -> data.resumption }
        val numResume = resumeEntries.size
        if (numResume > ResumeMediaBrowser.MAX_RESUMPTION_CONTROLS) {
            resumeEntries
                .toList()
                .sortedBy { (_, data) -> data.lastActive }
                .subList(0, numResume - ResumeMediaBrowser.MAX_RESUMPTION_CONTROLS)
                .forEach { (key, data) ->
                    Log.d(TAG, "Removing excess control $key")
                    mediaDataRepository.removeMediaEntry(key)
                    notifyMediaDataRemoved(key)
                    logger.logMediaRemoved(data.appUid, data.packageName, data.instanceId)
                }
        }
    }

    fun setMediaResumptionEnabled(isEnabled: Boolean) {
        if (useMediaResumption == isEnabled) {
            return
        }

        useMediaResumption = isEnabled

        if (!useMediaResumption) {
            // Remove any existing resume controls
            val filtered = mediaDataRepository.mediaEntries.value.filter { !it.value.active }
            filtered.forEach {
                mediaDataRepository.removeMediaEntry(it.key)
                notifyMediaDataRemoved(it.key)
                logger.logMediaRemoved(it.value.appUid, it.value.packageName, it.value.instanceId)
            }
        }
    }

    /** Listener to data changes. */
    interface Listener {

        /**
         * Called whenever there's new MediaData Loaded for the consumption in views.
         *
         * oldKey is provided to check whether the view has changed keys, which can happen when a
         * player has gone from resume state (key is package name) to active state (key is
         * notification key) or vice versa.
         *
         * @param immediately indicates should apply the UI changes immediately, otherwise wait
         *   until the next refresh-round before UI becomes visible. True by default to take in
         *   place immediately.
         */
        fun onMediaDataLoaded(
            key: String,
            oldKey: String?,
            data: MediaData,
            immediately: Boolean = true,
        ) {}

        /** Called whenever a previously existing Media notification was removed. */
        fun onMediaDataRemoved(key: String, userInitiated: Boolean) {}

        /** Called whenever the current active media notification changes */
        fun onCurrentActiveMediaChanged(key: String?, data: MediaData?) {}
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.apply {
            println("internalListeners: $internalListeners")
            println("useMediaResumption: $useMediaResumption")
        }
    }
}
