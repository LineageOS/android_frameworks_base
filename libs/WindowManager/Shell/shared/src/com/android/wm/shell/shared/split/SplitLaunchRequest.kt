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

package com.android.wm.shell.shared.split

import android.app.PendingIntent
import android.content.pm.ShortcutInfo
import android.os.Parcel
import android.os.Parcelable

private const val TYPE_BRANCH = 1
private const val TYPE_LEAF_SHORTCUT = 2
private const val TYPE_LEAF_TASKID = 3
private const val TYPE_LEAF_PENDINGINTENT = 4

/**
 * A sealed class representing a request to launch one or more applications in a split-screen
 * layout. This is the data structure used by clients like Launcher to specify the desired layout.
 */
sealed class SplitLaunchRequest : Parcelable {
    /** The proportional weight of this node within its parent. */
    abstract val weight: Float

    /** Returns a copy of this node with a new weight. */
    abstract fun copyWithWeight(weight: Float): SplitLaunchRequest

    override fun describeContents(): Int = 0

    /** Represents a container for other requests, defining a split. */
    data class Branch(
        val orientation: Int,
        val children: List<SplitLaunchRequest>,
        override val weight: Float = 1.0f
    ) : SplitLaunchRequest() {
        override fun copyWithWeight(weight: Float) = this.copy(weight = weight)

        override fun writeToParcel(parcel: Parcel, flags: Int) {
            parcel.writeInt(TYPE_BRANCH)
            parcel.writeInt(orientation)
            parcel.writeTypedList(children, flags)
            parcel.writeFloat(weight)
        }

        companion object CREATOR : Parcelable.Creator<Branch> {
            override fun createFromParcel(parcel: Parcel): Branch {
                val orientation = parcel.readInt()
                val children = parcel.createTypedArrayList(SplitLaunchRequest.CREATOR)!!
                val weight = parcel.readFloat()
                return Branch(orientation, children, weight)
            }

            override fun newArray(size: Int): Array<Branch?> = arrayOfNulls(size)
        }
    }

    /** Represents a single application to be launched. */
    sealed class Leaf(override val weight: Float) : SplitLaunchRequest() {
        data class ByShortcut(
            val shortcutInfo: ShortcutInfo,
            override val weight: Float = 1.0f
        ) : Leaf(weight) {
            override fun copyWithWeight(weight: Float) = this.copy(weight = weight)

            override fun writeToParcel(parcel: Parcel, flags: Int) {
                parcel.writeInt(TYPE_LEAF_SHORTCUT)
                parcel.writeTypedObject(shortcutInfo, flags)
                parcel.writeFloat(weight)
            }

            companion object CREATOR : Parcelable.Creator<ByShortcut> {
                override fun createFromParcel(parcel: Parcel): ByShortcut {
                    val shortcutInfo = parcel.readTypedObject(ShortcutInfo.CREATOR)!!
                    val weight = parcel.readFloat()
                    return ByShortcut(shortcutInfo, weight)
                }

                override fun newArray(size: Int): Array<ByShortcut?> = arrayOfNulls(size)
            }
        }

        data class ByTaskId(
            val taskId: Int,
            override val weight: Float = 1.0f
        ) : Leaf(weight) {
            override fun copyWithWeight(weight: Float) = this.copy(weight = weight)

            override fun writeToParcel(parcel: Parcel, flags: Int) {
                parcel.writeInt(TYPE_LEAF_TASKID)
                parcel.writeInt(taskId)
                parcel.writeFloat(weight)
            }

            companion object CREATOR : Parcelable.Creator<ByTaskId> {
                override fun createFromParcel(parcel: Parcel): ByTaskId {
                    val taskId = parcel.readInt()
                    val weight = parcel.readFloat()
                    return ByTaskId(taskId, weight)
                }

                override fun newArray(size: Int): Array<ByTaskId?> = arrayOfNulls(size)
            }
        }

