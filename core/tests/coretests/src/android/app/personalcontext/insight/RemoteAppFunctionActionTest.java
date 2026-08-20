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

package android.app.personalcontext.insight;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.os.Parcel;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Tests for {@link RemoteAppFunctionAction}. */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class RemoteAppFunctionActionTest {

    @Test
    public void testParcelUnparcel() {
        final ExecuteAppFunctionRequest request =
                new ExecuteAppFunctionRequest.Builder("target.package", "function_id").build();

        final RemoteAppFunctionAction original =
                new RemoteAppFunctionAction.Builder(request)
                        .build();

        final Parcel parcel = Parcel.obtain();
        parcel.writeParcelable(original, 0);

        parcel.setDataPosition(0);
        final RemoteAppFunctionAction fromParcel =
                parcel.readParcelable(null, RemoteAppFunctionAction.class);

        assertThat(fromParcel).isEqualTo(original);
    }

    @Test
    public void testBuilder_validArguments_setsFields() {
        final ExecuteAppFunctionRequest request =
                new ExecuteAppFunctionRequest.Builder("target.package", "function_id").build();

        final RemoteAppFunctionAction remoteAppFunctionAction =
                new RemoteAppFunctionAction.Builder(request)
                        .build();

        assertThat(remoteAppFunctionAction.getRequest()).isEqualTo(request);
    }

    @Test
    public void testBuilder_missingRequest_throwsISE() {
        assertThrows(NullPointerException.class, () -> new RemoteAppFunctionAction.Builder(null));
    }

}
