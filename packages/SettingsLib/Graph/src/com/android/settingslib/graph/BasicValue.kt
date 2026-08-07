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

/**
 * Represents a value of a basic type supported by catalyst.
 */
sealed interface BasicValue {
    /** The [BasicType] of this value. */
    val type: BasicType

    /**
     * A [BasicValue] representing a [String].
     *
     * @property value The underlying string value.
     */
    data class StringValue(val value: String) : BasicValue {
        override val type = BasicType.STRING
    }

    /**
     * A [BasicValue] representing an [Int].
     *
     * @property value The underlying integer value.
     */
    data class IntValue(val value: Int) : BasicValue {
        override val type = BasicType.INT
    }

    /**
     * A [BasicValue] representing a [Boolean].
     *
     * @property value The underlying boolean value.
     */
    data class BooleanValue(val value: Boolean) : BasicValue {
        override val type = BasicType.BOOLEAN
    }

    /**
     * A [BasicValue] representing a [Double].
     *
     * @property value The underlying double value.
     */
    data class DoubleValue(val value: Double) : BasicValue {
        override val type = BasicType.DOUBLE
    }

    /**
     * A [BasicValue] representing a [Long].
     *
     * @property value The underlying long value.
     */
    data class LongValue(val value: Long) : BasicValue {
        override val type = BasicType.LONG
    }

    /**
     * A [BasicValue] representing an unknown or unsupported type.
     */
    object UnknownValue : BasicValue {
        override val type = BasicType.UNKNOWN
    }

    companion object {
        /**
         * Creates a [BasicValue] from a [String].
         *
         * @param value The string value.
         * @return A [StringValue] instance.
         */
        fun ofString(value: String): BasicValue = StringValue(value)

        /**
         * Creates a [BasicValue] from an [Int].
         *
         * @param value The integer value.
         * @return An [IntValue] instance.
         */
        fun ofInt(value: Int): BasicValue = IntValue(value)

        /**
         * Creates a [BasicValue] from a [Boolean].
         *
         * @param value The boolean value.
         * @return A [BooleanValue] instance.
         */
        fun ofBoolean(value: Boolean): BasicValue = BooleanValue(value)

        /**
         * Creates a [BasicValue] from a [Double].
         *
         * @param value The double value.
         * @return A [DoubleValue] instance.
         */
        fun ofDouble(value: Double): BasicValue = DoubleValue(value)

        /**
         * Creates a [BasicValue] from a [Long].
         *
         * @param value The long value.
         * @return A [LongValue] instance.
         */
        fun ofLong(value: Long): BasicValue = LongValue(value)

        /**
         * Returns a [BasicValue] representing an unknown value.
         *
         * @return The [UnknownValue] instance.
         */
        fun ofUnknown(): BasicValue = UnknownValue
    }
}
