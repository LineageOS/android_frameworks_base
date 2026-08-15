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

package com.android.settingslib.metadata.preferencesapi.adapter

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.datastore.KeyValueStore
import com.android.settingslib.datastore.NoOpKeyedObservable
import com.android.settingslib.datastore.Permissions
import com.android.settingslib.metadata.IntRangeValuePreference
import com.android.settingslib.metadata.IntroducedVersion.API_BAKLAVA
import com.android.settingslib.metadata.PersistentPreference
import com.android.settingslib.metadata.PreferenceAvailabilityProvider
import com.android.settingslib.metadata.PreferenceRestrictionProvider
import com.android.settingslib.metadata.PreferenceSetWarningProvider
import com.android.settingslib.metadata.ReadWritePermit
import com.android.settingslib.metadata.SensitivityLevel
import com.android.settingslib.metadata.ValidatedKeyParameters
import com.android.settingslib.metadata.WarningInfo
import com.android.settingslib.metadata.preferenceHierarchy
import com.android.settingslib.metadata.preferencesapi.ApiOperationContext
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import com.android.settingslib.metadata.preferencesapi.PreconditionConfig
import com.android.settingslib.metadata.preferencesapi.PreferencesApiScreen
import com.android.settingslib.metadata.preferencesapi.Stability
import com.android.settingslib.metadata.preferencesapi.category.Category
import com.android.settingslib.metadata.preferencesapi.preconditions.Allowed
import com.android.settingslib.metadata.preferencesapi.preconditions.Custom
import com.android.settingslib.metadata.preferencesapi.preconditions.EnterpriseRestriction
import com.android.settingslib.metadata.preferencesapi.types.AnyBoolean
import com.android.settingslib.metadata.preferencesapi.types.AnyInt
import com.android.settingslib.metadata.preferencesapi.types.AnyString
import com.android.settingslib.metadata.preferencesapi.types.IntInRange
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowBinder

@RunWith(RobolectricTestRunner::class)
class ApiPreferenceAdapterTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun testAdapter_PreferenceRestrictionMapping() {
        runBlocking {
            val fakePref = FakeRestrictedPreference()
            val adapter = ApiPreferenceAdapter.create(context, fakePref)

            // Verify V1 restrictions mapped to V2 preconditions list
            assertThat(adapter.preconditions).hasSize(1)
            val precondition = adapter.preconditions[0]

            // Allowed by default
            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = mock<ApiContext>(),
                    parameters = ValidatedKeyParameters.EMPTY,
                )
            assertThat(precondition.evaluate(opContext)).isEqualTo(Allowed)

