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
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ModelConvertersTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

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
        assertThat(screenDef.permissions).isEqualTo(PermissionRequirement.permission("android.permission.TEST_PERMISSION"))
        assertThat(screenDef.preconditions).hasSize(1)
        val precondition = screenDef.preconditions.first()
        assertThat(precondition.key).isEqualTo("test_precondition")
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

        assertThat(screenDef.permissions)
            .isEqualTo(PermissionRequirement.permission("android.permission.READ_SYSTEM_PREFERENCES"))
        assertThat(screenDef.preconditions).isEmpty()
    }
}
