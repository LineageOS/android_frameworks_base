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

package android.service.personalcontext.insight;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.app.PendingIntent;
import android.app.RemoteAction;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Parcel;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Tests for {@link InsightActionDetails}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class InsightActionDetailsTest {
    @Test
    public void testPendingIntent_ParcelUnparcel() {
        final PendingIntent action = PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0, new Intent("TESTACTION"),
                PendingIntent.FLAG_IMMUTABLE);

        final InsightActionDetails originalActionDetails =
                new InsightActionDetails.Builder().setPendingIntent(action).build();

        final Parcel parcel = Parcel.obtain();
        parcel.writeParcelable(originalActionDetails, 0);

        parcel.setDataPosition(0);
        InsightActionDetails fromParcel = parcel.readParcelable(null, InsightActionDetails.class);

        assertThat(fromParcel).isEqualTo(originalActionDetails);
    }

    @Test
    public void testRemoteAction_ParcelUnparcel() {
        final Icon icon = Icon.createWithContentUri("content://test");
        final String title = "title";
        final String description = "description";
        final PendingIntent action = PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0, new Intent("TESTACTION"),
                PendingIntent.FLAG_IMMUTABLE);
        final RemoteAction remoteAction = new RemoteAction(icon, title, description, action);

        final InsightActionDetails originalActionDetails =
                new InsightActionDetails.Builder().setRemoteAction(remoteAction).build();

        final Parcel parcel = Parcel.obtain();
        parcel.writeParcelable(originalActionDetails, 0);

        parcel.setDataPosition(0);
        final InsightActionDetails fromParcel =
                parcel.readParcelable(null, InsightActionDetails.class);

        final RemoteAction parcelRemoteAction = fromParcel.getRemoteAction();

        assertThat(parcelRemoteAction.getIcon().getUri()).isEqualTo(icon.getUri());
        assertThat(parcelRemoteAction.getTitle()).isEqualTo(title);
        assertThat(parcelRemoteAction.getContentDescription()).isEqualTo(description);
        assertThat(parcelRemoteAction.getActionIntent()).isEqualTo(action);
    }

    @Test
    public void testRemoteAppFunctionAction_ParcelUnparcel() {
        final ExecuteAppFunctionRequest request =
                new ExecuteAppFunctionRequest.Builder("target.package", "function_id")
                        .build();
        final RemoteAppFunctionAction remoteAppFunctionAction =
                new RemoteAppFunctionAction.Builder(request)
                        .build();

        final InsightActionDetails originalActionDetails =
                new InsightActionDetails.Builder()
                        .setRemoteAppFunctionAction(remoteAppFunctionAction)
                        .build();

        final Parcel parcel = Parcel.obtain();
        parcel.writeParcelable(originalActionDetails, 0);

        parcel.setDataPosition(0);
        final InsightActionDetails fromParcel =
                parcel.readParcelable(null, InsightActionDetails.class);

        final RemoteAppFunctionAction parcelRemoteAppFunctionAction =
                fromParcel.getRemoteAppFunctionAction();

        assertThat(parcelRemoteAppFunctionAction.getRequest().getTargetPackageName())
                .isEqualTo("target.package");
        assertThat(parcelRemoteAppFunctionAction.getRequest().getFunctionIdentifier())
                .isEqualTo("function_id");
    }

    @Test
    public void getActionTypes_singleAction_returnsSingleType() {
        final InsightActionDetails details = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .build();

        assertThat(details.getActionTypes())
                .isEqualTo(InsightActionDetails.ACTION_HAS_PENDING_INTENT);
    }

    @Test
    public void getActionTypes_multipleActions_returnsCombinedTypeMask() {
        final InsightActionDetails details = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .setRemoteAction(createRemoteAction())
                .setRemoteAppFunctionAction(createRemoteAppFunctionAction())
                .build();

        final int expectedMask = InsightActionDetails.ACTION_HAS_PENDING_INTENT
                | InsightActionDetails.ACTION_HAS_REMOTE_ACTION
                | InsightActionDetails.ACTION_HAS_APP_FUNCTION;

        assertThat(details.getActionTypes()).isEqualTo(expectedMask);
    }

    @Test
    public void hasActionType_whenActionIsSet_returnsTrue() {
        final InsightActionDetails details = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .build();

        assertThat(details.hasActionType(InsightActionDetails.ACTION_HAS_PENDING_INTENT)).isTrue();
        assertThat(details.hasActionType(InsightActionDetails.ACTION_TYPE_PENDING_INTENT)).isTrue();
    }

    @Test
    public void hasActionType_whenActionIsNotSet_returnsFalse() {
        final InsightActionDetails details = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .build();

        assertThat(details.hasActionType(InsightActionDetails.ACTION_HAS_REMOTE_ACTION)).isFalse();
    }

    @Test
    public void equals_sameContent_returnsTrue() {
        final InsightActionDetails details1 = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .build();
        final InsightActionDetails details2 = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .build();

        assertThat(details1).isEqualTo(details2);
    }

    @Test
    public void equals_differentContent_returnsFalse() {
        final InsightActionDetails details1 = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .build();
        final InsightActionDetails details2 = new InsightActionDetails.Builder()
                .setRemoteAction(createRemoteAction())
                .build();

        assertThat(details1).isNotEqualTo(details2);
    }

    @Test
    public void hashCode_sameContent_returnsSameHashCode() {
        final InsightActionDetails details1 = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .build();
        final InsightActionDetails details2 = new InsightActionDetails.Builder()
                .setPendingIntent(createPendingIntent())
                .build();

        assertThat(details1.hashCode()).isEqualTo(details2.hashCode());
    }

    @Test
    public void builder_buildWithoutAction_throwsIllegalStateException() {
        final InsightActionDetails.Builder builder = new InsightActionDetails.Builder();

        assertThrows(IllegalStateException.class, builder::build);
    }

    @Test
    public void builder_setNullPendingIntent_throwsNullPointerException() {
        final InsightActionDetails.Builder builder = new InsightActionDetails.Builder();

        assertThrows(NullPointerException.class, () -> builder.setPendingIntent(null));
    }

    @Test
    public void builder_setNullRemoteAction_throwsNullPointerException() {
        final InsightActionDetails.Builder builder = new InsightActionDetails.Builder();

        assertThrows(NullPointerException.class, () -> builder.setRemoteAction(null));
    }

    @Test
    public void builder_setNullRemoteAppFunctionAction_throwsNullPointerException() {
        final InsightActionDetails.Builder builder = new InsightActionDetails.Builder();

        assertThrows(NullPointerException.class, () -> builder.setRemoteAppFunctionAction(null));
    }

    private PendingIntent createPendingIntent() {
        return PendingIntent.getBroadcast(
                InstrumentationRegistry.getTargetContext(), 0, new Intent("TESTACTION"),
                PendingIntent.FLAG_IMMUTABLE);
    }

    private RemoteAction createRemoteAction() {
        final Icon icon = Icon.createWithContentUri("content://test");
        return new RemoteAction(icon, "title", "description", createPendingIntent());
    }

    private RemoteAppFunctionAction createRemoteAppFunctionAction() {
        final ExecuteAppFunctionRequest request =
                new ExecuteAppFunctionRequest.Builder("target.package", "function_id").build();
        return new RemoteAppFunctionAction.Builder(request).build();
    }
}
