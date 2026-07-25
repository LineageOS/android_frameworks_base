/*
 * Copyright (C) 2016 The Android Open Source Project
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

import android.annotation.Hide;
import android.util.Pair;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

/**
 * Assorted ZIP format helpers.
 *
 * <p>NOTE: Most helper methods operating on {@code ByteBuffer} instances expect that the byte
 * order of these buffers is little-endian.
 */
@Hide
public abstract class ZipUtils {
    private ZipUtils() {}

    public static final int ZIP_EOCD_REC_MIN_SIZE = 22;
    public static final int ZIP_EOCD_REC_SIG = 0x06054b50;
    public static final int ZIP_EOCD_NUM_RECORDS_FIELD_OFFSET = 10;
    public static final int ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET = 12;
    public static final int ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET = 16;
    public static final int ZIP_EOCD_COMMENT_LENGTH_FIELD_OFFSET = 20;

    public static final int ZIP64_EOCD_LOCATOR_SIZE = 20;
    public static final int ZIP64_EOCD_LOCATOR_SIG = 0x07064b50;
    public static final int ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET = 8;

    public static final int ZIP64_EOCD_REC_SIG = 0x06064b50;
    public static final int ZIP64_EOCD_REC_MIN_SIZE = 56;
    public static final int ZIP64_EOCD_SIZE_OFFSET = 4;
    public static final int ZIP64_EOCD_REC_HEADER_SIZE = 12;
    public static final int ZIP64_EOCD_REC_CD_SIZE_FIELD_OFFSET = 40;
    public static final int ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET = 48;

    public static final int UINT16_MAX_VALUE = 0xffff;
    public static final long UINT32_MAX_VALUE = 0xffffffffL;
    public static final int ZIP64_EOCD_MAX_SIZE = 1024 * 1024;

    /**
     * Returns the ZIP End of Central Directory record of the provided ZIP file.
     *
     * @param zip ZIP file.
     *
     * @return contents of the ZIP End of Central Directory record and the record's offset in the
     *         file or {@code null} if the file does not contain the record.
     *
     * @throws IOException if an I/O error occurs while reading the file.
     */
    static Pair<ByteBuffer, Long> findZipEndOfCentralDirectoryRecord(RandomAccessFile zip)
            throws IOException {
        return findZipEndOfCentralDirectoryRecord(ApkChannel.of(zip));
    }

    /**
     * Returns the ZIP End of Central Directory record of the provided ZIP file.
     *
     * @param zip APK channel.
     *
     * @return contents of the ZIP End of Central Directory record and the record's offset in the
     *         file or {@code null} if the file does not contain the record.
     *
     * @throws IOException if an I/O error occurs while reading the file.
     */
    private static Pair<ByteBuffer, Long> findZipEndOfCentralDirectoryRecord(ApkChannel zip)
            throws IOException {
        return findZipEndOfCentralDirectoryRecord(zip.getChannel());
    }

    /**
     * Returns the ZIP End of Central Directory record of the provided ZIP file.
     *
     * @param zip File channel.
     *
     * @return contents of the ZIP End of Central Directory record and the record's offset in the
     *         file or {@code null} if the file does not contain the record.
     *
     * @throws IOException if an I/O error occurs while reading the file.
     */
    static Pair<ByteBuffer, Long> findZipEndOfCentralDirectoryRecord(FileChannel zip)
            throws IOException {
        // ZIP End of Central Directory (EOCD) record is located at the very end of the ZIP archive.
        // The record can be identified by its 4-byte signature/magic which is located at the very
        // beginning of the record. A complication is that the record is variable-length because of
        // the comment field.
        // The algorithm for locating the ZIP EOCD record is as follows. We search backwards from
        // end of the buffer for the EOCD record signature. Whenever we find a signature, we check
        // the candidate record's comment length is such that the remainder of the record takes up
        // exactly the remaining bytes in the buffer. The search is bounded because the maximum
        // size of the comment field is 65535 bytes because the field is an unsigned 16-bit number.

        long fileSize = zip.size();
        if (fileSize < ZIP_EOCD_REC_MIN_SIZE) {
            return null;
        }

        // Optimization: 99.99% of APKs have a zero-length comment field in the EoCD record and thus
        // the EoCD record offset is known in advance. Try that offset first to avoid unnecessarily
        // reading more data.
        Pair<ByteBuffer, Long> result = findZipEndOfCentralDirectoryRecord(zip, 0);
        if (result != null) {
            return result;
        }

        // EoCD does not start where we expected it to. Perhaps it contains a non-empty comment
        // field. Expand the search. The maximum size of the comment field in EoCD is 65535 because
        // the comment length field is an unsigned 16-bit number.
        return findZipEndOfCentralDirectoryRecord(zip, UINT16_MAX_VALUE);
    }

