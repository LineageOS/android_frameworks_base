/*
 * Copyright (C) 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package com.android.systemui.shared.clocks

import android.app.ActivityManager
import android.app.UserSwitchObserver
import android.app.customization.clock.ClockDescription
import android.app.customization.clock.ClockManager
import android.app.customization.clock.IClockManagerCallback
import android.content.ComponentName
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.PersistableBundle
import android.os.Trace
import android.os.UserHandle
import android.provider.Settings
import androidx.annotation.OpenForTesting
import com.android.systemui.log.LogcatOnlyMessageBuffer
import com.android.systemui.log.core.LogLevel
import com.android.systemui.log.core.Logger
import com.android.systemui.log.core.MessageBuffer
import com.android.systemui.plugins.PluginLifecycleManager
import com.android.systemui.plugins.PluginListener
import com.android.systemui.plugins.PluginManager
import com.android.systemui.plugins.keyguard.VPointF
import com.android.systemui.plugins.keyguard.VRectF
import com.android.systemui.plugins.keyguard.ui.clocks.ClockAssets
import com.android.systemui.plugins.keyguard.ui.clocks.ClockController
import com.android.systemui.plugins.keyguard.ui.clocks.ClockEventListener
import com.android.systemui.plugins.keyguard.ui.clocks.ClockId
import com.android.systemui.plugins.keyguard.ui.clocks.ClockMessageBuffers
import com.android.systemui.plugins.keyguard.ui.clocks.ClockMetadata
import com.android.systemui.plugins.keyguard.ui.clocks.ClockPickerConfig
import com.android.systemui.plugins.keyguard.ui.clocks.ClockProvider
import com.android.systemui.plugins.keyguard.ui.clocks.ClockProviderEventListener
import com.android.systemui.plugins.keyguard.ui.clocks.ClockProviderPlugin
import com.android.systemui.plugins.keyguard.ui.clocks.ClockSettings
import com.android.systemui.util.ThreadAssert
import java.io.PrintWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val KEY_TIMESTAMP = "appliedTimestamp"
private val KNOWN_PLUGINS: Map<String, List<ClockMetadata>> =
    mapOf(
        "com.android.systemui.clocks.atlas" to listOf(ClockMetadata("DIGITAL_CLOCK_ATLAS")),
        "com.android.systemui.clocks.bignum" to listOf(ClockMetadata("ANALOG_CLOCK_BIGNUM")),
        "com.android.systemui.clocks.calligraphy" to
            listOf(ClockMetadata("DIGITAL_CLOCK_CALLIGRAPHY")),
        "com.android.systemui.clocks.flex" to listOf(ClockMetadata("DIGITAL_CLOCK_FLEX")),
        "com.android.systemui.clocks.growth" to listOf(ClockMetadata("DIGITAL_CLOCK_GROWTH")),
        "com.android.systemui.clocks.handwritten" to
            listOf(ClockMetadata("DIGITAL_CLOCK_HANDWRITTEN")),
        "com.android.systemui.clocks.inflate" to listOf(ClockMetadata("DIGITAL_CLOCK_INFLATE")),
        "com.android.systemui.clocks.metro" to listOf(ClockMetadata("DIGITAL_CLOCK_METRO")),
        "com.android.systemui.clocks.numoverlap" to
            listOf(ClockMetadata("DIGITAL_CLOCK_NUMBEROVERLAP")),
        "com.android.systemui.clocks.weather" to listOf(ClockMetadata("DIGITAL_CLOCK_WEATHER")),
    )
private const val TRACE_CLOCK_CHANGE = "LOCKSCREEN_CLOCK_CHANGE"
private const val TRACE_STYLE_CHANGE = "LOCKSCREEN_CLOCK_STYLE_CHANGE"

private fun <TKey : Any, TVal : Any> ConcurrentHashMap<TKey, TVal>.concurrentGetOrPut(
    key: TKey,
    value: TVal,
    onNew: (TVal) -> Unit,
): TVal {
    val result = this.putIfAbsent(key, value)
    if (result == null) {
        onNew(value)
    }
    return result ?: value
}

/** ClockRegistry aggregates providers and plugins */
open class ClockRegistry(
    val context: Context,
    val pluginManager: PluginManager,
    val scope: CoroutineScope,
    val mainDispatcher: CoroutineDispatcher,
    val bgDispatcher: CoroutineDispatcher,
    val handleAllUsers: Boolean,
    defaultClockProvider: ClockProvider,
    private val fallbackClockId: ClockId = DEFAULT_CLOCK_ID,
    val clockBuffers: ClockMessageBuffers? = null,
    val keepAllLoaded: Boolean,
    subTag: String,
    val assert: ThreadAssert = ThreadAssert(),
) {
    private val TAG = "${ClockRegistry::class.simpleName} ($subTag)"
    private val logger: Logger =
        Logger(clockBuffers?.infraMessageBuffer ?: LogcatOnlyMessageBuffer(LogLevel.DEBUG), TAG)

    interface ClockChangeListener {
        // Called when the active clock changes
        fun onCurrentClockChanged() {}

        // Called when the list of available clocks changes
        fun onAvailableClocksChanged() {}
    }

    private val replacementMap = ConcurrentHashMap<ClockId, ClockId>()
    private val availableClocks = ConcurrentHashMap<ClockId, ClockInfo>()
    private val clockChangeListeners = mutableListOf<ClockChangeListener>()
    private val settingObserver =
        object : ContentObserver(null) {
            override fun onChange(
                selfChange: Boolean,
                uris: Collection<Uri>,
                flags: Int,
                userId: Int,
            ) {
                scope.launch(bgDispatcher) { querySettings() }
            }
        }

    private val clockChangedListener = ClockManager.OnClockChangedListener {
        scope.launch(bgDispatcher) { querySettings() }
        triggerOnCurrentClockChanged()
        triggerOnAvailableClocksChanged()
    }

    private val pluginListener =
        object : PluginListener<ClockProviderPlugin> {
            override val logBuffer: MessageBuffer = logger.buffer

            override fun onPluginAttached(
                manager: PluginLifecycleManager<ClockProviderPlugin>
            ): Boolean {
                if (keepAllLoaded) {
                    // Always load new plugins if requested
                    logger.d({ "Loading clock package: $str1" }) { str1 = manager.packageName }
                    return true
                }

                val knownClocks = KNOWN_PLUGINS[manager.packageName]
                if (knownClocks == null) {
                    logger.w({ "Loading unrecognized clock package: $str1" }) {
                        str1 = manager.packageName
                    }
                    return true
                }

                logger.i({ "Skipping initial load of known clock package: $str1" }) {
                    str1 = manager.packageName
                }

                var isCurrentClock = false
                var isClockListChanged = false
                for (metadata in knownClocks) {
                    val id = metadata.clockId
                    val info =
                        availableClocks.concurrentGetOrPut(id, ClockInfo(metadata, null, manager)) {
                            isClockListChanged = true
                            onConnected(it)
                        }

                    if (manager != info.manager) {
                        logger.e({
                            "Clock Id conflict on attach: " +
                                "$str1 is double registered by $str2 and $str3. " +
                                "Using $str2 since it was attached first."
                        }) {
                            str1 = id
                            str2 = info.manager?.toString() ?: info.provider?.toString()
                            str3 = manager.toString()
                        }
                        continue
                    }

                    isCurrentClock = isCurrentClock || currentClockId == metadata.clockId
                    info.provider = null
                }

                if (isClockListChanged) {
                    triggerOnAvailableClocksChanged()
                }
                verifyLoadedProviders()

                // Load immediately if it's the current clock, otherwise let verifyLoadedProviders
                // load and unload clocks as necessary on the background thread.
                return isCurrentClock
            }

            override fun onPluginLoaded(
                plugin: ClockProviderPlugin,
                pluginContext: Context,
                manager: PluginLifecycleManager<ClockProviderPlugin>,
            ) {
                plugin.initialize(
                    bgDispatcher.asExecutor(),
                    clockBuffers,
                    object : ClockProviderEventListener {
                        override fun onClockAvailabilityChanged() {
                            triggerOnAvailableClocksChanged()
                        }
                    },
                )

                var isClockListChanged = false
                for (clock in plugin.getClocks()) {
                    val id = clock.clockId
                    val info =
                        availableClocks.concurrentGetOrPut(id, ClockInfo(clock, plugin, manager)) {
                            isClockListChanged = true
                            onConnected(it)
                        }

                    if (manager != info.manager) {
                        logger.e({
                            "Clock Id conflict on load: " +
                                "$str1 is double registered by $str2 and $str3. " +
                                "Using $str2 since it was attached first."
                        }) {
                            str1 = id
                            str2 = info.manager?.toString() ?: info.provider?.toString()
                            str3 = manager.toString()
                        }
                        manager.unloadPlugin()
                        continue
                    }

                    clock.replacementTarget?.let { replacementMap[id] = it }
                    info.provider = plugin
                    onLoaded(info)
                }

                if (isClockListChanged) {
                    triggerOnAvailableClocksChanged()
                }
                verifyLoadedProviders()
            }

            override fun onPluginUnloaded(
                plugin: ClockProviderPlugin,
                manager: PluginLifecycleManager<ClockProviderPlugin>,
            ) {
                for (clock in plugin.getClocks()) {
                    val id = clock.clockId
                    val info = availableClocks[id]
                    if (info?.manager != manager) {
                        logger.e({
                            "Clock Id conflict on unload: " +
                                "$str1 is double registered by $str2 and $str3. " +
                                "Using $str2 since it was attached first."
                        }) {
                            str1 = id
                            str2 = info?.manager?.toString() ?: info?.provider?.toString()
                            str3 = manager.toString()
                        }
                        continue
                    }
                    info.provider = null
                    onUnloaded(info)
                }

                verifyLoadedProviders()
            }

            override fun onPluginDetached(manager: PluginLifecycleManager<ClockProviderPlugin>) {
                val removed = mutableListOf<ClockInfo>()
                availableClocks.entries.removeAll {
                    if (it.value.manager != manager) {
                        return@removeAll false
                    }

                    removed.add(it.value)
                    return@removeAll true
                }

                removed.forEach(::onDisconnected)
                if (removed.size > 0) {
                    triggerOnAvailableClocksChanged()
                }
            }
        }

    private val userSwitchObserver =
        object : UserSwitchObserver() {
            var currentListeningUserId = UserHandle.USER_NULL

            override fun onUserSwitchComplete(newUserId: Int) {
                // Shift the ClockManager listener to the new user profile
                val clockManager = ClockManager.getInstance(context)
                if (currentListeningUserId != UserHandle.USER_NULL) {
                    clockManager?.removeOnClockChangedListenerAsUser(
                        clockChangedListener,
                        currentListeningUserId,
                    )
                }
                currentListeningUserId = newUserId
                clockManager?.addOnClockChangedListenerAsUser(
                    clockChangedListener,
                    currentListeningUserId,
                )

                scope.launch(bgDispatcher) { querySettings() }
            }
        }

    // TODO(b/267372164): Migrate to flows
    var settings: ClockSettings? = null
        protected set(value) {
            if (field != value) {
                beginChangeTrace(field?.clockId, value?.clockId)
                field = value
                verifyLoadedProviders()
                triggerOnCurrentClockChanged()
            }
        }

    private var nextTraceCookie = 0
    private var endChangeTrace: (() -> Unit)? = null

    private fun beginChangeTrace(current: ClockId?, next: ClockId?) {
        if (keepAllLoaded) return
        val label = if (current != next) TRACE_CLOCK_CHANGE else TRACE_STYLE_CHANGE
        val cookie = nextTraceCookie++
        var isEnded = false

        Trace.beginAsyncSection(label, cookie)
        endChangeTrace = {
            if (!isEnded) {
                Trace.endAsyncSection(label, cookie)
                isEnded = true
            }
        }
    }

    private fun attachEndChangeTrace(clock: ClockController) {
        if (keepAllLoaded) return
        val onComplete = endChangeTrace?.also { endChangeTrace = null } ?: return
        clock.eventListeners.attach(
            object : ClockEventListener {
                override fun onBoundsChanged(currentBounds: VRectF, isLargeClock: Boolean) {}

                override fun onMaxSizeChanged(maxSize: VPointF, isLargeClock: Boolean) {}

                override fun onChangeComplete() = onComplete()
            }
        )
    }

    var isRegistered: Boolean = false
        private set

    fun refreshSettings() {
        scope.launch(bgDispatcher) {
            availableClocks["DIGITAL_CLOCK_ATLAS"]?.manager?.let { manager ->
                if (!manager.isLoaded) return@let
                manager.unloadPlugin()
                delay(250)
                manager.loadPlugin()
            }

            querySettings()
            triggerOnCurrentClockChanged()
            triggerOnAvailableClocksChanged()
        }
    }

    @OpenForTesting
    open fun querySettings() {
        assert.isNotMainThread()
        val result =
            try {
                val json =
                    if (handleAllUsers) {
                        Settings.Secure.getStringForUser(
                            context.contentResolver,
                            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                            ActivityManager.getCurrentUser(),
                        )
                    } else {
                        Settings.Secure.getString(
                            context.contentResolver,
                            Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                        )
                    }
                json?.let { ClockSettings.fromJson(JSONObject(it)) }
            } catch (ex: Exception) {
                logger.e("Failed to parse clock settings", ex)
                null
            }
        settings = result
    }

    @OpenForTesting
    open fun applySettings(value: ClockSettings?) {
        assert.isNotMainThread()

        try {
            val json =
                value?.let {
                    it.metadata.put(KEY_TIMESTAMP, System.currentTimeMillis())
                    ClockSettings.toJson(it)
                } ?: ""

            if (handleAllUsers) {
                Settings.Secure.putStringForUser(
                    context.contentResolver,
                    Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                    json.toString(),
                    ActivityManager.getCurrentUser(),
                )
            } else {
                Settings.Secure.putString(
                    context.contentResolver,
                    Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE,
                    json.toString(),
                )
            }
        } catch (ex: Exception) {
            logger.e("Failed to set clock settings", ex)
        }
        settings = value
    }

    private var isClockChanged = AtomicBoolean(false)

    private fun triggerOnCurrentClockChanged() {
        val shouldSchedule = isClockChanged.compareAndSet(false, true)
        if (!shouldSchedule) {
            return
        }

        scope.launch(mainDispatcher) {
            assert.isMainThread()
            isClockChanged.set(false)
            clockChangeListeners.forEach { it.onCurrentClockChanged() }
        }
    }

    private var isClockListChanged = AtomicBoolean(false)

    private fun triggerOnAvailableClocksChanged() {
        val shouldSchedule = isClockListChanged.compareAndSet(false, true)
        if (!shouldSchedule) {
            return
        }

        scope.launch(mainDispatcher) {
            assert.isMainThread()
            isClockListChanged.set(false)
            clockChangeListeners.forEach { it.onAvailableClocksChanged() }
        }
    }

    suspend fun mutateSetting(mutator: (ClockSettings) -> ClockSettings) {
        withContext(bgDispatcher) {
            applySettings(mutator(settings ?: ClockSettings()))

            // Update ClockManager if the clock is not DIGITAL_CLOCK_ATLAS
            val clockManager: ClockManager? = ClockManager.getInstance(context)
            val currentClockId = settings?.clockId ?: DEFAULT_CLOCK_ID
            if (clockManager != null && currentClockId != "DIGITAL_CLOCK_ATLAS") {
                val componentName =
                    availableClocks[currentClockId]?.manager?.componentName
                        ?: ComponentName("UNKNOWN_CLOCK_PACKAGE_NAME", "UNKNOWN_CLOCK_CLASS_NAME")
                val clockDescription =
                    ClockDescription(
                        /* componentName= */ componentName,
                        /* id= */ currentClockId,
                        /* title= */ null,
                        /* description= */ null,
                        /* seedColor= */ null,
                        /* assetNames= */ null,
                        PersistableBundle(),
                    )
                clockManager.setClock(
                    clockDescription,
                    null,
                    object : IClockManagerCallback.Stub() {
                        override fun onClockChanged() {
                            logger.i("setClock with id $currentClockId completed")
                        }
                    },
                )
            }
        }
    }

    var currentClockId: ClockId
        get() = settings?.clockId ?: fallbackClockId
        set(value) {
            scope.launch(bgDispatcher) { mutateSetting { it.copy(clockId = value) } }
        }

    var seedColor: Int?
        get() = settings?.seedColor
        set(value) {
            scope.launch(bgDispatcher) { mutateSetting { it.copy(seedColor = value) } }
        }

    // Returns currentClockId if clock is connected, otherwise DEFAULT_CLOCK_ID. Since this
    // is dependent on which clocks are connected, it may change when a clock is installed or
    // removed from the device (unlike currentClockId).
    // TODO: Merge w/ CurrentClockId when we convert to a flow. We shouldn't need both behaviors.
    val activeClockId: String
        get() {
            val id = currentClockId
            if (!availableClocks.containsKey(id)) {
                return DEFAULT_CLOCK_ID
            }
            return replacementMap[id] ?: id
        }

    init {
        // Initialize & register default clock designs
        defaultClockProvider.initialize(
            bgDispatcher.asExecutor(),
            clockBuffers,
            object : ClockProviderEventListener {
                override fun onClockAvailabilityChanged() {
                    triggerOnAvailableClocksChanged()
                }
            },
        )
        for (clock in defaultClockProvider.getClocks()) {
            availableClocks[clock.clockId] = ClockInfo(clock, defaultClockProvider, null)
            clock.replacementTarget?.let { replacementMap[clock.clockId] = it }
        }

        // Something has gone terribly wrong if the default clock isn't present
        if (!availableClocks.containsKey(DEFAULT_CLOCK_ID)) {
            throw IllegalArgumentException(
                "$defaultClockProvider did not register clock at $DEFAULT_CLOCK_ID"
            )
        }
    }

    fun registerListeners() {
        if (isRegistered) {
            return
        }

        isRegistered = true

        pluginManager.addPluginListener(
            pluginListener,
            ClockProviderPlugin::class.java,
            /*allowMultiple=*/ true,
        )

        ClockManager.getInstance(context)?.addOnClockChangedListener(clockChangedListener)

        scope.launch(bgDispatcher) { querySettings() }
        if (handleAllUsers) {
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE),
                /*notifyForDescendants=*/ false,
                settingObserver,
                UserHandle.USER_ALL,
            )

            ActivityManager.getService().registerUserSwitchObserver(userSwitchObserver, TAG)
        } else {
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.LOCK_SCREEN_CUSTOM_CLOCK_FACE),
                /*notifyForDescendants=*/ false,
                settingObserver,
            )
        }
    }

    fun unregisterListeners() {
        if (!isRegistered) {
            return
        }

        isRegistered = false

        pluginManager.removePluginListener(pluginListener)
        ClockManager.getInstance(context)?.removeOnClockChangedListener(clockChangedListener)
        context.contentResolver.unregisterContentObserver(settingObserver)
        if (handleAllUsers) {
            ActivityManager.getService().unregisterUserSwitchObserver(userSwitchObserver)
        }
    }

    private var isQueued = AtomicBoolean(false)

    fun verifyLoadedProviders() {
        val shouldSchedule = isQueued.compareAndSet(false, true)
        if (!shouldSchedule) {
            logger.v("verifyLoadedProviders: shouldSchedule=false")
            return
        }

        scope.launch(bgDispatcher) {
            // TODO(b/267372164): Use better threading approach when converting to flows
            synchronized(availableClocks) {
                isQueued.set(false)
                if (keepAllLoaded) {
                    logger.i("verifyLoadedProviders: keepAllLoaded=true")
                    // Enforce that all plugins are loaded if requested
                    for ((_, info) in availableClocks) {
                        info.manager?.loadPlugin()
                    }
                    return@launch
                }

                val currentClock = availableClocks[currentClockId]
                if (currentClock == null) {
                    logger.i("verifyLoadedProviders: currentClock=null")
                    // Current Clock missing, load no plugins and use default
                    for ((_, info) in availableClocks) {
                        info.manager?.unloadPlugin()
                    }
                    return@launch
                }

                logger.i("verifyLoadedProviders: load currentClock")
                val currentManager = currentClock.manager
                currentManager?.loadPlugin()

                for ((_, info) in availableClocks) {
                    val manager = info.manager
                    if (manager != null && currentManager != manager) {
                        manager.unloadPlugin()
                    }
                }
            }
        }
    }

    private fun onConnected(info: ClockInfo) {
        val isCurrent = currentClockId == info.metadata.clockId
        logger.log(
            if (isCurrent) LogLevel.INFO else LogLevel.DEBUG,
            { "Connected $str1 @$str2" + if (bool1) " (Current Clock)" else "" },
        ) {
            str1 = info.metadata.clockId
            str2 = info.manager.toString()
            bool1 = isCurrent
        }
    }

    private fun onLoaded(info: ClockInfo) {
        val isCurrent = currentClockId == info.metadata.clockId
        logger.log(
            if (isCurrent) LogLevel.INFO else LogLevel.DEBUG,
            { "Loaded $str1 @$str2" + if (bool1) " (Current Clock)" else "" },
        ) {
            str1 = info.metadata.clockId
            str2 = info.manager.toString()
            bool1 = isCurrent
        }

        if (isCurrent) {
            triggerOnCurrentClockChanged()
        }
    }

    private fun onUnloaded(info: ClockInfo) {
        val isCurrent = currentClockId == info.metadata.clockId
        logger.log(
            if (isCurrent) LogLevel.WARNING else LogLevel.DEBUG,
            { "Unloaded $str1 @$str2" + if (bool1) " (Current Clock)" else "" },
        ) {
            str1 = info.metadata.clockId
            str2 = info.manager.toString()
            bool1 = isCurrent
        }

        if (isCurrent) {
            triggerOnCurrentClockChanged()
        }
    }

    private fun onDisconnected(info: ClockInfo) {
        val isCurrent = currentClockId == info.metadata.clockId
        logger.log(
            if (isCurrent) LogLevel.INFO else LogLevel.DEBUG,
            { "Disconnected $str1 @$str2" + if (bool1) " (Current Clock)" else "" },
        ) {
            str1 = info.metadata.clockId
            str2 = info.manager.toString()
            bool1 = isCurrent
        }
    }

    fun getClocks(includeDeprecated: Boolean = false): List<ClockMetadata> {
        return when {
            includeDeprecated -> availableClocks.map { (_, clock) -> clock.metadata }
            else -> availableClocks.map { (_, clock) -> clock.metadata }.filter { !it.isDeprecated }
        }
    }

    fun getClockPickerConfig(clockId: ClockId): ClockPickerConfig? {
        val clockSettings =
            settings?.let { if (clockId == it.clockId) it else null } ?: ClockSettings(clockId)
        return availableClocks[clockId]?.provider?.getClockPickerConfig(clockSettings)
    }

    fun createExampleClock(
        ctx: Context,
        clockId: ClockId,
        assets: ClockAssets? = null,
    ): ClockController? {
        return createClock(ctx, clockId, assets)
    }

    suspend fun createPreviewClockAsync(
        ctx: Context,
        settings: ClockSettings,
        assets: ClockAssets? = null,
    ): Deferred<ClockController> {
        return withContext(bgDispatcher) {
            async {
                synchronized(availableClocks) {
                    availableClocks[settings.clockId]?.manager?.loadPlugin()
                    val result = createClock(ctx, settings, assets)
                    verifyLoadedProviders()

                    if (result != null) {
                        return@async result
                    }

                    logger.e({ "Failed to create preview clock: '$str1'; using default" }) {
                        str1 = settings.clockId
                    }
                    return@async createDefaultClock(ctx)
                }
            }
        }
    }

    /**
     * Adds [listener] to receive future clock changes.
     *
     * Calling from main thread to make sure the access is thread safe.
     */
    fun registerClockChangeListener(listener: ClockChangeListener) {
        assert.isMainThread()
        clockChangeListeners.add(listener)
    }

    /**
     * Removes [listener] from future clock changes.
     *
     * Calling from main thread to make sure the access is thread safe.
     */
    fun unregisterClockChangeListener(listener: ClockChangeListener) {
        assert.isMainThread()
        clockChangeListeners.remove(listener)
    }

    private fun createDefaultClock(
        ctx: Context,
        func: ClockController.() -> Unit = {},
    ): ClockController {
        val clock = createClock(ctx, DEFAULT_CLOCK_ID)!!
        func(clock)
        return clock
    }

    fun createCurrentClock(ctx: Context): ClockController {
        val clockId = currentClockId
        if (clockId.isEmpty()) {
            return createDefaultClock(ctx) { attachEndChangeTrace(this) }
        }

        val clock = createClock(ctx, clockId)
        if (clock != null) {
            logger.i({ "Rendering clock $str1" }) { str1 = clockId }
            attachEndChangeTrace(clock)
            return clock
        }

        if (availableClocks.containsKey(clockId)) {
            logger.w({ "Clock $str1 not loaded; using default" }) { str1 = clockId }
            return createDefaultClock(ctx) { verifyLoadedProviders() }
        }

        logger.e({ "Clock $str1 not found; using default" }) { str1 = clockId }
        return createDefaultClock(ctx) { attachEndChangeTrace(this) }
    }

    private fun createClock(
        ctx: Context,
        targetClockId: ClockId,
        assets: ClockAssets? = null,
    ): ClockController? {
        var settings = this.settings ?: ClockSettings()
        if (targetClockId != settings.clockId) {
            settings = settings.copy(clockId = targetClockId)
        }
        return createClock(ctx, settings, assets)
    }

    private fun createClock(
        ctx: Context,
        settings: ClockSettings,
        assets: ClockAssets? = null,
    ): ClockController? {
        if (handleAllUsers && settings.clockId == "DIGITAL_CLOCK_ATLAS" && assets == null) {
            val currentUserId = ActivityManager.getCurrentUser()
            val currentUserHandle = UserHandle.of(currentUserId)
            val userContext = ctx.createContextAsUser(currentUserHandle, 0 /* flags */)

            return availableClocks[settings.clockId]
                ?.provider
                ?.createClock(userContext, settings, assets)
        }
        return availableClocks[settings.clockId]?.provider?.createClock(ctx, settings, assets)
    }

    fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("ClockRegistry:")
        pw.println("  settings = $settings")
        for ((id, info) in availableClocks) {
            pw.println("  availableClocks[$id] = $info")
        }
    }

    private data class ClockInfo(
        val metadata: ClockMetadata,
        var provider: ClockProvider?,
        val manager: PluginLifecycleManager<ClockProviderPlugin>?,
    )
}
