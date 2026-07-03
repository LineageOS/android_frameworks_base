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

package com.android.settingslib.graph

import android.Manifest.permission.INTERACT_ACROSS_PROFILES
import android.Manifest.permission.INTERACT_ACROSS_USERS
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.platform.test.annotations.EnableFlags
import androidx.test.core.app.ApplicationProvider
import com.android.settingslib.catalyst.flags.Flags
import com.android.settingslib.ipc.ApiPermissionChecker
import com.android.settingslib.metadata.FixedArrayMap
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.ReadWritePermit
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.testutils.GraphTestUtils
import com.android.settingslib.testutils.GraphTestUtils.createPersistentPreference
import com.android.settingslib.testutils.GraphTestUtils.createScreen
import com.android.settingslib.testutils.GraphTestUtils.setRegistryFactories
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import android.content.Intent
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.preferencesapi.preconditions.PreconditionStability
import android.os.Bundle
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.datastore.ApiContext

@RunWith(RobolectricTestRunner::class)
@EnableFlags(Flags.FLAG_CATALYST_USE_KEY_PARAMETERS)
class GetScreensServiceImplTest {

    val application = spy(ApplicationProvider.getApplicationContext<Application>()!!)
    val context = application as Context
    private lateinit var service: GetScreensServiceImpl
    private var hasPermission = true

    private val permissionChecker = ApiPermissionChecker<GetScreensRequest> { _, _, _, _ ->
        hasPermission
    }

    private val typeSpecsPermissionChecker = ApiPermissionChecker<GetTypeSpecsRequest> { _, _, _, _ ->
        hasPermission
    }

    private val setPreferencesPermissionChecker = ApiPermissionChecker<SetPreferencesRequest> { _, _, _, _ ->
        hasPermission
    }


    @Before
    fun setUp() {
        PreferenceScreenRegistry.apiContextGenerator = (GraphTestUtils::MockApiContext)
        GraphTestUtils.setRegistryApiContextGenerator { GraphTestUtils.MockApiContext(it) }
        service = GetScreensServiceImpl(
            application,
            permissionChecker,
            typeSpecsPermissionChecker,
            setPreferencesPermissionChecker
        )
        hasPermission = true
    }

    @After
    fun tearDown() {
        PreferenceScreenRegistry.apiPreferenceScreenFactories = FixedArrayMap()
        PreferenceScreenRegistry.uiPreferenceScreenFactories = FixedArrayMap()
    }

    @Test
    fun getScreens_permissionDenied_throwsSecurityException() {
        hasPermission = false
        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = false
        )

