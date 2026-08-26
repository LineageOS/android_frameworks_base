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

package android.app.admin.dataleakprevention;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.content.Intent;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class CheckContentUriParamsTest {

    private static final Uri TEST_URI = Uri.parse("content://authority/path");
    private static final int TEST_UID = 1010001;
    private static final Uri TEST_SRC_URI = Uri.parse("content://authority/src");
    private static final Uri TEST_DEST_URI = Uri.parse("content://authority/dest");

    @Test
    public void testCheckContentUriAccessParams_valid() {
        String filePath = "/storage/emulated/0/Download/file.pdf";
        int modeFlags =
                Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

        CheckContentUriAccessParams params =
                CheckContentUriAccessParams.builder(TEST_URI, TEST_UID, modeFlags)
                        .setFilePath(filePath)
                        .build();

        assertThat(params.getUri()).isEqualTo(TEST_URI);
        assertThat(params.getUid()).isEqualTo(TEST_UID);
        assertThat(params.getFilePath()).isEqualTo(filePath);
        assertThat(params.getModeFlags()).isEqualTo(modeFlags);
    }

    @Test
    public void testCheckContentUriAccessParams_nullUri_throws() {
        assertThrows(
                NullPointerException.class,
                () ->
                        CheckContentUriAccessParams.builder(
                                null, TEST_UID, Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    @Test
    public void testCheckContentUriAccessParams_invalidUid_throws() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        CheckContentUriAccessParams.builder(
                                TEST_URI, -1, Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }

    @Test
    public void testCheckContentUriAccessParams_modeFlagsMasking() {
        int inputFlags =
                Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
        CheckContentUriAccessParams params =
                CheckContentUriAccessParams.builder(TEST_URI, TEST_UID, inputFlags).build();

        assertThat(params.getModeFlags()).isEqualTo(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    @Test
    public void testCheckContentUriAccessParams_invalidModeFlags_throws() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CheckContentUriAccessParams.builder(TEST_URI, TEST_UID, 0));
    }

    @Test
    public void testCheckContentUriAccessParams_parceling() {
        CheckContentUriAccessParams original =
                CheckContentUriAccessParams.builder(
                                TEST_URI, TEST_UID, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .setFilePath("/storage/emulated/0/Download/file.pdf")
                        .build();
        CheckContentUriAccessParams parceled =
                parcelAndUnparcel(original, CheckContentUriAccessParams.CREATOR);

        assertThat(parceled).isEqualTo(original);
        assertThat(parceled.getUri()).isEqualTo(original.getUri());
        assertThat(parceled.getUid()).isEqualTo(original.getUid());
        assertThat(parceled.getFilePath()).isEqualTo(original.getFilePath());
        assertThat(parceled.getModeFlags()).isEqualTo(original.getModeFlags());
    }

    @Test
    public void testCheckContentUriAccessParams_equalsAndHashCode() {
        CheckContentUriAccessParams params1 =
                CheckContentUriAccessParams.builder(
                                TEST_URI, TEST_UID, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .setFilePath("/storage/emulated/0/Download/file.pdf")
                        .build();
        CheckContentUriAccessParams params2 =
                CheckContentUriAccessParams.builder(
                                TEST_URI, TEST_UID, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .setFilePath("/storage/emulated/0/Download/file.pdf")
                        .build();
        CheckContentUriAccessParams params3 =
                CheckContentUriAccessParams.builder(
                                Uri.parse("content://other_authority/path"),
                                TEST_UID,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .setFilePath("/storage/emulated/0/Download/file.pdf")
                        .build();
        CheckContentUriAccessParams params4 =
                CheckContentUriAccessParams.builder(
                                TEST_URI, TEST_UID, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .setFilePath("/storage/emulated/0/Download/other.pdf")
                        .build();
        CheckContentUriAccessParams params5 =
                CheckContentUriAccessParams.builder(
                                TEST_URI, TEST_UID, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                        .setFilePath("/storage/emulated/0/Download/file.pdf")
                        .build();
        CheckContentUriAccessParams params6 =
                CheckContentUriAccessParams.builder(
                                TEST_URI, TEST_UID + 1, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .setFilePath("/storage/emulated/0/Download/file.pdf")
                        .build();

        assertThat(params1).isEqualTo(params2);
        assertThat(params1.hashCode()).isEqualTo(params2.hashCode());
        assertThat(params1).isNotEqualTo(params3);
        assertThat(params1).isNotEqualTo(params4);
        assertThat(params1).isNotEqualTo(params5);
        assertThat(params1).isNotEqualTo(params6);
        assertThat(params1.toString()).contains("CheckContentUriAccessParams");
    }

    @Test
    public void testCheckContentUriAccessParams_describeContents() {
        CheckContentUriAccessParams params =
                CheckContentUriAccessParams.builder(
                                TEST_URI, TEST_UID, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        .build();
        assertThat(params.describeContents()).isEqualTo(0);
    }

    @Test
    public void testCheckContentUriAccessParams_newArray() {
        CheckContentUriAccessParams[] array = CheckContentUriAccessParams.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testCheckContentUriOperationParams_valid() {
        int operationType = CheckContentUriOperationParams.FILE_OPERATION_TYPE_COPY_AND_PASTE;

        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(TEST_SRC_URI, TEST_DEST_URI)
                        .setFileOperationType(operationType)
                        .build();

        assertThat(params.getSource()).isEqualTo(TEST_SRC_URI);
        assertThat(params.getDestination()).isEqualTo(TEST_DEST_URI);
        assertThat(params.getFileOperationType()).isEqualTo(operationType);
    }

    @Test
    public void testCheckContentUriOperationParams_defaults() {
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(TEST_SRC_URI, TEST_DEST_URI).build();

        assertThat(params.getSource()).isEqualTo(TEST_SRC_URI);
        assertThat(params.getDestination()).isEqualTo(TEST_DEST_URI);
        assertThat(params.getFileOperationType())
                .isEqualTo(CheckContentUriOperationParams.FILE_OPERATION_TYPE_UNKNOWN);
    }

    @Test
    public void testCheckContentUriOperationParams_nullSourceOrDestination_throws() {
        assertThrows(
                NullPointerException.class,
                () -> CheckContentUriOperationParams.builder(null, TEST_DEST_URI));
        assertThrows(
                NullPointerException.class,
                () -> CheckContentUriOperationParams.builder(TEST_SRC_URI, null));
    }

    @Test
    public void testCheckContentUriOperationParams_parceling() {
        CheckContentUriOperationParams original =
                CheckContentUriOperationParams.builder(TEST_SRC_URI, TEST_DEST_URI)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_MOVE)
                        .build();
        CheckContentUriOperationParams parceled =
                parcelAndUnparcel(original, CheckContentUriOperationParams.CREATOR);

        assertThat(parceled).isEqualTo(original);
        assertThat(parceled.getSource()).isEqualTo(original.getSource());
        assertThat(parceled.getDestination()).isEqualTo(original.getDestination());
        assertThat(parceled.getFileOperationType()).isEqualTo(original.getFileOperationType());
    }

    @Test
    public void testCheckContentUriOperationParams_equalsAndHashCode() {
        CheckContentUriOperationParams params1 =
                CheckContentUriOperationParams.builder(TEST_SRC_URI, TEST_DEST_URI)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COMPRESS)
                        .build();
        CheckContentUriOperationParams params2 =
                CheckContentUriOperationParams.builder(TEST_SRC_URI, TEST_DEST_URI)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COMPRESS)
                        .build();
        CheckContentUriOperationParams params3 =
                CheckContentUriOperationParams.builder(
                                Uri.parse("content://other/src"), TEST_DEST_URI)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COMPRESS)
                        .build();
        CheckContentUriOperationParams params4 =
                CheckContentUriOperationParams.builder(
                                TEST_SRC_URI, Uri.parse("content://other/dest"))
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_COMPRESS)
                        .build();
        CheckContentUriOperationParams params5 =
                CheckContentUriOperationParams.builder(TEST_SRC_URI, TEST_DEST_URI)
                        .setFileOperationType(
                                CheckContentUriOperationParams.FILE_OPERATION_TYPE_MOVE)
                        .build();

        assertThat(params1).isEqualTo(params2);
        assertThat(params1.hashCode()).isEqualTo(params2.hashCode());
        assertThat(params1).isNotEqualTo(params3);
        assertThat(params1).isNotEqualTo(params4);
        assertThat(params1).isNotEqualTo(params5);
        assertThat(params1.toString()).contains("CheckContentUriOperationParams");
    }

    @Test
    public void testCheckContentUriOperationParams_describeContents() {
        CheckContentUriOperationParams params =
                CheckContentUriOperationParams.builder(TEST_SRC_URI, TEST_DEST_URI).build();
        assertThat(params.describeContents()).isEqualTo(0);
    }

    @Test
    public void testCheckContentUriOperationParams_newArray() {
        CheckContentUriOperationParams[] array = CheckContentUriOperationParams.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testValidateUiHandlingMode_valid() {
        DataLeakPreventionManager.validateUiHandlingMode(
                DataLeakPreventionManager.UI_HANDLING_MODE_SILENT);
        DataLeakPreventionManager.validateUiHandlingMode(
                DataLeakPreventionManager.UI_HANDLING_MODE_SYSTEM_OWNED);
        DataLeakPreventionManager.validateUiHandlingMode(
                DataLeakPreventionManager.UI_HANDLING_MODE_CALLER_OWNED);
    }

    @Test
    public void testValidateUiHandlingMode_invalid_throws() {
        assertThrows(
                IllegalArgumentException.class,
                () -> DataLeakPreventionManager.validateUiHandlingMode(-1));
        assertThrows(
                IllegalArgumentException.class,
                () -> DataLeakPreventionManager.validateUiHandlingMode(999));
    }

    private <T> T parcelAndUnparcel(T obj, Parcelable.Creator<T> creator) {
        Parcel parcel = Parcel.obtain();
        try {
            ((Parcelable) obj).writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return creator.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }
}
