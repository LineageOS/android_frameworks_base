/*
 * Copyright (C) 2024 The Android Open Source Project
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
package com.android.server.autofill;

import static com.android.server.autofill.Helper.SaveInfoStats;
import static com.android.server.autofill.Helper.checkUriPermissions;
import static com.android.server.autofill.Helper.getSaveInfoStatsFromFillResponses;
import static com.android.server.autofill.Helper.sanitizeRemoteView;
import static com.android.server.autofill.Helper.sanitizeSlice;

import static com.google.common.truth.Truth.assertThat;

import android.app.ActivityManager;
import android.app.slice.Slice;
import android.app.slice.SliceSpec;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveInfo;
import android.util.SparseArray;
import android.widget.RemoteViews;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Collections;

@RunWith(JUnit4.class)
public class HelperTest {

    @Test
    public void testGetSaveInfoStatsFromFillResponses_nullFillResponses() {
        SaveInfoStats saveInfoStats = getSaveInfoStatsFromFillResponses(null);

        assertThat(saveInfoStats.saveInfoCount).isEqualTo(-1);
        assertThat(saveInfoStats.saveDataTypeCount).isEqualTo(-1);
    }

    @Test
    public void testGetSaveInfoStatsFromFillResponses_emptyFillResponseSparseArray() {
        SaveInfoStats saveInfoStats = getSaveInfoStatsFromFillResponses(new SparseArray<>());

        assertThat(saveInfoStats.saveInfoCount).isEqualTo(0);
        assertThat(saveInfoStats.saveDataTypeCount).isEqualTo(0);
    }

    @Test
    public void testGetSaveInfoStatsFromFillResponses_singleResponseWithoutSaveInfo() {
        FillResponse.Builder fillResponseBuilder = new FillResponse.Builder();
        // Add client state to satisfy the sanity check in FillResponseBuilder.build()
        Bundle clientState = new Bundle();
        fillResponseBuilder.setClientState(clientState);
        FillResponse testFillResponse = fillResponseBuilder.build();

        SparseArray<FillResponse> testFillResponses = new SparseArray<>();
        testFillResponses.put(0, testFillResponse);

        SaveInfoStats saveInfoStats = getSaveInfoStatsFromFillResponses(testFillResponses);

        assertThat(saveInfoStats.saveInfoCount).isEqualTo(0);
        assertThat(saveInfoStats.saveDataTypeCount).isEqualTo(0);
    }

    @Test
    public void testGetSaveInfoStatsFromFillResponses_singleResponseWithSaveInfo() {
        FillResponse.Builder fillResponseBuilder = new FillResponse.Builder();
        SaveInfo.Builder saveInfoBuilder = new SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_GENERIC);
        fillResponseBuilder.setSaveInfo(saveInfoBuilder.build());
        FillResponse testFillResponse = fillResponseBuilder.build();

        SparseArray<FillResponse> testFillResponses = new SparseArray<>();
        testFillResponses.put(0, testFillResponse);

        SaveInfoStats saveInfoStats = getSaveInfoStatsFromFillResponses(testFillResponses);

        assertThat(saveInfoStats.saveInfoCount).isEqualTo(1);
        assertThat(saveInfoStats.saveDataTypeCount).isEqualTo(1);
    }

    @Test
    public void testGetSaveInfoStatsFromFillResponses_multipleResponseWithDifferentTypeSaveInfo() {
        FillResponse.Builder fillResponseBuilder1 = new FillResponse.Builder();
        SaveInfo.Builder saveInfoBuilder1 = new SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_GENERIC);
        fillResponseBuilder1.setSaveInfo(saveInfoBuilder1.build());
        FillResponse testFillResponse1 = fillResponseBuilder1.build();

        FillResponse.Builder fillResponseBuilder2 = new FillResponse.Builder();
        SaveInfo.Builder saveInfoBuilder2 = new SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_ADDRESS);
        fillResponseBuilder2.setSaveInfo(saveInfoBuilder2.build());
        FillResponse testFillResponse2 = fillResponseBuilder2.build();

        FillResponse.Builder fillResponseBuilder3 = new FillResponse.Builder();
        SaveInfo.Builder saveInfoBuilder3 = new SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_ADDRESS);
        fillResponseBuilder3.setSaveInfo(saveInfoBuilder3.build());
        FillResponse testFillResponse3 = fillResponseBuilder3.build();

        SparseArray<FillResponse> testFillResponses = new SparseArray<>();
        testFillResponses.put(0, testFillResponse1);
        testFillResponses.put(1, testFillResponse2);
        testFillResponses.put(2, testFillResponse3);

        SaveInfoStats saveInfoStats = getSaveInfoStatsFromFillResponses(testFillResponses);

        // Save info count is 3. Since two save info share the same save data type, the distinct
        // save data type count is 2.
        assertThat(saveInfoStats.saveInfoCount).isEqualTo(3);
        assertThat(saveInfoStats.saveDataTypeCount).isEqualTo(2);
    }

    @Test
    public void testCheckUriPermissions_nullAndResourceUris() {
        assertThat(checkUriPermissions(0, null)).isTrue();
        assertThat(checkUriPermissions(10, null)).isTrue();

        assertThat(checkUriPermissions(0,
                Uri.parse("android.resource://com.android.server.autofill/123"))).isTrue();
        assertThat(checkUriPermissions(10,
                Uri.parse("android.resource://com.android.server.autofill/123"))).isTrue();
        assertThat(checkUriPermissions(0,
                Uri.parse("ANDROID.RESOURCE://com.android.server.autofill/123"))).isTrue();
    }

    @Test
    public void testCheckUriPermissions_contentUris() {
        assertThat(checkUriPermissions(0,
                Uri.parse("content://0@media/external/images/media/123"))).isTrue();
        assertThat(checkUriPermissions(0,
                Uri.parse("content://10@media/external/images/media/123"))).isFalse();
        assertThat(checkUriPermissions(10,
                Uri.parse("content://10@media/external/images/media/123"))).isTrue();
        assertThat(checkUriPermissions(10,
                Uri.parse("content://0@media/external/images/media/123"))).isFalse();

        // content URIs without explicit user ID in authority resolve to the caller's userId
        assertThat(checkUriPermissions(0,
                Uri.parse("content://media/external/images/media/123"))).isTrue();
        assertThat(checkUriPermissions(10,
                Uri.parse("content://media/external/images/media/123"))).isTrue();

        // Case-insensitivity for content scheme
        assertThat(checkUriPermissions(0,
                Uri.parse("CONTENT://0@media/external/images/media/123"))).isTrue();
        assertThat(checkUriPermissions(0,
                Uri.parse("CONTENT://10@media/external/images/media/123"))).isFalse();
    }

    @Test
    public void testCheckUriPermissions_disallowedSchemesAndFileUris() {
        // Raw file paths / schemeless URIs
        assertThat(checkUriPermissions(0,
                Uri.parse("/data/user/0/com.app/files/db"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("/data/media/0/test.png"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("/system/etc/hosts"))).isFalse();

        // file:// URIs
        assertThat(checkUriPermissions(0,
                Uri.parse("file:///data/user/0/com.app/files/db"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("file:///data/media/0/test.png"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("file:///storage/emulated/0/DCIM/pic.jpg"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("file:///etc/hosts"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("file://data/media/0/test.png"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("file:data/user/0/pic.png"))).isFalse();
        assertThat(checkUriPermissions(10,
                Uri.parse("file:///data/user/10/com.app/files/db"))).isFalse();

        // Other unsupported schemes
        assertThat(checkUriPermissions(0,
                Uri.parse("http://example.com/image.png"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("https://example.com/image.png"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("ftp://example.com/image.png"))).isFalse();
        assertThat(checkUriPermissions(0,
                Uri.parse("custom://example.com/image.png"))).isFalse();
    }

    @Test
    public void testSanitizeRemoteView() {
        assertThat(sanitizeRemoteView(null)).isNull();

        int currentUser = ActivityManager.getCurrentUser();
        int crossUser = currentUser + 10;
        String packageName = InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getPackageName();

        // Resource URI is allowed
        RemoteViews resourceView = new RemoteViews(packageName,
                android.R.layout.simple_list_item_1);
        resourceView.setImageViewUri(android.R.id.icon,
                Uri.parse("android.resource://" + packageName + "/123"));
        assertThat(sanitizeRemoteView(resourceView)).isNotNull();

        // Safe content URI is allowed
        RemoteViews safeContentView = new RemoteViews(packageName,
                android.R.layout.simple_list_item_1);
        safeContentView.setImageViewUri(android.R.id.icon,
                Uri.parse("content://" + currentUser + "@media/external/images/1"));
        assertThat(sanitizeRemoteView(safeContentView)).isNotNull();

        // File URI is sanitized to null
        RemoteViews fileView = new RemoteViews(packageName,
                android.R.layout.simple_list_item_1);
        fileView.setImageViewUri(android.R.id.icon,
                Uri.parse("file:///data/media/" + currentUser + "/photo.png"));
        assertThat(sanitizeRemoteView(fileView)).isNull();

        // Cross-user content URI is sanitized to null
        RemoteViews crossUserContentView = new RemoteViews(packageName,
                android.R.layout.simple_list_item_1);
        crossUserContentView.setImageViewUri(android.R.id.icon,
                Uri.parse("content://" + crossUser + "@media/external/images/1"));
        assertThat(sanitizeRemoteView(crossUserContentView)).isNull();
    }

    @Test
    public void testSanitizeSlice() {
        assertThat(sanitizeSlice(null)).isNull();

        int currentUser = ActivityManager.getCurrentUser();
        int crossUser = currentUser + 10;
        String packageName = InstrumentationRegistry.getInstrumentation()
                .getTargetContext().getPackageName();
        SliceSpec spec = new SliceSpec("type", 1);

        // Slice without icons is allowed
        Slice sliceWithoutIcons = new Slice.Builder(Uri.parse("content://test"), spec).build();
        assertThat(sanitizeSlice(sliceWithoutIcons)).isNotNull();

        // Resource icon is allowed
        Slice sliceWithResourceIcon = new Slice.Builder(Uri.parse("content://test"), spec)
                .addIcon(Icon.createWithResource(packageName,
                        android.R.drawable.ic_menu_add), null, Collections.emptyList())
                .build();
        assertThat(sanitizeSlice(sliceWithResourceIcon)).isNotNull();

        // Safe content URI icon is allowed
        Slice sliceWithSafeContentIcon = new Slice.Builder(Uri.parse("content://test"), spec)
                .addIcon(Icon.createWithContentUri(
                        Uri.parse("content://" + currentUser + "@media/external/images/1")),
                        null, Collections.emptyList())
                .build();
        assertThat(sanitizeSlice(sliceWithSafeContentIcon)).isNotNull();

        // Cross-user content URI icon is sanitized to null
        Slice sliceWithCrossUserContentIcon = new Slice.Builder(Uri.parse("content://test"), spec)
                .addIcon(Icon.createWithContentUri(
                        Uri.parse("content://" + crossUser + "@media/external/images/1")),
                        null, Collections.emptyList())
                .build();
        assertThat(sanitizeSlice(sliceWithCrossUserContentIcon)).isNull();

        // File URI icon is sanitized to null
        Slice sliceWithFileIcon = new Slice.Builder(Uri.parse("content://test"), spec)
                .addIcon(Icon.createWithContentUri(
                        Uri.parse("file:///data/user/" + currentUser + "/com.app/icon.png")),
                        null, Collections.emptyList())
                .build();
        assertThat(sanitizeSlice(sliceWithFileIcon)).isNull();
    }
}
