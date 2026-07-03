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
import com.android.settingslib.datastore.ApiContext
import com.android.settingslib.metadata.PreferenceHierarchy
import com.android.settingslib.metadata.PreferenceHierarchyNode
import com.android.settingslib.metadata.PreferenceScreenMetadata
import com.android.settingslib.metadata.PreferenceScreenRegistry
import com.android.settingslib.metadata.isExposable
import com.android.settingslib.metadata.preferencesapi.ApiPreference
import kotlinx.coroutines.CoroutineScope
import android.os.Build
import androidx.annotation.RequiresApi

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
class TypeSpecsResolver(
    private val context: Context,
    private val apiContext: ApiContext
) {
    suspend fun resolve(
        request: GetTypeSpecsRequest,
        scope: CoroutineScope
    ): Set<TypeSpecDefinitionResponse> {
        val resolvedSpecs = mutableSetOf<TypeSpecDefinitionResponse>()

        for (filter in request.filter) {
            if (filter.screenKey != null) {
                resolveScreenTypes(filter.screenKey, resolvedSpecs, scope)
            }
            if (filter.key != null) {
                PreferenceScreenRegistry
                    .apiPreferenceScreenFactories
                    .forEachKeyAsync { screenKey ->
                        resolveScreenTypesForKey(
                            screenKey,
                            filter.key,
                            resolvedSpecs,
                            scope,
                        )
                    }
            }
            if (filter.preferenceKey != null) {
                PreferenceScreenRegistry
                    .apiPreferenceScreenFactories
                    .forEachKeyAsync { screenKey ->
                        resolvePreferenceTypesForPreferenceKey(
                            screenKey,
                            filter.preferenceKey,
                            resolvedSpecs,
                            scope,
                        )
                    }
            }
        }

        if (request.filter.isEmpty() || request.filter == GetTypeSpecsFilter.allKeysAllParameters()) {
            PreferenceScreenRegistry.apiPreferenceScreenFactories.forEachKeyAsync { screenKey ->
                resolveScreenTypes(screenKey, resolvedSpecs, scope)
            }
        }

        return resolvedSpecs
    }

    private suspend fun resolveScreenTypes(
        screenKey: String,
        outSpecs: MutableSet<TypeSpecDefinitionResponse>,
        scope: CoroutineScope
    ) {
        val screenMetadata = PreferenceScreenRegistry
            .createScreenInstanceForMetadata(context, screenKey, apiContext)
            ?: return
        if (!screenMetadata.isExposable(context)) return

        val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
        keyParamsSchema?.toParametersSchema(context, apiContext, outSpecs)

        val hierarchy = screenMetadata.getPreferenceHierarchy(context, scope)
        collectScreenTypes(hierarchy, outSpecs)
    }

    private suspend fun collectScreenTypes(
        node: PreferenceHierarchyNode,
        outSpecs: MutableSet<TypeSpecDefinitionResponse>
    ) {
        if (node is PreferenceHierarchy) {
            node.forEachAsync { child ->
                collectScreenTypes(child, outSpecs)
            }
        } else {
            val metadata = node.metadata
            if (metadata !is PreferenceScreenMetadata && metadata is ApiPreference<*, *>) {
                outSpecs.add(metadata.type.toTypeSpecResponse(context, apiContext))
            }
        }
    }

    private suspend fun resolveScreenTypesForKey(
        screenKey: String,
        targetKey: String,
        outSpecs: MutableSet<TypeSpecDefinitionResponse>,
        scope: CoroutineScope
    ) {
        val screenMetadata =
            PreferenceScreenRegistry.createScreenInstanceForMetadata(context, screenKey, apiContext)
                ?: return
        if (!screenMetadata.isExposable(context)) return

        val keyParamsSchema = PreferenceScreenRegistry.getScreenParametersSchema(screenKey)
        if (keyParamsSchema != null) {
            for ((_, def) in keyParamsSchema.schema) {
                if (def.type.getKey() == targetKey) {
                    outSpecs.add(def.type.toTypeSpecResponse(context, apiContext))
                }
            }
        }

        val hierarchy = screenMetadata.getPreferenceHierarchy(context, scope)
        collectScreenTypesForKey(hierarchy, targetKey, outSpecs)
    }

    private suspend fun collectScreenTypesForKey(
        node: PreferenceHierarchyNode,
        targetKey: String,
        outSpecs: MutableSet<TypeSpecDefinitionResponse>
    ) {
        if (node is PreferenceHierarchy) {
            node.forEachAsync { child ->
                collectScreenTypesForKey(child, targetKey, outSpecs)
            }
        } else {
            val metadata = node.metadata
            if (metadata !is PreferenceScreenMetadata && metadata is ApiPreference<*, *>) {
                if (metadata.type.getKey() == targetKey) {
                    outSpecs.add(metadata.type.toTypeSpecResponse(context, apiContext))
                }
            }
        }
    }

    private suspend fun resolvePreferenceTypesForPreferenceKey(
        screenKey: String,
        targetPreferenceKey: String,
        outSpecs: MutableSet<TypeSpecDefinitionResponse>,
        scope: CoroutineScope
    ) {
        val screenMetadata =
            PreferenceScreenRegistry.createScreenInstanceForMetadata(context, screenKey, apiContext)
                ?: return
        if (!screenMetadata.isExposable(context)) return

        val hierarchy = screenMetadata.getPreferenceHierarchy(context, scope)
        collectPreferenceTypesForPreferenceKey(hierarchy, targetPreferenceKey, outSpecs)
    }

    private suspend fun collectPreferenceTypesForPreferenceKey(
        node: PreferenceHierarchyNode,
        targetPreferenceKey: String,
        outSpecs: MutableSet<TypeSpecDefinitionResponse>
    ) {
        if (node is PreferenceHierarchy) {
            node.forEachAsync { child ->
                collectPreferenceTypesForPreferenceKey(child, targetPreferenceKey, outSpecs)
            }
        } else {
            val metadata = node.metadata
            if (metadata !is PreferenceScreenMetadata && metadata is ApiPreference<*, *>) {
                if (metadata.key == targetPreferenceKey) {
                    outSpecs.add(metadata.type.toTypeSpecResponse(context, apiContext))
                }
            }
        }
    }
}