    /**
     * Returns the ZIP End of Central Directory record of the provided ZIP file.
     *
     * @param zip ZIP file.
     * @param maxCommentSize maximum accepted size (in bytes) of EoCD comment field. The permitted
     *        value is from 0 to 65535 inclusive. The smaller the value, the faster this method
     *        locates the record, provided its comment field is no longer than this value.
     *
     * @return contents of the ZIP End of Central Directory record and the record's offset in the
     *         file or {@code null} if the file does not contain the record.
     *
     * @throws IOException if an I/O error occurs while reading the file.
     */
    private static Pair<ByteBuffer, Long> findZipEndOfCentralDirectoryRecord(
            RandomAccessFile zip, int maxCommentSize) throws IOException {
        return findZipEndOfCentralDirectoryRecord(zip.getChannel(), maxCommentSize);
    }

    private static Pair<ByteBuffer, Long> findZipEndOfCentralDirectoryRecord(
            FileChannel zip, int maxCommentSize) throws IOException {
        if ((maxCommentSize < 0) || (maxCommentSize > UINT16_MAX_VALUE)) {
            throw new IllegalArgumentException("maxCommentSize: " + maxCommentSize);
        }

        long fileSize = zip.size();
        if (fileSize < ZIP_EOCD_REC_MIN_SIZE) {
            // No space for EoCD record in the file.
            return null;
        }
        // Lower maxCommentSize if the file is too small.
        maxCommentSize = (int) Math.min(maxCommentSize, fileSize - ZIP_EOCD_REC_MIN_SIZE);

        ByteBuffer buf = ByteBuffer.allocate(ZIP_EOCD_REC_MIN_SIZE + maxCommentSize);
        buf.order(ByteOrder.LITTLE_ENDIAN);
        long bufOffsetInFile = fileSize - buf.capacity();
        zip.position(bufOffsetInFile);
        readFully(zip, buf);
        int eocdOffsetInBuf = findZipEndOfCentralDirectoryRecord(buf);
        if (eocdOffsetInBuf == -1) {
            // No EoCD record found in the buffer
            return null;
        }
        // EoCD found
        buf.position(eocdOffsetInBuf);
        ByteBuffer eocd = buf.slice();
        eocd.order(ByteOrder.LITTLE_ENDIAN);
        return Pair.create(eocd, bufOffsetInFile + eocdOffsetInBuf);
    }

    /**
     * Returns the position at which ZIP End of Central Directory record starts in the provided
     * buffer or {@code -1} if the record is not present.
     *
     * <p>NOTE: Byte order of {@code zipContents} must be little-endian.
     */
    private static int findZipEndOfCentralDirectoryRecord(ByteBuffer zipContents) {
        assertByteOrderLittleEndian(zipContents);

        int archiveSize = zipContents.capacity();
        if (archiveSize < ZIP_EOCD_REC_MIN_SIZE) {
            return -1;
        }
        int maxCommentLength = Math.min(archiveSize - ZIP_EOCD_REC_MIN_SIZE, UINT16_MAX_VALUE);
        int eocdWithEmptyCommentStartPosition = archiveSize - ZIP_EOCD_REC_MIN_SIZE;
        for (int expectedCommentLength = 0; expectedCommentLength <= maxCommentLength;
                expectedCommentLength++) {
            int eocdStartPos = eocdWithEmptyCommentStartPosition - expectedCommentLength;
            if (zipContents.getInt(eocdStartPos) == ZIP_EOCD_REC_SIG) {
                int actualCommentLength =
                        getUnsignedInt16(
                                zipContents, eocdStartPos + ZIP_EOCD_COMMENT_LENGTH_FIELD_OFFSET);
                if (actualCommentLength == expectedCommentLength) {
                    return eocdStartPos;
                }
            }
        }

        return -1;
    }

