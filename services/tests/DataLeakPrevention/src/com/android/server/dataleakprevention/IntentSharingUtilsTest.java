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

package com.android.server.dataleakprevention;

import static com.android.server.dataleakprevention.IntentSharingUtils.calculateIntentTextSize;
import static com.android.server.dataleakprevention.IntentSharingUtils.collectContentUris;
import static com.android.server.dataleakprevention.IntentSharingUtils.collectIntentText;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.BadParcelableException;
import android.os.Bundle;
import android.os.Parcelable;
import android.util.ArraySet;
import android.util.SparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Tests for {@link IntentSharingUtils}. */
@RunWith(AndroidJUnit4.class)
public class IntentSharingUtilsTest {

    @Test
    public void testCollectContentUris_fromDataAndClipData() {
        Uri dataUri = Uri.parse("content://com.example/data");
        Uri clipUri = Uri.parse("content://com.example/clip");

        Intent intent = new Intent();
        intent.setData(dataUri);
        intent.setClipData(
                new ClipData("label", new String[] {"text/uri-list"}, new ClipData.Item(clipUri)));

        Set<Uri> uris = collectContentUris(intent);

        assertThat(uris).containsExactly(dataUri, clipUri);
    }

    @Test
    public void testCollectContentUris_fromNestedIntent() {
        Uri nestedUri = Uri.parse("content://com.example/nested");
        Intent nestedIntent = new Intent();
        nestedIntent.setData(nestedUri);

        Intent outerIntent = new Intent();
        outerIntent.setClipData(
                new ClipData(
                        "label", new String[] {"text/plain"}, new ClipData.Item(nestedIntent)));

        Set<Uri> uris = collectContentUris(outerIntent);

        assertThat(uris).containsExactly(nestedUri);
    }

    @Test
    public void testCalculateIntentTextSize_emptyIntent_returnsZero() {
        assertThat(calculateIntentTextSize(new Intent())).isEqualTo(0);
    }

    @Test
    public void testCalculateIntentTextSize_withClipDataTextAndLabel() {
        Intent intent = new Intent();
        intent.setClipData(ClipData.newPlainText("testLabel", "hello world"));

        // "testLabel".length() (9) + "hello world".length() (11) = 20
        assertThat(calculateIntentTextSize(intent)).isEqualTo(20);
    }

    @Test
    public void testCalculateIntentTextSize_withClipDataHtmlText() {
        Intent intent = new Intent();
        ClipData.Item item = new ClipData.Item("plain", "<html>html</html>");
        intent.setClipData(new ClipData("label", new String[] {"text/html"}, item));

        // label (5) + plain (5) + <html>html</html> (17) = 27
        assertThat(calculateIntentTextSize(intent)).isEqualTo(27);
    }

    @Test
    public void testCalculateIntentTextSize_withNestedIntentInClipData() {
        Intent nestedIntent = new Intent();
        nestedIntent.setClipData(ClipData.newPlainText("inner", "nested text"));

        Intent outerIntent = new Intent();
        outerIntent.setClipData(
                new ClipData(
                        "outer", new String[] {"text/plain"}, new ClipData.Item(nestedIntent)));

        // outer label "outer" (5) + inner label "inner" (5) + "nested text" (11) = 21
        assertThat(calculateIntentTextSize(outerIntent)).isEqualTo(21);
    }

    @Test
    public void testCollectIntentText_withClipDataInBundleExtra() {
        Intent intent = new Intent();
        ClipData clipData = ClipData.newPlainText("bundleClipLabel", "bundleClipText");
        intent.putExtra("clip_data_key", clipData);

        List<CharSequence> texts = collectIntentText(intent);

        assertThat(texts).containsExactly("bundleClipLabel", "bundleClipText");
    }

    @Test
    public void testCollectIntentText_withNestedBundleAndArrayExtras() {
        Intent intent = new Intent();
        Bundle innerBundle = new Bundle();
        innerBundle.putCharSequenceArray("array_key", new CharSequence[] {"one", "two"});
        intent.putExtra("nested_bundle", innerBundle);

        List<CharSequence> texts = collectIntentText(intent);

        assertThat(texts).containsExactly("one", "two");
    }

    @Test
    public void testCollectIntentText_withSparseArrayExtra() {
        Intent intent = new Intent();
        SparseArray<Parcelable> sparseArray = new SparseArray<>();

        Bundle nestedBundle = new Bundle();
        nestedBundle.putCharSequence("bundle_key", "sparse bundle text");
        sparseArray.put(0, nestedBundle);

        Intent nestedIntent = new Intent();
        nestedIntent.putExtra("intent_key", "sparse intent text");
        sparseArray.put(1, nestedIntent);

        ClipData clipData = ClipData.newPlainText("clip_label", "sparse clip text");
        sparseArray.put(2, clipData);

        Bundle extraBundle = new Bundle();
        extraBundle.putSparseParcelableArray("sparse_array_key", sparseArray);
        intent.putExtra("extra_bundle", extraBundle);

        List<CharSequence> texts = collectIntentText(intent);

        assertThat(texts)
                .containsExactly(
                        "sparse bundle text",
                        "sparse intent text",
                        "clip_label",
                        "sparse clip text");
    }

    @Test
    public void testCollectIntentText_getExtrasThrowsException_handledGracefully() {
        Intent mockIntent = mock(Intent.class);
        when(mockIntent.getClipData()).thenReturn(ClipData.newPlainText("label", "valid text"));
        when(mockIntent.getExtras()).thenThrow(new BadParcelableException("Malformed extras"));

        List<CharSequence> texts = collectIntentText(mockIntent);

        assertThat(texts).containsExactly("label", "valid text");
    }

    @Test
    public void testCollectIntentText_bundleKeySetThrowsException_handledGracefully() {
        Intent intent = new Intent();
        Bundle mockBundle = mock(Bundle.class);
        when(mockBundle.keySet()).thenThrow(new BadParcelableException("Malformed keySet"));
        intent.putExtra("bad_bundle", mockBundle);

        List<CharSequence> texts = collectIntentText(intent);

        assertThat(texts).isEmpty();
    }

    @Test
    public void testCollectIntentText_bundleGetThrowsExceptionForKey_skipsKeyAndContinues() {
        Intent intent = new Intent();
        Bundle mockBundle = mock(Bundle.class);
        when(mockBundle.keySet()).thenReturn(new ArraySet<>(Arrays.asList("bad_key", "good_key")));
        when(mockBundle.get("bad_key")).thenThrow(new BadParcelableException("Bad key"));
        when(mockBundle.get("good_key")).thenReturn("good_value");
        intent.putExtra("test_bundle", mockBundle);

        List<CharSequence> texts = collectIntentText(intent);

        assertThat(texts).containsExactly("good_value");
    }
}
