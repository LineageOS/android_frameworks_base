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

package android.util.apk;

import static android.util.apk.ZipUtils.UINT16_MAX_VALUE;
import static android.util.apk.ZipUtils.UINT32_MAX_VALUE;
import static android.util.apk.ZipUtils.ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET;
import static android.util.apk.ZipUtils.ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET;
import static android.util.apk.ZipUtils.ZIP64_EOCD_LOCATOR_SIG;
import static android.util.apk.ZipUtils.ZIP64_EOCD_LOCATOR_SIZE;
import static android.util.apk.ZipUtils.ZIP64_EOCD_MAX_SIZE;
import static android.util.apk.ZipUtils.ZIP64_EOCD_REC_CD_SIZE_FIELD_OFFSET;
import static android.util.apk.ZipUtils.ZIP64_EOCD_REC_HEADER_SIZE;
import static android.util.apk.ZipUtils.ZIP64_EOCD_REC_MIN_SIZE;
import static android.util.apk.ZipUtils.ZIP64_EOCD_REC_SIG;
import static android.util.apk.ZipUtils.ZIP64_EOCD_SIZE_OFFSET;
import static android.util.apk.ZipUtils.ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET;
import static android.util.apk.ZipUtils.ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET;
import static android.util.apk.ZipUtils.ZIP_EOCD_NUM_RECORDS_FIELD_OFFSET;
import static android.util.apk.ZipUtils.ZIP_EOCD_REC_MIN_SIZE;
import static android.util.apk.ZipUtils.ZIP_EOCD_REC_SIG;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.DisabledOnRavenwood;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(blockedBy = ZipUtils.class)
public class ZipUtilsTest {

    @Rule
    public TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    @Test
    public void isEocdZip64_withZip64Signature_returnsTrue() {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        buffer.order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(0, ZIP64_EOCD_REC_SIG);

        assertTrue(ZipUtils.isEocdZip64(buffer));
    }

    @Test
    public void isEocdZip64_withZipSignature_returnsFalse() {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        buffer.order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(0, ZIP_EOCD_REC_SIG);

        assertFalse(ZipUtils.isEocdZip64(buffer));
    }

    @Test
    public void isEocdZip64_withInvalidSignature_throwsException() {
        ByteBuffer buffer = ByteBuffer.allocate(4);
        buffer.order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(0, 0x12345678);

        assertThrows(IllegalArgumentException.class, () -> ZipUtils.isEocdZip64(buffer));
    }

    @Test
    public void getZipEocdCentralDirectoryOffset_zip64_returnsCorrectOffset() {
        ByteBuffer eocd = ByteBuffer.allocate(ZIP64_EOCD_REC_MIN_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP64_EOCD_REC_SIG);
        long expectedOffset = 0x123456789abcdef0L;
        eocd.putLong(ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, expectedOffset);

        long actualOffset = ZipUtils.getZipEocdCentralDirectoryOffset(eocd);

        assertEquals(expectedOffset, actualOffset);
    }

    @Test
    public void getZipEocdCentralDirectoryOffset_zip_returnsCorrectOffset() {
        ByteBuffer eocd = ByteBuffer.allocate(ZIP_EOCD_REC_MIN_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP_EOCD_REC_SIG);
        long expectedOffset = 0x12345678L;
        eocd.putInt(ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, (int) expectedOffset);

        long actualOffset = ZipUtils.getZipEocdCentralDirectoryOffset(eocd);

        assertEquals(expectedOffset, actualOffset);
    }

    @Test
    public void setZipEocdCentralDirectoryOffset_zip64WithoutLocator_throwsException() {
        ByteBuffer eocd = ByteBuffer.allocate(ZIP64_EOCD_REC_MIN_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP64_EOCD_REC_SIG);
        // This field is the size of the rest of the record,
        // 56 total bytes - 4 for the signature - 8 for the size itself.
        eocd.putLong(ZIP64_EOCD_SIZE_OFFSET, 44);
        eocd.putLong(ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, 0x1000);
        long newOffset = 0x2000;

        assertThrows(
                IllegalArgumentException.class,
                () -> ZipUtils.setZipEocdCentralDirectoryOffset(eocd, newOffset));
    }

