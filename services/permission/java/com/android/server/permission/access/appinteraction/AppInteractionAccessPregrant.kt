/*
 * Copyright (C) 2025 The Android Open Source Project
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

@file:Suppress("ktlint:standard:no-wildcard-imports")

package com.android.server.permission.access.appinteraction

import android.app.AppInteractionManager.ACCESS_FLAG_PREGRANTED
import android.os.Build
import android.os.Environment
import android.util.AtomicFile
import android.util.Slog
import android.util.Xml
import com.android.server.permission.access.MutateStateScope
import com.android.server.permission.access.collection.*
import com.android.server.permission.access.util.forEachTag
import com.android.server.permission.access.util.getAttributeValueOrThrow
import com.android.server.permission.access.util.tagName
import java.io.File
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets
import kotlin.collections.set
import org.xmlpull.v1.XmlPullParser

class AppInteractionAccessPregrant(private val service: AppInteractionAccessService) {
    fun MutateStateScope.applyIfNeeded(userId: Int) {
        val userState = oldState.userStates[userId] ?: return
        if (userState.appInteractionAccessPregrantFingerprint == Build.FINGERPRINT) {
            if (DEBUG) {
                Slog.i(
                    LOG_TAG,
                    "No change to fingerprint " +
                        "${userState.appInteractionAccessPregrantFingerprint} for user $userId",
                )
            }
            return
        }
        for ((interactorPackageName, targets) in parseAppInteractionPregrantFiles()) {
            val packageStates = oldState.externalState.packageStates
            if (packageStates[interactorPackageName]?.isSystem != true) {
                // only system apps can be pregranted app interaction access
                continue
            }
            for (targetPackageName in targets) {
                if (packageStates[targetPackageName]?.isSystem != true) {
                    // only system apps can be targets for app interaction pregrants
                    continue
                }
                service.updateAccessFlags(
                    interactorPackageName,
                    userId,
                    targetPackageName,
                    userId,
                    ACCESS_FLAG_PREGRANTED,
                    ACCESS_FLAG_PREGRANTED,
                )
                if (DEBUG) {
                    Slog.i(
                        LOG_TAG,
                        "Applied app interaction access pregrant for " +
                            "$interactorPackageName with target $targetPackageName on user $userId",
                    )
                }
            }
        }
        if (DEBUG) {
            Slog.i(
                LOG_TAG,
                "Updating fingerprint from ${userState.appInteractionAccessPregrantFingerprint}" +
                    " to ${Build.FINGERPRINT} on user $userId",
            )
        }
        newState.mutateUserState(userId)!!.appInteractionAccessPregrantFingerprint =
            Build.FINGERPRINT
    }

    private fun parseAppInteractionPregrantFiles(): Map<String, List<String>> {
        if (DEBUG) {
            Slog.i(LOG_TAG, "Parsing app interaction access pregrant files...")
        }
        val pregrants = mutableMapOf<String, MutableList<String>>()
        pregrantFiles.forEachIndexed { _, file ->
            if (DEBUG) {
                Slog.i(LOG_TAG, "Parsing app interaction access pregrant file $file")
            }
            if (!file.path.endsWith(".xml")) {
                Slog.w(LOG_TAG, "Non-xml file $file in ${file.getParent()} directory, ignoring")
                return@forEachIndexed
            }
            file.parse { parseAppInteractionPregrants(pregrants) }
        }
        return pregrants
    }

    /**
     * @return {@code true} if the file is successfully read from the disk; {@code false} if the
     *   file doesn't exist yet.
     */
    private inline fun File.parse(block: XmlPullParser.() -> Unit) =
        try {
            AtomicFile(this).openRead().use {
                Xml.newPullParser().apply {
                    setInput(it, StandardCharsets.UTF_8.name())
                    block()
                }
            }
        } catch (_: FileNotFoundException) {
            Slog.i(LOG_TAG, "$this not found")
        } catch (e: Exception) {
            throw IllegalStateException("Failed to read $this", e)
        }

    private val pregrantFiles: List<File> by
        lazy(LazyThreadSafetyMode.NONE) {
            buildList {
                var directory = File(Environment.getRootDirectory(), DIRECTORY_PATH)
                if (directory.isDirectory() && directory.canRead()) {
                    addAll(directory.listFiles())
                }
                directory = File(Environment.getVendorDirectory(), DIRECTORY_PATH)
                if (directory.isDirectory() && directory.canRead()) {
                    addAll(directory.listFiles())
                }
                directory = File(Environment.getOdmDirectory(), DIRECTORY_PATH)
                if (directory.isDirectory() && directory.canRead()) {
                    addAll(directory.listFiles())
                }
                directory = File(Environment.getProductDirectory(), DIRECTORY_PATH)
                if (directory.isDirectory() && directory.canRead()) {
                    addAll(directory.listFiles())
                }
                directory = File(Environment.getSystemExtDirectory(), DIRECTORY_PATH)
                if (directory.isDirectory() && directory.canRead()) {
                    addAll(directory.listFiles())
                }
                directory = File(Environment.getOemDirectory(), DIRECTORY_PATH)
                if (directory.isDirectory() && directory.canRead()) {
                    addAll(directory.listFiles())
                }
            }
        }

    private fun XmlPullParser.parseAppInteractionPregrants(
        pregrants: MutableMap<String, MutableList<String>>
    ) {
        forEachTag {
            if (DEBUG) {
                Slog.i(LOG_TAG, "Parsing app interaction access pregrant for top level tag $name")
            }
            when (tagName) {
                TAG_PREGRANTS -> parseAppInteractionInteractor(pregrants)
                else -> Slog.w(LOG_TAG, "Unknown tag $name")
            }
        }
    }

    private fun XmlPullParser.parseAppInteractionInteractor(
        pregrants: MutableMap<String, MutableList<String>>
    ) {
        forEachTag {
            when (tagName) {
                TAG_INTERACTOR -> {
                    val interactorPackageName = getAttributeValueOrThrow(ATTR_PACKAGE)
                    val targets = pregrants.getOrPut(interactorPackageName) { mutableListOf() }
                    parseAppInteractionTargets(targets)
                    pregrants[interactorPackageName] = targets
                    if (DEBUG) {
                        Slog.i(
                            LOG_TAG,
                            "Parsed app interaction access pregrant for " +
                                "$interactorPackageName, with targets $targets",
                        )
                    }
                }
                else -> Slog.w(LOG_TAG, "Unknown tag $name under $TAG_PREGRANTS")
            }
        }
    }

    private fun XmlPullParser.parseAppInteractionTargets(pregrants: MutableList<String>) {
        forEachTag {
            when (tagName) {
                TAG_TARGET -> pregrants.add(getAttributeValueOrThrow(ATTR_PACKAGE))
                else -> Slog.w(LOG_TAG, "Unknown tag $name under $TAG_INTERACTOR")
            }
        }
    }

    companion object {
        private const val DEBUG = false

        private const val LOG_TAG = "AppInteractionPregrant"

        private const val DIRECTORY_PATH = "etc/app-interaction-access-pregrants"

        private const val TAG_PREGRANTS = "pregrants"
        private const val TAG_INTERACTOR = "interactor"
        private const val TAG_TARGET = "target"
        private const val ATTR_PACKAGE = "package"
    }
}
