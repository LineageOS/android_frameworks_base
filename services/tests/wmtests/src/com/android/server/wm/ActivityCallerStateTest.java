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

package com.android.server.wm;

import static android.os.Process.INVALID_UID;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.fail;

import android.content.Intent;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;
import android.platform.test.annotations.Presubmit;
import android.util.Xml;

import androidx.test.filters.SmallTest;

import com.android.internal.util.XmlUtils;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.server.uri.GrantUri;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/**
 * Build/Install/Run:
 *  atest WmTests:ActivityCallerStateTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class ActivityCallerStateTest extends WindowTestsBase {
    private static final int TEST_UID_1 = 1000;
    private static final int TEST_UID_2 = 2000;
    private static final int INVALID_MODE_FLAGS = 0;

    private static final String TEST_PACKAGE_1 = "com.test.pkg1";
    private static final String TEST_PATH_URI_STRING = "content://test/path";

    private ActivityCallerState mCallerState;

    @Before
    public void setUp() throws Exception {
        mCallerState = new ActivityCallerState(mWm.mAtmService);
    }

    @Test
    public void testGetCallerInfo_unknownToken_returnsNullAndDefaults() {
        final IBinder token = new Binder();
        assertThat(mCallerState.hasCaller(token)).isFalse();
        assertThat(mCallerState.getCallerInfo(token)).isNull();
        assertThat(mCallerState.getUid(token)).isEqualTo(INVALID_UID);
        assertThat(mCallerState.getPackage(token)).isNull();
        assertThat(mCallerState.isShareIdentityEnabled(token)).isFalse();
    }

    @Test
    public void testAddAndGetCallerInfo_success() {
        final IBinder token = new Binder();
        final ActivityCallerState.CallerInfo callerInfo =
                createTestCallerInfo(true /* isShareIdentityEnabled */);

        mCallerState.add(token, callerInfo);

        assertThat(mCallerState.hasCaller(token)).isTrue();
        assertThat(mCallerState.getCallerInfo(token)).isEqualTo(callerInfo);
        assertThat(mCallerState.getUid(token)).isEqualTo(TEST_UID_1);
        assertThat(mCallerState.getPackage(token)).isEqualTo(TEST_PACKAGE_1);
        assertThat(mCallerState.isShareIdentityEnabled(token)).isTrue();
    }

    @Test
    public void testActivityCallerState_multipleTokens_tokenIsolationAndStateManagement() {
        final IBinder tokenA = new Binder();
        final IBinder tokenB = new Binder();
        final IBinder tokenC = new Binder();

        final GrantUri uriA = createGrantUri("content://test/uriA");
        final GrantUri uriB = createGrantUri("content://test/uriB");

        final ActivityCallerState.CallerInfo callerInfoA = new ActivityCallerState.CallerInfo(
                TEST_UID_1, TEST_PACKAGE_1, true /* isShareIdentityEnabled */);
        callerInfoA.mReadableContentUris.add(uriA);

        final ActivityCallerState.CallerInfo callerInfoB = new ActivityCallerState.CallerInfo(
                TEST_UID_2, "com.example.caller2", false /* isShareIdentityEnabled */);
        callerInfoB.mWritableContentUris.add(uriB);

        mCallerState.add(tokenA, callerInfoA);
        mCallerState.add(tokenB, callerInfoB);

        // Verify tokenA state & isolation
        assertThat(mCallerState.hasCaller(tokenA)).isTrue();
        assertThat(mCallerState.getUid(tokenA)).isEqualTo(TEST_UID_1);
        assertThat(mCallerState.getPackage(tokenA)).isEqualTo(TEST_PACKAGE_1);
        assertThat(mCallerState.isShareIdentityEnabled(tokenA)).isTrue();
        assertThat(mCallerState.checkContentUriPermission(tokenA, uriA,
                Intent.FLAG_GRANT_READ_URI_PERMISSION)).isTrue();

        // Verify tokenB state & isolation
        assertThat(mCallerState.hasCaller(tokenB)).isTrue();
        assertThat(mCallerState.getUid(tokenB)).isEqualTo(TEST_UID_2);
        assertThat(mCallerState.getPackage(tokenB)).isEqualTo("com.example.caller2");
        assertThat(mCallerState.isShareIdentityEnabled(tokenB)).isFalse();
        assertThat(mCallerState.checkContentUriPermission(tokenB, uriB,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)).isTrue();

        // Verify tokenC (unknown token) defaults
        assertThat(mCallerState.hasCaller(tokenC)).isFalse();
        assertThat(mCallerState.getUid(tokenC)).isEqualTo(INVALID_UID);
        assertThat(mCallerState.getPackage(tokenC)).isNull();

        // Verify cross-token URI isolation (tokenA querying uriB throws IllegalArgumentException)
        try {
            mCallerState.checkContentUriPermission(tokenA, uriB,
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            fail("Should throw IllegalArgumentException for uriB not passed to tokenA");
        } catch (IllegalArgumentException expected) {
            // Success
        }
    }

    @Test
    public void testComputeCallerInfo_whileHoldingLock_returnsNull() {
        final ActivityCallerState.CallerInfo callerInfo = ActivityCallerState.computeCallerInfo(
                mWm.mAtmService, createTestIntent(), TEST_UID_1, TEST_PACKAGE_1,
                false /* isShareIdentityEnabled */);

        assertThat(callerInfo).isNull();
    }

    @Test
    public void testComputeCallerInfo_staticHelper_returnsValidCallerInfo() throws Exception {
        final Intent intent = createTestIntent();
        final ActivityCallerState.CallerInfo[] callerInfoHolder =
                new ActivityCallerState.CallerInfo[1];
        final Thread thread = new Thread(() -> {
            callerInfoHolder[0] = ActivityCallerState.computeCallerInfo(mWm.mAtmService, intent,
                    TEST_UID_1, TEST_PACKAGE_1, false /* isShareIdentityEnabled */);
        });
        thread.start();
        thread.join();

        final ActivityCallerState.CallerInfo callerInfo = callerInfoHolder[0];
        assertThat(callerInfo).isNotNull();
        assertThat(callerInfo.mUid).isEqualTo(TEST_UID_1);
        assertThat(callerInfo.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(callerInfo.mIsShareIdentityEnabled).isFalse();
    }

    @Test
    public void testComputeCallerInfo_ignoresNonContentUris() throws Exception {
        final Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("file:///sdcard/test.txt"));
        intent.putExtra(Intent.EXTRA_STREAM, Uri.parse("http://example.com/image.jpg"));

        final ActivityCallerState.CallerInfo[] callerInfoHolder =
                new ActivityCallerState.CallerInfo[1];
        final Thread thread = new Thread(() -> {
            callerInfoHolder[0] = ActivityCallerState.computeCallerInfo(mWm.mAtmService, intent,
                    TEST_UID_1, TEST_PACKAGE_1, false /* isShareIdentityEnabled */);
        });
        thread.start();
        thread.join();

        final ActivityCallerState.CallerInfo callerInfo = callerInfoHolder[0];
        assertThat(callerInfo).isNotNull();
        assertThat(callerInfo.mReadableContentUris).isEmpty();
        assertThat(callerInfo.mWritableContentUris).isEmpty();
        assertThat(callerInfo.mInaccessibleContentUris).isEmpty();
    }

    @Test
    public void testValidateAndAddPrecomputedCallerInfo_matchingUid_success() {
        final IBinder token = new Binder();
        final ActivityCallerState.CallerInfo precomputed = createTestCallerInfo();

        mCallerState.validateAndAddPrecomputedCallerInfo(token, createTestIntent(), TEST_UID_1,
                false /* isCallerShareIdentityEnabled */, precomputed);

        assertThat(mCallerState.hasCaller(token)).isTrue();
        assertThat(mCallerState.getUid(token)).isEqualTo(TEST_UID_1);
        assertThat(mCallerState.getPackage(token)).isEqualTo(TEST_PACKAGE_1);
        assertThat(mCallerState.isShareIdentityEnabled(token)).isFalse();
    }

    @Test
    public void testValidateAndAddPrecomputedCallerInfo_uidMismatch_doesNotAddCaller() {
        final IBinder token = new Binder();
        final ActivityCallerState.CallerInfo precomputed = createTestCallerInfo();

        mCallerState.validateAndAddPrecomputedCallerInfo(token, createTestIntent(), TEST_UID_2,
                false /* isCallerShareIdentityEnabled */, precomputed);

        assertThat(mCallerState.hasCaller(token)).isFalse();
    }

    @Test
    public void testValidateAndAddPrecomputedCallerInfo_nullPassedInfo_doesNotCrashOrAdd() {
        final IBinder token = new Binder();

        mCallerState.validateAndAddPrecomputedCallerInfo(token, createTestIntent(), TEST_UID_1,
                false /* isShareIdentityEnabled */, null /* passedCallerInfo */);

        assertThat(mCallerState.hasCaller(token)).isFalse();
    }

    @Test
    public void testValidateAndAddPrecomputedCallerInfo_preservesReadableAndWritableUris() {
        final IBinder token = new Binder();
        final GrantUri grantUri = createGrantUri();

        final ActivityCallerState.CallerInfo precomputed = createTestCallerInfo();
        precomputed.mWritableContentUris.add(grantUri);

        mCallerState.validateAndAddPrecomputedCallerInfo(token, createTestIntent(), TEST_UID_1,
                false /* isShareIdentityEnabled */, precomputed);

        assertThat(mCallerState.hasCaller(token)).isTrue();
        assertThat(mCallerState.checkContentUriPermission(token, grantUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION)).isFalse();
        assertThat(mCallerState.checkContentUriPermission(token, grantUri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)).isTrue();
    }

    @Test
    public void testCheckContentUriPermission_unknownToken_returnsFalse() {
        final boolean hasPermission = mCallerState.checkContentUriPermission(new Binder(),
                createGrantUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION);

        assertThat(hasPermission).isFalse();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testCheckContentUriPermission_nonAccessFlags_throwsException() {
        final IBinder token = new Binder();
        mCallerState.checkContentUriPermission(token, createGrantUri(), INVALID_MODE_FLAGS);
    }

    @Test
    public void testCheckContentUriPermission_inaccessibleUri() {
        final IBinder token = new Binder();
        final GrantUri grantUri = createGrantUri();

        final ActivityCallerState.CallerInfo callerInfo = createTestCallerInfo();
        callerInfo.mInaccessibleContentUris.add(grantUri);

        mCallerState.add(token, callerInfo);

        assertThat(mCallerState.checkContentUriPermission(token, grantUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION)).isFalse();
        assertThat(mCallerState.checkContentUriPermission(token, grantUri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)).isFalse();
    }

    @Test
    public void testCheckContentUriPermission_readableUri() {
        final IBinder token = new Binder();
        final GrantUri grantUri = createGrantUri();

        final ActivityCallerState.CallerInfo callerInfo = createTestCallerInfo();
        callerInfo.mReadableContentUris.add(grantUri);

        mCallerState.add(token, callerInfo);

        assertThat(mCallerState.checkContentUriPermission(token, grantUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION)).isTrue();
        assertThat(mCallerState.checkContentUriPermission(token, grantUri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)).isFalse();
    }

    @Test
    public void testCheckContentUriPermission_writableUri() {
        final IBinder token = new Binder();
        final GrantUri grantUri = createGrantUri();

        final ActivityCallerState.CallerInfo callerInfo = createTestCallerInfo();
        callerInfo.mWritableContentUris.add(grantUri);

        mCallerState.add(token, callerInfo);

        assertThat(mCallerState.checkContentUriPermission(token, grantUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION)).isFalse();
        assertThat(mCallerState.checkContentUriPermission(token, grantUri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)).isTrue();
    }

    @Test
    public void testCheckContentUriPermission_multipleUris() {
        final IBinder token = new Binder();
        final GrantUri readableUri = createGrantUri("content://test/readable");
        final GrantUri writableUri = createGrantUri("content://test/writable");

        final ActivityCallerState.CallerInfo callerInfo = createTestCallerInfo();
        callerInfo.mReadableContentUris.add(readableUri);
        callerInfo.mWritableContentUris.add(writableUri);

        mCallerState.add(token, callerInfo);

        assertThat(mCallerState.checkContentUriPermission(token, readableUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION)).isTrue();
        assertThat(mCallerState.checkContentUriPermission(token, readableUri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)).isFalse();
        assertThat(mCallerState.checkContentUriPermission(token, writableUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION)).isFalse();
        assertThat(mCallerState.checkContentUriPermission(token, writableUri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION)).isTrue();
    }

    @Test
    public void testCallerInfo_saveAndRestoreXml_preservesAllFields() throws Exception {
        final GrantUri readableUri = createGrantUri("content://test/readable");
        final GrantUri writableUri = createGrantUri("content://test/writable");
        final GrantUri inaccessibleUri = createGrantUri("content://test/inaccessible");

        final ActivityCallerState.CallerInfo original = new ActivityCallerState.CallerInfo(
                TEST_UID_1, TEST_PACKAGE_1, true /* isShareIdentityEnabled */);
        original.mReadableContentUris.add(readableUri);
        original.mWritableContentUris.add(writableUri);
        original.mInaccessibleContentUris.add(inaccessibleUri);

        final ByteArrayOutputStream os = new ByteArrayOutputStream();
        final TypedXmlSerializer serializer = Xml.resolveSerializer(os);
        serializer.startDocument(null, true);
        serializer.startTag(null, "caller");
        original.saveToXml(serializer);
        serializer.endTag(null, "caller");
        serializer.endDocument();

        final ByteArrayInputStream is = new ByteArrayInputStream(os.toByteArray());
        final TypedXmlPullParser parser = Xml.resolvePullParser(is);
        XmlUtils.beginDocument(parser, "caller");
        final ActivityCallerState.CallerInfo restored =
                ActivityCallerState.CallerInfo.restoreFromXml(parser);

        assertThat(restored.mUid).isEqualTo(TEST_UID_1);
        assertThat(restored.mPackageName).isEqualTo(TEST_PACKAGE_1);
        assertThat(restored.mIsShareIdentityEnabled).isTrue();
        assertThat(restored.mReadableContentUris).containsExactly(readableUri);
        assertThat(restored.mWritableContentUris).containsExactly(writableUri);
        assertThat(restored.mInaccessibleContentUris).containsExactly(inaccessibleUri);
    }

    private static ActivityCallerState.CallerInfo createTestCallerInfo() {
        return createTestCallerInfo(false /* isShareIdentityEnabled */);
    }

    private static ActivityCallerState.CallerInfo createTestCallerInfo(
            boolean isShareIdentityEnabled) {
        return new ActivityCallerState.CallerInfo(TEST_UID_1, TEST_PACKAGE_1,
                isShareIdentityEnabled);
    }

    private static GrantUri createGrantUri() {
        return createGrantUri(TEST_PATH_URI_STRING);
    }

    private static GrantUri createGrantUri(String uriString) {
        return new GrantUri(0 /* sourceUserId */, Uri.parse(uriString), 0 /* modeFlags */);
    }

    private static Intent createTestIntent() {
        return new Intent(Intent.ACTION_VIEW, Uri.parse(TEST_PATH_URI_STRING));
    }
}