    @Test
    public void setZipEocdCentralDirectoryOffset_zip64WithLocator_updatesBothOffsets() {
        long oldCdOffset = 0x2000L;
        long oldZip64EocdOffset = 0x5000L;
        long newCdOffset = 0x1500L;
        long expectedDelta = oldCdOffset - newCdOffset;
        long expectedZip64EocdOffset = oldZip64EocdOffset - expectedDelta;

        ByteBuffer eocd = ByteBuffer.allocate(
                ZIP64_EOCD_REC_MIN_SIZE + ZIP64_EOCD_LOCATOR_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP64_EOCD_REC_SIG);
        eocd.putLong(ZIP64_EOCD_SIZE_OFFSET, ZIP64_EOCD_REC_MIN_SIZE - 12);
        eocd.putLong(ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, oldCdOffset);
        eocd.putInt(ZIP64_EOCD_REC_MIN_SIZE, ZIP64_EOCD_LOCATOR_SIG);
        eocd.putLong(
                ZIP64_EOCD_REC_MIN_SIZE + ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET,
                oldZip64EocdOffset);

        ZipUtils.setZipEocdCentralDirectoryOffset(eocd, newCdOffset);

        assertEquals(newCdOffset, eocd.getLong(ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET));
        assertEquals(
                expectedZip64EocdOffset,
                eocd.getLong(ZIP64_EOCD_REC_MIN_SIZE + ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET));
    }

    @Test
    public void setZipEocdCentralDirectoryOffset_zip_updatesOffset() {
        ByteBuffer eocd = ByteBuffer.allocate(ZIP_EOCD_REC_MIN_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP_EOCD_REC_SIG);
        eocd.putInt(ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, 0x1000);
        long newOffset = 0x2000;

        ZipUtils.setZipEocdCentralDirectoryOffset(eocd, newOffset);

        assertEquals(newOffset,
                eocd.getInt(ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET) & 0xffffffffL);
    }

    @Test
    public void getZipEocdCentralDirectorySizeBytes_zip64_returnsCorrectSize() {
        ByteBuffer eocd = ByteBuffer.allocate(ZIP64_EOCD_REC_MIN_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP64_EOCD_REC_SIG);
        long expectedSize = 0x123456789abcdef0L;
        eocd.putLong(ZIP64_EOCD_REC_CD_SIZE_FIELD_OFFSET, expectedSize);

        long actualSize = ZipUtils.getZipEocdCentralDirectorySizeBytes(eocd);

        assertEquals(expectedSize, actualSize);
    }

    @Test
    public void getZipEocdCentralDirectorySizeBytes_zip_returnsCorrectSize() {
        ByteBuffer eocd = ByteBuffer.allocate(ZIP_EOCD_REC_MIN_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP_EOCD_REC_SIG);
        long expectedSize = 0x12345678L;
        eocd.putInt(ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET, (int) expectedSize);

        long actualSize = ZipUtils.getZipEocdCentralDirectorySizeBytes(eocd);

        assertEquals(expectedSize, actualSize);
    }

