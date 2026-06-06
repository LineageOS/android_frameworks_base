/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.systemui.qs.tileimpl

import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.plugins.qs.QSFactory
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.external.CustomTile
import dagger.Lazy
import javax.inject.Inject
import javax.inject.Provider

@SysUISingleton
open class LegacyQSFactoryImpl
@Inject
constructor(
    private val qsHostLazy: Lazy<QSHost>,
    private val customTileFactoryProvider: Provider<CustomTile.Factory>,
    protected val tileMap: Map<String, @JvmSuppressWildcards Provider<QSTileImpl<*>>>,
) : QSFactory {

    override fun createTile(tileSpec: String): QSTile? {
        val tile = createTileInternal(tileSpec)
        if (tile != null) {
            tile.initialize()
            tile.postStale() // Tile was just created, must be stale.
            tile.tileSpec = tileSpec
        }
        return tile
    }

    protected open fun createTileInternal(tileSpec: String): QSTileImpl<*>? {
        // Stock tiles.
        if (tileMap.containsKey(tileSpec)) {
            return tileMap[tileSpec]?.get()
        }

        // Custom tiles
        if (tileSpec.startsWith(CustomTile.PREFIX)) {
            return CustomTile.create(
                customTileFactoryProvider.get(),
                tileSpec,
                qsHostLazy.get().userContext,
            )
        }

        // Broken tiles.
        Log.w(TAG, "No stock tile spec: $tileSpec")
        return null
    }

    companion object {
        private const val TAG = "LegacyQSFactory"
    }
}
