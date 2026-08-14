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

package android.provider;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.os.Bundle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.ArrayList;
import java.util.List;

/** Unit tests for {@link PeopleContractInternal}. */
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
public class PeopleContractInternalTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void subQuery_validParameters_createsSubQuery() {
        PeopleContractInternal.SubQuery subQuery =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        List.of("+15551234567"));

        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        assertThat(subQuery.selectionValues()).containsExactly("+15551234567");
    }

    @Test
    public void subQuery_nullPackageName_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        new PeopleContractInternal.SubQuery(
                                null,
                                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                                List.of("+15551234567")));
    }

    @Test
    public void subQuery_nullSelectionType_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        new PeopleContractInternal.SubQuery(
                                "com.example.app", null, List.of("+15551234567")));
    }

    @Test
    public void subQuery_nullSelectionValues_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () ->
                        new PeopleContractInternal.SubQuery(
                                "com.example.app",
                                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                                null));
    }

    @Test
    public void subQuery_selectionValues_defensiveCopyOnInput() {
        List<String> mutableList = new ArrayList<>();
        mutableList.add("+15551234567");

        PeopleContractInternal.SubQuery subQuery =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        mutableList);
        mutableList.add("user@example.com");

        assertThat(subQuery.selectionValues()).containsExactly("+15551234567");
    }

    @Test
    public void subQuery_selectionValues_unmodifiableReturnedList() {
        PeopleContractInternal.SubQuery subQuery =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        List.of("+15551234567"));

        assertThrows(
                UnsupportedOperationException.class,
                () -> subQuery.selectionValues().add("user@example.com"));
    }

    @Test
    public void toBundle_validSubQuery_populatesBundleFields() {
        PeopleContractInternal.SubQuery subQuery =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        List.of("+15551234567", "user@example.com"));

        Bundle bundle = subQuery.toBundle();

        assertThat(bundle.getString(PeopleContract.QUERY_ARG_PACKAGE)).isEqualTo("com.example.app");
        assertThat(bundle.getString(PeopleContract.QUERY_ARG_SELECTION_TYPE))
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        assertThat(bundle.getStringArray(PeopleContract.QUERY_ARG_SELECTION_VALUE))
                .asList()
                .containsExactly("+15551234567", "user@example.com")
                .inOrder();
    }

    @Test
    public void fromBundle_validBundle_roundTrip() {
        PeopleContractInternal.SubQuery subQuery =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        List.of("+15551234567", "user@example.com"));

        Bundle bundle = subQuery.toBundle();
        PeopleContractInternal.SubQuery restored =
                PeopleContractInternal.SubQuery.fromBundle(bundle);

        assertThat(restored).isEqualTo(subQuery);
    }

    @Test
    public void fromBundle_nullBundle_throwsIllegalArgumentException() {
        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> PeopleContractInternal.SubQuery.fromBundle(null));
        assertThat(e).hasMessageThat().contains("Query argument sub-query bundle cannot be null");
    }

    @Test
    public void fromBundle_missingPackageName_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567"});

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromBundle(bundle));
    }

    @Test
    public void fromBundle_emptyPackageName_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567"});

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromBundle(bundle));
    }

    @Test
    public void fromBundle_missingSelectionType_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567"});

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromBundle(bundle));
    }

    @Test
    public void fromBundle_unsupportedSelectionType_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(PeopleContract.QUERY_ARG_SELECTION_TYPE, "invalid_selection_type");
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567"});

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromBundle(bundle));
    }

    @Test
    public void fromBundle_selectionTypePhone_success() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567"});

        PeopleContractInternal.SubQuery subQuery =
                PeopleContractInternal.SubQuery.fromBundle(bundle);

        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        assertThat(subQuery.selectionValues()).containsExactly("+15551234567");
    }

    @Test
    public void fromBundle_selectionTypeEmail_success() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"user@example.com"});

        PeopleContractInternal.SubQuery subQuery =
                PeopleContractInternal.SubQuery.fromBundle(bundle);

        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL);
        assertThat(subQuery.selectionValues()).containsExactly("user@example.com");
    }

    @Test
    public void fromBundle_selectionTypeGroupLookupKey_success() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_GROUP_LOOKUP_KEY);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"group_key_123"});

        PeopleContractInternal.SubQuery subQuery =
                PeopleContractInternal.SubQuery.fromBundle(bundle);

        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_GROUP_LOOKUP_KEY);
        assertThat(subQuery.selectionValues()).containsExactly("group_key_123");
    }

    @Test
    public void fromBundle_selectionTypeLookupKey_success() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_LOOKUP_KEY);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"lookup_key_123"});

        PeopleContractInternal.SubQuery subQuery =
                PeopleContractInternal.SubQuery.fromBundle(bundle);

        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_LOOKUP_KEY);
        assertThat(subQuery.selectionValues()).containsExactly("lookup_key_123");
    }

    @Test
    public void fromBundle_selectionTypeGroupsLookupKey_success() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"groups_key_123"});

        PeopleContractInternal.SubQuery subQuery =
                PeopleContractInternal.SubQuery.fromBundle(bundle);

        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY);
        assertThat(subQuery.selectionValues()).containsExactly("groups_key_123");
    }

    @Test
    public void fromBundle_nullSelectionValues_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromBundle(bundle));
    }

    @Test
    public void fromBundle_emptySelectionValues_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[0]);

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromBundle(bundle));
    }

    @Test
    public void fromBundle_selectionValuesWithNullElement_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567", null});

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromBundle(bundle));
    }

    @Test
    public void toQueryArgsBundle_validList_populatesBundleArrayList() {
        PeopleContractInternal.SubQuery sq1 =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        List.of("+15551234567"));
        PeopleContractInternal.SubQuery sq2 =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL,
                        List.of("user@example.com"));

        Bundle queryArgsBundle =
                PeopleContractInternal.SubQuery.toQueryArgsBundle(List.of(sq1, sq2));

        assertThat(queryArgsBundle.containsKey(PeopleContract.QUERY_ARG_QUERIES)).isTrue();
        ArrayList<Bundle> bundleList =
                queryArgsBundle.getParcelableArrayList(
                        PeopleContract.QUERY_ARG_QUERIES, Bundle.class);
        assertThat(bundleList).hasSize(2);
    }

    @Test
    public void fromQueryArgsBundle_validBundle_returnsSubQueryList() {
        PeopleContractInternal.SubQuery sq1 =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        List.of("+15551234567"));
        PeopleContractInternal.SubQuery sq2 =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL,
                        List.of("user@example.com"));
        List<PeopleContractInternal.SubQuery> queries = List.of(sq1, sq2);

        Bundle queryArgsBundle = PeopleContractInternal.SubQuery.toQueryArgsBundle(queries);
        List<PeopleContractInternal.SubQuery> restoredQueries =
                PeopleContractInternal.SubQuery.fromQueryArgsBundle(queryArgsBundle);

        assertThat(restoredQueries).isEqualTo(queries);
    }

    @Test
    public void fromQueryArgsBundle_nullBundle_throwsIllegalArgumentException() {
        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> PeopleContractInternal.SubQuery.fromQueryArgsBundle(null));
        assertThat(e).hasMessageThat().contains("Query arguments bundle cannot be null");
    }

    @Test
    public void fromQueryArgsBundle_missingQueriesKey_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromQueryArgsBundle(bundle));
    }

    @Test
    public void fromQueryArgsBundle_emptyQueriesList_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(PeopleContract.QUERY_ARG_QUERIES, new ArrayList<Bundle>());

        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.SubQuery.fromQueryArgsBundle(bundle));
    }
}