    /**
     * Returns the ZIP64 End of Central Directory record of the provided ZIP file.
     */
    public static Pair<ByteBuffer, Long> findZip64EndOfCentralDirectoryRecord(
            RandomAccessFile zip, long eocdOffset)
            throws IOException, SignatureNotFoundException {
        return findZip64EndOfCentralDirectoryRecord(zip.getChannel(), eocdOffset);
    }

    public static Pair<ByteBuffer, Long> findZip64EndOfCentralDirectoryRecord(
            FileChannel zip, long eocdOffset)
            throws IOException, SignatureNotFoundException {
        long locatorPosition = eocdOffset - ZIP64_EOCD_LOCATOR_SIZE;
        if (locatorPosition < 0) {
            throw new SignatureNotFoundException(
                    "ZIP64 End of Central Directory Locator not found");
        }
        ByteBuffer locatorOffsetBuf = ByteBuffer.allocate(8);
        locatorOffsetBuf.order(ByteOrder.LITTLE_ENDIAN);
        zip.position(locatorPosition + ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET);
        readFully(zip, locatorOffsetBuf);

        long zip64EocdOffset = locatorOffsetBuf.getLong(0);
        // Verify that the ZIP64 EOCD offset is valid and starts before the locator position.
        if (zip64EocdOffset < 0 || zip64EocdOffset >= locatorPosition) {
            throw new SignatureNotFoundException(
                    "Invalid ZIP64 End of Central Directory offset: " + zip64EocdOffset);
        }

        ByteBuffer header = ByteBuffer.allocate(ZIP64_EOCD_REC_HEADER_SIZE);
        header.order(ByteOrder.LITTLE_ENDIAN);
        zip.position(zip64EocdOffset);
        readFully(zip, header);
        if (header.getInt(0) != ZIP64_EOCD_REC_SIG) {
            throw new SignatureNotFoundException(
                    "ZIP64 End of Central Directory record not found");
        }
        long zip64EocdLength =
                header.getLong(ZIP64_EOCD_SIZE_OFFSET) + ZIP64_EOCD_REC_HEADER_SIZE;
        if (zip64EocdLength < ZIP64_EOCD_REC_MIN_SIZE) {
            throw new SignatureNotFoundException(
                    "ZIP64 End of Central Directory record size is too small: " + zip64EocdLength);
        }
        // Verify that the ZIP64 EOCD record ends exactly where the locator begins.
        if (zip64EocdOffset + zip64EocdLength != locatorPosition) {
            throw new SignatureNotFoundException(
                    "ZIP64 End of Central Directory record size does not match locator offset");
        }

        long size = zip.size() - zip64EocdOffset;
        // Cap the size to 1MB. Although the ZIP64 specification allows an arbitrary size,
        // in practice it is small (a few KB). Enforcing a 1MB ceiling prevents
        // Denial of Service (system_server crash) during APK verification.
        if (size > ZIP64_EOCD_MAX_SIZE) {
            throw new SignatureNotFoundException(
                    "ZIP64 End of Central Directory record exceeds 1MB safety limit: "
                            + size);
        }
        ByteBuffer zip64Eocd = ByteBuffer.allocate((int) size);
        zip64Eocd.order(ByteOrder.LITTLE_ENDIAN);
        zip.position(zip64EocdOffset);
        readFully(zip, zip64Eocd);
        zip64Eocd.flip();
        return Pair.create(zip64Eocd, zip64EocdOffset);
    }

