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

import android.content.Context
import androidx.fragment.app.Fragment
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.settingslib.metadata.PreferenceHierarchy
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.preferencesapi.safe
import com.android.settingslib.metadata.preferencesapi.types.AnyInt
import com.android.settingslib.metadata.preferencesapi.types.DirectFiniteOptionsType
import com.android.settingslib.metadata.preferencesapi.types.EType
import com.android.settingslib.metadata.preferencesapi.types.IntInRange
import com.android.settingslib.metadata.preferencesapi.types.ListType
import com.android.settingslib.metadata.PreferenceMetadata
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.metadata.KeyValueStoreProvider
import com.android.settingslib.datastore.AllOfPermissions
import com.android.settingslib.datastore.AnyOfPermissions
import com.android.settingslib.datastore.Permissions
import com.android.settingslib.datastore.SharedPreferencesStorage
import com.android.settingslib.metadata.preferencesapi.SafetyAnnotated
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModelConvertersTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val fakeApiContext = object : ApiContext {
        override fun getString(resId: Int): String = ""
    }

    @Test
    fun toScreenDefinition_preferencesApiScreen_populatesPermissionsAndPreconditions() {
        val screen = object : PreferencesApiScreen(
            key = "test_screen",
            topLevelSettingsCategory = Category.SYSTEM,
            spaRoutePrefix = "test_route",
            purpose = 1,
        ) {
            init {
                permissions("android.permission.TEST_PERMISSION")
                precondition("test_precondition") { Allowed }
            }
        }

        val screenDef = screen.toScreenDefinition(context, null, emptySet())

        assertThat(screenDef.key).isEqualTo("test_screen")
        assertThat(screenDef.permissions).isEqualTo(PermissionRequirement.ofPermission("android.permission.TEST_PERMISSION"))
        assertThat(screenDef.preconditions).hasSize(1)
        val precondition = screenDef.preconditions.first()
        assertThat(precondition.preconditionKey).isEqualTo("test_precondition")
    }

    @Test
    fun toScreenDefinition_nonPreferencesApiScreen_nullPermissionsEmptyPreconditions() {
        val screen = object : PreferenceScreenMetadata {
            override val key = "test_screen"
            override val purpose = 1
            override fun fragmentClass(): Class<out Fragment>? = null
            override fun getPreferenceHierarchy(
                context: Context,
                coroutineScope: CoroutineScope
            ): PreferenceHierarchy {
                throw UnsupportedOperationException()
            }

            override fun tags(context: Context): Array<String> = emptyArray()
        }

        val screenDef = screen.toScreenDefinition(context, null, emptySet())

        assertThat(screenDef.key).isEqualTo("test_screen")
        assertThat(screenDef.permissions).isEqualTo(PermissionRequirement.ofPermission("android.permission.READ_SYSTEM_PREFERENCES"))
        assertThat(screenDef.preconditions).isEmpty()
    }

    @Test
    fun toTypeSpecResponse_anyInt_populatesUnitOfMeasurement() = runBlocking {
        val anyInt = AnyInt("dB")
        val response = anyInt.toTypeSpecResponse(context, fakeApiContext)
        assertThat(response.definition.typeSpecKey).isEqualTo("AnyInt:dB")
        assertThat(response.definition.unitOfMeasurement).isEqualTo("dB")

        val defaultAnyInt = AnyInt
        val defaultResponse = defaultAnyInt.toTypeSpecResponse(context, fakeApiContext)
        assertThat(defaultResponse.definition.typeSpecKey).isEqualTo("AnyInt")
        assertThat(defaultResponse.definition.unitOfMeasurement).isNull()
    }

    @Test
    fun toTypeSpecResponse_intInRange_populatesFiniteAndUnitOfMeasurement() {
        runBlocking {
            val intInRange = IntInRange(min = 0, max = 100, step = 5, unitOfMeasurement = "percentage")
            val response = intInRange.toTypeSpecResponse(context, fakeApiContext)
            assertThat(response.definition.finite).isTrue()
            assertThat(response.definition.unitOfMeasurement).isEqualTo("percentage")
        }
    }

    @Test
    fun toTypeSpecResponse_finiteOptionsType_populatesDescribedValuesInInstance() {
        runBlocking {
            val finiteType = object : DirectFiniteOptionsType<String> {
                override val externalType = EType.String
                override suspend fun getOptions(
                    context: Context,
                    apiContext: ApiContext
                ): List<Pair<SafetyAnnotated<String>, SafetyAnnotated<String>>> {
                    return listOf(
                        "val1".safe() to "Desc 1".safe(),
                        "val2".safe() to "Desc 2".safe()
                    )
                }
                override fun getDescription(context: Context): String = "Test Finite Type"
                override fun getKey(): String = "test_finite_type"
            }

            val response = finiteType.toTypeSpecResponse(context, fakeApiContext)
            assertThat(response.definition.finite).isTrue()
            assertThat(response.instances).isNotNull()
            val instance = response.instances!!.first()
            assertThat(instance.parametersMap.params).isEmpty()
            assertThat(instance.values).containsExactly(
                DescribedValue(BasicValue.ofString("val1"), "Desc 1"),
                DescribedValue(BasicValue.ofString("val2"), "Desc 2")
            )
        }
    }

    @Test
    fun toRequirement_allOfPermissions_returnsAndRequirement() {
        val permissions = Permissions.allOf("perm1", "perm2")
        val req = permissions.toRequirement()
        assertThat(req).isEqualTo(
            PermissionRequirement.and(
                PermissionRequirement.ofPermission("perm1"),
                PermissionRequirement.ofPermission("perm2")
            )
        )
    }

    @Test
    fun toRequirement_anyOfPermissions_returnsOrRequirement() {
        val permissions = Permissions.anyOf("perm1", "perm2")
        val req = permissions.toRequirement()
        assertThat(req).isEqualTo(
            PermissionRequirement.or(
                PermissionRequirement.ofPermission("perm1"),
                PermissionRequirement.ofPermission("perm2")
            )
        )
    }

    @Test
    fun toDefinition_simpleMetadata_populatesCorrectly() {
        val metadata = object : PreferenceMetadata {
            override val key = "simple_key"
            override val purpose = 1
            override val title = 10
            override val summary = 20
            override val icon = 30
            override val sensitivityLevel = SensitivityLevel.NO_SENSITIVITY
        }
        val screen = object : PreferenceScreenMetadata {
            override val key = "screen_key"
            override val purpose = 1
            override fun fragmentClass(): Class<out Fragment>? = null
            override fun getPreferenceHierarchy(context: Context, coroutineScope: CoroutineScope) = throw UnsupportedOperationException()
            override fun tags(context: Context) = emptyArray<String>()
        }

        val def = runBlocking {
            metadata.toDefinition(context, screen, fakeApiContext, mutableSetOf())
        }

        assertThat(def.key).isEqualTo("simple_key")
        assertThat(def.isReadOnly).isTrue()
        assertThat(def.sensitivity).isEqualTo(SensitivityLevel.NO_SENSITIVITY)
        assertThat(def.readPermissions).isNull()
        assertThat(def.writePermissions).isNull()
    }

    @Test
    fun readValue_persistentPreference_returnsValueFromStorage() {
        runBlocking {
            val sharedPreferences = context.getSharedPreferences("test_shared_prefs", Context.MODE_PRIVATE)
            sharedPreferences.edit().putBoolean("pref_key", true).commit()

            val storage = SharedPreferencesStorage(context, "test_shared_prefs", sharedPreferences)
            PreferenceScreenRegistry.setKeyValueStoreProvider { _, _ -> storage }

            val metadata = object : PersistentPreference<Boolean> {
                override val key = "pref_key"
                override val valueType = Boolean::class.javaObjectType
                override val purpose = 1
                override val supportsWrite = false
            }

            val value = metadata.readValue(context, fakeApiContext)
            assertThat(value).isEqualTo(BasicValue.ofBoolean(true))

            sharedPreferences.edit().clear().commit()
        }
    }

    @Test
    fun readValue_apiPreferenceWithListType_returnsJsonStringValue() {
        runBlocking {
            val listPreferenceScreen = object : PreferencesApiScreen(
                key = "screen_key",
                topLevelSettingsCategory = Category.SYSTEM,
                fragment = Fragment::class,
                purpose = 1,
            ) {
                init {
                    preference(
                        key = "list_pref_key",
                        purpose = 1,
                        type = ListType.withString,
                        introducedVersion = "37",
                    ) {
                        sensitivityLevel(SensitivityLevel.NO_SENSITIVITY)
                        get { execute { listOf("val1", "val2") } }
                    }
                }
            }

            val metadata = listPreferenceScreen.getPreferenceHierarchy(context, this).find("list_pref_key")!!
            val value = metadata.readValue(context, fakeApiContext)
            assertThat(value).isInstanceOf(BasicValue.StringValue::class.java)
            assertThat((value as BasicValue.StringValue).value).isEqualTo("[\"val1\",\"val2\"]")
        }
    }
}
