/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.permission.access

import android.annotation.IntDef
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.os.UserHandle
import android.util.AtomicFile
import android.util.Slog
import android.util.SparseLongArray
import com.android.internal.annotations.GuardedBy
import com.android.modules.utils.BinaryXmlPullParser
import com.android.modules.utils.BinaryXmlSerializer
import com.android.server.IoThread
import com.android.server.permission.access.collection.*
import com.android.server.permission.access.immutable.*
import com.android.server.permission.access.util.PermissionApex
import com.android.server.permission.access.util.parseBinaryXml
import com.android.server.permission.access.util.readWithReserveCopy
import com.android.server.permission.access.util.serializeBinaryXml
import com.android.server.permission.access.util.writeWithReserveCopy
import java.io.File
import java.io.FileNotFoundException

class AccessPersistence(private val policy: AccessPolicy) {
    private val scheduleLock = Any()
    @GuardedBy("scheduleLock")
    private val pendingMutationTimesMillis = MutableIntMap<SparseLongArray>()
    @GuardedBy("scheduleLock")
    private val pendingStates = MutableIntMap<MutableIntMap<AccessState>>()
    @GuardedBy("scheduleLock") private lateinit var writeHandler: WriteHandler

    private val writeLock = Any()

    fun initialize() {
        writeHandler = WriteHandler(IoThread.getHandler().looper)
    }

    /**
     * Reads the state either from the disk or migrate legacy data when the data files are missing.
     */
    fun read(state: MutableAccessState) {
        readPermissionSystemState(state)
        state.externalState.userIds.forEachIndexed { _, userId ->
            readPermissionUserState(state, userId)
        }
        readAppInteractionSystemState(state)
        state.externalState.userIds.forEachIndexed { _, userId ->
            readAppInteractionUserState(state, userId)
        }
    }

    private fun readPermissionSystemState(state: MutableAccessState) {
        val fileExists = permissionSystemFile.parse {
            with(policy) { parsePermissionSystemState(state) }
        }

        if (!fileExists) {
            policy.migratePermissionSystemState(state)
            state.permissionSystemState.write(state, UserHandle.USER_ALL)
        }
    }

    private fun readPermissionUserState(state: MutableAccessState, userId: Int) {
        val fileExists =
            getPermissionUserFile(userId).parse {
                with(policy) { parsePermissionUserState(state, userId) }
            }

        if (!fileExists) {
            policy.migratePermissionUserState(state, userId)
            state.permissionUserStates[userId]!!.write(state, userId)
        }
    }

    private fun readAppInteractionSystemState(state: MutableAccessState) {
        val fileExists = appInteractionSystemFile.parse {
            with(policy) { parseAppInteractionSystemState(state) }
        }

        if (!fileExists) {
            policy.migrateAppInteractionSystemState(state)
            state.appInteractionSystemState.write(state, UserHandle.USER_ALL)
        }
    }

    private fun readAppInteractionUserState(state: MutableAccessState, userId: Int) {
        val fileExists =
            getAppInteractionUserFile(userId).parse {
                with(policy) { parseAppInteractionUserState(state, userId) }
            }

        if (!fileExists) {
            policy.migrateAppInteractionUserState(state, userId)
            state.appInteractionUserStates[userId]!!.write(state, userId)
        }
    }

    /**
     * @return {@code true} if the file is successfully read from the disk; {@code false} if the
     *   file doesn't exist yet.
     */
    private inline fun File.parse(block: BinaryXmlPullParser.() -> Unit): Boolean =
        try {
            AtomicFile(this).readWithReserveCopy { it.parseBinaryXml(block) }
            true
        } catch (e: FileNotFoundException) {
            Slog.i(LOG_TAG, "$this not found")
            false
        } catch (e: Exception) {
            throw IllegalStateException("Failed to read $this", e)
        }

    fun write(state: AccessState) {
        state.permissionSystemState.write(state, UserHandle.USER_ALL)
        state.permissionUserStates.forEachIndexed { _, userId, userState ->
            userState.write(state, userId)
        }
        state.appInteractionSystemState.write(state, UserHandle.USER_ALL)
        state.appInteractionUserStates.forEachIndexed { _, userId, userState ->
            userState.write(state, userId)
        }
    }