    /**
     * Returns {@code true} if the provided file contains a ZIP64 End of Central Directory
     * Locator.
     *
     * @param zipEndOfCentralDirectoryPosition offset of the ZIP End of Central Directory record
     *        in the file.
     *
     * @throws IOException if an I/O error occurs while reading the file.
     */
    public static final boolean isZip64EndOfCentralDirectoryLocatorPresent(
            RandomAccessFile zip, long zipEndOfCentralDirectoryPosition) throws IOException {
        return isZip64EndOfCentralDirectoryLocatorPresent(
                zip.getChannel(), zipEndOfCentralDirectoryPosition);
    }

    private static boolean isZip64EndOfCentralDirectoryLocatorPresent(
            ApkChannel zip, long zipEndOfCentralDirectoryPosition) throws IOException {
        return isZip64EndOfCentralDirectoryLocatorPresent(
                zip.getChannel(), zipEndOfCentralDirectoryPosition);
    }

    public static final boolean isZip64EndOfCentralDirectoryLocatorPresent(
            FileChannel zip, long zipEndOfCentralDirectoryPosition) throws IOException {
        // ZIP64 End of Central Directory Locator immediately precedes the ZIP End of Central
        // Directory Record.
        long locatorPosition = zipEndOfCentralDirectoryPosition - ZIP64_EOCD_LOCATOR_SIZE;
        if (locatorPosition < 0) {
            return false;
        }

        ByteBuffer buf = ByteBuffer.allocate(4);
        buf.order(ByteOrder.LITTLE_ENDIAN);
        zip.position(locatorPosition);
        readFully(zip, buf);
        return buf.getInt(0) == ZIP64_EOCD_LOCATOR_SIG;
    }

    /**
     * Returns whether the standard ZIP EOCD record contains any ZIP64 sentinel values,
     * indicating that the archive should be parsed as a ZIP64 archive.
     */
    public static boolean isZip64SentinelPresent(ByteBuffer eocd) {
        assertByteOrderLittleEndian(eocd);
        int position = eocd.position();
        return (getUnsignedInt16(eocd, position + ZIP_EOCD_NUM_RECORDS_FIELD_OFFSET)
                        == UINT16_MAX_VALUE)
                || (getUnsignedInt32(eocd, position + ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET)
                        == UINT32_MAX_VALUE)
                || (getUnsignedInt32(eocd, position + ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET)
                        == UINT32_MAX_VALUE);
    }

    /**
     * Returns whether the provided {@code zipEndOfCentralDirectory} is a zip64 End of Central
     * Directory based on the signature in the buffer's first four bytes.
     *
     * <p>Note: This method should only be called after verifying that the provided {@link
     * ByteBuffer} is in little-endian byte order.
     */
    public static boolean isEocdZip64(ByteBuffer zipEndOfCentralDirectory) {
        int eocdSig = zipEndOfCentralDirectory.getInt(zipEndOfCentralDirectory.position());
        if (eocdSig == ZIP64_EOCD_REC_SIG) {
            return true;
        } else if (eocdSig == ZIP_EOCD_REC_SIG) {
            return false;
        } else {
            throw new IllegalArgumentException(
                    "ByteBuffer is not a valid EoCD: signature=" + Integer.toHexString(eocdSig));
        }
    }

    /**
     * Returns the offset of the start of the ZIP Central Directory in the archive.
     *
     * <p>NOTE: Byte order of {@code zipEndOfCentralDirectory} must be little-endian.
     */
    public static long getZipEocdCentralDirectoryOffset(ByteBuffer zipEndOfCentralDirectory) {
        assertByteOrderLittleEndian(zipEndOfCentralDirectory);
        if (isEocdZip64(zipEndOfCentralDirectory)) {
            return zipEndOfCentralDirectory.getLong(
                    zipEndOfCentralDirectory.position()
                            + ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET);
        } else {
            return getUnsignedInt32(
                    zipEndOfCentralDirectory,
                    zipEndOfCentralDirectory.position() + ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET);
        }
    }

