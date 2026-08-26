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

import android.os.Parcel;
import android.os.Parcelable;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class DataLeakPreventionVerdictTest {

    @Test
    public void testDataLeakPreventionVerdict_defaultMethods_allow() {
        DataLeakPreventionVerdict verdict = new DataLeakPreventionVerdictAllow();
        assertThat(verdict.isAllow()).isTrue();
        assertThat(verdict.isBlock()).isFalse();
        assertThat(verdict.isRedact()).isFalse();
    }

    @Test
    public void testDataLeakPreventionVerdict_defaultMethods_block() {
        DataLeakPreventionVerdict verdict = new DataLeakPreventionVerdictBlock();
        assertThat(verdict.isAllow()).isFalse();
        assertThat(verdict.isBlock()).isTrue();
        assertThat(verdict.isRedact()).isFalse();
    }

    @Test
    public void testDataLeakPreventionVerdict_defaultMethods_redact() {
        DataLeakPreventionVerdict verdict = new DataLeakPreventionVerdictRedact(Set.of(1));
        assertThat(verdict.isAllow()).isFalse();
        assertThat(verdict.isBlock()).isFalse();
        assertThat(verdict.isRedact()).isTrue();
    }

    @Test
    public void testDataLeakPreventionVerdict_defaultMethods_custom() {
        DataLeakPreventionVerdict verdict = new DataLeakPreventionVerdict() {};
        assertThat(verdict.isAllow()).isFalse();
        assertThat(verdict.isBlock()).isFalse();
        assertThat(verdict.isRedact()).isFalse();
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_toString() {
        DataLeakPreventionVerdictAllow verdict = new DataLeakPreventionVerdictAllow();
        assertThat(verdict.toString()).isEqualTo("DataLeakPreventionVerdictAllow{}");
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_toString() {
        DataLeakPreventionVerdictBlock verdict = new DataLeakPreventionVerdictBlock();
        assertThat(verdict.toString()).isEqualTo("DataLeakPreventionVerdictBlock{}");
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_valid() {
        Set<Integer> uids = Set.of(10001, 10002);
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict.getRedactAppUids()).isEqualTo(uids);

        DataLeakPreventionVerdictRedact verdict2 = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict).isEqualTo(verdict2);
        assertThat(verdict.hashCode()).isEqualTo(verdict2.hashCode());
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_constructWithArray() {
        int[] uids = new int[] {10001, 10002};
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict.getRedactAppUids()).containsExactly(10001, 10002);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_constructWithList() {
        List<Integer> uids = Arrays.asList(10001, 10002);
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(uids);
        assertThat(verdict.getRedactAppUids()).containsExactly(10001, 10002);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_toString() {
        DataLeakPreventionVerdictRedact verdict = new DataLeakPreventionVerdictRedact(Set.of(1));
        assertThat(verdict.toString())
                .isEqualTo("DataLeakPreventionVerdictRedact{redactAppUids=[1]}");
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_valid() {
        DataLeakPreventionVerdict allow = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictTransport tAllow = new DataLeakPreventionVerdictTransport(allow);
        assertThat(tAllow.getVerdict()).isEqualTo(allow);

        DataLeakPreventionVerdict block = new DataLeakPreventionVerdictBlock();
        DataLeakPreventionVerdictTransport tBlock = new DataLeakPreventionVerdictTransport(block);
        assertThat(tBlock.getVerdict()).isEqualTo(block);

        DataLeakPreventionVerdict redact = new DataLeakPreventionVerdictRedact(Set.of(1, 2));
        DataLeakPreventionVerdictTransport tRedact = new DataLeakPreventionVerdictTransport(redact);
        assertThat(tRedact.getVerdict()).isEqualTo(redact);
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_invalidVerdict_throws() {
        DataLeakPreventionVerdict unknownVerdict = new DataLeakPreventionVerdict() {};
        assertThrows(
                IllegalArgumentException.class,
                () -> new DataLeakPreventionVerdictTransport(unknownVerdict));
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_nullVerdict_throws() {
        assertThrows(
                NullPointerException.class, () -> new DataLeakPreventionVerdictTransport(null));
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_parceling() {
        DataLeakPreventionVerdict allow = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictTransport tAllow = new DataLeakPreventionVerdictTransport(allow);
        DataLeakPreventionVerdictTransport pAllow =
                parcelAndUnparcel(tAllow, DataLeakPreventionVerdictTransport.CREATOR);
        assertThat(pAllow.getVerdict()).isInstanceOf(DataLeakPreventionVerdictAllow.class);

        DataLeakPreventionVerdict block = new DataLeakPreventionVerdictBlock();
        DataLeakPreventionVerdictTransport tBlock = new DataLeakPreventionVerdictTransport(block);
        DataLeakPreventionVerdictTransport pBlock =
                parcelAndUnparcel(tBlock, DataLeakPreventionVerdictTransport.CREATOR);
        assertThat(pBlock.getVerdict()).isInstanceOf(DataLeakPreventionVerdictBlock.class);

        Set<Integer> uids = Set.of(10001, 10002);
        DataLeakPreventionVerdict redact = new DataLeakPreventionVerdictRedact(uids);
        DataLeakPreventionVerdictTransport tRedact = new DataLeakPreventionVerdictTransport(redact);
        DataLeakPreventionVerdictTransport pRedact =
                parcelAndUnparcel(tRedact, DataLeakPreventionVerdictTransport.CREATOR);
        assertThat(pRedact.getVerdict()).isInstanceOf(DataLeakPreventionVerdictRedact.class);
        assertThat(((DataLeakPreventionVerdictRedact) pRedact.getVerdict()).getRedactAppUids())
                .containsExactly(10001, 10002);
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_equalsAndHashCode() {
        DataLeakPreventionVerdict allow = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictTransport t1 = new DataLeakPreventionVerdictTransport(allow);
        DataLeakPreventionVerdictTransport t2 = new DataLeakPreventionVerdictTransport(allow);
        assertThat(t1).isEqualTo(t2);
        assertThat(t1.hashCode()).isEqualTo(t2.hashCode());
        assertThat(t1.toString()).contains("DataLeakPreventionVerdictTransport");
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_describeContents() {
        DataLeakPreventionVerdictTransport t =
                new DataLeakPreventionVerdictTransport(new DataLeakPreventionVerdictAllow());
        assertThat(t.describeContents()).isEqualTo(0);
    }

    @Test
    public void testDataLeakPreventionVerdictTransport_newArray() {
        DataLeakPreventionVerdictTransport[] array =
                DataLeakPreventionVerdictTransport.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_creatorParceling() {
        DataLeakPreventionVerdictAllow original = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictAllow parceled =
                parcelAndUnparcel(original, DataLeakPreventionVerdictAllow.CREATOR);
        assertThat(parceled).isEqualTo(original);
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_equalsAndHashCode() {
        DataLeakPreventionVerdictAllow v1 = new DataLeakPreventionVerdictAllow();
        DataLeakPreventionVerdictAllow v2 = new DataLeakPreventionVerdictAllow();
        assertThat(v1).isEqualTo(v2);
        assertThat(v1.hashCode()).isEqualTo(v2.hashCode());
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_describeContents() {
        assertThat(new DataLeakPreventionVerdictAllow().describeContents()).isEqualTo(0);
    }

    @Test
    public void testDataLeakPreventionVerdictAllow_newArray() {
        DataLeakPreventionVerdictAllow[] array = DataLeakPreventionVerdictAllow.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_creatorParceling() {
        DataLeakPreventionVerdictBlock original = new DataLeakPreventionVerdictBlock();
        DataLeakPreventionVerdictBlock parceled =
                parcelAndUnparcel(original, DataLeakPreventionVerdictBlock.CREATOR);
        assertThat(parceled).isEqualTo(original);
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_equalsAndHashCode() {
        DataLeakPreventionVerdictBlock v1 = new DataLeakPreventionVerdictBlock();
        DataLeakPreventionVerdictBlock v2 = new DataLeakPreventionVerdictBlock();
        assertThat(v1).isEqualTo(v2);
        assertThat(v1.hashCode()).isEqualTo(v2.hashCode());
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_describeContents() {
        assertThat(new DataLeakPreventionVerdictBlock().describeContents()).isEqualTo(0);
    }

    @Test
    public void testDataLeakPreventionVerdictBlock_newArray() {
        DataLeakPreventionVerdictBlock[] array = DataLeakPreventionVerdictBlock.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_creatorParceling() {
        Set<Integer> uids = Set.of(10001, 10002);
        DataLeakPreventionVerdictRedact original = new DataLeakPreventionVerdictRedact(uids);
        DataLeakPreventionVerdictRedact parceled =
                parcelAndUnparcel(original, DataLeakPreventionVerdictRedact.CREATOR);
        assertThat(parceled).isEqualTo(original);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_describeContents() {
        assertThat(new DataLeakPreventionVerdictRedact(Set.of(10001)).describeContents())
                .isEqualTo(0);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_newArray() {
        DataLeakPreventionVerdictRedact[] array =
                DataLeakPreventionVerdictRedact.CREATOR.newArray(5);
        assertThat(array.length).isEqualTo(5);
    }

    @Test
    public void testDataLeakPreventionVerdictRedact_nullConstructorArguments_throws() {
        assertThrows(
                NullPointerException.class,
                () -> new DataLeakPreventionVerdictRedact((Set<Integer>) null));
        assertThrows(
                NullPointerException.class,
                () -> new DataLeakPreventionVerdictRedact((int[]) null));
        assertThrows(
                NullPointerException.class,
                () -> new DataLeakPreventionVerdictRedact((List<Integer>) null));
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