        data class ByPendingIntent(
            val pendingIntent: PendingIntent,
            override val weight: Float = 1.0f
        ) : Leaf(weight) {
            override fun copyWithWeight(weight: Float) = this.copy(weight = weight)

            override fun writeToParcel(parcel: Parcel, flags: Int) {
                parcel.writeInt(TYPE_LEAF_PENDINGINTENT)
                parcel.writeTypedObject(pendingIntent, flags)
                parcel.writeFloat(weight)
            }

            companion object CREATOR : Parcelable.Creator<ByPendingIntent> {
                override fun createFromParcel(parcel: Parcel): ByPendingIntent {
                    val pendingIntent = parcel.readTypedObject(PendingIntent.CREATOR)!!
                    val weight = parcel.readFloat()
                    return ByPendingIntent(pendingIntent, weight)
                }

                override fun newArray(size: Int): Array<ByPendingIntent?> = arrayOfNulls(size)
            }
        }
    }

    /**
     * A builder for creating complex SplitLaunchRequest objects.
     *
     * @param orientation The orientation of the split.
     */
    class Builder(private val orientation: Int) {
        private var totalWeight = 0f
        private val children = mutableListOf<SplitLaunchRequest>()

        companion object {
            const val ORIENTATION_VERTICAL = 0
            const val ORIENTATION_HORIZONTAL = 1
        }

        /**
         * Adds a pre-existing node to the layout. This method accepts any `SplitLaunchRequest`
         * subtype (not just a `Branch`) to provide maximum flexibility. This allows a caller to
         * compose layouts from any pre-built request object, whether it's a complex nested layout
         * or a simple, single leaf that was constructed separately.
         *
         * @param weight The proportional weight of the node.
         * @param node The node to add.
         */
        fun addNode(weight: Float, node: SplitLaunchRequest): Builder {
            val weightedNode = node.copyWithWeight(weight)
            children.add(weightedNode)
            totalWeight += weight
            return this
        }

        /**
         * Adds a leaf node (by ShortcutInfo) to the layout.
         *
         * @param weight The proportional weight of the task.
         * @param shortcutInfo The ShortcutInfo to add.
         */
        fun addLeafByShortcut(weight: Float, shortcutInfo: ShortcutInfo): Builder {
            val leaf = Leaf.ByShortcut(shortcutInfo, weight)
            children.add(leaf)
            totalWeight += weight
            return this
        }

        /**
         * Adds a leaf node (by taskId) to the layout.
         *
         * @param weight The proportional weight of the task.
         * @param taskId The taskId to add.
         */
        fun addLeafByTaskId(weight: Float, taskId: Int): Builder {
            val leaf = Leaf.ByTaskId(taskId, weight)
            children.add(leaf)
            totalWeight += weight
            return this
        }

        /**
         * Adds a leaf node (by PendingIntent) to the layout.
         *
         * @param weight The proportional weight of the task.
         * @param pendingIntent The pendingIntent to add.
         */
        fun addLeafByPendingIntent(weight: Float, pendingIntent: PendingIntent): Builder {
            val leaf = Leaf.ByPendingIntent(pendingIntent, weight)
            children.add(leaf)
            totalWeight += weight
            return this
        }

        /** Builds the SplitLaunchRequest. */
        fun build(): SplitLaunchRequest {
            val finalChildren = if (totalWeight > 1.0f) {
                // Normalize weights if they exceed 1.0
                children.map { child ->
                    child.copyWithWeight(child.weight / totalWeight)
                }
            } else {
                children
            }
            return Branch(orientation, finalChildren)
        }
    }

    companion object CREATOR : Parcelable.Creator<SplitLaunchRequest> {
        override fun createFromParcel(parcel: Parcel): SplitLaunchRequest {
            return when (val type = parcel.readInt()) {
                TYPE_BRANCH -> Branch.createFromParcel(parcel)
                TYPE_LEAF_SHORTCUT -> Leaf.ByShortcut.createFromParcel(parcel)
                TYPE_LEAF_TASKID -> Leaf.ByTaskId.createFromParcel(parcel)
                TYPE_LEAF_PENDINGINTENT -> Leaf.ByPendingIntent.createFromParcel(parcel)
                else -> throw IllegalArgumentException("Unknown SplitLaunchRequest type: $type")
            }
        }

        override fun newArray(size: Int): Array<SplitLaunchRequest?> = arrayOfNulls(size)
    }
}