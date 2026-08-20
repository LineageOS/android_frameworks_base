/*
 * Copyright (C) 2022 The Android Open Source Project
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
 * limitations under the License
 */
package com.android.systemui.shared.clocks

import android.app.customization.clock.ClockManager
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.graphics.drawable.Drawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.android.systemui.plugins.PluginLifecycleManager
import com.android.systemui.plugins.PluginListener
import com.android.systemui.plugins.PluginManager
import com.android.systemui.plugins.keyguard.ui.clocks.ClockAssets
import com.android.systemui.plugins.keyguard.ui.clocks.ClockAxisStyle
import com.android.systemui.plugins.keyguard.ui.clocks.ClockController
import com.android.systemui.plugins.keyguard.ui.clocks.ClockEventListeners
import com.android.systemui.plugins.keyguard.ui.clocks.ClockId
import com.android.systemui.plugins.keyguard.ui.clocks.ClockMessageBuffers
import com.android.systemui.plugins.keyguard.ui.clocks.ClockMetadata
import com.android.systemui.plugins.keyguard.ui.clocks.ClockPickerConfig
import com.android.systemui.plugins.keyguard.ui.clocks.ClockProviderEventListener
import com.android.systemui.plugins.keyguard.ui.clocks.ClockProviderPlugin
import com.android.systemui.plugins.keyguard.ui.clocks.ClockSettings
import com.android.systemui.util.ThreadAssert
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnit
import org.mockito.junit.MockitoRule
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.argThat
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class ClockRegistryTest : SysuiTestCase() {

    @JvmField @Rule val mockitoRule: MockitoRule = MockitoJUnit.rule()
    private lateinit var scheduler: TestCoroutineScheduler
    private lateinit var dispatcher: CoroutineDispatcher
    private lateinit var scope: TestScope

    @Mock private lateinit var mockContext: Context
    @Mock private lateinit var mockPluginManager: PluginManager
    @Mock private lateinit var mockClock: ClockController
    @Mock private lateinit var mockDefaultClock: ClockController
    @Mock private lateinit var mockThumbnail: Drawable
    @Mock private lateinit var mockContentResolver: ContentResolver
    @Mock private lateinit var mockThreadAssert: ThreadAssert
    @Mock private lateinit var mockClockManager: ClockManager
    private lateinit var fakeDefaultProvider: FakeClockPlugin
    private lateinit var pluginListener: PluginListener<ClockProviderPlugin>
    private lateinit var registry: ClockRegistry
    private lateinit var pickerConfig: ClockPickerConfig

    companion object {
        private fun failFactory(clockId: ClockId): ClockController {
            fail("Unexpected call to createClock: $clockId")
            return null!!
        }

        private fun failPickerConfig(settings: ClockSettings): ClockPickerConfig {
            fail("Unexpected call to getClockPickerConfig: ${settings.clockId}")
            return null!!
        }
    }

    private class FakeLifecycle(
        override val componentName: ComponentName,
        private val testPlugin: ClockProviderPlugin? = null,
    ) : PluginLifecycleManager<ClockProviderPlugin> {
        var onLoad: (() -> Unit)? = null
        var onUnload: (() -> Unit)? = null

        constructor(
            tag: String,
            testPlugin: ClockProviderPlugin? = null,
        ) : this(ComponentName("Package[$tag]", "Class[$tag]"), testPlugin)

        override var isLoaded: Boolean = true
            private set

        override val plugin: ClockProviderPlugin?
            get() = if (isLoaded) testPlugin else null

        override val packageName: String
            get() = componentName.packageName

        override fun toString() = "Manager[${componentName.className}]"

        override fun loadPlugin() {
            if (!isLoaded) {
                isLoaded = true
                onLoad?.invoke()
            }
        }

        override fun unloadPlugin() {
            if (isLoaded) {
                isLoaded = false
                onUnload?.invoke()
            }
        }
    }

    private class FakeClockPlugin : ClockProviderPlugin {
        private val metadata = mutableListOf<ClockMetadata>()
        private val createCallbacks = mutableMapOf<ClockId, (ClockId) -> ClockController>()
        private val pickerConfigs = mutableMapOf<ClockId, (ClockSettings) -> ClockPickerConfig>()
        var eventListener: ClockProviderEventListener? = null

        override fun getClocks() = metadata

        override fun createClock(
            ctx: Context,
            settings: ClockSettings,
            assets: ClockAssets?,
        ): ClockController {
            val clockId = settings.clockId ?: throw IllegalArgumentException("No clockId specified")
            return createCallbacks[clockId]?.invoke(clockId)
                ?: throw NotImplementedError("No callback for '$clockId'")
        }

        override fun getClockPickerConfig(settings: ClockSettings): ClockPickerConfig {
            return pickerConfigs[settings.clockId]?.invoke(settings)
                ?: throw NotImplementedError("No picker config for '${settings.clockId}'")
        }

        override fun initialize(
            bgExecutor: Executor,
            buffers: ClockMessageBuffers?,
            eventListener: ClockProviderEventListener,
        ) {
            this.eventListener = eventListener
        }

        fun addClock(
            id: ClockId,
            create: (ClockId) -> ClockController = ::failFactory,
            getPickerConfig: (ClockSettings) -> ClockPickerConfig = ::failPickerConfig,
        ): FakeClockPlugin {
            return addClock(ClockMetadata(id), create, getPickerConfig)
        }

        fun addClock(
            metadata: ClockMetadata,
            create: (ClockId) -> ClockController = ::failFactory,
            getPickerConfig: (ClockSettings) -> ClockPickerConfig = ::failPickerConfig,
        ): FakeClockPlugin {
            this.metadata.add(metadata)
            createCallbacks[metadata.clockId] = create
            pickerConfigs[metadata.clockId] = getPickerConfig
            return this
        }
    }

    @Before
    fun setUp() {
        scheduler = TestCoroutineScheduler()
        dispatcher = StandardTestDispatcher(scheduler)
        scope = TestScope(dispatcher)
        pickerConfig = ClockPickerConfig("CLOCK_ID", "NAME", "DESC", mockThumbnail)

        fakeDefaultProvider =
            FakeClockPlugin().addClock(DEFAULT_CLOCK_ID, { mockDefaultClock }, { pickerConfig })
        whenever(mockContext.contentResolver).thenReturn(mockContentResolver)
        whenever(mockContext.getSystemService(ClockManager::class.java))
            .thenReturn(mockClockManager)
        whenever(mockClock.eventListeners).thenReturn(ClockEventListeners())

        val captor = argumentCaptor<PluginListener<ClockProviderPlugin>>()
        registry =
            object :
                ClockRegistry(
                    mockContext,
                    mockPluginManager,
                    scope = scope.backgroundScope,
                    mainDispatcher = dispatcher,
                    bgDispatcher = dispatcher,
                    handleAllUsers = true,
                    defaultClockProvider = fakeDefaultProvider,
                    keepAllLoaded = false,
                    subTag = "Test",
                    assert = mockThreadAssert,
                ) {
                override fun querySettings() {}

                override fun applySettings(value: ClockSettings?) {
                    settings = value
                }
            }
        registry.registerListeners()

        verify(mockPluginManager)
            .addPluginListener(captor.capture(), eq(ClockProviderPlugin::class.java), eq(true))
        pluginListener = captor.firstValue
    }

    @Test
    fun pluginRegistration_CorrectState() {
        val plugin1 = FakeClockPlugin().addClock("clock_1").addClock("clock_2")
        val lifecycle1 = FakeLifecycle("1", plugin1)

        val plugin2 =
            FakeClockPlugin()
                .addClock(ClockMetadata("clock_3", isDeprecated = false))
                .addClock(ClockMetadata("clock_4", isDeprecated = true))
        val lifecycle2 = FakeLifecycle("2", plugin2)

        pluginListener.onPluginLoaded(plugin1, mockContext, lifecycle1)
        pluginListener.onPluginLoaded(plugin2, mockContext, lifecycle2)
        assertEquals(
            setOf(
                ClockMetadata(DEFAULT_CLOCK_ID),
                ClockMetadata("clock_1"),
                ClockMetadata("clock_2"),
                ClockMetadata("clock_3"),
            ),
            registry.getClocks().toSet(),
        )

        assertEquals(
            setOf(
                ClockMetadata(DEFAULT_CLOCK_ID),
                ClockMetadata("clock_1"),
                ClockMetadata("clock_2"),
                ClockMetadata("clock_3"),
                ClockMetadata("clock_4", isDeprecated = true),
            ),
            registry.getClocks(includeDeprecated = true).toSet(),
        )
    }

    @Test
    fun noPlugins_createDefaultClock() {
        val clock = registry.createCurrentClock(mockContext)
        assertEquals(mockDefaultClock, clock)
    }

    @Test
    fun clockIdConflict_ErrorWithoutCrash_unloadDuplicate() {
        val plugin1 =
            FakeClockPlugin()
                .addClock("clock_1", { mockClock }, { pickerConfig })
                .addClock("clock_2", { mockClock }, { pickerConfig })
        val lifecycle1 = spy(FakeLifecycle("1", plugin1))

        val plugin2 = FakeClockPlugin().addClock("clock_1").addClock("clock_2")
        val lifecycle2 = spy(FakeLifecycle("2", plugin2))

        pluginListener.onPluginLoaded(plugin1, mockContext, lifecycle1)
        pluginListener.onPluginLoaded(plugin2, mockContext, lifecycle2)
        val list = registry.getClocks()
        assertEquals(
            setOf(
                ClockMetadata(DEFAULT_CLOCK_ID),
                ClockMetadata("clock_1"),
                ClockMetadata("clock_2"),
            ),
            list.toSet(),
        )

        assertEquals(mockClock, registry.createExampleClock(mockContext, "clock_1"))
        assertEquals(mockClock, registry.createExampleClock(mockContext, "clock_2"))
        assertEquals(pickerConfig, registry.getClockPickerConfig("clock_1"))
        assertEquals(pickerConfig, registry.getClockPickerConfig("clock_2"))
        verify(lifecycle1, never()).unloadPlugin()
        verify(lifecycle2, times(2)).unloadPlugin()
    }

    @Test
    fun createCurrentClock_pluginConnected() {
        val plugin1 = FakeClockPlugin().addClock("clock_1").addClock("clock_2")
        val lifecycle1 = spy(FakeLifecycle("1", plugin1))

        val plugin2 = FakeClockPlugin().addClock("clock_3", { mockClock }).addClock("clock_4")
        val lifecycle2 = spy(FakeLifecycle("2", plugin2))

        registry.applySettings(ClockSettings("clock_3", null))
        pluginListener.onPluginLoaded(plugin1, mockContext, lifecycle1)
        pluginListener.onPluginLoaded(plugin2, mockContext, lifecycle2)

        val clock = registry.createCurrentClock(mockContext)
        assertEquals(mockClock, clock)
    }

    @Test
    fun activeClockId_changeAfterPluginConnected() {
        val plugin1 = FakeClockPlugin().addClock("clock_1").addClock("clock_2")
        val lifecycle1 = spy(FakeLifecycle("1", plugin1))

        val plugin2 = FakeClockPlugin().addClock("clock_3", { mockClock }).addClock("clock_4")
        val lifecycle2 = spy(FakeLifecycle("2", plugin2))

        registry.applySettings(ClockSettings("clock_3", null))

        pluginListener.onPluginLoaded(plugin1, mockContext, lifecycle1)
        assertEquals(DEFAULT_CLOCK_ID, registry.activeClockId)

        pluginListener.onPluginLoaded(plugin2, mockContext, lifecycle2)
        assertEquals("clock_3", registry.activeClockId)
    }

    @Test
    fun createDefaultClock_pluginDisconnected() {
        val plugin1 = FakeClockPlugin().addClock("clock_1").addClock("clock_2")
        val lifecycle1 = spy(FakeLifecycle("1", plugin1))

        val plugin2 = FakeClockPlugin().addClock("clock_3").addClock("clock_4")
        val lifecycle2 = spy(FakeLifecycle("2", plugin2))

        registry.applySettings(ClockSettings("clock_3", null))
        pluginListener.onPluginLoaded(plugin1, mockContext, lifecycle1)
        pluginListener.onPluginLoaded(plugin2, mockContext, lifecycle2)
        pluginListener.onPluginUnloaded(plugin2, lifecycle2)

        val clock = registry.createCurrentClock(mockContext)
        assertEquals(mockDefaultClock, clock)
    }

    @Test
    fun pluginRemoved_clockAndListChanged() {
        val plugin1 = FakeClockPlugin().addClock("clock_1").addClock("clock_2")
        val lifecycle1 = spy(FakeLifecycle("1", plugin1))

        val plugin2 = FakeClockPlugin().addClock("clock_3", { mockClock }).addClock("clock_4")
        val lifecycle2 = spy(FakeLifecycle("2", plugin2))

        var changeCallCount = 0
        var listChangeCallCount = 0
        registry.registerClockChangeListener(
            object : ClockRegistry.ClockChangeListener {
                override fun onCurrentClockChanged() {
                    changeCallCount++
                }

                override fun onAvailableClocksChanged() {
                    listChangeCallCount++
                }
            }
        )

        registry.applySettings(ClockSettings("clock_3", null))
        scheduler.runCurrent()
        assertEquals(1, changeCallCount)
        assertEquals(0, listChangeCallCount)

        pluginListener.onPluginLoaded(plugin1, mockContext, lifecycle1)
        scheduler.runCurrent()
        assertEquals(1, changeCallCount)
        assertEquals(1, listChangeCallCount)

        pluginListener.onPluginLoaded(plugin2, mockContext, lifecycle2)
        scheduler.runCurrent()
        assertEquals(2, changeCallCount)
        assertEquals(2, listChangeCallCount)

        pluginListener.onPluginUnloaded(plugin1, lifecycle1)
        scheduler.runCurrent()
        assertEquals(2, changeCallCount)
        assertEquals(2, listChangeCallCount)

        pluginListener.onPluginUnloaded(plugin2, lifecycle2)
        scheduler.runCurrent()
        assertEquals(3, changeCallCount)
        assertEquals(2, listChangeCallCount)

        pluginListener.onPluginDetached(lifecycle1)
        scheduler.runCurrent()
        assertEquals(3, changeCallCount)
        assertEquals(3, listChangeCallCount)

        pluginListener.onPluginDetached(lifecycle2)
        scheduler.runCurrent()
        assertEquals(3, changeCallCount)
        assertEquals(4, listChangeCallCount)
    }

    @Test
    fun unknownPluginAttached_clockAndListUnchanged_loadRequested() {
        val lifecycle = FakeLifecycle(ComponentName("some.other.package", "SomeClass"))
        var changeCallCount = 0
        var listChangeCallCount = 0
        registry.registerClockChangeListener(
            object : ClockRegistry.ClockChangeListener {
                override fun onCurrentClockChanged() {
                    changeCallCount++
                }

                override fun onAvailableClocksChanged() {
                    listChangeCallCount++
                }
            }
        )

        assertEquals(true, pluginListener.onPluginAttached(lifecycle))
        scheduler.runCurrent()
        assertEquals(0, changeCallCount)
        assertEquals(0, listChangeCallCount)
    }

    @Test
    fun knownPluginAttached_clockAndListChanged_loadedCurrent() {
        val metroLifecycle =
            FakeLifecycle(ComponentName("com.android.systemui.clocks.metro", "Metro"))
        val bignumLifecycle =
            FakeLifecycle(ComponentName("com.android.systemui.clocks.bignum", "BigNum"))
        val calligraphyLifecycle =
            FakeLifecycle(ComponentName("com.android.systemui.clocks.calligraphy", "Calligraphy"))

        var changeCallCount = 0
        var listChangeCallCount = 0
        registry.registerClockChangeListener(
            object : ClockRegistry.ClockChangeListener {
                override fun onCurrentClockChanged() {
                    changeCallCount++
                }

                override fun onAvailableClocksChanged() {
                    listChangeCallCount++
                }
            }
        )

        registry.applySettings(ClockSettings("DIGITAL_CLOCK_CALLIGRAPHY", null))
        scheduler.runCurrent()
        assertEquals(1, changeCallCount)
        assertEquals(0, listChangeCallCount)

        assertEquals(false, pluginListener.onPluginAttached(metroLifecycle))
        scheduler.runCurrent()
        assertEquals(1, changeCallCount)
        assertEquals(1, listChangeCallCount)

        assertEquals(false, pluginListener.onPluginAttached(bignumLifecycle))
        scheduler.runCurrent()
        assertEquals(1, changeCallCount)
        assertEquals(2, listChangeCallCount)

        // This returns true, but doesn't trigger onCurrentClockChanged yet
        assertEquals(true, pluginListener.onPluginAttached(calligraphyLifecycle))
        scheduler.runCurrent()
        assertEquals(1, changeCallCount)
        assertEquals(3, listChangeCallCount)
    }

    @Test
    fun pluginAddRemove_concurrentModification() {
        val plugin1 = FakeClockPlugin().addClock("clock_1")
        val lifecycle1 = FakeLifecycle("1", plugin1)
        val plugin2 = FakeClockPlugin().addClock("clock_2")
        val lifecycle2 = FakeLifecycle("2", plugin2)
        val plugin3 = FakeClockPlugin().addClock("clock_3")
        val lifecycle3 = FakeLifecycle("3", plugin3)
        val plugin4 = FakeClockPlugin().addClock("clock_4")
        val lifecycle4 = FakeLifecycle("4", plugin4)

        // Set the current clock to the final clock to load
        registry.applySettings(ClockSettings("clock_4", null))
        scheduler.runCurrent()

        // When ClockRegistry attempts to unload a plugin, we at that point decide to load and
        // unload other plugins. This causes ClockRegistry to modify the list of available clock
        // plugins while it is being iterated over. In production this happens as a result of a
        // thread race, instead of synchronously like it does here.
        lifecycle2.onUnload = {
            pluginListener.onPluginDetached(lifecycle1)
            pluginListener.onPluginLoaded(plugin4, mockContext, lifecycle4)
        }

        // Load initial plugins
        pluginListener.onPluginLoaded(plugin1, mockContext, lifecycle1)
        pluginListener.onPluginLoaded(plugin2, mockContext, lifecycle2)
        pluginListener.onPluginLoaded(plugin3, mockContext, lifecycle3)

        // Repeatedly verify the loaded providers to get final state
        registry.verifyLoadedProviders()
        scheduler.runCurrent()
        registry.verifyLoadedProviders()
        scheduler.runCurrent()

        // Verify all plugins were correctly loaded into the registry
        assertEquals(
            setOf(
                ClockMetadata("DEFAULT"),
                ClockMetadata("clock_2"),
                ClockMetadata("clock_3"),
                ClockMetadata("clock_4"),
            ),
            registry.getClocks().toSet(),
        )
    }

    @Test
    fun jsonDeserialization() {
        val expected = ClockSettings("ID").apply { metadata.put("appliedTimestamp", 50) }
        val json = JSONObject("""{"clockId":"ID", "metadata": { "appliedTimestamp":50 } }""")
        val actual = ClockSettings.fromJson(json)
        assertEquals(expected, actual)
    }

    @Test
    fun jsonDeserialization_noTimestamp() {
        val expected = ClockSettings("ID")
        val actual = ClockSettings.fromJson(JSONObject("""{"clockId":"ID"}"""))
        assertEquals(expected, actual)
    }

    @Test
    fun jsonDeserialization_nullTimestamp() {
        val expected = ClockSettings("ID")
        val actual = ClockSettings.fromJson(JSONObject("""{"clockId":"ID", "metadata":null}"""))
        assertEquals(expected, actual)
    }

    @Test
    fun jsonDeserialization_noId_deserializedEmpty() {
        val expected = ClockSettings().apply { metadata.put("appliedTimestamp", 50) }
        val actual = ClockSettings.fromJson(JSONObject("""{"metadata":{"appliedTimestamp":50}}"""))
        assertEquals(expected, actual)
    }

    @Test
    fun jsonDeserialization_fontAxes() {
        val expected = ClockSettings(axes = ClockAxisStyle("KEY", 10f))
        val json = JSONObject("""{"axes":[{"key":"KEY","value":10}]}""")
        val actual = ClockSettings.fromJson(json)
        assertEquals(expected, actual)
    }

    @Test
    fun jsonSerialization() {
        val expected =
            JSONObject().apply {
                put("clockId", "ID")
                put("metadata", JSONObject().apply { put("appliedTimestamp", 50) })
                put("axes", JSONArray())
            }
        val settings = ClockSettings("ID", null).apply { metadata.put("appliedTimestamp", 50) }
        val actual = ClockSettings.toJson(settings)
        assertEquals(expected.toString(), actual.toString())
    }

    @Test
    fun jsonSerialization_noTimestamp() {
        val expected =
            JSONObject().apply {
                put("clockId", "ID")
                put("metadata", JSONObject())
                put("axes", JSONArray())
            }
        val actual = ClockSettings.toJson(ClockSettings("ID", null))
        assertEquals(expected.toString(), actual.toString())
    }

    @Test
    fun jsonSerialization_axisSettings() {
        val settings = ClockSettings(axes = ClockAxisStyle("KEY", 10f))
        val actual = ClockSettings.toJson(settings)
        val expected = JSONObject("""{"metadata":{},"axes":[{"key":"KEY","value":10}]}""")
        assertEquals(expected.toString(), actual.toString())
    }

    @Test
    fun pluginCallback_triggersOnAvailableClocksChanged() {
        val plugin = FakeClockPlugin().addClock("clock_1")
        val lifecycle = FakeLifecycle("1", plugin)

        var listChangeCallCount = 0
        registry.registerClockChangeListener(
            object : ClockRegistry.ClockChangeListener {
                override fun onAvailableClocksChanged() {
                    listChangeCallCount++
                }
            }
        )

        pluginListener.onPluginLoaded(plugin, mockContext, lifecycle)
        scheduler.runCurrent()
        assertEquals(1, listChangeCallCount)

        plugin.eventListener?.onClockAvailabilityChanged()
        scheduler.runCurrent()
        assertEquals(2, listChangeCallCount)
    }

    @Test
    fun mutateSetting_changesClockManager() =
        runTest(scheduler) {
            val clockId = "DIGITAL_CLOCK_FLEX"
            val packageName = "com.android.systemui.clocks.flex"
            val className = "com.android.systemui.clocks.flex.FlexClockProvider"
            val lifecycle = FakeLifecycle(ComponentName(packageName, className))
            pluginListener.onPluginAttached(lifecycle)

            registry.mutateSetting { it.copy(clockId = clockId) }
            scheduler.runCurrent()

            verify(mockClockManager)
                .setClock(
                    argThat {
                        id == clockId && componentName == ComponentName(packageName, className)
                    },
                    anyOrNull(),
                    any(),
                )
        }

    @Test
    fun mutateSetting_unknownClock_changesClockManager() =
        runTest(scheduler) {
            registry.mutateSetting { it.copy(clockId = "WEIRD_CLOCK") }
            scheduler.runCurrent()

            verify(mockClockManager)
                .setClock(
                    argThat {
                        id == "WEIRD_CLOCK" &&
                            componentName ==
                                ComponentName(
                                    "UNKNOWN_CLOCK_PACKAGE_NAME",
                                    "UNKNOWN_CLOCK_CLASS_NAME",
                                )
                    },
                    anyOrNull(),
                    any(),
                )
        }

    @Test
    fun mutateSetting_noClockId_changesClockManagerWithDefaultClock() =
        runTest(scheduler) {
            registry.mutateSetting { it.copy(clockId = null) }
            scheduler.runCurrent()

            verify(mockClockManager)
                .setClock(
                    argThat {
                        id == "DEFAULT" &&
                            componentName ==
                                ComponentName(
                                    "UNKNOWN_CLOCK_PACKAGE_NAME",
                                    "UNKNOWN_CLOCK_CLASS_NAME",
                                )
                    },
                    anyOrNull(),
                    any(),
                )
        }

    @Test
    fun mutateSetting_doesNotChangeClockManagerForAtlas() =
        runTest(scheduler) {
            registry.mutateSetting { it.copy(clockId = "DIGITAL_CLOCK_ATLAS") }
            scheduler.runCurrent()

            verify(mockClockManager, never()).setClock(any(), anyOrNull(), any())
        }
}