            // Making preference restricted should result in enterprise restriction
            fakePref.isRestrictedVal = true
            assertThat(precondition.evaluate(opContext))
                .isInstanceOf(EnterpriseRestriction::class.java)
        }
    }

    @Test
    fun testAdapter_PreferenceEnabledMapping() {
        runBlocking {
            val fakePref = FakeEnabledPreference()
            val adapter = ApiPreferenceAdapter.create(context, fakePref)

            // Verify V1 enabled state mapped to V2 preconditions list
            assertThat(adapter.preconditions).hasSize(1)
            val precondition = adapter.preconditions[0]
            assertThat(precondition.getDescription(context)).isEqualTo("Fake enabled description")

            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = mock<ApiContext>(),
                    parameters = ValidatedKeyParameters.EMPTY,
                )
            // Enabled by default
            assertThat(precondition.evaluate(opContext)).isEqualTo(Allowed)

            // Disabling preference should result in Custom precondition failure
            fakePref.isEnabledVal = false
            val result = precondition.evaluate(opContext)
            assertThat(result).isInstanceOf(Custom::class.java)
            assertThat((result as Custom).getReason(context)).isEqualTo("Fake enabled description")
        }
    }

    @Test
    fun testAdapter_PreferenceAvailabilityMapping() {
        runBlocking {
            val fakePref = FakeAvailablePreference()
            val adapter = ApiPreferenceAdapter.create(context, fakePref)

            // Verify availability mapped to preconditions list
            assertThat(adapter.preconditions).hasSize(1)
            val precondition = adapter.preconditions[0]
            assertThat(precondition.getDescription(context))
                .isEqualTo("Fake availability description")

            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = mock<ApiContext>(),
                    parameters = ValidatedKeyParameters.EMPTY,
                )
            // Available by default
            assertThat(precondition.evaluate(opContext)).isEqualTo(Allowed)

            // Making preference unavailable should result in Custom precondition failure
            fakePref.isAvailableVal = false
            val result = precondition.evaluate(opContext)
            assertThat(result).isInstanceOf(Custom::class.java)
            assertThat((result as Custom).getReason(context))
                .isEqualTo("Fake availability description")
        }
    }

    @Test
    fun testAdapter_MultiplePreconditionsMapping() {
        runBlocking {
            val fakePref = FakeMultiplePreconditionsPreference()
            val adapter = ApiPreferenceAdapter.create(context, fakePref)

            // Verify all 3 preconditions are mapped
            assertThat(adapter.preconditions).hasSize(3)
            val availabilityPrecondition = adapter.preconditions[0]
            val enabledPrecondition = adapter.preconditions[1]
            val restrictionPrecondition = adapter.preconditions[2]

            assertThat(availabilityPrecondition.getDescription(context))
                .isEqualTo("Fake availability description")
            assertThat(enabledPrecondition.getDescription(context))
                .isEqualTo("Fake enabled description")
            assertThat(restrictionPrecondition.getDescription(context))
                .isEqualTo("Enterprise restriction enabled check")

            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = mock<ApiContext>(),
                    parameters = ValidatedKeyParameters.EMPTY,
                )

            // All allowed by default
            assertThat(availabilityPrecondition.evaluate(opContext)).isEqualTo(Allowed)
            assertThat(enabledPrecondition.evaluate(opContext)).isEqualTo(Allowed)
            assertThat(restrictionPrecondition.evaluate(opContext)).isEqualTo(Allowed)

            // Test availability failure
            fakePref.isAvailableVal = false
            assertThat(availabilityPrecondition.evaluate(opContext))
                .isInstanceOf(Custom::class.java)

            // Test enabled failure
            fakePref.isEnabledVal = false
            assertThat(enabledPrecondition.evaluate(opContext)).isInstanceOf(Custom::class.java)

            // Test restriction failure
            fakePref.isRestrictedVal = true
            assertThat(restrictionPrecondition.evaluate(opContext))
                .isInstanceOf(EnterpriseRestriction::class.java)
        }
    }

    @Test
    fun testAdapter_PreferenceSetWarningMapping() {
        val fakePref = FakeWarningPreference()
        val adapter = ApiPreferenceAdapter.create(context, fakePref)

        // Verify V1 warning mapped to SetConfig warning
        assertThat(adapter.set).isNotNull()
        assertThat(adapter.set?.warning).isNotNull()
        assertThat(adapter.set?.warning?.warning).isEqualTo("Fake warning message")
    }

    @Test
    fun testAdapter_DatastoreReadAndWrite() {
        runBlocking {
            val fakePref = FakeDataPreferenceWithStorage()
            val adapter =
                ApiPreferenceAdapter.create(context, fakePref) as ApiPreference<Boolean, Boolean>

            // Verify reading from datastore maps to get.execute()
            fakePref.fakeStorage.setValue("data_pref", Boolean::class.javaObjectType, true)
            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = mock<ApiContext>(),
                    parameters = ValidatedKeyParameters.EMPTY,
                )
            assertThat(adapter.get.execute(opContext)).isTrue()

            // Verify writing to datastore maps to set.execute()
            assertThat(adapter.set).isNotNull()
            adapter.set?.execute?.invoke(opContext, false)
            assertThat(fakePref.fakeStorage.getValue("data_pref", Boolean::class.javaObjectType))
                .isFalse()
        }
    }

    @Test
    fun testAdapter_SensitivityLevelAndTags() {
        val fakePref = FakeDataPreferenceWithMetadata()
        val adapter = ApiPreferenceAdapter.create(context, fakePref)

        // Verify sensitivity delegates
        assertThat(adapter.sensitivityLevel).isEqualTo(SensitivityLevel.DEEP_LINK_ONLY)

        // Verify tags delegate and "api-first" is appended
        assertThat(adapter.tags(context))
            .asList()
            .containsExactly("pref_tag", API_BAKLAVA, "api-first-adapted")

        // Verify preconditions list is empty for default preference that does not override
        // isEnabled or restriction
        assertThat(adapter.preconditions).isEmpty()
    }

    @Test
    fun testAdapter_PermissionOverrides() {
        val fakePref = FakeDataPreferenceWithPermissions()
        val adapter = ApiPreferenceAdapter.create(context, fakePref)

        // Verify permission overrides delegate
        assertThat(adapter.getReadPermissions(context))
            .isEqualTo(Permissions.allOf("read_permission"))
        assertThat(adapter.getWritePermissions(context))
            .isEqualTo(Permissions.allOf("write_permission"))
    }

    @Test
    fun testAdapter_ScreenInheritance() {
        val parentScreen = FakeParentScreen()
        val fakePref = FakeDataPreferenceWithMetadata()
        val childPref = ApiPreferenceAdapter.create(context, fakePref, parentScreen)

        // Verify child preference inherits parent screen permissions
        assertThat(childPref.screenPermissions).isEqualTo(Permissions.allOf("parent_permission"))
        assertThat(childPref.screenPermissions).isEqualTo(parentScreen.screenPermissions)

        // Verify child preference inherits parent screen preconditions
        assertThat(childPref.screenPreconditions).hasSize(1)
        assertThat(childPref.screenPreconditions[0].getDescription(context))
            .isEqualTo("Parent screen precondition")
        assertThat(childPref.screenPreconditions).isEqualTo(parentScreen.screenPreconditions)
    }

    @Test
    fun testAdapter_PreferenceWritePermitMapping() {
        runBlocking {
            val fakePref = FakeWritePermitPreference()
            val adapter =
                ApiPreferenceAdapter.create(context, fakePref) as ApiPreference<Boolean, Boolean>

            assertThat(adapter.set).isNotNull()
            assertThat(adapter.set?.valuePreconditions).hasSize(1)
            val precondition = adapter.set!!.valuePreconditions[0]
            assertThat(precondition.getDescription(context))
                .isEqualTo("Legacy getWritePermit check")

            val opContext =
                ApiOperationContext(
                    context = context,
                    apiContext = mock<ApiContext>(),
                    parameters = ValidatedKeyParameters.EMPTY,
                )

            // Allowed by default (permitVal = ALLOW)
            assertThat(precondition.evaluate(opContext, true)).isEqualTo(Allowed)

            // Disallowed should return Custom with enabled description
            fakePref.permitVal = ReadWritePermit.DISALLOW
            val result = precondition.evaluate(opContext, true)
            assertThat(result).isInstanceOf(Custom::class.java)
            assertThat((result as Custom).getReason(context)).isEqualTo("Fake enabled description")

            // Disallowed with empty description should return default message
            fakePref.enabledDescVal = ""
            val resultEmptyDesc = precondition.evaluate(opContext, true)
            assertThat(resultEmptyDesc).isInstanceOf(Custom::class.java)
            assertThat((resultEmptyDesc as Custom).getReason(context)).isEqualTo("Write disallowed")
        }
    }

    @Test
    fun testAdapter_GeneralWritePermitPrecedenceInValuePreconditions() {
        runBlocking {
            val fakePref = FakeWritePermitPreference()

            // Set 3-param general permit to ALLOW, while 4-param permit is DISALLOW
            fakePref.generalPermitVal = ReadWritePermit.ALLOW
            fakePref.permitVal = ReadWritePermit.DISALLOW

            val adapter =
                ApiPreferenceAdapter.create(context, fakePref) as ApiPreference<Boolean, Boolean>

            // When general 3-param write permit is non-null, valuePreconditions should be empty
            assertThat(adapter.set!!.valuePreconditions).isEmpty()
        }
    }

    @Test
    fun testAdapter_GeneralWritePermitMapping() {
        runBlocking {
            val fakePref = FakeWritePermitPreference()
            val adapter =
                ApiPreferenceAdapter.create(context, fakePref) as ApiPreference<Boolean, Boolean>

            val mockApiContext = mock<ApiContext>()
            ShadowBinder.setCallingPid(123)
            ShadowBinder.setCallingUid(456)

            // If general permit is null, should default to base permit (ALLOW since supportsWrite
            // is true and no preconditions)
            fakePref.generalPermitVal = null
            assertThat(adapter.getWritePermit(context, mockApiContext))
                .isEqualTo(ReadWritePermit.ALLOW)

            // If general permit is DISALLOW, should return DISALLOW
            fakePref.generalPermitVal = ReadWritePermit.DISALLOW
            assertThat(adapter.getWritePermit(context, mockApiContext))
                .isEqualTo(ReadWritePermit.DISALLOW)

            // If general permit is ALLOW, should return ALLOW
            fakePref.generalPermitVal = ReadWritePermit.ALLOW
            assertThat(adapter.getWritePermit(context, mockApiContext))
                .isEqualTo(ReadWritePermit.ALLOW)
        }
    }

    @Test
    fun testAdapter_TypeMapping() {
        // Boolean (object & primitive) maps to AnyBoolean
        val fakeBool = FakePreferenceWithType(Boolean::class.javaObjectType)
        assertThat(ApiPreferenceAdapter.create(context, fakeBool).type).isEqualTo(AnyBoolean)
        val fakeBoolPrimitive = FakePreferenceWithType(Boolean::class.java)
        assertThat(ApiPreferenceAdapter.create(context, fakeBoolPrimitive).type)
            .isEqualTo(AnyBoolean)

        // String & CharSequence map to AnyString
        val fakeStr = FakePreferenceWithType(String::class.java)
        assertThat(ApiPreferenceAdapter.create(context, fakeStr).type).isEqualTo(AnyString)
        val fakeCharSequence = FakePreferenceWithType(CharSequence::class.javaObjectType)
        assertThat(ApiPreferenceAdapter.create(context, fakeCharSequence).type).isEqualTo(AnyString)

        // Int (object & primitive) maps to AnyInt
        val fakeInt = FakePreferenceWithType(Int::class.javaObjectType)
        assertThat(ApiPreferenceAdapter.create(context, fakeInt).type).isEqualTo(AnyInt)
        val fakeIntPrimitive = FakePreferenceWithType(Int::class.java)
        assertThat(ApiPreferenceAdapter.create(context, fakeIntPrimitive).type).isEqualTo(AnyInt)

        // IntRangeValuePreference maps dynamically to IntInRange
        val fakeIntRange = FakeIntRangePreference()
        val adapterIntRange = ApiPreferenceAdapter.create(context, fakeIntRange)
        assertThat(adapterIntRange.type).isInstanceOf(IntInRange::class.java)
        val rangeType = adapterIntRange.type as IntInRange
        assertThat(rangeType.min).isEqualTo(10)
        assertThat(rangeType.max).isEqualTo(50)
        assertThat(rangeType.step).isEqualTo(5)
    }

    class FakeRestrictedPreference : PersistentPreference<Boolean>, PreferenceRestrictionProvider {
        override val key = "restricted_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true

        var isRestrictedVal = false

        override fun isRestricted(context: Context) = isRestrictedVal
    }

    class FakeEnabledPreference : PersistentPreference<Boolean> {
        override val key = "enabled_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true

        var isEnabledVal = true

        override fun getEnabledDescription() = "Fake enabled description"

        override fun getEnabledStability() = Stability.UNSTABLE

        override fun isEnabled(context: Context) = isEnabledVal
    }

    class FakeAvailablePreference : PersistentPreference<Boolean>, PreferenceAvailabilityProvider {
        override val key = "avail_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true

        var isAvailableVal = true

        override val availabilityDescription = "Fake availability description"

        override fun getAvailabilityStability() = Stability.STABLE_UNTIL_APK_UPDATE

        override fun isAvailable(context: Context) = isAvailableVal
    }

    class FakeMultiplePreconditionsPreference :
        PersistentPreference<Boolean>,
        PreferenceAvailabilityProvider,
        PreferenceRestrictionProvider {
        override val key = "multi_preconditions_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true

        var isAvailableVal = true
        var isEnabledVal = true
        var isRestrictedVal = false

        override val availabilityDescription = "Fake availability description"

        override fun getAvailabilityStability() = Stability.STABLE_UNTIL_APK_UPDATE

        override fun isAvailable(context: Context) = isAvailableVal

        override fun getEnabledDescription() = "Fake enabled description"

        override fun getEnabledStability() = Stability.UNSTABLE

        override fun isEnabled(context: Context) = isEnabledVal

        override fun isRestricted(context: Context) = isRestrictedVal
    }

    class FakeWarningPreference : PersistentPreference<Boolean>, PreferenceSetWarningProvider {
        override val key = "warning_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true

        override val setWarning =
            WarningInfo(
                preconditionsDescription = "Preconditions description",
                warningMessage = "Fake warning message",
            )
    }

    class FakeDataPreferenceWithStorage : PersistentPreference<Boolean> {
        override val key = "data_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true

        val fakeStorage: KeyValueStore =
            object : NoOpKeyedObservable<String>(), KeyValueStore {
                private val map = mutableMapOf<String, Any?>()

                override fun contains(key: String) = map.containsKey(key)

                override fun <T : Any> getValue(key: String, valueType: Class<T>): T? =
                    map[key] as? T

                override fun <T : Any> getDefaultValue(key: String, valueType: Class<T>): T? = null

                override fun <T : Any> setValue(key: String, valueType: Class<T>, value: T?) {
                    map[key] = value
                }
            }

        override fun storage(context: Context) = fakeStorage
    }

    class FakeDataPreferenceWithMetadata : PersistentPreference<Boolean> {
        override val key = "metadata_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true
        override val sensitivityLevel = SensitivityLevel.DEEP_LINK_ONLY

        override fun tags(context: Context) = arrayOf("pref_tag")
    }

    class FakeDataPreferenceWithPermissions : PersistentPreference<Boolean> {
        override val key = "perm_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true

        override fun getReadPermissions(context: Context) = Permissions.allOf("read_permission")

        override fun getWritePermissions(context: Context) = Permissions.allOf("write_permission")
    }

    class FakePreferenceWithType(clazz: Class<*>) : PersistentPreference<Any> {
        override val key = "type_pref"
        override val purpose = 0
        override val valueType = clazz as Class<Any>
        override val supportsWrite = true
    }

    class FakeParentScreen :
        PreferencesApiScreen(
            key = "parent_screen",
            topLevelSettingsCategory = Category.SYSTEM,
            purpose = 0,
        ) {
        init {
            screenPermissions = Permissions.allOf("parent_permission")
            screenPreconditions.add(
                PreconditionConfig(description = "Parent screen precondition", check = { Allowed })
            )
        }

        override fun getPreferenceHierarchy(context: Context, coroutineScope: CoroutineScope) =
            preferenceHierarchy(context) { +FakeDataPreferenceWithMetadata() }
    }

    class FakeIntRangePreference : IntRangeValuePreference {
        override val key = "range_pref"
        override val purpose = 0
        override val supportsWrite = true

        override fun getMinValue(context: Context) = 10

        override fun getMaxValue(context: Context) = 50

        override fun getIncrementStep(context: Context) = 5
    }

    class FakeWritePermitPreference : PersistentPreference<Boolean> {
        override val key = "write_permit_pref"
        override val purpose = 0
        override val valueType = Boolean::class.javaObjectType
        override val supportsWrite = true

        var permitVal = ReadWritePermit.ALLOW
        var generalPermitVal: Int? = null
        var enabledDescVal = "Fake enabled description"

        override fun getWritePermit(context: Context, callingPid: Int, callingUid: Int): Int? =
            generalPermitVal

        override fun getWritePermit(
            context: Context,
            value: Boolean?,
            callingPid: Int,
            callingUid: Int,
        ): Int = permitVal

        override fun getEnabledDescription() = enabledDescVal
    }
}
