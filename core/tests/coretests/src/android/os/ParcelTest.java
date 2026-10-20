/*
 * Copyright (C) 2019 The Android Open Source Project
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

package android.os;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import static libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;

import android.compat.testing.PlatformCompatChangeRule;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

import java.util.ArrayList;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ParcelTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    /** Lets individual tests toggle {@code PARCEL_HARDENING}. Device only. */
    @Rule
    public final TestRule mCompatChangeRule = new PlatformCompatChangeRule();

    private static final int WORK_SOURCE_1 = 1000;
    private static final int WORK_SOURCE_2 = 1002;
    private static final String INTERFACE_TOKEN_1 = "IBinder interface token";
    private static final String INTERFACE_TOKEN_2 = "Another IBinder interface token";

    /**
     * Compat change id of {@code Parcel.PARCEL_HARDENING}, which is private to {@link Parcel}. When
     * enabled, a length mismatch fails closed instead of being ignored.
     */
    private static final long PARCEL_HARDENING = 416031865L;

    private static final String KEY_CORRUPTED = "corrupted";
    private static final String EXPECTED_NEXT_VALUE = "next";

    @Test
    public void testIsForRpc() {
        Parcel p = Parcel.obtain();
        assertEquals(false, p.isForRpc());
        p.recycle();
    }

    @Test
    public void testCallingWorkSourceUidAfterWrite() {
        Parcel p = Parcel.obtain();
        // Method does not throw if replaceCallingWorkSourceUid is called before requests headers
        // are added.
        assertEquals(false, p.replaceCallingWorkSourceUid(WORK_SOURCE_1));
        assertEquals(Binder.UNSET_WORKSOURCE, p.readCallingWorkSourceUid());

        // WorkSource can be updated.
        p.writeInterfaceToken(INTERFACE_TOKEN_1);
        assertEquals(true, p.replaceCallingWorkSourceUid(WORK_SOURCE_2));
        assertEquals(WORK_SOURCE_2, p.readCallingWorkSourceUid());

        // WorkSource can be updated to unset value.
        assertEquals(true, p.replaceCallingWorkSourceUid(Binder.UNSET_WORKSOURCE));
        assertEquals(Binder.UNSET_WORKSOURCE, p.readCallingWorkSourceUid());

        p.recycle();
    }

    @Test
    public void testCallingWorkSourceUidAfterEnforce() {
        Parcel p = Parcel.obtain();
        p.writeInterfaceToken(INTERFACE_TOKEN_1);
        assertEquals(true, p.replaceCallingWorkSourceUid(WORK_SOURCE_1));
        p.setDataPosition(0);

        p.enforceInterface(INTERFACE_TOKEN_1);
        assertEquals(WORK_SOURCE_1, p.readCallingWorkSourceUid());

        // WorkSource can be updated.
        assertEquals(true, p.replaceCallingWorkSourceUid(WORK_SOURCE_2));
        assertEquals(WORK_SOURCE_2, p.readCallingWorkSourceUid());

        p.recycle();
    }

    @Test
    public void testParcelWithMultipleHeaders() {
        Parcel p = Parcel.obtain();
        Binder.setCallingWorkSourceUid(WORK_SOURCE_1);
        p.writeInterfaceToken(INTERFACE_TOKEN_1);
        Binder.setCallingWorkSourceUid(WORK_SOURCE_2);
        p.writeInterfaceToken(INTERFACE_TOKEN_2);
        p.setDataPosition(0);

        // WorkSource is from the first header.
        p.enforceInterface(INTERFACE_TOKEN_1);
        assertEquals(WORK_SOURCE_1, p.readCallingWorkSourceUid());
        p.enforceInterface(INTERFACE_TOKEN_2);
        assertEquals(WORK_SOURCE_1, p.readCallingWorkSourceUid());

        p.recycle();
    }

    /** Verify that writing/reading UTF-8 and UTF-16 strings works well. */
    @Test
    public void testStrings() {
        final String[] strings = {
            null,
            "",
            "abc\0def",
            "com.example.typical_package_name",
            "從不喜歡孤單一個 - 蘇永康／吳雨霏",
            "example"
        };

        final Parcel p = Parcel.obtain();
        for (String string : strings) {
            p.writeString8(string);
            p.writeString16(string);
        }

        p.setDataPosition(0);
        for (String string : strings) {
            assertEquals(string, p.readString8());
            assertEquals(string, p.readString16());
        }
    }

    @Test
    public void testCompareDataInRange_whenSameData() {
        Parcel pA = Parcel.obtain();
        int iA = pA.dataPosition();
        pA.writeInt(13);
        pA.writeString("Tiramisu");
        int length = pA.dataPosition() - iA;
        Parcel pB = Parcel.obtain();
        pB.writeString("Prefix");
        int iB = pB.dataPosition();
        pB.writeInt(13);
        pB.writeString("Tiramisu");

        assertTrue(Parcel.compareData(pA, iA, pB, iB, length));
    }

    @Test
    public void testCompareDataInRange_whenSameDataWithBinder() {
        Binder binder = new Binder();
        Parcel pA = Parcel.obtain();
        int iA = pA.dataPosition();
        pA.writeInt(13);
        pA.writeStrongBinder(binder);
        pA.writeString("Tiramisu");
        int length = pA.dataPosition() - iA;
        Parcel pB = Parcel.obtain();
        pB.writeString("Prefix");
        int iB = pB.dataPosition();
        pB.writeInt(13);
        pB.writeStrongBinder(binder);
        pB.writeString("Tiramisu");

        assertTrue(Parcel.compareData(pA, iA, pB, iB, length));
    }

    @Test
    public void testCompareDataInRange_whenDifferentData() {
        Parcel pA = Parcel.obtain();
        int iA = pA.dataPosition();
        pA.writeInt(13);
        pA.writeString("Tiramisu");
        int length = pA.dataPosition() - iA;
        Parcel pB = Parcel.obtain();
        int iB = pB.dataPosition();
        pB.writeString("Prefix");
        pB.writeInt(13);
        pB.writeString("Tiramisu");

        assertFalse(Parcel.compareData(pA, iA, pB, iB, length));
    }

    @Test
    public void testCompareDataInRange_whenLimitOutOfBounds_throws() {
        Parcel pA = Parcel.obtain();
        int iA = pA.dataPosition();
        pA.writeInt(12);
        pA.writeString("Tiramisu");
        int length = pA.dataPosition() - iA;
        Parcel pB = Parcel.obtain();
        pB.writeString("Prefix");
        int iB = pB.dataPosition();
        pB.writeInt(13);
        pB.writeString("Tiramisu");
        pB.writeInt(-1);

        assertThrows(
                IllegalArgumentException.class,
                () -> Parcel.compareData(pA, iA + length, pB, iB, 1));
        assertThrows(
                IllegalArgumentException.class,
                () -> Parcel.compareData(pA, iA, pB, pB.dataSize(), 1));
        assertThrows(
                IllegalArgumentException.class,
                () -> Parcel.compareData(pA, iA, pB, iB, length + 1));
        assertThrows(
                IllegalArgumentException.class,
                () -> Parcel.compareData(pA, iA + length + 1, pB, iB, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> Parcel.compareData(pA, iA, pB, iB + pB.dataSize() + 1, 0));
    }

    @Test
    public void testCompareDataInRange_whenLengthZero() {
        Parcel pA = Parcel.obtain();
        int iA = pA.dataPosition();
        pA.writeInt(12);
        pA.writeString("Tiramisu");
        int length = pA.dataPosition() - iA;
        Parcel pB = Parcel.obtain();
        pB.writeString("Prefix");
        int iB = pB.dataPosition();
        pB.writeInt(13);
        pB.writeString("Tiramisu");

        assertTrue(Parcel.compareData(pA, 0, pB, iB, 0));
        assertTrue(Parcel.compareData(pA, iA + length, pB, iB, 0));
        assertTrue(Parcel.compareData(pA, iA, pB, pB.dataSize(), 0));
    }

    @Test
    public void testCompareDataInRange_whenNegativeLength_throws() {
        Parcel pA = Parcel.obtain();
        int iA = pA.dataPosition();
        pA.writeInt(12);
        pA.writeString("Tiramisu");
        Parcel pB = Parcel.obtain();
        pB.writeString("Prefix");
        int iB = pB.dataPosition();
        pB.writeInt(13);
        pB.writeString("Tiramisu");

        assertThrows(IllegalArgumentException.class, () -> Parcel.compareData(pA, iA, pB, iB, -1));
    }

    @Test
    public void testCompareDataInRange_whenNegativeOffset_throws() {
        Parcel pA = Parcel.obtain();
        int iA = pA.dataPosition();
        pA.writeInt(12);
        pA.writeString("Tiramisu");
        Parcel pB = Parcel.obtain();
        pB.writeString("Prefix");
        int iB = pB.dataPosition();
        pB.writeInt(13);
        pB.writeString("Tiramisu");

        assertThrows(IllegalArgumentException.class, () -> Parcel.compareData(pA, -1, pB, iB, 0));
        assertThrows(IllegalArgumentException.class, () -> Parcel.compareData(pA, 0, pB, -1, 0));
    }

    /***
     * Tests for b/205282403
     * This test checks if allocations made over limit of 1MB for primitive types
     * and 1M length for complex objects are not allowed.
     */
    @Test
    public void testAllocationsOverLimit_whenOverLimit_throws() {
        Binder.setIsDirectlyHandlingTransactionOverride(true);
        Parcel p = Parcel.obtain();
        p.setDataPosition(0);
        p.writeInt(Integer.MAX_VALUE);

        p.setDataPosition(0);
        assertThrows(BadParcelableException.class, () -> p.createBooleanArray());

        p.setDataPosition(0);
        assertThrows(BadParcelableException.class, () -> p.createCharArray());

        p.setDataPosition(0);
        assertThrows(BadParcelableException.class, () -> p.createIntArray());

        p.setDataPosition(0);
        assertThrows(BadParcelableException.class, () -> p.createLongArray());

        p.setDataPosition(0);
        assertThrows(BadParcelableException.class, () -> p.createBinderArray());

        int[] dimensions = new int[] {Integer.MAX_VALUE, 100, 100};
        p.setDataPosition(0);
        assertThrows(
                BadParcelableException.class,
                () -> p.createFixedArray(int[][][].class, dimensions));

        p.setDataPosition(0);
        assertThrows(
                BadParcelableException.class,
                () -> p.createFixedArray(String[][][].class, dimensions));

        p.setDataPosition(0);
        assertThrows(
                BadParcelableException.class,
                () -> p.createFixedArray(IBinder[][][].class, dimensions));

        p.recycle();
        Binder.setIsDirectlyHandlingTransactionOverride(false);
    }

    /***
     * Tests for b/205282403
     * This test checks if allocations made under limit of 1MB for primitive types
     * and 1M length for complex objects are allowed.
     */
    @Test
    public void testAllocations_whenWithinLimit() {
        Binder.setIsDirectlyHandlingTransactionOverride(true);
        Parcel p = Parcel.obtain();
        p.setDataPosition(0);
        p.writeInt(100000);

        p.setDataPosition(0);
        p.createByteArray();

        p.setDataPosition(0);
        p.createCharArray();

        p.setDataPosition(0);
        p.createIntArray();

        p.setDataPosition(0);
        p.createLongArray();

        p.setDataPosition(0);
        p.createBinderArray();

        int[] dimensions = new int[] {100, 100, 100};

        p.setDataPosition(0);
        int[][][] data = new int[100][100][100];
        p.writeFixedArray(data, 0, dimensions);
        p.setDataPosition(0);
        p.createFixedArray(int[][][].class, dimensions);

        p.setDataPosition(0);
        IBinder[][][] parcelables = new IBinder[100][100][100];
        p.writeFixedArray(parcelables, 0, dimensions);
        p.setDataPosition(0);
        p.createFixedArray(IBinder[][][].class, dimensions);

        p.recycle();
        Binder.setIsDirectlyHandlingTransactionOverride(false);
    }

    @Test
    public void testClassCookies() {
        Parcel p = Parcel.obtain();
        assertThat(p.hasClassCookie(ParcelTest.class)).isFalse();

        p.setClassCookie(ParcelTest.class, "string_cookie");
        assertThat(p.hasClassCookie(ParcelTest.class)).isTrue();
        assertThat(p.getClassCookie(ParcelTest.class)).isEqualTo("string_cookie");

        p.removeClassCookie(ParcelTest.class, "string_cookie");
        assertThat(p.hasClassCookie(ParcelTest.class)).isFalse();
        assertThat(p.getClassCookie(ParcelTest.class)).isEqualTo(null);

        p.setClassCookie(ParcelTest.class, "to_be_discarded_cookie");
        p.recycle();

        // cannot access Parcel after it's recycled!
        // this test is equivalent to checking hasClassCookie false
        // after obtaining above
        // assertThat(p.getClassCookie(ParcelTest.class)).isNull();
    }

    @Test
    public void testClassCookies_removeUnexpected() {
        Parcel p = Parcel.obtain();

        assertLogsWtf(() -> p.removeClassCookie(ParcelTest.class, "not_present"));

        p.setClassCookie(ParcelTest.class, "value");

        assertLogsWtf(() -> p.removeClassCookie(ParcelTest.class, "different"));
        assertThat(p.getClassCookie(ParcelTest.class)).isNull(); // still removed

        p.recycle();
    }

    private static void assertLogsWtf(Runnable test) {
        ArrayList<Log.TerribleFailure> wtfs = new ArrayList<>();
        Log.TerribleFailureHandler oldHandler =
                Log.setWtfHandler((tag, what, system) -> wtfs.add(what));
        try {
            test.run();
        } finally {
            Log.setWtfHandler(oldHandler);
        }
        assertThat(wtfs).hasSize(1);
    }

    @Test
    public void testHasBinders_AfterWritingBinderToParcel() {
        Binder binder = new Binder();
        Parcel pA = Parcel.obtain();
        int iA = pA.dataPosition();
        pA.writeInt(13);
        assertFalse(pA.hasBinders());
        pA.writeStrongBinder(binder);
        assertTrue(pA.hasBinders());
    }

    @Test
    public void testHasBindersInRange_AfterWritingBinderToParcel() {
        Binder binder = new Binder();
        Parcel pA = Parcel.obtain();
        pA.writeInt(13);

        int binderStartPos = pA.dataPosition();
        pA.writeStrongBinder(binder);
        int binderEndPos = pA.dataPosition();
        assertTrue(pA.hasBinders(binderStartPos, binderEndPos - binderStartPos));
    }

   @Test
    public void testReadWriteHelper_withBinders() {
        Binder binder = new Binder();
        final int[] writeCount = {0};
        final int[] readCount = {0};

        Parcel.ReadWriteHelper helper = new Parcel.ReadWriteHelper() {
            @Override
            public void writeStrongBinder(Parcel p, IBinder val) {
                writeCount[0]++;
                super.writeStrongBinder(p, val);
            }

            @Override
            public IBinder readStrongBinder(Parcel p) {
                readCount[0]++;
                return super.readStrongBinder(p);
            }
        };

        Parcel p = Parcel.obtain();
        try {
            p.setReadWriteHelper(helper);
            assertTrue(p.hasReadWriteHelper());

            p.writeStrongBinder(binder);
            assertEquals(1, writeCount[0]);
            assertEquals(0, readCount[0]);

            p.setDataPosition(0);
            IBinder readBinder = p.readStrongBinder();

            assertEquals(1, writeCount[0]);
            assertEquals(1, readCount[0]);
            assertEquals(binder, readBinder);

            p.setReadWriteHelper(null);
            assertFalse(p.hasReadWriteHelper());

            p.setDataPosition(0);
            p.readStrongBinder();
            assertEquals(1, writeCount[0]);
            assertEquals(1, readCount[0]);

        } finally {
            p.recycle();
        }
    }

    /**
     * Tests for b/553511054.
     *
     * <p>A negative length prefix on a length-prefixed value must return {@code null} in {@link
     * Parcel#readValue(ClassLoader)} (matching {@code readLazyValue}) without handing any
     * following bytes to a {@link Parcelable.Creator}.
     */
    @Test
    public void testReadValue_negativeLengthPrefix_returnsNullWithoutDeserializing() {
        for (int negativeLength : new int[] {-1, -2, Integer.MIN_VALUE}) {
            Parcel p = Parcel.obtain();
            try {
                writeValueWithCorruptedLength(p, new CountingParcelable(42), negativeLength);
                p.setDataPosition(0);
                CountingParcelable.sCreationCount = 0;

                assertNull(p.readValue(getClass().getClassLoader()));
                assertEquals("Payload of a negative-length value must not be deserialized",
                        0, CountingParcelable.sCreationCount);
            } finally {
                p.recycle();
            }
        }
    }

    /**
     * Tests for b/553511054.
     *
     * <p>A length prefix that points past the end of the parcel must be rejected <em>before</em>
     * the payload is deserialized: the length is the only bound the reader has, so parsing
     * attacker-controlled data first is precisely what this check is meant to avoid. Merely
     * throwing afterwards (which the length mismatch check already did) is not enough.
     */
    @Test
    public void testReadValue_lengthPrefixBeyondParcel_throwsBeforeDeserializing() {
        for (int malformedLength : new int[] {0, 5, 1024, Integer.MAX_VALUE}) {
            assertLengthPrefixRejectedBeforeDeserializing(malformedLength);
        }
    }

    /**
     * Tests for b/553511054.
     *
     * <p>The lazy reader used when unparcelling a {@link Bundle} must return {@code null} on a
     * negative length prefix just like the eager reader above, without deserializing the payload.
     */
    @Test
    public void testUnparcelBundle_negativeLengthPrefix_returnsNullWithoutDeserializing() {
        for (int negativeLength : new int[] {-1, -2, Integer.MIN_VALUE}) {
            Bundle bundle = bundleWithCorruptedValueLength(negativeLength);
            CountingParcelable.sCreationCount = 0;

            assertNull(bundle.get(KEY_CORRUPTED));
            assertEquals("Payload of a negative-length value must not be deserialized",
                    0, CountingParcelable.sCreationCount);
        }
    }

    /**
     * Tests for b/553511054. See
     * {@link #testReadValue_lengthPrefixBeyondParcel_throwsBeforeDeserializing}.
     */
    @Test
    public void testUnparcelBundle_lengthPrefixBeyondParcel_throws() {
        for (int malformedLength : new int[] {0, 5, 1024, Integer.MAX_VALUE}) {
            Bundle bundle = bundleWithCorruptedValueLength(malformedLength);
            CountingParcelable.sCreationCount = 0;

            assertThrows(BadParcelableException.class, () -> bundle.get(KEY_CORRUPTED));
            assertEquals("Payload of a malformed length-prefixed value must not be deserialized",
                    0, CountingParcelable.sCreationCount);
        }
    }

    /**
     * Verifies reading and re-serializing {@code null} values and length-prefixed {@code LazyValue}
     * entries whose payload encodes {@code null}.
     */
    @Test
    public void testReadAndReserializeNullValue_andNullLazyValue() {
        Parcel p = Parcel.obtain();
        try {
            p.writeValue(null);
            p.setDataPosition(0);
            assertNull(p.readValue(getClass().getClassLoader()));
        } finally {
            p.recycle();
        }

        // Write a Bundle holding a length-prefixed VAL_PARCELABLE whose inner creator name is null
        // (encoded as -1 inside the 4-byte payload), so readLazyValue wraps it in a LazyValue that
        // evaluates to null when unwrapped.
        Parcel bundleParcel = Parcel.obtain();
        Parcel reserialized = Parcel.obtain();
        try {
            bundleParcel.writeInt(-1); // Payload length, backpatched below.
            bundleParcel.writeInt(BaseBundle.BUNDLE_MAGIC);
            int payloadStart = bundleParcel.dataPosition();
            bundleParcel.writeInt(1); // Number of entries.
            bundleParcel.writeString(KEY_CORRUPTED);
            bundleParcel.writeInt(4); // VAL_PARCELABLE
            bundleParcel.writeInt(4); // 4-byte payload
            bundleParcel.writeString(null); // -1 (null creator name)
            int end = bundleParcel.dataPosition();
            bundleParcel.setDataPosition(0);
            bundleParcel.writeInt(end - payloadStart);

            bundleParcel.setDataPosition(0);
            Bundle bundle = new Bundle();
            bundle.readFromParcel(bundleParcel);
            bundle.setClassLoader(getClass().getClassLoader());

            // Trigger partial unparcelling (creates LazyValue in mMap) and re-serialize while lazy.
            assertFalse(bundle.isEmpty());
            bundle.writeToParcel(reserialized, 0);
            reserialized.setDataPosition(0);
            Bundle copy = new Bundle();
            copy.readFromParcel(reserialized);
            copy.setClassLoader(getClass().getClassLoader());

            assertNull(bundle.getParcelable(KEY_CORRUPTED, CountingParcelable.class));
            assertNull(copy.getParcelable(KEY_CORRUPTED, CountingParcelable.class));
        } finally {
            reserialized.recycle();
            bundleParcel.recycle();
        }
    }

    /**
     * Tests for b/553511054.
     *
     * <p>When the bytes consumed by a value do not match its length prefix and the mismatch is
     * ignored, the cursor must be reset using the predefined entry length, so that the leftover
     * bytes of that value cannot be misparsed as the next one.
     *
     * <p>Runs on device only: the mismatch is only ignored while PARCEL_HARDENING is disabled,
     * which requires the compat change override that {@link PlatformCompatChangeRule} installs.
     */
    @Test
    @DisabledOnRavenwood(reason = "PlatformCompatChangeRule needs a device")
    @DisableCompatChanges({PARCEL_HARDENING})
    public void testReadValue_lengthMismatch_doesNotCorruptFollowingValue() {
        Parcel p = Parcel.obtain();
        Parcel scratch = Parcel.obtain();
        try {
            scratch.writeValue(new CountingParcelable(42));
            scratch.setDataPosition(0);
            int type = scratch.readInt();
            int length = scratch.readInt();
            int payloadStart = scratch.dataPosition();

            // A value claiming 4 bytes more than it actually consumes, the 4 leftover bytes, and a
            // well-formed value right behind them.
            p.writeInt(type);
            p.writeInt(length + 4);
            p.appendFrom(scratch, payloadStart, length);
            p.writeInt(0xdeadbeef);
            p.writeValue(EXPECTED_NEXT_VALUE);

            p.setDataPosition(0);
            p.readValue(getClass().getClassLoader());

            // Had the cursor been left where the value stopped consuming, the leftover bytes would
            // be parsed as the next value instead.
            assertEquals(EXPECTED_NEXT_VALUE, p.readValue(getClass().getClassLoader()));
        } finally {
            scratch.recycle();
            p.recycle();
        }
    }

    /**
     * Asserts that a value carrying {@code corruptedLength} as its length prefix is rejected
     * without its payload ever being handed to a {@link Parcelable.Creator}.
     */
    private void assertLengthPrefixRejectedBeforeDeserializing(int corruptedLength) {
        Parcel p = Parcel.obtain();
        try {
            writeValueWithCorruptedLength(p, new CountingParcelable(42), corruptedLength);
            p.setDataPosition(0);
            CountingParcelable.sCreationCount = 0;

            assertThrows(BadParcelableException.class,
                    () -> p.readValue(getClass().getClassLoader()));
            assertEquals("Payload of a malformed length-prefixed value must not be deserialized",
                    0, CountingParcelable.sCreationCount);
        } finally {
            p.recycle();
        }
    }

    /**
     * Writes {@code value} into {@code dest} as a length-prefixed value ({@code [type][length]
     * [payload]}), replacing the length prefix with {@code corruptedLength}.
     */
    private static void writeValueWithCorruptedLength(Parcel dest, Object value,
            int corruptedLength) {
        Parcel scratch = Parcel.obtain();
        try {
            scratch.writeValue(value);
            scratch.setDataPosition(0);
            int type = scratch.readInt();
            int length = scratch.readInt();
            int payloadStart = scratch.dataPosition();

            dest.writeInt(type);
            dest.writeInt(corruptedLength);
            dest.appendFrom(scratch, payloadStart, length);
        } finally {
            scratch.recycle();
        }
    }

    /**
     * Returns a still-parcelled {@link Bundle} holding a single entry whose value carries
     * {@code corruptedLength} as its length prefix.
     */
    private Bundle bundleWithCorruptedValueLength(int corruptedLength) {
        Parcel p = Parcel.obtain();
        try {
            p.writeInt(-1); // Payload length, backpatched below.
            p.writeInt(BaseBundle.BUNDLE_MAGIC);
            int payloadStart = p.dataPosition();
            p.writeInt(1); // Number of entries.
            p.writeString(KEY_CORRUPTED);
            writeValueWithCorruptedLength(p, new CountingParcelable(42), corruptedLength);
            int end = p.dataPosition();
            p.setDataPosition(0);
            p.writeInt(end - payloadStart);

            p.setDataPosition(0);
            Bundle bundle = new Bundle();
            bundle.readFromParcel(p);
            bundle.setClassLoader(getClass().getClassLoader());
            return bundle;
        } finally {
            p.recycle();
        }
    }

    /** A {@link Parcelable} that records how often it has been deserialized. */
    public static class CountingParcelable implements Parcelable {

        static int sCreationCount = 0;

        public static final Parcelable.Creator<CountingParcelable> CREATOR =
                new Parcelable.Creator<CountingParcelable>() {
                    @Override
                    public CountingParcelable createFromParcel(Parcel in) {
                        sCreationCount++;
                        return new CountingParcelable(in.readInt());
                    }

                    @Override
                    public CountingParcelable[] newArray(int size) {
                        return new CountingParcelable[size];
                    }
                };

        final int value;

        CountingParcelable(int value) {
            this.value = value;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            dest.writeInt(value);
        }
    }
}