    private fun WritableState.write(state: AccessState, userId: Int) {
        val stateType = stateType
        when (val writeMode = writeMode) {
            WriteMode.NONE -> {}
            WriteMode.ASYNCHRONOUS -> {
                synchronized(scheduleLock) {
                    // Passing stateType as obj is fine because JVM is guaranteed to cache integer
                    // objects in [-128, 127] when autoboxing.
                    writeHandler.removeMessages(userId, stateType)
                    pendingStates.getOrPut(stateType) { MutableIntMap() }[userId] = state
                    // SystemClock.uptimeMillis() is used in Handler.sendMessageDelayed().
                    val currentTimeMillis = SystemClock.uptimeMillis()
                    val pendingTimes =
                        pendingMutationTimesMillis.getOrPut(stateType) { SparseLongArray() }
                    val pendingMutationTimeMillis =
                        pendingTimes.getOrPut(userId) { currentTimeMillis }
                    val currentDelayMillis = currentTimeMillis - pendingMutationTimeMillis
                    val message = writeHandler.obtainMessage(userId, stateType)
                    if (currentDelayMillis > MAX_WRITE_DELAY_MILLIS) {
                        message.sendToTarget()
                    } else {
                        val newDelayMillis =
                            WRITE_DELAY_TIME_MILLIS.coerceAtMost(
                                MAX_WRITE_DELAY_MILLIS - currentDelayMillis
                            )
                        writeHandler.sendMessageDelayed(message, newDelayMillis)
                    }
                }
            }
            WriteMode.SYNCHRONOUS -> {
                synchronized(scheduleLock) {
                    pendingStates.getOrPut(stateType) { MutableIntMap() }[userId] = state
                }
                writePendingState(userId, stateType)
            }
            else -> error(writeMode)
        }
    }

    private fun writePendingState(userId: Int, @StateType stateType: Int) {
        synchronized(writeLock) {
            val state: AccessState?
            synchronized(scheduleLock) {
                pendingMutationTimesMillis[stateType]?.let { it -= userId }
                state = pendingStates[stateType]?.remove(userId)
                writeHandler.removeMessages(userId, stateType)
            }
            if (state == null) {
                return
            }
            when (stateType) {
                STATE_TYPE_PERMISSION ->
                    if (userId == UserHandle.USER_ALL) {
                        writePermissionSystemState(state)
                    } else {
                        writePermissionUserState(state, userId)
                    }
                STATE_TYPE_APP_INTERACTION ->
                    if (userId == UserHandle.USER_ALL) {
                        writeAppInteractionSystemState(state)
                    } else {
                        writeAppInteractionUserState(state, userId)
                    }
                else -> error(stateType)
            }
        }
    }

    private fun writePermissionSystemState(state: AccessState) {
        permissionSystemFile.serialize { with(policy) { serializePermissionSystemState(state) } }
    }

    private fun writePermissionUserState(state: AccessState, userId: Int) {
        getPermissionUserFile(userId).serialize {
            with(policy) { serializePermissionUserState(state, userId) }
        }
    }

    private fun writeAppInteractionSystemState(state: AccessState) {
        appInteractionSystemFile.serialize {
            with(policy) { serializeAppInteractionSystemState(state) }
        }
    }

    private fun writeAppInteractionUserState(state: AccessState, userId: Int) {
        getAppInteractionUserFile(userId).serialize {
            with(policy) { serializeAppInteractionUserState(state, userId) }
        }
    }

    private inline fun File.serialize(block: BinaryXmlSerializer.() -> Unit) {
        try {
            AtomicFile(this).writeWithReserveCopy { it.serializeBinaryXml(block) }
        } catch (e: Exception) {
            Slog.e(LOG_TAG, "Failed to serialize $this", e)
        }
    }

    private val permissionSystemFile: File
        get() = File(PermissionApex.systemDataDirectory, PERMISSION_FILE_NAME)

    private fun getPermissionUserFile(userId: Int): File =
        File(PermissionApex.getUserDataDirectory(userId), PERMISSION_FILE_NAME)

    private val appInteractionSystemFile: File
        get() = File(PermissionApex.systemDataDirectory, APP_INTERACTION_FILE_NAME)

    private fun getAppInteractionUserFile(userId: Int): File =
        File(PermissionApex.getUserDataDirectory(userId), APP_INTERACTION_FILE_NAME)

    @Retention(AnnotationRetention.SOURCE)
    @IntDef(value = [STATE_TYPE_PERMISSION, STATE_TYPE_APP_INTERACTION])
    annotation class StateType

    companion object {
        private val LOG_TAG = AccessPersistence::class.java.simpleName

        private const val PERMISSION_FILE_NAME = "access.abx"
        private const val APP_INTERACTION_FILE_NAME = "app_interaction.abx"

        private const val WRITE_DELAY_TIME_MILLIS = 1000L
        private const val MAX_WRITE_DELAY_MILLIS = 2000L

        const val STATE_TYPE_PERMISSION = 1
        const val STATE_TYPE_APP_INTERACTION = 2
    }

    private inner class WriteHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(message: Message) {
            val userId = message.what
            @StateType val stateType = message.obj as Int
            writePendingState(userId, stateType)
        }
    }
}