    /**
     * Sets the offset of the start of the ZIP Central Directory in the archive.
     *
     * <p>NOTE: Byte order of {@code zipEndOfCentralDirectory} must be little-endian.
     */
    public static void setZipEocdCentralDirectoryOffset(
            ByteBuffer zipEndOfCentralDirectory, long offset) {
        assertByteOrderLittleEndian(zipEndOfCentralDirectory);
        if (isEocdZip64(zipEndOfCentralDirectory)) {
            int position = zipEndOfCentralDirectory.position();
            long zip64EocdLength =
                    zipEndOfCentralDirectory.getLong(position + ZIP64_EOCD_SIZE_OFFSET)
                            + ZIP64_EOCD_REC_HEADER_SIZE;
            if ((zip64EocdLength < 0) || (zip64EocdLength > Integer.MAX_VALUE)) {
                throw new IllegalArgumentException(
                        "Provided buffer is a zip64 EoCD, but the record length is invalid: "
                                + zip64EocdLength);
            }
            if (zipEndOfCentralDirectory.remaining()
                    < (zip64EocdLength + ZIP64_EOCD_LOCATOR_SIZE)) {
                throw new IllegalArgumentException(
                        "Provided buffer is a zip64 EoCD, but it does not contain the expected "
                                + "zip64 EoCD locator; remaining: "
                                + zipEndOfCentralDirectory.remaining());
            }
            int eocdLocatorSig =
                    zipEndOfCentralDirectory.getInt(position + (int) zip64EocdLength);
            if (eocdLocatorSig != ZIP64_EOCD_LOCATOR_SIG) {
                throw new IllegalArgumentException(
                        "Provided buffer is a zip64 EoCD, but the locator signature is invalid: "
                                + Integer.toHexString(eocdLocatorSig));
            }
            long delta =
                    zipEndOfCentralDirectory.getLong(
                            position + ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET)
                            - offset;
            long zip64EocdOffset =
                    zipEndOfCentralDirectory.getLong(
                            position
                                    + (int) zip64EocdLength
                                    + ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET);
            zipEndOfCentralDirectory.putLong(
                    position
                            + (int) zip64EocdLength
                            + ZIP64_EOCD_LOCATOR_OFFSET_FIELD_OFFSET,
                    zip64EocdOffset - delta);
            zipEndOfCentralDirectory.putLong(
                    position + ZIP64_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET, offset);
        } else {
            setUnsignedInt32(
                    zipEndOfCentralDirectory,
                    zipEndOfCentralDirectory.position() + ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET,
                    offset);
        }
    }

    /**
     * Returns the size (in bytes) of the ZIP Central Directory.
     *
     * <p>NOTE: Byte order of {@code zipEndOfCentralDirectory} must be little-endian.
     */
    public static long getZipEocdCentralDirectorySizeBytes(ByteBuffer zipEndOfCentralDirectory) {
        assertByteOrderLittleEndian(zipEndOfCentralDirectory);
        if (isEocdZip64(zipEndOfCentralDirectory)) {
            return zipEndOfCentralDirectory.getLong(
                    zipEndOfCentralDirectory.position() + ZIP64_EOCD_REC_CD_SIZE_FIELD_OFFSET);
        } else {
            return getUnsignedInt32(
                    zipEndOfCentralDirectory,
                    zipEndOfCentralDirectory.position() + ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET);
        }
    }

    private static void assertByteOrderLittleEndian(ByteBuffer buffer) {
        if (buffer.order() != ByteOrder.LITTLE_ENDIAN) {
            throw new IllegalArgumentException("ByteBuffer byte order must be little endian");
        }
    }

    private static int getUnsignedInt16(ByteBuffer buffer, int offset) {
        return buffer.getShort(offset) & 0xffff;
    }

    private static long getUnsignedInt32(ByteBuffer buffer, int offset) {
        return buffer.getInt(offset) & 0xffffffffL;
    }

    private static void setUnsignedInt32(ByteBuffer buffer, int offset, long value) {
        if ((value < 0) || (value > 0xffffffffL)) {
            throw new IllegalArgumentException("uint32 value of out range: " + value);
        }
        buffer.putInt(offset, (int) value);
    }

    static void readFully(FileChannel fileChannel, ByteBuffer buf) throws IOException {
        while (buf.hasRemaining()) {
            int bytesRead = fileChannel.read(buf);
            if (bytesRead == -1) {
                throw new java.io.EOFException("EOF reached before buffer was fully filled");
            }
        }
    }
}
