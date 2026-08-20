/*
 * Copyright (C) 2022 The Android Open Source Project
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

package android.app;

import static android.app.NotificationManager.IMPORTANCE_DEFAULT;

import static com.google.common.truth.Truth.assertThat;

import static junit.framework.TestCase.assertEquals;
import static junit.framework.TestCase.assertFalse;
import static junit.framework.TestCase.assertNull;
import static junit.framework.TestCase.assertTrue;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.AttributionSource;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.IContentProvider;
import android.content.pm.ApplicationInfo;
import android.database.MatrixCursor;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Parcel;
import android.os.RemoteCallback;
import android.os.RemoteException;
import android.os.VibrationEffect;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.UsesFlags;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.MediaStore.Audio.AudioColumns;
import android.provider.Settings;
import android.test.mock.MockContentResolver;
import android.util.Xml;

import androidx.annotation.Nullable;
import androidx.test.filters.SmallTest;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import com.google.common.base.Strings;
import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(ParameterizedAndroidJunit4.class)
@UsesFlags(android.app.Flags.class)
@SmallTest
@Presubmit
public class NotificationChannelTest {
    @ClassRule
    public static final SetFlagsRule.ClassRule mSetFlagsClassRule = new SetFlagsRule.ClassRule();

    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return FlagsParameterization.allCombinationsOf();
    }

    @Rule
    public final Expect expect = Expect.create();

    @Rule
    public final SetFlagsRule mSetFlagsRule;

    private final String CLASS = "android.app.NotificationChannel";

    Context mContext;
    ContentProvider mContentProvider;
    IContentProvider mIContentProvider;

    public NotificationChannelTest(FlagsParameterization flags) {
        mSetFlagsRule = mSetFlagsClassRule.createSetFlagsRule(flags);
    }

    @Before
    public void setUp() throws Exception {
        mContext = mock(Context.class);
        when(mContext.getApplicationInfo()).thenReturn(new ApplicationInfo());
        MockContentResolver mContentResolver = new MockContentResolver(mContext);
        when(mContext.getContentResolver()).thenReturn(mContentResolver);
        mContentProvider = mock(ContentProvider.class);
        mIContentProvider = mock(IContentProvider.class);
        when(mContentProvider.getIContentProvider()).thenReturn(mIContentProvider);
        doAnswer(
                invocation -> {
                        AttributionSource attributionSource = invocation.getArgument(0);
                        Uri uri = invocation.getArgument(1);
                        RemoteCallback cb = invocation.getArgument(2);
                        IContentProvider mock = (IContentProvider) (invocation.getMock());
                        AsyncTask.SERIAL_EXECUTOR.execute(
                                () -> {
                                final Bundle bundle = new Bundle();
                                try {
                                        bundle.putParcelable(
                                                ContentResolver.REMOTE_CALLBACK_RESULT,
                                                mock.canonicalize(attributionSource, uri));
                                } catch (RemoteException e) {
                                        /* consume */
                                }
                                cb.sendResult(bundle);
                                });
                        return null;
                })
            .when(mIContentProvider)
            .canonicalizeAsync(any(), any(), any());
        doAnswer(
                invocation -> {
                        AttributionSource attributionSource = invocation.getArgument(0);
                        Uri uri = invocation.getArgument(1);
                        RemoteCallback cb = invocation.getArgument(2);
                        IContentProvider mock = (IContentProvider) (invocation.getMock());
                        AsyncTask.SERIAL_EXECUTOR.execute(
                                () -> {
                                final Bundle bundle = new Bundle();
                                try {
                                        bundle.putParcelable(
                                                ContentResolver.REMOTE_CALLBACK_RESULT,
                                                mock.uncanonicalize(attributionSource, uri));
                                } catch (RemoteException e) {
                                        /* consume */
                                }
                                cb.sendResult(bundle);
                                });
                        return null;
                })
            .when(mIContentProvider)
            .uncanonicalizeAsync(any(), any(), any());
        doAnswer(
                invocation -> {
                        Uri uri = invocation.getArgument(0);
                        RemoteCallback cb = invocation.getArgument(1);
                        IContentProvider mock = (IContentProvider) (invocation.getMock());
                        AsyncTask.SERIAL_EXECUTOR.execute(
                                () -> {
                                final Bundle bundle = new Bundle();
                                try {
                                        bundle.putString(
                                                ContentResolver.REMOTE_CALLBACK_RESULT,
                                                mock.getType(uri));
                                } catch (RemoteException e) {
                                        /* consume */
                                }
                                cb.sendResult(bundle);
                                });
                        return null;
                })
            .when(mIContentProvider)
            .getTypeAsync(any(), any());

        mContentResolver.addProvider("media", mContentProvider);
    }

    @Test
    public void testLongStringFields() {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);

        try {
            String longString = Strings.repeat("A", 65536);
            Field mName = Class.forName(CLASS).getDeclaredField("mName");
            mName.setAccessible(true);
            mName.set(channel, longString);
            Field mId = Class.forName(CLASS).getDeclaredField("mId");
            mId.setAccessible(true);
            mId.set(channel, longString);
            Field mDesc = Class.forName(CLASS).getDeclaredField("mDesc");
            mDesc.setAccessible(true);
            mDesc.set(channel, longString);
            Field mParentId = Class.forName(CLASS).getDeclaredField("mParentId");
            mParentId.setAccessible(true);
            mParentId.set(channel, longString);
            Field mGroup = Class.forName(CLASS).getDeclaredField("mGroup");
            mGroup.setAccessible(true);
            mGroup.set(channel, longString);
            Field mConversationId = Class.forName(CLASS).getDeclaredField("mConversationId");
            mConversationId.setAccessible(true);
            mConversationId.set(channel, longString);
        } catch (NoSuchFieldException e) {
            e.printStackTrace();
        } catch (ClassNotFoundException e) {
            e.printStackTrace();
        } catch (IllegalAccessException e) {
            e.printStackTrace();
        }

        Parcel parcel = Parcel.obtain();
        channel.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        NotificationChannel fromParcel = NotificationChannel.CREATOR.createFromParcel(parcel);
        assertEquals(NotificationChannel.MAX_TEXT_LENGTH, fromParcel.getId().length());
        assertEquals(NotificationChannel.MAX_TEXT_LENGTH, fromParcel.getName().length());
        assertEquals(NotificationChannel.MAX_TEXT_LENGTH,
                fromParcel.getDescription().length());
        assertEquals(NotificationChannel.MAX_TEXT_LENGTH,
                fromParcel.getParentChannelId().length());
        assertEquals(NotificationChannel.MAX_TEXT_LENGTH,
                fromParcel.getGroup().length());
        assertEquals(NotificationChannel.MAX_TEXT_LENGTH,
                fromParcel.getConversationId().length());
    }

    @Test
    public void testLongAlertFields() {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);

        channel.setSound(Uri.parse("content://" + Strings.repeat("A",65536)),
                Notification.AUDIO_ATTRIBUTES_DEFAULT);
        long[] pattern = new long[65550 / 2];
        Arrays.fill(pattern, 1);
        channel.setVibrationPattern(pattern);

        Parcel parcel = Parcel.obtain();
        channel.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        NotificationChannel fromParcel = NotificationChannel.CREATOR.createFromParcel(parcel);
        assertEquals(NotificationChannel.MAX_VIBRATION_LENGTH,
                fromParcel.getVibrationPattern().length);
        assertEquals(NotificationChannel.MAX_TEXT_LENGTH,
                fromParcel.getSound().toString().length());
    }

    @Test
    public void testSetId_longStringIsTrimmed() {
        NotificationChannel channel =
                new NotificationChannel("id", "name", IMPORTANCE_DEFAULT);
        String longId = Strings.repeat("A", NotificationChannel.MAX_TEXT_LENGTH + 10);

        channel.setId(longId);

        assertThat(channel.getId()).hasLength(NotificationChannel.MAX_TEXT_LENGTH);
        assertThat(channel.getId())
                .isEqualTo(longId.substring(0, NotificationChannel.MAX_TEXT_LENGTH));
    }

    @Test
    public void testSetConversationId_longStringsAreTrimmed() {
        NotificationChannel channel =
                new NotificationChannel("id", "name", IMPORTANCE_DEFAULT);
        String longParentId = Strings.repeat("P", NotificationChannel.MAX_TEXT_LENGTH + 10);
        String longConversationId = Strings.repeat("C", NotificationChannel.MAX_TEXT_LENGTH + 10);

        channel.setConversationId(longParentId, longConversationId);

        assertThat(channel.getParentChannelId()).hasLength(NotificationChannel.MAX_TEXT_LENGTH);
        assertThat(channel.getParentChannelId())
                .isEqualTo(longParentId.substring(0, NotificationChannel.MAX_TEXT_LENGTH));
        assertThat(channel.getConversationId()).hasLength(NotificationChannel.MAX_TEXT_LENGTH);
        assertThat(channel.getConversationId())
                .isEqualTo(longConversationId.substring(0, NotificationChannel.MAX_TEXT_LENGTH));
    }

    @Test
    public void testLongVibrationFields_canWriteToXml() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        // populate pattern with contents
        long[] pattern = new long[65550 / 2];
        for (int i = 0; i < pattern.length; i++) {
            pattern[i] = 100;
        }
        channel.setVibrationPattern(pattern);  // with flag on, also sets effect

        // Send it through parceling & unparceling to simulate being passed through a binder call
        NotificationChannel fromParcel = writeToAndReadFromParcel(channel);
        assertThat(fromParcel.getVibrationPattern().length).isEqualTo(
                NotificationChannel.MAX_VIBRATION_LENGTH);

        // Confirm that this also survives writing to & restoring from XML
        NotificationChannel result = backUpAndRestore(fromParcel);
        assertThat(result.getVibrationPattern().length).isEqualTo(
                NotificationChannel.MAX_VIBRATION_LENGTH);
        assertThat(result.getVibrationEffect()).isNotNull();
        assertThat(result.getVibrationEffect()
                .computeCreateWaveformOffOnTimingsOrNull())
                .isEqualTo(result.getVibrationPattern());
    }

    @Test
    public void setVibrationEffect_droppedIfTooLargeAndNotTrimmable() {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        // populate pattern with contents
        long[] pattern = new long[65550 / 2];
        for (int i = 0; i < pattern.length; i++) {
            pattern[i] = 100;
        }
        // repeating effects cannot be trimmed
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, 1);
        channel.setVibrationEffect(effect);

        assertThat(channel.getVibrationEffect()).isNull();

        NotificationChannel result = writeToAndReadFromParcel(channel);
        assertThat(result.getVibrationEffect()).isNull();
    }

    @Test
    public void setVibrationEffect_andThenParceled_trimmedIfLargeAndTrimmable() {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        // populate pattern with contents
        long[] pattern = new long[65550 / 2];
        for (int i = 0; i < pattern.length; i++) {
            pattern[i] = 100;
        }
        // Effect is equivalent to the pattern
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, -1);
        channel.setVibrationEffect(effect);

        assertThat(channel.getVibrationEffect()).isNotNull();
        assertThat(channel.getVibrationEffect().computeCreateWaveformOffOnTimingsOrNull())
                .hasLength(pattern.length);

        NotificationChannel result = writeToAndReadFromParcel(channel);
        assertThat(result.getVibrationEffect()).isNotNull();
        assertThat(result.getVibrationEffect().computeCreateWaveformOffOnTimingsOrNull()).hasLength(
                NotificationChannel.MAX_VIBRATION_LENGTH);
    }

    @Test
    public void testVibrationEffect_keptIfSmall() {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        VibrationEffect effect = VibrationEffect.createOneShot(1, 100);

        channel.setVibrationEffect(effect);

        assertThat(channel.getVibrationEffect()).isEqualTo(effect);

        NotificationChannel result = writeToAndReadFromParcel(channel);
        assertThat(result.getVibrationEffect()).isEqualTo(effect);
    }

    @Test
    public void testVibrationEffect_tooLongForSerialization_droppedWhenWritingXml()
            throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);

        long[] timings = new long[65550 / 2];
        for (int i = 0; i < timings.length; i++) {
            timings[i] = 100;
        }
        // A repeating effect cannot be trimmed
        VibrationEffect effect = VibrationEffect.createWaveform(timings, 1);

        // Use reflection to sneakily skip the enforcement in setVibrationEffect.
        Field mVibrationEffect = Class.forName(CLASS).getDeclaredField("mVibrationEffect");
        mVibrationEffect.setAccessible(true);
        mVibrationEffect.set(channel, effect);

        NotificationChannel unparceled = writeToAndReadFromParcel(channel);
        assertThat(unparceled.getVibrationEffect()).isNotNull();
        assertThat(unparceled.getVibrationEffect()).isEqualTo(effect); // Still here!

        NotificationChannel restoredFromXml = backUpAndRestore(unparceled);
        assertThat(restoredFromXml.getVibrationEffect()).isNull(); // But not actually written
    }

    @Test
    @EnableFlags(Flags.FLAG_INVALID_CHANNEL_VIBRATION_CLEANUP)
    public void setVibrationPattern_null() {
        setVibrationPattern_updatesShouldVibrateAndEffect(
                /* pattern= */ null,
                /* expectedShouldVibrate= */ false,
                /* expectedPattern= */ null,
                /* expectedEffect= */ null);
    }

    @Test
    @EnableFlags(Flags.FLAG_INVALID_CHANNEL_VIBRATION_CLEANUP)
    public void setVibrationPattern_empty() {
        setVibrationPattern_updatesShouldVibrateAndEffect(
                /* pattern= */ new long[0],
                /* expectedShouldVibrate= */ false,
                /* expectedPattern= */ null,
                /* expectedEffect= */ null);
    }

    @Test
    @EnableFlags(Flags.FLAG_INVALID_CHANNEL_VIBRATION_CLEANUP)
    public void setVibrationPattern_invalidPattern() {
        setVibrationPattern_updatesShouldVibrateAndEffect(
                /* pattern= */ new long[] { 0 },
                /* expectedShouldVibrate= */ false,
                /* expectedPattern= */ null,
                /* expectedEffect= */ null);
    }

    @Test
    @EnableFlags(Flags.FLAG_INVALID_CHANNEL_VIBRATION_CLEANUP)
    public void setVibrationPattern_validPattern() {
        long[] pattern = new long[] { 1000 };
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, -1);
        setVibrationPattern_updatesShouldVibrateAndEffect(
                /* pattern= */ pattern,
                /* expectedShouldVibrate= */ true,
                /* expectedPattern= */ pattern,
                /* expectedEffect= */ effect);
    }

    private void setVibrationPattern_updatesShouldVibrateAndEffect(@Nullable long[] pattern,
            boolean expectedShouldVibrate, @Nullable long[] expectedPattern,
            @Nullable VibrationEffect expectedEffect) {
        NotificationChannel channel = new NotificationChannel("id", "name", IMPORTANCE_DEFAULT);
        channel.enableVibration(!expectedShouldVibrate); // Start with opposite to verify update.

        channel.setVibrationPattern(pattern);

        // Check immediate result
        expect.that(channel.shouldVibrate()).isEqualTo(expectedShouldVibrate);
        expect.that(channel.getVibrationPattern()).isEqualTo(expectedPattern);
        expect.that(channel.getVibrationEffect()).isEqualTo(expectedEffect);

        // Check that parceling doesn't affect result.
        NotificationChannel fromParcel = writeToAndReadFromParcel(channel);
        expect.that(fromParcel.shouldVibrate()).isEqualTo(expectedShouldVibrate);
        expect.that(fromParcel.getVibrationPattern()).isEqualTo(expectedPattern);
        expect.that(fromParcel.getVibrationEffect()).isEqualTo(expectedEffect);

        // Check that serialization doesn't affect result.
        NotificationChannel fromXml = writeToAndReadFromXml(channel, false);
        expect.that(fromXml.shouldVibrate()).isEqualTo(expectedShouldVibrate);
        expect.that(fromXml.getVibrationPattern()).isEqualTo(expectedPattern);
        expect.that(fromXml.getVibrationEffect()).isEqualTo(expectedEffect);

        // Check that serialization for B&R doesn't affect result.
        NotificationChannel fromRestore = writeToAndReadFromXml(channel, true);
        expect.that(fromRestore.shouldVibrate()).isEqualTo(expectedShouldVibrate);
        expect.that(fromRestore.getVibrationPattern()).isEqualTo(expectedPattern);
        expect.that(fromRestore.getVibrationEffect()).isEqualTo(expectedEffect);
    }

    @Test
    @EnableFlags(Flags.FLAG_INVALID_CHANNEL_VIBRATION_CLEANUP)
    public void setVibrationEffect_null() {
        setVibrationEffect_updatesShouldVibrateAndPattern(
                /* effect= */ null,
                /* expectedShouldVibrate= */ false,
                /* expectedPattern= */ null);
    }

    @Test
    @EnableFlags(Flags.FLAG_INVALID_CHANNEL_VIBRATION_CLEANUP)
    public void setVibrationEffect_withPatternRepresentation() {
        VibrationEffect effect = VibrationEffect.createWaveform(new long[] { 1, 2 },
                /* repeatIndex= */ -1);
        setVibrationEffect_updatesShouldVibrateAndPattern(
                /* effect= */ effect,
                /* expectedShouldVibrate= */ true,
                /* expectedPattern= */ new long[] { 1, 2 });
    }

    @Test
    @EnableFlags(Flags.FLAG_INVALID_CHANNEL_VIBRATION_CLEANUP)
    public void setVibrationPattern_withoutPatternRepresentation() {
        VibrationEffect effect = VibrationEffect.createWaveform(new long[] { 1, 2 },
                /* repeatIndex= */ 0); // Repeating, so no pattern equivalent.
        setVibrationEffect_updatesShouldVibrateAndPattern(
                /* effect= */ effect,
                /* expectedShouldVibrate= */ true,
                /* expectedPattern= */ null);
    }

    private void setVibrationEffect_updatesShouldVibrateAndPattern(@Nullable VibrationEffect effect,
            boolean expectedShouldVibrate, @Nullable long[] expectedPattern) {
        NotificationChannel channel = new NotificationChannel("id", "name", IMPORTANCE_DEFAULT);
        channel.enableVibration(!expectedShouldVibrate); // Start with opposite to verify update.

        channel.setVibrationEffect(effect);

        // Check immediate result
        expect.that(channel.shouldVibrate()).isEqualTo(expectedShouldVibrate);
        expect.that(channel.getVibrationPattern()).isEqualTo(expectedPattern);
        expect.that(channel.getVibrationEffect()).isEqualTo(effect);

        // Check that parceling doesn't affect result.
        NotificationChannel fromParcel = writeToAndReadFromParcel(channel);
        expect.that(fromParcel.shouldVibrate()).isEqualTo(expectedShouldVibrate);
        expect.that(fromParcel.getVibrationPattern()).isEqualTo(expectedPattern);
        expect.that(fromParcel.getVibrationEffect()).isEqualTo(effect);

        // Check that serialization doesn't affect result.
        NotificationChannel fromXml = writeToAndReadFromXml(channel, false);
        expect.that(fromXml.shouldVibrate()).isEqualTo(expectedShouldVibrate);
        expect.that(fromXml.getVibrationPattern()).isEqualTo(expectedPattern);
        expect.that(fromXml.getVibrationEffect()).isEqualTo(effect);

        // Check that serialization for B&R doesn't affect result.
        NotificationChannel fromRestore = writeToAndReadFromXml(channel, true);
        expect.that(fromRestore.shouldVibrate()).isEqualTo(expectedShouldVibrate);
        expect.that(fromRestore.getVibrationPattern()).isEqualTo(expectedPattern);
        expect.that(fromRestore.getVibrationEffect()).isEqualTo(effect);
    }

    @Test
    @EnableFlags(Flags.FLAG_INVALID_CHANNEL_VIBRATION_CLEANUP)
    public void populateFromXml_discardsInvalidVibrationPattern() throws Exception {
        // To simulate that this was serialized before setVibrationPattern started rejecting them,
        // use reflection to skip the setter checks, then write that to XML.
        long[] invalidPattern = new long[] { 0 };
        NotificationChannel channel = new NotificationChannel("id", "name", IMPORTANCE_DEFAULT);
        Field patternField = Class.forName(CLASS).getDeclaredField("mVibrationPattern");
        patternField.setAccessible(true);

        channel.enableVibration(true);
        patternField.set(channel, invalidPattern);
        NotificationChannel fromXml = writeToAndReadFromXml(channel, false);

        assertThat(fromXml.shouldVibrate()).isFalse();
        assertThat(fromXml.getVibrationPattern()).isNull();
        assertThat(fromXml.getVibrationEffect()).isNull();
    }

    @Test
    public void testRestoreSoundUri_customLookup() throws Exception {
        Uri uriToBeRestoredUncanonicalized = Uri.parse("content://media/1");
        Uri uriToBeRestoredCanonicalized = Uri.parse("content://media/1?title=Song&canonical=1");
        Uri uriAfterRestoredUncanonicalized = Uri.parse("content://media/100");
        Uri uriAfterRestoredCanonicalized = Uri.parse("content://media/100?title=Song&canonical=1");

        NotificationChannel channel = new NotificationChannel("id", "name", 3);

        MatrixCursor cursor = new MatrixCursor(new String[] {"_id"});
        cursor.addRow(new Object[] {100L});

        when(mIContentProvider.canonicalize(any(), eq(uriToBeRestoredUncanonicalized)))
                .thenReturn(uriToBeRestoredCanonicalized);

        // Mock the failure of regular uncanonicalize.
        when(mIContentProvider.uncanonicalize(any(), eq(uriToBeRestoredCanonicalized)))
                .thenReturn(null);

        // Mock the custom lookup in RingtoneManager.getRingtoneUriForRestore.
        when(mIContentProvider.query(any(), any(), any(), any(), any())).thenReturn(cursor);

        // Mock the canonicalize in RingtoneManager.getRingtoneUriForRestore.
        when(mIContentProvider.canonicalize(any(), eq(uriAfterRestoredUncanonicalized)))
                .thenReturn(uriAfterRestoredCanonicalized);

        assertThat(NotificationSoundCanonicalizer.restoreSoundUri(
                mContext,
                uriToBeRestoredUncanonicalized,
                true,
                AudioAttributes.USAGE_NOTIFICATION,
                channel.isSoundRestored()).first)
                .isEqualTo(uriAfterRestoredCanonicalized);
    }

    @Test
    public void testWriteXmlForBackup_customLookup_notificationUsage() throws Exception {
        testWriteXmlForBackup_customLookup(
                AudioAttributes.USAGE_NOTIFICATION, AudioColumns.IS_NOTIFICATION);
    }

    @Test
    public void testWriteXmlForBackup_customLookup_alarmUsage() throws Exception {
        testWriteXmlForBackup_customLookup(AudioAttributes.USAGE_ALARM, AudioColumns.IS_ALARM);
    }

    @Test
    public void testWriteXmlForBackup_customLookup_ringtoneUsage() throws Exception {
        testWriteXmlForBackup_customLookup(
                AudioAttributes.USAGE_NOTIFICATION_RINGTONE, AudioColumns.IS_RINGTONE);
    }

    @Test
    public void testWriteXmlForBackup_customLookup_unknownUsage() throws Exception {
        testWriteXmlForBackup_customLookup(
                AudioAttributes.USAGE_UNKNOWN, AudioColumns.IS_NOTIFICATION);
    }

    private void testWriteXmlForBackup_customLookup(int usage, String customQuerySelection)
            throws Exception {
        Uri uriToBeRestoredUncanonicalized = Uri.parse("content://media/1");
        Uri uriToBeRestoredCanonicalized = Uri.parse("content://media/1?title=Song&canonical=1");
        Uri uriAfterRestoredUncanonicalized = Uri.parse("content://media/100");
        Uri uriAfterRestoredCanonicalized = Uri.parse("content://media/100?title=Song&canonical=1");

        AudioAttributes mAudioAttributes =
                new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
                        .setUsage(usage)
                        .setFlags(AudioAttributes.FLAG_AUDIBILITY_ENFORCED)
                        .build();

        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        channel.setSound(uriToBeRestoredCanonicalized, mAudioAttributes);

        // mock the canonicalize in writeXmlForBackup -> getSoundForBackup
        when(mIContentProvider.canonicalize(any(), eq(uriToBeRestoredUncanonicalized)))
                .thenReturn(uriToBeRestoredCanonicalized);
        when(mIContentProvider.canonicalize(any(), eq(uriToBeRestoredCanonicalized)))
                .thenReturn(uriToBeRestoredCanonicalized);

        MatrixCursor cursor = new MatrixCursor(new String[] {"_id"});
        cursor.addRow(new Object[] {100L});

        when(mIContentProvider.canonicalize(any(), eq(uriToBeRestoredCanonicalized)))
                .thenReturn(uriToBeRestoredCanonicalized);

        // Mock the failure of regular uncanonicalize.
        when(mIContentProvider.uncanonicalize(any(), eq(uriToBeRestoredCanonicalized)))
                .thenReturn(null);

        Bundle expectedBundle =
                ContentResolver.createSqlQueryBundle(
                        customQuerySelection + "=1 AND title=?", new String[] {"Song"}, null);

        // Mock the custom lookup in RingtoneManager.getRingtoneUriForRestore.
        when(mIContentProvider.query(
                        any(),
                        any(),
                        any(),
                        // any(),
                        argThat(
                                queryBundle -> {
                                    return queryBundle != null
                                            && expectedBundle
                                                    .toString()
                                                    .equals(queryBundle.toString());
                                }),
                        any()))
                .thenReturn(cursor);

        // Mock the canonicalize in RingtoneManager.getRingtoneUriForRestore.
        when(mIContentProvider.canonicalize(any(), eq(uriAfterRestoredUncanonicalized)))
                .thenReturn(uriAfterRestoredCanonicalized);

        NotificationChannel restoredChannel = backUpAndRestore(channel);
        assertThat(restoredChannel.getSound()).isEqualTo(uriAfterRestoredCanonicalized);
    }

    @Test
    public void testWriteXmlForBackup_noAccessToFile() throws Exception {
        Uri uri = Uri.parse("content://media/1");

        AudioAttributes mAudioAttributes =
                new AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setFlags(AudioAttributes.FLAG_AUDIBILITY_ENFORCED)
                        .build();

        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        channel.setSound(uri, mAudioAttributes);

        when(mIContentProvider.canonicalize(any(), any())).thenThrow(new SecurityException(""));
        doThrow(new SecurityException("")).when(mIContentProvider)
                .canonicalizeAsync(any(), any(), any());

        NotificationChannel restoredChannel = backUpAndRestore(channel);
        assertThat(restoredChannel.getSound())
                .isEqualTo(Settings.System.DEFAULT_NOTIFICATION_URI);
    }

    @Test
    public void testVibrationGetters_nonPatternBasedVibrationEffect_waveform() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        // Note that the amplitude used (1) is not the default amplitude, meaning that this effect
        // does not have an equivalent pattern based effect.
        VibrationEffect effect = VibrationEffect.createOneShot(123, 1);

        channel.setVibrationEffect(effect);

        Consumer<NotificationChannel> assertions = (testedChannel) -> {
            assertThat(testedChannel.getVibrationEffect()).isEqualTo(effect);
            assertNull(testedChannel.getVibrationPattern());
            assertTrue(testedChannel.shouldVibrate());
        };
        assertions.accept(channel);
        assertions.accept(writeToAndReadFromParcel(channel));
        assertions.accept(backUpAndRestore(channel));
    }

    @Test
    public void testVibrationGetters_nonPatternBasedVibrationEffect_nonWaveform() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        VibrationEffect effect =
                VibrationEffect
                        .startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK)
                        .compose();

        channel.setVibrationEffect(effect);

        Consumer<NotificationChannel> assertions = (testedChannel) -> {
            assertThat(testedChannel.getVibrationEffect()).isEqualTo(effect);
            assertNull(testedChannel.getVibrationPattern()); // amplitude not default.
            assertTrue(testedChannel.shouldVibrate());
        };
        assertions.accept(channel);
        assertions.accept(writeToAndReadFromParcel(channel));
        assertions.accept(backUpAndRestore(channel));
    }

    @Test
    public void testVibrationGetters_patternBasedVibrationEffect_nonRepeating() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        long[] pattern = new long[] {1, 2};
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, /* repeatIndex= */ -1);

        channel.setVibrationEffect(effect);

        Consumer<NotificationChannel> assertions = (testedChannel) -> {
            assertThat(testedChannel.getVibrationEffect()).isEqualTo(effect);
            assertTrue(Arrays.equals(pattern, testedChannel.getVibrationPattern()));
            assertTrue(testedChannel.shouldVibrate());
        };
        assertions.accept(channel);
        assertions.accept(writeToAndReadFromParcel(channel));
        assertions.accept(backUpAndRestore(channel));
    }

    @Test
    public void testVibrationGetters_patternBasedVibrationEffect_wholeRepeating() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        long[] pattern = new long[] {1, 2};
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, /* repeatIndex= */ 0);

        channel.setVibrationEffect(effect);

        Consumer<NotificationChannel> assertions = (testedChannel) -> {
            assertThat(testedChannel.getVibrationEffect()).isEqualTo(effect);
            assertNull(testedChannel.getVibrationPattern());
            assertTrue(testedChannel.shouldVibrate());
        };
        assertions.accept(channel);
        assertions.accept(writeToAndReadFromParcel(channel));
        assertions.accept(backUpAndRestore(channel));
    }

    @Test
    public void testVibrationGetters_patternBasedVibrationEffect_partialRepeating()
            throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        long[] pattern = new long[] {1, 2, 3, 4};
        VibrationEffect effect = VibrationEffect.createWaveform(pattern, /* repeatIndex= */ 2);

        channel.setVibrationEffect(effect);

        Consumer<NotificationChannel> assertions = (testedChannel) -> {
            assertThat(testedChannel.getVibrationEffect()).isEqualTo(effect);
            assertNull(testedChannel.getVibrationPattern());
            assertTrue(testedChannel.shouldVibrate());
        };
        assertions.accept(channel);
        assertions.accept(writeToAndReadFromParcel(channel));
        assertions.accept(backUpAndRestore(channel));
    }

    @Test
    public void testVibrationGetters_nullVibrationEffect() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);

        channel.setVibrationEffect(null);

        Consumer<NotificationChannel> assertions = (testedChannel) -> {
            assertNull(channel.getVibrationEffect());
            assertNull(channel.getVibrationPattern());
            assertFalse(channel.shouldVibrate());
        };
        assertions.accept(channel);
        assertions.accept(writeToAndReadFromParcel(channel));
        assertions.accept(backUpAndRestore(channel));
    }

    @Test
    public void testVibrationGetters_nullPattern() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);

        channel.setVibrationPattern(null);

        Consumer<NotificationChannel> assertions = (testedChannel) -> {
            assertThat(testedChannel.getVibrationEffect()).isNull();
            assertNull(testedChannel.getVibrationPattern());
            assertFalse(testedChannel.shouldVibrate());
        };
        assertions.accept(channel);
        assertions.accept(writeToAndReadFromParcel(channel));
        assertions.accept(backUpAndRestore(channel));
    }

    @Test
    public void testVibrationGetters_setEffectOverridesSetPattern() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        VibrationEffect effect =
                VibrationEffect.createOneShot(123, VibrationEffect.DEFAULT_AMPLITUDE);

        channel.setVibrationPattern(new long[] {60, 80});
        channel.setVibrationEffect(effect);

        assertThat(channel.getVibrationEffect()).isEqualTo(effect);
        assertTrue(Arrays.equals(new long[] {0, 123}, channel.getVibrationPattern()));
        assertTrue(channel.shouldVibrate());

        channel.setVibrationEffect(null);

        assertNull(channel.getVibrationEffect());
        assertNull(channel.getVibrationPattern());
        assertFalse(channel.shouldVibrate());
    }

    @Test
    public void testVibrationGetters_setPatternOverridesSetEffect() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        long[] pattern = new long[] {0, 123};

        channel.setVibrationEffect(
                VibrationEffect.createOneShot(123, VibrationEffect.DEFAULT_AMPLITUDE));
        channel.setVibrationPattern(pattern);

        assertThat(channel.getVibrationEffect())
                .isEqualTo(VibrationEffect.createWaveform(pattern, -1));
        assertTrue(Arrays.equals(pattern, channel.getVibrationPattern()));
        assertTrue(channel.shouldVibrate());

        channel.setVibrationPattern(null);

        assertNull(channel.getVibrationEffect());
        assertNull(channel.getVibrationPattern());
        assertFalse(channel.shouldVibrate());
    }

    @Test
    public void testEqualityDependsOnVibration() throws Exception {
        NotificationChannel channel1 = new NotificationChannel("id", "name", 3);
        NotificationChannel channel2 = new NotificationChannel("id", "name", 3);
        assertThat(channel1).isEqualTo(channel2);

        VibrationEffect effect = VibrationEffect.createPredefined(VibrationEffect.EFFECT_POP);
        long[] pattern = new long[] {1, 2, 3};
        channel1.setVibrationEffect(effect);
        channel2.setVibrationEffect(effect);
        assertThat(channel1).isEqualTo(channel2);

        channel1.setVibrationPattern(pattern);
        channel2.setVibrationPattern(pattern);
        assertThat(channel1).isEqualTo(channel2);

        channel1.setVibrationPattern(pattern);
        channel2.setVibrationEffect(VibrationEffect.createWaveform(pattern, /* repeat= */ -1));
        // Channels should still be equal, because the pattern and the effect set are equivalent.
        assertThat(channel1).isEqualTo(channel2);

        channel1.setVibrationEffect(effect);
        channel2.setVibrationPattern(pattern);
        assertThat(channel1).isNotEqualTo(channel2);
    }

    @Test
    public void testSetVibrationPattern_flagOn_setsEffect() throws Exception {
        NotificationChannel channel = new NotificationChannel("id", "name", 3);
        long[] pattern = new long[] {1, 2, 3};

        channel.setVibrationPattern(pattern);

        assertThat(channel.getVibrationEffect())
                .isEqualTo(VibrationEffect.createWaveform(pattern, -1));
    }

    @Test
    public void testCopy() {
        NotificationChannel original = new NotificationChannel("id", "name", 2);
        original.setDescription("desc");
        original.setBypassDnd(true);
        original.setLockscreenVisibility(7);
        original.setSound(Uri.EMPTY, new AudioAttributes.Builder().build());
        original.setLightColor(5);
        original.enableLights(false);
        original.setVibrationPattern(new long[] {1, 9, 3});
        original.setVibrationEffect(VibrationEffect.createOneShot(100, 5));
        original.lockFields(9999);
        original.setUserVisibleTaskShown(true);
        original.enableVibration(false);
        original.setShowBadge(true);
        original.setDeleted(false);
        original.setGroup("group");
        original.setBlockable(false);
        original.setAllowBubbles(true);
        original.setOriginalImportance(6);
        original.setConversationId("parent", "convo");
        original.setDemoted(false);
        original.setImportantConversation(true);
        original.setDeletedTimeMs(100);
        original.setImportanceLockedByCriticalDeviceFunction(false);
        if (Flags.nmContextualDisplayLaunch()) {
            original.setIsBundleChannel(true);
            original.setEmoji("\uD83D\uDC80");
        }

        NotificationChannel parcelCopy = writeToAndReadFromParcel(original);
        assertThat(original.copy()).isEqualTo(parcelCopy);
    }

    /** Backs up a given channel to an XML, and returns the channel read from the XML. */
    private NotificationChannel backUpAndRestore(NotificationChannel channel) throws Exception {
        return writeToAndReadFromXml(channel, true);
    }

    private NotificationChannel writeToAndReadFromXml(NotificationChannel channel,
            boolean useBackupRestore) {
        try {
            TypedXmlSerializer serializer = Xml.newFastSerializer();
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            serializer.setOutput(new BufferedOutputStream(baos), "utf-8");
            serializer.startDocument(null, true);

            if (useBackupRestore) {
                channel.writeXmlForBackup(serializer, mContext);
            } else {
                channel.writeXml(serializer);
            }

            serializer.endDocument();
            serializer.flush();

            TypedXmlPullParser parser = Xml.newFastPullParser();
            byte[] byteArray = baos.toByteArray();
            parser.setInput(new BufferedInputStream(new ByteArrayInputStream(byteArray)), null);
            parser.nextTag();

            NotificationChannel readChannel =
                    new NotificationChannel("default_id", "default_name", 3);
            if (useBackupRestore) {
                readChannel.populateFromXmlForRestore(parser, true, mContext);
            } else {
                readChannel.populateFromXml(parser);
            }

            return readChannel;
        } catch (Exception e) {
            throw new RuntimeException("Error during write/read XML of channel " + channel, e);
        }
    }

    private NotificationChannel writeToAndReadFromParcel(NotificationChannel channel) {
        Parcel parcel = Parcel.obtain();
        channel.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);
        return NotificationChannel.CREATOR.createFromParcel(parcel);
    }
}
