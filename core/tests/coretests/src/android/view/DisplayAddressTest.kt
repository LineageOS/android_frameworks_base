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
package android.view

import android.os.Parcel
import com.google.testing.junit.testparameterinjector.TestParameter
import com.google.testing.junit.testparameterinjector.TestParameterInjector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val BITWISE_PORT = 0x12 and 0xFF

@RunWith(TestParameterInjector::class)
class DisplayAddressTest {

    enum class MatchInternalDisplays(
        val physicalDisplayId1: Long,
        val port1: Int,
        val physicalDisplayId2: Long,
        val port2: Int,
        val matches: Boolean
    ) {
        STABLE_PHYSICAL_MATCH(
            123L, 12, 123L, 99, true
        ),
        STABLE_PHYSICAL_NO_MATCH(
            123L, 12, 456L, 99, false
        ),
        STABLE_PHYSICAL_PORT_MATCH(
            12L, 12, 456L, 12, true
        ),
        STABLE_PHYSICAL_PORT_NO_MATCH_NOT_PORT_ONLY(
            123L, 12, 456L, 12, false
        )
    }

    @Test
    fun testMatchInternalDisplays_stablePhysicalMatch(
        @TestParameter testCase: MatchInternalDisplays
    ) {
        val address1 = DisplayAddress.fromPhysicalDisplayId(
            testCase.physicalDisplayId1, testCase.port1
        )
        val address2 = DisplayAddress.fromPhysicalDisplayId(
            testCase.physicalDisplayId2, testCase.port2
        )

        assertEquals(
            testCase.matches,
            DisplayAddress.matchInternalDisplays(address1, address2)
        )
    }

    @Test
    fun testMatchInternalDisplays_typeMismatch() {
        val physicalDisplayId1 = 123L
        // Creates Physical
        val address1 = DisplayAddress.fromPhysicalDisplayId(physicalDisplayId1)

        val physicalDisplayId2 = 123L
        val port2 = 2
        // Creates StablePhysical
        val address2 =
            DisplayAddress.fromPhysicalDisplayId(physicalDisplayId2, port2)

        assertFalse(DisplayAddress.matchInternalDisplays(address1, address2))
    }


    @Test
    fun testFromPhysicalDisplayId() {
        val physicalDisplayId = 123L
        val port = 12
        val address = DisplayAddress.fromPhysicalDisplayId(physicalDisplayId, port)

        assertTrue(address is DisplayAddress.StablePhysical)
    }

    @Test
    fun testStablePhysical_isParcelable() {
        val originalAddress =
            DisplayAddress.fromPhysicalDisplayId(123L, 45) as DisplayAddress.StablePhysical

        val parcel = Parcel.obtain()
        originalAddress.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)

        val createdFromParcel = DisplayAddress.StablePhysical.CREATOR.createFromParcel(parcel)

        assertEquals(originalAddress.physicalDisplayId, createdFromParcel.physicalDisplayId)
        assertEquals(originalAddress.port, createdFromParcel.port)
        assertEquals(originalAddress, createdFromParcel)
    }
}
