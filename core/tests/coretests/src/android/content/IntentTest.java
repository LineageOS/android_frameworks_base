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

package android.content;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.pm.LabeledIntent;
import android.net.Uri;
import android.os.Binder;
import android.os.Process;
import java.lang.reflect.Field;
import java.util.ArrayList;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.platform.test.annotations.AsbSecurityTest;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.security.Flags;
import android.util.ArraySet;
import android.util.Xml;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.content.ReferrerIntent;
import com.android.internal.util.XmlUtils;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 *  Build/Install/Run:
 *   atest FrameworksCoreTests:IntentTest
 */
@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class IntentTest {
    private static final String TEST_ACTION = "android.content.IntentTest_test";
    private static final String TEST_EXTRA_NAME = "testExtraName";

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_PREVENT_INTENT_REDIRECT)
    public void testReadFromParcelWithExtraIntentKeys() {
        Intent intent = new Intent("TEST_ACTION");
        intent.putExtra(TEST_EXTRA_NAME, new Intent(TEST_ACTION));
        // Not an intent, don't count.
        intent.putExtra(TEST_EXTRA_NAME + "2", 1);
        ArrayList<Intent> intents = new ArrayList<>();
        intents.add(new Intent(TEST_ACTION));
        intent.putParcelableArrayListExtra(TEST_EXTRA_NAME + "3", intents);
        intent.setClipData(ClipData.newIntent("label", new Intent(TEST_ACTION)));

        intent.collectExtraIntentKeys();
        final Parcel parcel = Parcel.obtain();
        intent.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        final Intent target = new Intent();
        target.readFromParcel(parcel);

        assertEquals(intent.getAction(), target.getAction());
        assertEquals(intent.getExtraIntentKeys(), target.getExtraIntentKeys());
        assertThat(intent.getExtraIntentKeys()).hasSize(3);
    }

    @Test
    public void testCreatorTokenInfo() {
        Intent intent = new Intent(TEST_ACTION);
        IBinder creatorToken = new Binder();

        intent.setCreatorToken(creatorToken);
        assertThat(intent.getCreatorToken()).isEqualTo(creatorToken);

        intent.removeCreatorTokenInfo();
        assertThat(intent.getCreatorToken()).isNull();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_PREVENT_INTENT_REDIRECT)
    public void testCollectExtraIntentKeys() {
        Intent intent = new Intent(TEST_ACTION);

        Intent[] intents = new Intent[10];
        for (int i = 0; i < intents.length; i++) {
            intents[i] = new Intent("action" + i);
        }
        Intent[] intents2 = new Intent[2]; // intents[6-7]
        System.arraycopy(intents, 6, intents2, 0, intents2.length);
        ArrayList<Intent> intents3 = new ArrayList<>(2);
        intents3.addAll(Arrays.asList(intents).subList(8, 10)); // intents[8-9]
        intent.putExtra("key1", intents[0]);
        intent.putExtra("array-key", intents2);
        intent.setClipData(ClipData.newIntent("label2", intents[1]));
        intent.putExtra("intkey", 1);
        intents[0].putExtra("key3", intents[2]);
        intents[0].setClipData(ClipData.newIntent("label4", intents[3]));
        intents[0].putParcelableArrayListExtra("array-list-key", intents3);
        intents[1].putExtra("key3", intents[4]);
        intents[1].setClipData(ClipData.newIntent("label4", intents[5]));
        intents[5].putExtra("intkey", 2);

        intent.collectExtraIntentKeys();

        // collect all actions of nested intents.
        final List<String> actions = new ArrayList<>();
        intent.forEachNestedCreatorToken(intent1 -> {
            actions.add(intent1.getAction());
        });
        assertThat(actions).hasSize(10);
        for (int i = 0; i < intents.length; i++) {
            assertThat(actions).contains("action" + i);
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_PREVENT_INTENT_REDIRECT)
    public void testCheckCreatorToken() {
        Intent intent = new Intent(TEST_ACTION);
        Intent nestedIntent = new Intent("nested");
        intent.putExtra("nested", nestedIntent);

        intent.collectExtraIntentKeys();

        Parcel parcel = Parcel.obtain();
        intent.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        Intent parsedIntent1 = new Intent();
        parsedIntent1.readFromParcel(parcel);

        parcel.setDataPosition(0);
        Intent parsedIntent2 = new Intent();
        parsedIntent2.readFromParcel(parcel);
        parcel.recycle();

        Intent parsedNestedIntent1 = parsedIntent1.getParcelableExtra("nested", Intent.class);
        Intent.maybeMarkAsMissingCreatorToken(parsedNestedIntent1);
        assertTrue((parsedNestedIntent1.getExtendedFlags()
                & Intent.EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN) != 0);

        parsedIntent2.checkCreatorToken();
        Intent parsedNestedIntent2 = parsedIntent2.getParcelableExtra("nested", Intent.class);
        Intent.maybeMarkAsMissingCreatorToken(parsedNestedIntent2);
        assertEquals(0, parsedNestedIntent2.getExtendedFlags()
                & Intent.EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_PREVENT_INTENT_REDIRECT)
    @AsbSecurityTest(cveBugId = 525099538)
    public void testCheckCreatorToken_nestedAtDepth3_armsContainer() {
        Intent intent = new Intent(TEST_ACTION);
        Intent level1 = new Intent("level1");
        Intent level2 = new Intent("level2");
        level1.putExtra("level2", level2);
        intent.putExtra("level1", level1);

        // 1. Collect keys BEFORE adding level3. This simulates an attacker
        // hiding level3 from mNestedIntentKeys so it won't be marked trusted.
        intent.collectExtraIntentKeys();

        // 2. Sneak the payload in
        Intent level3 = new Intent("level3");
        level2.putExtra("level3", level3);

        Parcel parcel = Parcel.obtain();
        intent.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        Intent parsedIntent = new Intent();
        parsedIntent.readFromParcel(parcel);
        parcel.recycle();

        // 3. Apply the fix: this should now arm level2's bundle with FLAG_VERIFY_TOKENS_PRESENT
        parsedIntent.checkCreatorToken();

        Intent parsedLevel1 = parsedIntent.getParcelableExtra("level1", Intent.class);
        Intent parsedLevel2 = parsedLevel1.getParcelableExtra("level2", Intent.class);

        // 4. Because level3 was omitted from keys, it is NOT trusted.
        // If the fix works, level2's bundle is armed, and the getParcelableExtra
        // extraction will automatically apply the missing token flag.
        Intent parsedLevel3 = parsedLevel2.getParcelableExtra("level3", Intent.class);

        assertTrue((parsedLevel3.getExtendedFlags()
                       & Intent.EXTENDED_FLAG_MISSING_CREATOR_OR_INVALID_TOKEN) != 0);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_PREVENT_INTENT_REDIRECT)
    public void testFillInCreatorTokenInfo() {
        // case 1: intent does not have creatorTokenInfo; fillinIntent contains creatorTokenInfo
        Intent intent = new Intent();
        Intent fillInIntent = new Intent();
        fillInIntent.setCreatorToken(new Binder());
        fillInIntent.putExtra("extraKey", new Intent());

        fillInIntent.collectExtraIntentKeys();
        intent.fillIn(fillInIntent, 0);

        // extra intent keys are merged
        assertThat(intent.getExtraIntentKeys()).isEqualTo(fillInIntent.getExtraIntentKeys());
        // but creator token is not overwritten.
        assertThat(intent.getCreatorToken()).isNull();


        // case 2: Both intent and fillInIntent contains creatorToken, intent's creatorToken is not
        // overwritten.
        intent = new Intent();
        IBinder creatorToken = new Binder();
        intent.setCreatorToken(creatorToken);
        fillInIntent = new Intent();
        fillInIntent.setCreatorToken(new Binder());

        intent.fillIn(fillInIntent, 0);

        assertThat(intent.getCreatorToken()).isEqualTo(creatorToken);


        // case 3: Contains duplicate extra keys
        intent = new Intent();
        intent.putExtra("key1", new Intent());
        intent.putExtra("key2", new Intent());
        fillInIntent = new Intent();
        fillInIntent.putExtra("key1", new Intent());
        fillInIntent.putExtra("key3", new Intent());

        intent.collectExtraIntentKeys();
        Set originalIntentKeys = new ArraySet<>(intent.getExtraIntentKeys());

        fillInIntent.collectExtraIntentKeys();
        intent.fillIn(fillInIntent, 0);

        assertThat(intent.getExtraIntentKeys()).hasSize(3);
        assertTrue(intent.getExtraIntentKeys().containsAll(originalIntentKeys));
        assertTrue(intent.getExtraIntentKeys().containsAll(fillInIntent.getExtraIntentKeys()));


        // case 4: Both contains a mixture of extras and clip data. NOT force to fill in clip data.
        intent = new Intent();
        ClipData clipData = ClipData.newIntent("clip", new Intent());
        clipData.addItem(new ClipData.Item(new Intent()));
        intent.setClipData(clipData);
        intent.putExtra("key1", new Intent());
        intent.putExtra("key2", new Intent());
        fillInIntent = new Intent();
        ClipData fillInClipData = ClipData.newIntent("clip", new Intent());
        fillInClipData.addItem(new ClipData.Item(new Intent()));
        fillInClipData.addItem(new ClipData.Item(new Intent()));
        fillInIntent.setClipData(fillInClipData);
        fillInIntent.putExtra("key1", new Intent());
        fillInIntent.putExtra("key3", new Intent());

        intent.collectExtraIntentKeys();
        originalIntentKeys = new ArraySet<>(intent.getExtraIntentKeys());
        fillInIntent.collectExtraIntentKeys();
        intent.fillIn(fillInIntent, 0);

        // size is 5 ( 3 extras merged from both + 2 clip data in the original.
        assertThat(intent.getExtraIntentKeys()).hasSize(5);
        // all keys from original are kept.
        assertTrue(intent.getExtraIntentKeys().containsAll(originalIntentKeys));
        // Not all keys from fillInIntent are kept - clip data keys are dropped.
        assertFalse(intent.getExtraIntentKeys().containsAll(fillInIntent.getExtraIntentKeys()));


        // case 5: Both contains a mixture of extras and clip data. Force to fill in clip data.
        intent = new Intent();
        clipData = ClipData.newIntent("clip", new Intent());
        clipData.addItem(new ClipData.Item(new Intent()));
        clipData.addItem(new ClipData.Item(new Intent()));
        clipData.addItem(new ClipData.Item(new Intent()));
        intent.setClipData(clipData);
        intent.putExtra("key1", new Intent());
        intent.putExtra("key2", new Intent());
        fillInIntent = new Intent();
        fillInClipData = ClipData.newIntent("clip", new Intent());
        fillInClipData.addItem(new ClipData.Item(new Intent()));
        fillInClipData.addItem(new ClipData.Item(new Intent()));
        fillInIntent.setClipData(fillInClipData);
        fillInIntent.putExtra("key1", new Intent());
        fillInIntent.putExtra("key3", new Intent());

        intent.collectExtraIntentKeys();
        originalIntentKeys = new ArraySet<>(intent.getExtraIntentKeys());
        fillInIntent.collectExtraIntentKeys();
        intent.fillIn(fillInIntent, Intent.FILL_IN_CLIP_DATA);

        // size is 6 ( 3 extras merged from both + 3 clip data in the fillInIntent.
        assertThat(intent.getExtraIntentKeys()).hasSize(6);
        // all keys from fillInIntent are kept.
        assertTrue(intent.getExtraIntentKeys().containsAll(fillInIntent.getExtraIntentKeys()));
        // Not all keys from intent are kept - clip data keys are dropped.
        assertFalse(intent.getExtraIntentKeys().containsAll(originalIntentKeys));
    }

    @Test
    public void testSetIntentExtrasClassLoaderEffectiveAfterExtraBundleUnparcel() {
        Intent intent = new Intent();
        intent.putExtra("bundle", new Bundle());

        final Parcel parcel = Parcel.obtain();
        intent.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        final Intent target = new Intent();
        target.readFromParcel(parcel);
        target.collectExtraIntentKeys();
        ClassLoader cl = new ClassLoader() {
        };
        target.setExtrasClassLoader(cl);
        assertThat(target.getBundleExtra("bundle").getClassLoader()).isEqualTo(cl);
    }

    @Test
    public void testBundlePutAllClassLoader() {
        Intent intent = new Intent();
        Bundle b1 = new Bundle();
        b1.putBundle("bundle", new Bundle());
        intent.putExtra("b1", b1);
        final Parcel parcel = Parcel.obtain();
        intent.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        final Intent target = new Intent();
        target.readFromParcel(parcel);

        ClassLoader cl = new ClassLoader() {
        };
        target.setExtrasClassLoader(cl);
        Bundle b2 = new Bundle();
        b2.putAll(target.getBundleExtra("b1"));
        assertThat(b2.getBundle("bundle").getClassLoader()).isEqualTo(cl);
    }

    @Test
    public void testSaveToXmlAndRestore() throws Exception {
        // Create an intent and set fields.
        Intent original = new Intent();
        original.setAction(Intent.ACTION_MAIN);
        original.setComponent(ComponentName.createRelative("com.intent.test", "IntentTest"));
        original.setData(Uri.parse("content://path/to/file.txt"));
        original.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        original.setIdentifier("unique_identifier");
        original.setPackage("com.intent.test");
        original.addCategory(Intent.CATEGORY_LAUNCHER);
        original.putExtra("Name", "Some really important data");

        String tag = "intent";

        // Write to xml.
        ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
        TypedXmlSerializer serializer = Xml.resolveSerializer(byteArrayOutputStream);
        serializer.startDocument(null, true);
        serializer.startTag(null, tag);
        original.saveToXml(serializer);
        serializer.endTag(null, tag);
        serializer.endDocument();

        // Restore from xml.
        ByteArrayInputStream byteArrayInputStream =
                new ByteArrayInputStream(byteArrayOutputStream.toByteArray());
        TypedXmlPullParser parser = Xml.resolvePullParser(byteArrayInputStream);
        XmlUtils.beginDocument(parser, tag);
        Intent restored = Intent.restoreFromXml(parser);

        // Verify that the restored intent passed filterEquals on the original.
        assertTrue(original.filterEquals(restored));
    }

    @Test
    public void testStripForHistory_noExtrasOrClipData() {
        Intent intent = new Intent("action.TEST");

        assertFalse(intent.canStripForHistory());
        assertThat(intent.maybeStripForHistory()).isSameInstanceAs(intent);
    }

    @Test
    public void testStripForHistory_withUnparcelledExtras() {
        Intent intent = new Intent("action.TEST");
        intent.putExtra("key", "value");

        assertFalse(intent.canStripForHistory());
        assertThat(intent.maybeStripForHistory()).isSameInstanceAs(intent);
    }

    @Test
    public void testStripForHistory_withParcelledExtras() {
        Intent intent = new Intent("action.TEST");
        intent.putExtra("key", "value");

        Parcel parcel = Parcel.obtain();
        intent.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        Intent unparcelledIntent = Intent.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertTrue(unparcelledIntent.canStripForHistory());

        Intent stripped = unparcelledIntent.maybeStripForHistory();
        assertThat(stripped).isNotSameInstanceAs(unparcelledIntent);
        assertThat(stripped.getAction()).isEqualTo("action.TEST");
        assertFalse(stripped.hasExtra("key"));
    }

    @Test
    public void testStripForHistory_withClipData() {
        Intent intent = new Intent("action.TEST");
        intent.setClipData(ClipData.newPlainText("label", "text"));

        assertTrue(intent.canStripForHistory());

        Intent stripped = intent.maybeStripForHistory();
        assertThat(stripped).isNotSameInstanceAs(intent);
        assertThat(stripped.getAction()).isEqualTo("action.TEST");
        assertThat(stripped.getClipData()).isNull();
    }

    @Test
    public void testHasWebURI() {
        Intent intent = new Intent();
        assertFalse(intent.hasWebURI());
        intent.setData(Uri.parse("http://www.google.com"));
        assertTrue(intent.hasWebURI());
        intent.setData(Uri.parse("https://www.google.com"));
        assertTrue(intent.hasWebURI());
        intent.setData(Uri.parse("ftp://www.google.com"));
        assertFalse(intent.hasWebURI());
    }

    @Test
    public void testIsWebIntent() {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setData(Uri.parse("http://www.google.com"));
        assertTrue(intent.isWebIntent());

        intent.setAction(Intent.ACTION_EDIT);
        assertFalse(intent.isWebIntent());

        intent.setAction(Intent.ACTION_VIEW);
        intent.setData(Uri.parse("ftp://www.google.com"));
        assertFalse(intent.isWebIntent());
    }

    @Test
    public void testIsImplicitImageCaptureIntent() {
        Intent intent = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
        assertTrue(intent.isImplicitImageCaptureIntent());

        intent.setPackage("com.example.app");
        assertFalse(intent.isImplicitImageCaptureIntent());

        intent.setPackage(null);
        intent.setComponent(new ComponentName("com.example.app", "com.example.app.MainActivity"));
        assertFalse(intent.isImplicitImageCaptureIntent());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_PREVENT_INTENT_REDIRECT)
    public void testPrepareToLeaveProcess() {
        Intent intent = new Intent();
        intent.putExtra("nested_intent", new Intent("nested.action"));

        intent.prepareToLeaveProcess(true);

        // Verify that collectExtraIntentKeys() was called as part of leaving the process
        assertThat(intent.getExtraIntentKeys()).isNotNull();
        assertThat(intent.getExtraIntentKeys()).hasSize(1);
    }

    @Test
    public void testPrepareToEnterProcess() {
        Intent intent = new Intent();
        intent.putExtra("nested_intent", new Intent("nested.action"));

        AttributionSource source = new AttributionSource.Builder(Process.myUid()).build();
        intent.prepareToEnterProcess(true, source);

        // Verify that the intent is defusable and processes without crashing
        assertThat(intent.hasExtra("nested_intent")).isTrue();
    }

    @Test
    public void testMigrateExtraStreamToClipData_actionSend() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("image/png");
        Uri streamUri = Uri.parse("content://com.example/image.png");
        intent.putExtra(Intent.EXTRA_STREAM, streamUri);

        boolean migrated = intent.migrateExtraStreamToClipData();

        assertTrue(migrated);
        ClipData clipData = intent.getClipData();
        assertThat(clipData).isNotNull();
        assertThat(clipData.getItemCount()).isEqualTo(1);
        assertThat(clipData.getItemAt(0).getUri()).isEqualTo(streamUri);
    }

    @Test
    public void testMigrateExtraStreamToClipData_actionSendMultiple() {
        Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
        intent.setType("image/png");
        Uri streamUri1 = Uri.parse("content://com.example/image1.png");
        Uri streamUri2 = Uri.parse("content://com.example/image2.png");
        ArrayList<Uri> uris = new ArrayList<>();
        uris.add(streamUri1);
        uris.add(streamUri2);
        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);

        boolean migrated = intent.migrateExtraStreamToClipData();

        assertTrue(migrated);
        ClipData clipData = intent.getClipData();
        assertThat(clipData).isNotNull();
        assertThat(clipData.getItemCount()).isEqualTo(2);
        assertThat(clipData.getItemAt(0).getUri()).isEqualTo(streamUri1);
        assertThat(clipData.getItemAt(1).getUri()).isEqualTo(streamUri2);
    }

    @Test
    public void testMigrateExtraStreamToClipData_actionChooser() {
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("image/png");
        Uri streamUri = Uri.parse("content://com.example/image.png");
        sendIntent.putExtra(Intent.EXTRA_STREAM, streamUri);

        Intent chooserIntent = new Intent(Intent.ACTION_CHOOSER);
        chooserIntent.putExtra(Intent.EXTRA_INTENT, sendIntent);

        boolean migrated = chooserIntent.migrateExtraStreamToClipData();

        assertTrue(migrated);
        ClipData clipData = sendIntent.getClipData();
        assertThat(clipData).isNotNull();
        assertThat(clipData.getItemCount()).isEqualTo(1);
        assertThat(clipData.getItemAt(0).getUri()).isEqualTo(streamUri);
    }
    @Test
    @RequiresFlagsEnabled(Flags.FLAG_PREVENT_INTENT_REDIRECT)
    public void testCheckCreatorToken_cyclicIntents_noInfiniteLoop() {
        Intent intent1 = new Intent("action1");
        Intent intent2 = new Intent("action2");
        intent1.putExtra("nested2", intent2);
        intent2.putExtra("nested1", intent1);

        // We need to collect keys first.
        intent1.collectExtraIntentKeys();

        // This should not infinite loop
        intent1.checkCreatorToken();
    }

    @Test
    public void testLabeledIntentKeepFromParcelFlag() throws Exception {
        LabeledIntent intent = new LabeledIntent(new Intent("action"), "sourcePackage", 123, 456);
        Parcel parcel = Parcel.obtain();
        try {
            intent.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            LabeledIntent unparceled = LabeledIntent.CREATOR.createFromParcel(parcel);

            Field localFlagsField = Intent.class.getDeclaredField("mLocalFlags");
            localFlagsField.setAccessible(true);
            int localFlags = (int) localFlagsField.get(unparceled);

            Field fromParcelField = Intent.class.getDeclaredField("LOCAL_FLAG_FROM_PARCEL");
            fromParcelField.setAccessible(true);
            int fromParcelFlag = (int) fromParcelField.get(null);

            assertTrue("LOCAL_FLAG_FROM_PARCEL should be set", (localFlags & fromParcelFlag) != 0);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testReferrerIntentKeepFromParcelFlag() throws Exception {
        ReferrerIntent intent = new ReferrerIntent(new Intent("action"), "referrer", new Binder());
        Parcel parcel = Parcel.obtain();
        try {
            intent.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            ReferrerIntent unparceled = ReferrerIntent.CREATOR.createFromParcel(parcel);

            Field localFlagsField = Intent.class.getDeclaredField("mLocalFlags");
            localFlagsField.setAccessible(true);
            int localFlags = (int) localFlagsField.get(unparceled);

            Field fromParcelField = Intent.class.getDeclaredField("LOCAL_FLAG_FROM_PARCEL");
            fromParcelField.setAccessible(true);
            int fromParcelFlag = (int) fromParcelField.get(null);

            assertTrue("LOCAL_FLAG_FROM_PARCEL should be set", (localFlags & fromParcelFlag) != 0);
        } finally {
            parcel.recycle();
        }
    }
}