    @Test
    public void findZip64EndOfCentralDirectoryRecord_returnsCorrectRecord() throws Exception {
        File tempFile = mTemporaryFolder.newFile();
        try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
            long eocdOffset = 100;
            long zip64EocdOffset = 24; // 80 (locatorPosition) - 56 (record size)

            // Write ZIP64 EOCD Record at zip64EocdOffset
            raf.seek(zip64EocdOffset);
            ByteBuffer eocdBuf = ByteBuffer.allocate(ZIP64_EOCD_REC_MIN_SIZE);
            eocdBuf.order(ByteOrder.LITTLE_ENDIAN);
            eocdBuf.putInt(0, ZIP64_EOCD_REC_SIG);
            eocdBuf.putLong(4, 44); // 56 bytes total (12-byte header + 44 bytes remaining)
            raf.write(eocdBuf.array());

            // Write ZIP64 Locator at eocdOffset - ZIP64_EOCD_LOCATOR_SIZE.
            // Offset ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET points to ZIP64 EOCD.
            raf.seek(eocdOffset - ZIP64_EOCD_LOCATOR_SIZE + ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET);
            ByteBuffer locatorOffsetBuf = ByteBuffer.allocate(8);
            locatorOffsetBuf.order(ByteOrder.LITTLE_ENDIAN);
            locatorOffsetBuf.putLong(0, zip64EocdOffset);
            raf.write(locatorOffsetBuf.array());

            android.util.Pair<ByteBuffer, Long> result =
                    ZipUtils.findZip64EndOfCentralDirectoryRecord(raf, eocdOffset);

            assertEquals(zip64EocdOffset, (long) result.second);
            assertEquals(ZIP64_EOCD_REC_SIG, result.first.getInt(0));
        }
    }


    @Test
    public void findZip64EndOfCentralDirectoryRecord_outOfBoundsOffset_throwsException()
            throws Exception {
        File tempFile = mTemporaryFolder.newFile();
        try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
            long eocdOffset = 100;
            long zip64EocdOffset = 150; // >= locator position (80)

            raf.seek(eocdOffset - ZIP64_EOCD_LOCATOR_SIZE + ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET);
            ByteBuffer locatorOffsetBuf = ByteBuffer.allocate(8);
            locatorOffsetBuf.order(ByteOrder.LITTLE_ENDIAN);
            locatorOffsetBuf.putLong(0, zip64EocdOffset);
            raf.write(locatorOffsetBuf.array());

            SignatureNotFoundException expected = assertThrows(
                    SignatureNotFoundException.class,
                    () -> ZipUtils.findZip64EndOfCentralDirectoryRecord(raf, eocdOffset));
            assertTrue(expected.getMessage().contains(
                    "Invalid ZIP64 End of Central Directory offset"));
        }
    }

    @Test
    public void findZip64EndOfCentralDirectoryRecord_wrongSignature_throwsException()
            throws Exception {
        File tempFile = mTemporaryFolder.newFile();
        try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
            long eocdOffset = 100;
            long zip64EocdOffset = 24;

            // Write a record with a WRONG signature (e.g., 0x12345678) at zip64EocdOffset
            raf.seek(zip64EocdOffset);
            ByteBuffer eocdBuf = ByteBuffer.allocate(ZIP64_EOCD_REC_MIN_SIZE);
            eocdBuf.order(ByteOrder.LITTLE_ENDIAN);
            eocdBuf.putInt(0, 0x12345678); // Invalid signature
            eocdBuf.putLong(4, 44);
            raf.write(eocdBuf.array());

            // Write ZIP64 Locator at eocdOffset - ZIP64_EOCD_LOCATOR_SIZE
            raf.seek(eocdOffset - ZIP64_EOCD_LOCATOR_SIZE + ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET);
            ByteBuffer locatorOffsetBuf = ByteBuffer.allocate(8);
            locatorOffsetBuf.order(ByteOrder.LITTLE_ENDIAN);
            locatorOffsetBuf.putLong(0, zip64EocdOffset);
            raf.write(locatorOffsetBuf.array());

            SignatureNotFoundException expected = assertThrows(
                    SignatureNotFoundException.class,
                    () -> ZipUtils.findZip64EndOfCentralDirectoryRecord(raf, eocdOffset));
            assertTrue(expected.getMessage().contains("record not found"));
        }
    }

    @Test
    public void findZip64EndOfCentralDirectoryRecord_mismatchedSize_throwsException()
            throws Exception {
        File tempFile = mTemporaryFolder.newFile();
        try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
            long eocdOffset = 150;
            long zip64EocdOffset = 50;
            long locatorPosition = eocdOffset - ZIP64_EOCD_LOCATOR_SIZE; // 130

            // Write ZIP64 EOCD Record with size 60 (greater than 56, so size limit check passes)
            // But zip64EocdOffset (50) + record size (60) = 110 != locatorPosition (130)
            raf.seek(zip64EocdOffset);
            ByteBuffer eocdBuf = ByteBuffer.allocate(60);
            eocdBuf.order(ByteOrder.LITTLE_ENDIAN);
            eocdBuf.putInt(0, ZIP64_EOCD_REC_SIG);
            eocdBuf.putLong(ZIP64_EOCD_SIZE_OFFSET, 48); // 48 + 12 = 60 bytes
            raf.write(eocdBuf.array());

            // Write ZIP64 Locator
            raf.seek(locatorPosition);
            ByteBuffer locatorBuf = ByteBuffer.allocate(ZIP64_EOCD_LOCATOR_SIZE);
            locatorBuf.order(ByteOrder.LITTLE_ENDIAN);
            locatorBuf.putInt(0, ZIP64_EOCD_LOCATOR_SIG);
            locatorBuf.putLong(ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET, zip64EocdOffset);
            raf.write(locatorBuf.array());

            SignatureNotFoundException expected = assertThrows(
                    SignatureNotFoundException.class,
                    () -> ZipUtils.findZip64EndOfCentralDirectoryRecord(raf, eocdOffset));
            assertTrue(expected.getMessage().contains("does not match locator offset"));
        }
    }


    @Test
    public void findZip64EndOfCentralDirectoryRecord_sizeTooSmall_throwsException()
            throws Exception {
        File tempFile = mTemporaryFolder.newFile();
        try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
            long eocdOffset = 100;
            long zip64EocdOffset = 50;

            // Write ZIP64 EOCD Record with too small length (30 total size, less than 56)
            raf.seek(zip64EocdOffset);
            ByteBuffer eocdBuf = ByteBuffer.allocate(ZIP64_EOCD_REC_MIN_SIZE);
            eocdBuf.order(ByteOrder.LITTLE_ENDIAN);
            eocdBuf.putInt(0, ZIP64_EOCD_REC_SIG);
            eocdBuf.putLong(ZIP64_EOCD_SIZE_OFFSET, 18);
            raf.write(eocdBuf.array());

            // Write ZIP64 Locator
            raf.seek(eocdOffset - ZIP64_EOCD_LOCATOR_SIZE);
            ByteBuffer locatorBuf = ByteBuffer.allocate(ZIP64_EOCD_LOCATOR_SIZE);
            locatorBuf.order(ByteOrder.LITTLE_ENDIAN);
            locatorBuf.putInt(0, ZIP64_EOCD_LOCATOR_SIG);
            locatorBuf.putLong(ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET, zip64EocdOffset);
            raf.write(locatorBuf.array());

            SignatureNotFoundException expected = assertThrows(
                    SignatureNotFoundException.class,
                    () -> ZipUtils.findZip64EndOfCentralDirectoryRecord(raf, eocdOffset));
            assertTrue(expected.getMessage().contains("size is too small"));
        }
    }

    @Test
    public void findZip64EndOfCentralDirectoryRecord_sizeExceedsMaxLimit_throwsException()
            throws Exception {
        File tempFile = mTemporaryFolder.newFile();
        try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
            long eocdOffset = ZIP64_EOCD_MAX_SIZE + 50;
            long zip64EocdOffset = 0;

            // Set file length to be large enough
            raf.setLength(eocdOffset + ZIP_EOCD_REC_MIN_SIZE);

            // Write ZIP64 EOCD Record at offset 0 (so it has the correct signature and
            // passes length check)
            raf.seek(zip64EocdOffset);
            ByteBuffer eocdBuf = ByteBuffer.allocate(ZIP64_EOCD_REC_MIN_SIZE);
            eocdBuf.order(ByteOrder.LITTLE_ENDIAN);
            eocdBuf.putInt(0, ZIP64_EOCD_REC_SIG);
            long recordSize = eocdOffset - ZIP64_EOCD_LOCATOR_SIZE - ZIP64_EOCD_REC_HEADER_SIZE;
            eocdBuf.putLong(ZIP64_EOCD_SIZE_OFFSET, recordSize);
            raf.write(eocdBuf.array());

            // Write ZIP64 Locator pointing to offset 0 (with locator signature)
            raf.seek(eocdOffset - ZIP64_EOCD_LOCATOR_SIZE);
            ByteBuffer locatorBuf = ByteBuffer.allocate(ZIP64_EOCD_LOCATOR_SIZE);
            locatorBuf.order(ByteOrder.LITTLE_ENDIAN);
            locatorBuf.putInt(0, ZIP64_EOCD_LOCATOR_SIG);
            locatorBuf.putLong(ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET, zip64EocdOffset);
            raf.write(locatorBuf.array());

            SignatureNotFoundException expected = assertThrows(
                    SignatureNotFoundException.class,
                    () -> ZipUtils.findZip64EndOfCentralDirectoryRecord(raf, eocdOffset));
            assertTrue(expected.getMessage().contains("exceeds 1MB safety limit"));
        }
    }

    @Test
    public void isZip64EndOfCentralDirectoryLocatorPresent_withLocator_returnsTrue()
            throws Exception {
        File tempFile = mTemporaryFolder.newFile();
        try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
            long eocdOffset = 100;
            raf.seek(eocdOffset - ZIP64_EOCD_LOCATOR_SIZE);
            ByteBuffer buf = ByteBuffer.allocate(ZIP64_EOCD_LOCATOR_SIZE);
            buf.order(ByteOrder.LITTLE_ENDIAN);
            buf.putInt(0, ZIP64_EOCD_LOCATOR_SIG);
            raf.write(buf.array());

            assertTrue(ZipUtils.isZip64EndOfCentralDirectoryLocatorPresent(raf, eocdOffset));
        }
    }

    @Test
    public void isZip64EndOfCentralDirectoryLocatorPresent_withoutLocator_returnsFalse()
            throws Exception {
        File tempFile = mTemporaryFolder.newFile();
        try (RandomAccessFile raf = new RandomAccessFile(tempFile, "rw")) {
            long eocdOffset = 100;
            raf.seek(eocdOffset - ZIP64_EOCD_LOCATOR_SIZE);
            raf.writeInt(0x12345678);

            assertFalse(ZipUtils.isZip64EndOfCentralDirectoryLocatorPresent(raf, eocdOffset));
        }
    }

    @Test
    public void isZip64SentinelPresent_withSentinels_returnsTrue() {
        ByteBuffer eocd = ByteBuffer.allocate(ZIP_EOCD_REC_MIN_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP_EOCD_REC_SIG);

        // Test with num_records sentinel
        eocd.putShort(ZIP_EOCD_NUM_RECORDS_FIELD_OFFSET, (short) UINT16_MAX_VALUE);
        assertTrue(ZipUtils.isZip64SentinelPresent(eocd));
        eocd.putShort(ZIP_EOCD_NUM_RECORDS_FIELD_OFFSET, (short) 0); // reset

        // Test with cd_start_offset sentinel
        eocd.putInt(ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, (int) UINT32_MAX_VALUE);
        assertTrue(ZipUtils.isZip64SentinelPresent(eocd));
        eocd.putInt(ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, 0); // reset

        // Test with cd_size sentinel
        eocd.putInt(ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET, (int) UINT32_MAX_VALUE);
        assertTrue(ZipUtils.isZip64SentinelPresent(eocd));
    }

    @Test
    public void isZip64SentinelPresent_withoutSentinels_returnsFalse() {
        ByteBuffer eocd = ByteBuffer.allocate(ZIP_EOCD_REC_MIN_SIZE);
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        eocd.putInt(0, ZIP_EOCD_REC_SIG);

        // All fields have normal values
        eocd.putShort(4, (short) 1); // disk_num
        eocd.putShort(6, (short) 1); // cd_start_disk
        eocd.putShort(8, (short) 10); // num_records_on_disk
        eocd.putShort(ZIP_EOCD_NUM_RECORDS_FIELD_OFFSET, (short) 10);
        eocd.putInt(ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET, 1000);
        eocd.putInt(ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, 2000);

        assertFalse(ZipUtils.isZip64SentinelPresent(eocd));
    }
}