        assertThrows(SecurityException::class.java) {
            service.getScreens(request)
        }
    }

    @Test
    fun getTypeSpecs_permissionDenied_throwsSecurityException() {
        hasPermission = false
        val request = GetTypeSpecsRequest()

        assertThrows(SecurityException::class.java) {
            service.getTypeSpecs(request)
        }
    }

    @Test
    fun setPreferences_permissionDenied_throwsSecurityException() {
        hasPermission = false
        val request = SetPreferencesRequest(requests = emptyList())

        assertThrows(SecurityException::class.java) {
            service.setPreferences(request)
        }
    }

    @Test
    fun invoke_onStringPreference_succeeds() = runBlocking {
        val persistentPreference = createPersistentPreference<String>(
            persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                preferenceConfig = GraphTestUtils.PreferenceConfig(
                    key = "preference_key",
                    purpose = 0,
                    isEnabled = true,
                    isAvailable = true,
                    isRestricted = false,
                    sensitivityLevel = SensitivityLevel.NO_SENSITIVITY,
                ),
                valueType = String::class.javaObjectType,
                readPermission = INTERACT_ACROSS_USERS,
                readPermit = ReadWritePermit.ALLOW,
                writePermission = INTERACT_ACROSS_PROFILES,
                writePermit = ReadWritePermit.ALLOW,
                defaultValue = "ello"
            )
        )
        val screen = createScreen(
            screenConfig = GraphTestUtils.PreferenceScreenConfig(
                screenKey = "screen_key",
                purpose = 0,
                preferences = listOf(persistentPreference)
            )
        )
        setRegistryFactories(screen)
        whenever(application.checkPermission(eq(INTERACT_ACROSS_USERS), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_GRANTED)
        whenever(application.checkPermission(eq(INTERACT_ACROSS_PROFILES), anyInt(), anyInt()))
            .thenReturn(PackageManager.PERMISSION_GRANTED)

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        assertThat(response.screens).hasSize(1)
        assertThat(response.preferences).hasSize(1)

        val prefResponse = response.preferences.find { it.definition.key == "preference_key" }
        assertThat(prefResponse).isNotNull()
        assertThat(prefResponse!!.instances).isNotNull()
        assertThat(prefResponse.instances).isNotEmpty()

        val instance = prefResponse.instances!!.first()
        assertThat(instance.value).isEqualTo(PreferenceValue.String("ello"))
    }
    @Test
    fun invoke_onScreenWithScreenKeyPreference_returnsNotFound() = runBlocking {
        val screen = createScreen(
            GraphTestUtils.PreferenceScreenConfig(
                screenKey = "screen_key",
                purpose = 0,
            )
        )
        setRegistryFactories(screen)

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        assertThat(response.screens).hasSize(1)
        // The screen itself is not returned as a preference in allPreferences
        val prefResponse = response.preferences.find { it.definition.key == "screen_key" }
        assertThat(prefResponse).isNull()
    }

    @Test
    fun invoke_onScreenWithDoNotExposePreference_returnsNotFound() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "screen_key",
                    purpose = 0,
                    preferences = listOf(createPersistentPreference<Boolean>(
                        persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                            GraphTestUtils.PreferenceConfig(
                                key = "dne_preference",
                                purpose = 0,
                                sensitivityLevel = SensitivityLevel.DO_NOT_EXPOSE
                            ),
                            readPermission = null,
                            defaultValue = true
                        )
                    ))
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        assertThat(response.screens).hasSize(1)
        val prefResponse = response.preferences.find { it.definition.key == "dne_preference" }
        assertThat(prefResponse).isNull()
    }

    @Test
    fun invoke_onPreferenceWithNoSensitivityPreference_returnsValue() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "screen_key",
                    purpose = 0,
                    preferences = listOf(createPersistentPreference<Boolean>(
                        persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                            GraphTestUtils.PreferenceConfig(
                                key = "no_sensitivity_pref",
                                purpose = 0,
                                sensitivityLevel = SensitivityLevel.NO_SENSITIVITY
                            ),
                            readPermission = null,
                            defaultValue = true
                        ),
                    ))
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        assertThat(response.screens).hasSize(1)
        val prefResponse = response.preferences.find { it.definition.key == "no_sensitivity_pref" }
        assertThat(prefResponse).isNotNull()
        assertThat(prefResponse!!.instances!!.first().value).isEqualTo(PreferenceValue.Boolean(true))
    }

    @Test
    fun invoke_onPreferenceWithMustProvideUndoSensitivity_returnsValue() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "screen_key",
                    purpose = 0,
                    preferences = listOf(createPersistentPreference<Boolean>(
                        persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                            GraphTestUtils.PreferenceConfig(
                                key = "must_provide_undo_pref",
                                purpose = 0,
                                sensitivityLevel = SensitivityLevel.MUST_PROVIDE_UNDO
                            ),
                            readPermission = null,
                            defaultValue = true
                        ),
                    ))
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        assertThat(response.screens).hasSize(1)
        val prefResponse = response.preferences.find { it.definition.key == "must_provide_undo_pref" }
        assertThat(prefResponse).isNotNull()
        assertThat(prefResponse!!.instances!!.first().value).isEqualTo(PreferenceValue.Boolean(true))
    }

    @Test
    fun invoke_onScreenWithRequiresConfirmationSensitivity_returnsValue() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "screen_key",
                    purpose = 0,
                    preferences = listOf(createPersistentPreference<Boolean>(
                        persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                            GraphTestUtils.PreferenceConfig(
                                key = "requires_confirmation_pref",
                                purpose = 0,
                                sensitivityLevel = SensitivityLevel.REQUIRES_CONFIRMATION
                            ),
                            readPermission = null,
                            defaultValue = true
                        ),
                    ))
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        assertThat(response.screens).hasSize(1)
        val prefResponse = response.preferences.find { it.definition.key == "requires_confirmation_pref" }
        assertThat(prefResponse).isNotNull()
        assertThat(prefResponse!!.instances!!.first().value).isEqualTo(PreferenceValue.Boolean(true))
    }
    @Test
    fun invoke_onScreenWithDeeplinkOnlySensitivity_returnsValue() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "screen_key",
                    purpose = 0,
                    preferences = listOf(createPersistentPreference<Boolean>(
                        persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                            GraphTestUtils.PreferenceConfig(
                                key = "deeplink_only_pref",
                                purpose = 0,
                                sensitivityLevel = SensitivityLevel.DEEP_LINK_ONLY
                            ),
                            readPermission = null,
                            defaultValue = true
                        ),
                    ))
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        val prefResponse = response.preferences.find { it.definition.key == "deeplink_only_pref" }
        assertThat(prefResponse).isNotNull()
        assertThat(prefResponse!!.instances!!.first().value).isEqualTo(PreferenceValue.Boolean(true))
    }

    @Test
    fun invoke_onScreenWithUiOnlyPreference_returnsNotFound() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "screen_key",
                    purpose = 0,
                    preferences = listOf(createPersistentPreference<Boolean>(
                        persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                            GraphTestUtils.PreferenceConfig(
                                key = "ui_only_pref",
                                purpose = 0,
                                sensitivityLevel = SensitivityLevel.NO_SENSITIVITY,
                                isUiOnly = true
                            ),
                            readPermission = null,
                            defaultValue = true
                        ),
                    ))
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        val prefResponse = response.preferences.find { it.definition.key == "ui_only_pref" }
        assertThat(prefResponse).isNull()
    }

    @Test
    fun invoke_onScreenWithInnerScreenPreference_returnsNotFound() = runBlocking {
        val innerScreen = createScreen(
            GraphTestUtils.PreferenceScreenConfig(
                screenKey = "inner_screen_key",
                purpose = 0
            )
        )
        setRegistryFactories(
            innerScreen,
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "outer_screen_key",
                    purpose = 0,
                    preferences = listOf(innerScreen)
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("outer_screen_key")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        val prefResponse = response.preferences.find { it.definition.key == "inner_screen_key" }
        assertThat(prefResponse).isNull()
    }

    @Test
    fun invoke_onDoNotExposeScreen_returnsNotFound() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "dne_screen",
                    purpose = 0,
                    preferences = listOf(createPersistentPreference<Boolean>(
                        persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                            GraphTestUtils.PreferenceConfig(
                                key = "no_sensitivity_pref",
                                purpose = 0,
                                sensitivityLevel = SensitivityLevel.NO_SENSITIVITY
                            ),
                            readPermission = null,
                            defaultValue = true
                        ),
                    )),
                    sensitivityLevel = SensitivityLevel.DO_NOT_EXPOSE
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("dne_screen")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        assertThat(response.screens).isEmpty()
    }

    @Test
    fun invoke_onNoSensitivityLevelInCategory_returnsValue() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "pref_screen",
                    purpose = 0,
                    preferencesInCategories = listOf(GraphTestUtils.PreferenceCategoryConfig(
                        key = "preference_category",
                        preferences = listOf(createPersistentPreference<Boolean>(
                            persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                                GraphTestUtils.PreferenceConfig(
                                    key = "no_sensitivity_pref",
                                    purpose = 0,
                                    sensitivityLevel = SensitivityLevel.NO_SENSITIVITY
                                ),
                                readPermission = null,
                                defaultValue = true
                            ),
                        ))
                    )),
                    sensitivityLevel = SensitivityLevel.NO_SENSITIVITY
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("pref_screen")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        val prefResponse = response.preferences.find { it.definition.key == "no_sensitivity_pref" }
        assertThat(prefResponse).isNotNull()
        assertThat(prefResponse!!.instances!!.first().value).isEqualTo(PreferenceValue.Boolean(true))
    }
    @Test
    fun invoke_onDoNotExposeSensitivityLevelInCategory_returnsNotFound() = runBlocking {
        setRegistryFactories(
            createScreen(
                GraphTestUtils.PreferenceScreenConfig(
                    screenKey = "pref_screen",
                    purpose = 0,
                    preferencesInCategories = listOf(GraphTestUtils.PreferenceCategoryConfig(
                        key = "preference_category",
                        preferences = listOf(createPersistentPreference<Boolean>(
                            persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                                GraphTestUtils.PreferenceConfig(
                                    key = "dne_pref",
                                    purpose = 0,
                                    sensitivityLevel = SensitivityLevel.DO_NOT_EXPOSE
                                ),
                                readPermission = null,
                                defaultValue = true
                            ),
                        ))
                    )),
                    sensitivityLevel = SensitivityLevel.NO_SENSITIVITY
                )
            )
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("pref_screen")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        val prefResponse = response.preferences.find { it.definition.key == "dne_pref" }
        assertThat(prefResponse).isNull()
    }

    @Test
    fun invoke_onNestedScreens_callOnInnerPreferenceFromInnerScreen_succeeds() = runBlocking {
        val innerPreference = createPersistentPreference<Boolean>(
            persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                GraphTestUtils.PreferenceConfig(
                    key = "inner_preference",
                    purpose = 0,
                    sensitivityLevel = SensitivityLevel.NO_SENSITIVITY,
                ),
                readPermission = null,
                writePermission = null,
                defaultValue = true
            ),
        )
        val innerScreen = createScreen(GraphTestUtils.PreferenceScreenConfig(
            screenKey = "inner_screen",
            purpose = 0,
            preferences = listOf(innerPreference)
        )
        )
        setRegistryFactories(
            innerScreen,
            createScreen(GraphTestUtils.PreferenceScreenConfig(
                screenKey = "outer_screen",
                purpose = 0,
                preferences = listOf(innerScreen)
            ))
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("inner_screen")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        val prefResponse = response.preferences.find { it.definition.key == "inner_preference" }
        assertThat(prefResponse).isNotNull()
        assertThat(prefResponse!!.instances!!.first().value).isEqualTo(PreferenceValue.Boolean(true))
    }

    @Test
    fun invoke_onNestedScreens_callOnInnerPreferenceFromOuterScreen_returnsNotFound() = runBlocking {
        val innerPreference = createPersistentPreference<Boolean>(
            persistentPreferenceConfig = GraphTestUtils.PersistentPreferenceConfig(
                GraphTestUtils.PreferenceConfig(
                    key = "inner_preference",
                    purpose = 0,
                    sensitivityLevel = SensitivityLevel.NO_SENSITIVITY,
                ),
                readPermission = null,
                writePermission = null,
                defaultValue = true
            ),
        )
        val innerScreen = createScreen(GraphTestUtils.PreferenceScreenConfig(
            screenKey = "inner_screen",
            purpose = 0,
            preferences = listOf(innerPreference)
        )
        )
        setRegistryFactories(
            innerScreen,
            createScreen(GraphTestUtils.PreferenceScreenConfig(
                screenKey = "outer_screen",
                purpose = 0,
                preferences = listOf(innerScreen)
            ))
        )

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("outer_screen")),
            includeDynamicData = true,
            includePreferences = true,
            includeTypeSpecs = true
        )

        val response = service.getScreens(request)

        val prefResponse = response.preferences.find { it.definition.key == "inner_preference" }
        assertThat(prefResponse).isNull()
    }

    @Test
    fun invoke_onApiFirstScreen_preconditionsPass_populatesIntentAndPreconditions() = runBlocking {
        val testIntent = Intent("com.android.settings.test.ACTION")
        val screen = object : PreferencesApiScreen(
            key = "api_first_screen_key_pass",
            topLevelSettingsCategory = Category.SYSTEM,
            purpose = 0,
        ) {
            init {
                intent { _: Context -> testIntent }
                precondition("Allowed precondition") { Allowed }
            }
        }
        setRegistryFactories(screen)

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("api_first_screen_key_pass")),
            includeDynamicData = true,
        )

        val response = service.getScreens(request)

        assertThat(response.screens).hasSize(1)
        val screenResponse = response.screens.first()
        val instance = screenResponse.instances!!.first()

        // Intent should be populated (since preconditions passed)
        assertThat(instance.intent).isNotNull()
        assertThat(instance.intent!!.action).isEqualTo("com.android.settings.test.ACTION")

        // Preconditions should be populated and success
        assertThat(response.preconditions).hasSize(1)
        val precondDefResponse = response.preconditions.first()
        assertThat(precondDefResponse.definition.id).isEqualTo("Allowed precondition")
        val precondInstance = precondDefResponse.instances!!.first()
        assertThat(precondInstance.success).isTrue()
        assertThat(precondInstance.failureReason).isNull()
    }

    @Test
    fun invoke_onApiFirstScreen_preconditionsFail_intentIsNullAndPreconditionsPopulated() = runBlocking {
        val testIntent = Intent("com.android.settings.test.ACTION")
        val screen = object : PreferencesApiScreen(
            key = "api_first_screen_key_fail",
            topLevelSettingsCategory = Category.SYSTEM,
            purpose = 0,
        ) {
            init {
                intent { _: Context -> testIntent }
                precondition("Disallowed precondition") {
                    Custom("Failure reason", stability = PreconditionStability.UNSTABLE)
                }
            }
        }
        setRegistryFactories(screen)

        val request = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("api_first_screen_key_fail")),
            includeDynamicData = true,
        )

        val response = service.getScreens(request)

        assertThat(response.screens).hasSize(1)
        val screenResponse = response.screens.first()
        val instance = screenResponse.instances!!.first()

        // Intent should be null (since preconditions failed)
        assertThat(instance.intent).isNull()

        // Preconditions should be populated and show failure
        assertThat(response.preconditions).hasSize(1)
        val precondDefResponse = response.preconditions.first()
        assertThat(precondDefResponse.definition.id).isEqualTo("Disallowed precondition")
        val precondInstance = precondDefResponse.instances!!.first()
        assertThat(precondInstance.success).isFalse()
        assertThat(precondInstance.failureReason).isEqualTo("Failure reason")
    }

    // Helper functions for pagination tests
    private fun normalFactory(screen: PreferenceScreenMetadata) =
        object : com.android.settingslib.metadata.PreferenceScreenMetadataFactory {
            override fun create(context: Context) = screen
        }

    private fun setRegistryFactories(
        vararg entries: Pair<String, com.android.settingslib.metadata.PreferenceScreenMetadataFactory>
    ) {
        val factories =
            com.android.settingslib.metadata.FixedArrayMap(entries.size) { screens ->
                for ((key, factory) in entries) {
                    screens.put(key, factory)
                }
            }
        com.android.settingslib.metadata.PreferenceScreenRegistry.apiPreferenceScreenFactories = factories
        com.android.settingslib.metadata.PreferenceScreenRegistry.uiPreferenceScreenFactories = factories
    }

    @Test
    fun getScreensPaginated_sequentialFetch_succeeds() = runBlocking {
        val screenA = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_a", purpose = 0))
        val screenB = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_b", purpose = 0))
        val screenC = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_c", purpose = 0))
        setRegistryFactories(
            "screen_a" to normalFactory(screenA),
            "screen_b" to normalFactory(screenB),
            "screen_c" to normalFactory(screenC)
        )

        // Page 0
        val request0 = GetScreensRequest(pageSize = 1)
        val response0 = service.getScreensPaginated(request0)
        assertThat(response0.screens).hasSize(1)
        assertThat(response0.screens.first().definition.key).isEqualTo("screen_a")
        assertThat(response0.nextPageToken).isNotNull()

        // Page 1
        val request1 = GetScreensRequest(pageSize = 1, pageToken = response0.nextPageToken)
        val response1 = service.getScreensPaginated(request1)
        assertThat(response1.screens).hasSize(1)
        assertThat(response1.screens.first().definition.key).isEqualTo("screen_b")
        assertThat(response1.nextPageToken).isNotNull()

        // Page 2
        val request2 = GetScreensRequest(pageSize = 1, pageToken = response1.nextPageToken)
        val response2 = service.getScreensPaginated(request2)
        assertThat(response2.screens).hasSize(1)
        assertThat(response2.screens.first().definition.key).isEqualTo("screen_c")
        assertThat(response2.nextPageToken).isNull()
    }

    @Test
    fun getScreensPaginated_resilienceToDeletion_succeeds() = runBlocking {
        val screenA = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_a", purpose = 0))
        val screenB = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_b", purpose = 0))
        val screenC = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_c", purpose = 0))
        setRegistryFactories(
            "screen_a" to normalFactory(screenA),
            "screen_b" to normalFactory(screenB),
            "screen_c" to normalFactory(screenC)
        )

        // Page 0
        val request0 = GetScreensRequest(pageSize = 1)
        val response0 = service.getScreensPaginated(request0)
        assertThat(response0.screens).hasSize(1)
        assertThat(response0.screens.first().definition.key).isEqualTo("screen_a")
        val token = response0.nextPageToken
        assertThat(token).isNotNull()

        // Simulate deletion of screen_b by re-registering only A and C
        setRegistryFactories(
            "screen_a" to normalFactory(screenA),
            "screen_c" to normalFactory(screenC)
        )

        // Page 1 (using token pointing to screen_a)
        val request1 = GetScreensRequest(pageSize = 1, pageToken = token)
        val response1 = service.getScreensPaginated(request1)

        // Should skip screen_b (deleted) and return screen_c
        assertThat(response1.screens).hasSize(1)
        assertThat(response1.screens.first().definition.key).isEqualTo("screen_c")
        assertThat(response1.nextPageToken).isNull()
    }

    @Test
    fun getScreensPaginated_resilienceToInsertionAfterCursor_succeeds() = runBlocking {
        val screenA = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_a", purpose = 0))
        val screenC = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_c", purpose = 0))
        setRegistryFactories(
            "screen_a" to normalFactory(screenA),
            "screen_c" to normalFactory(screenC)
        )

        // Page 0
        val request0 = GetScreensRequest(pageSize = 1)
        val response0 = service.getScreensPaginated(request0)
        assertThat(response0.screens).hasSize(1)
        assertThat(response0.screens.first().definition.key).isEqualTo("screen_a")
        val token = response0.nextPageToken
        assertThat(token).isNotNull()

        // Simulate insertion of screen_b (sorts after screen_a but before screen_c)
        val screenB = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_b", purpose = 0))
        setRegistryFactories(
            "screen_a" to normalFactory(screenA),
            "screen_b" to normalFactory(screenB),
            "screen_c" to normalFactory(screenC)
        )

        // Page 1
        val request1 = GetScreensRequest(pageSize = 1, pageToken = token)
        val response1 = service.getScreensPaginated(request1)

        // Should return screen_b (newly inserted)
        assertThat(response1.screens).hasSize(1)
        assertThat(response1.screens.first().definition.key).isEqualTo("screen_b")
        assertThat(response1.nextPageToken).isNotNull()

        // Page 2
        val request2 = GetScreensRequest(pageSize = 1, pageToken = response1.nextPageToken)
        val response2 = service.getScreensPaginated(request2)
        assertThat(response2.screens).hasSize(1)
        assertThat(response2.screens.first().definition.key).isEqualTo("screen_c")
        assertThat(response2.nextPageToken).isNull()
    }

    @Test
    fun getScreensPaginated_resilienceToInsertionBeforeCursor_skipsInserted() = runBlocking {
        val screenB = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_b", purpose = 0))
        val screenC = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_c", purpose = 0))
        setRegistryFactories(
            "screen_b" to normalFactory(screenB),
            "screen_c" to normalFactory(screenC)
        )

        // Page 0
        val request0 = GetScreensRequest(pageSize = 1)
        val response0 = service.getScreensPaginated(request0)
        assertThat(response0.screens).hasSize(1)
        assertThat(response0.screens.first().definition.key).isEqualTo("screen_b")
        val token = response0.nextPageToken
        assertThat(token).isNotNull()

        // Simulate insertion of screen_a (sorts before screen_b)
        val screenA = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_a", purpose = 0))
        setRegistryFactories(
            "screen_a" to normalFactory(screenA),
            "screen_b" to normalFactory(screenB),
            "screen_c" to normalFactory(screenC)
        )

        // Page 1
        val request1 = GetScreensRequest(pageSize = 1, pageToken = token)
        val response1 = service.getScreensPaginated(request1)

        // Should skip screen_a (inserted before cursor) and return screen_c
        assertThat(response1.screens).hasSize(1)
        assertThat(response1.screens.first().definition.key).isEqualTo("screen_c")
        assertThat(response1.nextPageToken).isNull()
    }

    @Test
    fun getScreensPaginated_malformedToken_startsFromBeginning() = runBlocking {
        val screenA = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_a", purpose = 0))
        val screenB = createScreen(GraphTestUtils.PreferenceScreenConfig(screenKey = "screen_b", purpose = 0))
        setRegistryFactories(
            "screen_a" to normalFactory(screenA),
            "screen_b" to normalFactory(screenB)
        )

        val request = GetScreensRequest(pageSize = 1, pageToken = "garbage_token")
        val response = service.getScreensPaginated(request)

        // Should fallback to starting from beginning (screen_a)
        assertThat(response.screens).hasSize(1)
        assertThat(response.screens.first().definition.key).isEqualTo("screen_a")
    }

    @Test
    fun getScreensPaginated_parameterizedScreen_isFullyEncompassed_validation() = runBlocking {
        val schema = com.android.settingslib.metadata.KeyParametersSchema {
            parameter("id", 0, required = true, type = com.android.settingslib.metadata.preferencesapi.types.AnyInt)
        }

        val paramsList = listOf(
            mapOf("id" to "1"),
            mapOf("id" to "2"),
            mapOf("id" to "3")
        )

        val factory = object : com.android.settingslib.metadata.PreferenceScreenMetadataParameterizedFactory {
            override val parametersSchema = schema

            override fun keyParameters(context: Context, apiContext: ApiContext): kotlinx.coroutines.flow.Flow<ValidatedKeyParameters> {
                return kotlinx.coroutines.flow.flow {
                    for (params in paramsList) {
                        emit(schema.prepare(params))
                    }
                }
            }

            override fun createWithKeyParameters(
                context: Context,
                keyParameters: ValidatedKeyParameters
            ): PreferenceScreenMetadata {
                return object : PreferencesApiScreen(
                    key = "param_screen",
                    topLevelSettingsCategory = Category.SYSTEM,
                    purpose = 0,
                ) {
                    override val keyParameters = keyParameters
                }
            }

            override fun create(context: Context, args: Bundle): PreferenceScreenMetadata = TODO()
            override fun parameters(context: Context): kotlinx.coroutines.flow.Flow<Bundle> = TODO()
        }

        setRegistryFactories("param_screen" to factory)

        // Request Page 0 (pageSize = 2)
        val request0 = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("param_screen")),
            includeDynamicData = true,
            pageSize = 2
        )
        val response0 = service.getScreensPaginated(request0)

        assertThat(response0.screens).hasSize(1)
        val screenResponse0 = response0.screens.first()
        assertThat(screenResponse0.definition.key).isEqualTo("param_screen")
        assertThat(screenResponse0.instances).hasSize(2)
        assertThat(response0.nextPageToken).isNotNull()

        // Request Page 1 (pageSize = 2, using token)
        val request1 = GetScreensRequest(
            targets = setOf(GetScreensFilter.keyWithAllParameters("param_screen")),
            includeDynamicData = true,
            pageSize = 2,
            pageToken = response0.nextPageToken
        )
        val response1 = service.getScreensPaginated(request1)

        assertThat(response1.screens).hasSize(1)
        val screenResponse1 = response1.screens.first()
        assertThat(screenResponse1.definition.key).isEqualTo("param_screen")
        assertThat(screenResponse1.instances).hasSize(1)
        assertThat(response1.nextPageToken).isNull()
    }

    @Test
    fun getTypeSpecs_byScreenKey_returnsTypeSpecs() = runBlocking {
        val screen = GraphTestUtils.createApiFirstScreenWithWrapper(
            key = "screen_key",
            purpose = 1,
            preferenceKey = "preference_key",
            preferenceKey2 = "preference_key_2"
        )
        setRegistryFactories(screen)

        val request = GetTypeSpecsRequest(
            filter = setOf(GetTypeSpecsFilter(screenKey = "screen_key")),
            includeDynamicData = true
        )

        val response = service.getTypeSpecs(request)

        assertThat(response.typeSpecs).isNotEmpty()
        val spec = response.typeSpecs.find { it.definition.key == "AnyBoolean" }
        assertThat(spec).isNotNull()
        assertThat(spec!!.definition.type.name).isEqualTo("BOOLEAN")
    }
}
