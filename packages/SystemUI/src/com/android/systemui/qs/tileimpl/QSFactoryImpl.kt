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

package com.android.systemui.qs.tileimpl

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.plugins.qs.QSFactory
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.qs.pipeline.shared.QSPipelineFlagsRepository
import com.android.systemui.qs.tiles.base.ui.model.NewQSTileFactory
import dagger.Lazy
import javax.inject.Inject

/**
 * Delegate factory that decides whether to use [NewQSTileFactory] or [LegacyQSFactoryImpl] based on
 * feature flags.
 */
@SysUISingleton
class QSFactoryImpl
@Inject
constructor(
    private val newQsTileFactoryLazy: Lazy<NewQSTileFactory>,
    private val legacyQsFactory: LegacyQSFactoryImpl,
    private val featureFlags: QSPipelineFlagsRepository,
) : QSFactory {

    override fun createTile(tileSpec: String): QSTile? {
        return if (featureFlags.tilesEnabled) {
            newQsTileFactoryLazy.get().createTile(tileSpec)
        } else {
            null
        } ?: legacyQsFactory.createTile(tileSpec)
    }
}
