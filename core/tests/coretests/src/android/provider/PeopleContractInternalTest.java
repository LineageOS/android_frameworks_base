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

import android.net.Uri;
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
@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
public class PeopleContractInternalTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void uriType_matchUri_persons() {
        assertThat(
                        PeopleContractInternal.UriType.matchUri(
                                Uri.parse("content://com.example.app/persons")))
                .isEqualTo(PeopleContractInternal.UriType.PERSON);
    }

    @Test
    public void uriType_matchUri_persons_withTrailingSlash() {
        assertThat(
                        PeopleContractInternal.UriType.matchUri(
                                Uri.parse("content://com.example.app/persons/")))
                .isEqualTo(PeopleContractInternal.UriType.PERSON);
    }

    @Test
    public void uriType_matchUri_groups() {
        assertThat(
                        PeopleContractInternal.UriType.matchUri(
                                Uri.parse("content://com.example.app/groups")))
                .isEqualTo(PeopleContractInternal.UriType.GROUP);
    }

    @Test
    public void uriType_matchUri_groups_withTrailingSlash() {
        assertThat(
                        PeopleContractInternal.UriType.matchUri(
                                Uri.parse("content://com.example.app/groups/")))
                .isEqualTo(PeopleContractInternal.UriType.GROUP);
    }

    @Test
    public void uriType_matchUri_directories() {
        assertThat(
                        PeopleContractInternal.UriType.matchUri(
                                Uri.parse("content://com.example.app/directories")))
                .isEqualTo(PeopleContractInternal.UriType.DIRECTORIES);
    }

    @Test
    public void uriType_matchUri_directories_withTrailingSlash() {
        assertThat(
                        PeopleContractInternal.UriType.matchUri(
                                Uri.parse("content://com.example.app/directories/")))
                .isEqualTo(PeopleContractInternal.UriType.DIRECTORIES);
    }

    @Test
    public void uriType_matchUri_null_returnsNull() {
        assertThat(PeopleContractInternal.UriType.matchUri(null)).isNull();
    }

    @Test
    public void uriType_matchUri_unsupportedPath_returnsNull() {
        assertThat(
                        PeopleContractInternal.UriType.matchUri(
                                Uri.parse("content://com.example.app/unknown")))
                .isNull();
    }

    @Test
    public void validateDirectoryUri_persons_success() {
        PeopleContractInternal.validateDirectoryUri(Uri.parse("content://com.example.app/persons"));
    }

    @Test
    public void validateDirectoryUri_groups_success() {
        PeopleContractInternal.validateDirectoryUri(Uri.parse("content://com.example.app/groups"));
    }

    @Test
    public void validateDirectoryUri_nullUri_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.validateDirectoryUri(null));
    }

    @Test
    public void validateDirectoryUri_emptyAuthority_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () -> PeopleContractInternal.validateDirectoryUri(Uri.parse("content:///persons")));
    }

    @Test
    public void validateDirectoryUri_directoriesPath_throwsIllegalArgumentException() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        PeopleContractInternal.validateDirectoryUri(
                                Uri.parse("content://com.example.app/directories")));
    }

    @Test
    public void uriType_isValidSelectionType_person_validType_returnsTrue() {
        assertThat(
                        PeopleContractInternal.UriType.PERSON.isValidSelectionType(
                                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE))
                .isTrue();
    }

    @Test
    public void uriType_isValidSelectionType_person_invalidType_returnsFalse() {
        assertThat(
                        PeopleContractInternal.UriType.PERSON.isValidSelectionType(
                                "invalid_selection_type"))
                .isFalse();
    }

    @Test
    public void uriType_isValidSelectionType_person_nullType_returnsFalse() {
        assertThat(PeopleContractInternal.UriType.PERSON.isValidSelectionType(null)).isFalse();
    }

    @Test
    public void uriType_isValidSelectionType_group_validType_returnsTrue() {
        assertThat(
                        PeopleContractInternal.UriType.GROUP.isValidSelectionType(
                                PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY))
                .isTrue();
    }

    @Test
    public void uriType_isValidSelectionType_group_invalidType_returnsFalse() {
        assertThat(
                        PeopleContractInternal.UriType.GROUP.isValidSelectionType(
                                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE))
                .isFalse();
    }

    @Test
    public void uriType_isValidSelectionType_directories_returnsFalse() {
        assertThat(
                        PeopleContractInternal.UriType.DIRECTORIES.isValidSelectionType(
                                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE))
                .isFalse();
    }

    @Test
    public void uriType_getSupportedSelectionTypes_person() {
        assertThat(PeopleContractInternal.UriType.PERSON.getSupportedSelectionTypes())
                .containsExactly(
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL,
                        PeopleContract.Persons.Query.SELECTION_TYPE_GROUP_LOOKUP_KEY,
                        PeopleContract.Persons.Query.SELECTION_TYPE_LOOKUP_KEY);
    }

    @Test
    public void uriType_getSupportedSelectionTypes_group() {
        assertThat(PeopleContractInternal.UriType.GROUP.getSupportedSelectionTypes())
                .containsExactly(PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY);
    }

    @Test
    public void uriType_getSupportedSelectionTypes_directories_throwsIllegalStateException() {
        assertThrows(
                IllegalStateException.class,
                () -> PeopleContractInternal.UriType.DIRECTORIES.getSupportedSelectionTypes());
    }

    @Test
    public void uriType_buildDirectoryUri_person() {
        assertThat(PeopleContractInternal.UriType.PERSON.buildDirectoryUri("com.example.dir"))
                .isEqualTo(Uri.parse("content://com.example.dir/persons"));
    }

    @Test
    public void uriType_buildDirectoryUri_group() {
        assertThat(PeopleContractInternal.UriType.GROUP.buildDirectoryUri("com.example.dir"))
                .isEqualTo(Uri.parse("content://com.example.dir/groups"));
    }

    @Test
    public void uriType_buildDirectoryUri_directories_throwsIllegalStateException() {
        assertThrows(
                IllegalStateException.class,
                () ->
                        PeopleContractInternal.UriType.DIRECTORIES.buildDirectoryUri(
                                "com.example.dir"));
    }

    @Test
    public void uriType_getProjection_person() {
        assertThat(PeopleContractInternal.UriType.PERSON.getProjection())
                .asList()
                .containsExactly(
                        PeopleContract.Persons.LOOKUP_KEY,
                        PeopleContract.Persons.PHOTO_URI,
                        PeopleContract.Persons.DISPLAY_NAME,
                        PeopleContract.Persons.CAPABILITY,
                        PeopleContract.Persons.IS_KNOWN,
                        PeopleContract.QUERY_ARG_SELECTION_VALUE,
                        PeopleContract.QUERY_ARG_SELECTION_TYPE)
                .inOrder();
    }

    @Test
    public void uriType_getProjection_group() {
        assertThat(PeopleContractInternal.UriType.GROUP.getProjection())
                .asList()
                .containsExactly(
                        PeopleContract.Groups.LOOKUP_KEY,
                        PeopleContract.Groups.DISPLAY_NAME,
                        PeopleContract.QUERY_ARG_SELECTION_VALUE,
                        PeopleContract.QUERY_ARG_SELECTION_TYPE)
                .inOrder();
    }

    @Test
    public void uriType_getProjection_directories() {
        assertThat(PeopleContractInternal.UriType.DIRECTORIES.getProjection())
                .asList()
                .containsExactly(
                        PeopleContract.Directory.DIRECTORY_AUTHORITY,
                        PeopleContract.Directory.PACKAGE_NAME)
                .inOrder();
    }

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
    public void toQueryArgsBundle_validSubQuery_populatesBundleFields() {
        PeopleContractInternal.SubQuery subQuery =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                        List.of("+15551234567", "user@example.com"));

        Bundle queryArgs = PeopleContractInternal.SubQuery.toQueryArgsBundle(List.of(subQuery));
        ArrayList<Bundle> queries =
                queryArgs.getParcelableArrayList(PeopleContract.QUERY_ARG_QUERIES, Bundle.class);
        assertThat(queries).hasSize(1);
        Bundle bundle = queries.get(0);

        assertThat(bundle.getString(PeopleContract.QUERY_ARG_PACKAGE)).isEqualTo("com.example.app");
        assertThat(bundle.getString(PeopleContract.QUERY_ARG_SELECTION_TYPE))
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        assertThat(bundle.getStringArray(PeopleContract.QUERY_ARG_SELECTION_VALUE))
                .asList()
                .containsExactly("+15551234567", "user@example.com")
                .inOrder();
    }

    @Test
    public void fromQueryArgsBundle_validPersonBundle_success() {
        PeopleContractInternal.SubQuery subQuery1 =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL,
                        List.of("user@example.com"));

        Bundle queryArgs = PeopleContractInternal.SubQuery.toQueryArgsBundle(List.of(subQuery1));

        List<PeopleContractInternal.SubQuery> queries =
                PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                        queryArgs, PeopleContractInternal.UriType.PERSON);

        assertThat(queries).hasSize(1);
        PeopleContractInternal.SubQuery subQuery = queries.get(0);
        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL);
        assertThat(subQuery.selectionValues()).containsExactly("user@example.com");
    }

    @Test
    public void fromQueryArgsBundle_selectionTypeGroupLookupKeyForPerson_success() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_GROUP_LOOKUP_KEY);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"group_key_123"});

        List<PeopleContractInternal.SubQuery> queries =
                PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                        createSingleQueryArgs(bundle), PeopleContractInternal.UriType.PERSON);

        assertThat(queries).hasSize(1);
        PeopleContractInternal.SubQuery subQuery = queries.get(0);
        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_GROUP_LOOKUP_KEY);
        assertThat(subQuery.selectionValues()).containsExactly("group_key_123");
    }

    @Test
    public void fromQueryArgsBundle_selectionTypeLookupKeyForPerson_success() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_LOOKUP_KEY);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"lookup_key_123"});

        List<PeopleContractInternal.SubQuery> queries =
                PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                        createSingleQueryArgs(bundle), PeopleContractInternal.UriType.PERSON);

        assertThat(queries).hasSize(1);
        PeopleContractInternal.SubQuery subQuery = queries.get(0);
        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Persons.Query.SELECTION_TYPE_LOOKUP_KEY);
        assertThat(subQuery.selectionValues()).containsExactly("lookup_key_123");
    }

    @Test
    public void fromQueryArgsBundle_selectionTypeLookupKeyForGroup_success() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"groups_key_123"});

        List<PeopleContractInternal.SubQuery> queries =
                PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                        createSingleQueryArgs(bundle), PeopleContractInternal.UriType.GROUP);

        assertThat(queries).hasSize(1);
        PeopleContractInternal.SubQuery subQuery = queries.get(0);
        assertThat(subQuery.packageName()).isEqualTo("com.example.app");
        assertThat(subQuery.selectionType())
                .isEqualTo(PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY);
        assertThat(subQuery.selectionValues()).containsExactly("groups_key_123");
    }

    @Test
    public void fromQueryArgsBundle_phoneSelectionTypeForGroup_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567"});

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                                createSingleQueryArgs(bundle),
                                PeopleContractInternal.UriType.GROUP));
    }

    @Test
    public void fromQueryArgsBundle_directoriesUriType_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567"});

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                                createSingleQueryArgs(bundle),
                                PeopleContractInternal.UriType.DIRECTORIES));
    }

    @Test
    public void fromQueryArgsBundle_nullSelectionValues_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                                createSingleQueryArgs(bundle),
                                PeopleContractInternal.UriType.PERSON));
    }

    @Test
    public void fromQueryArgsBundle_emptySelectionValues_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[0]);

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                                createSingleQueryArgs(bundle),
                                PeopleContractInternal.UriType.PERSON));
    }

    @Test
    public void
            fromQueryArgsBundle_selectionValuesWithNullElement_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, "com.example.app");
        bundle.putString(
                PeopleContract.QUERY_ARG_SELECTION_TYPE,
                PeopleContract.Persons.Query.SELECTION_TYPE_PHONE);
        bundle.putStringArray(
                PeopleContract.QUERY_ARG_SELECTION_VALUE, new String[] {"+15551234567", null});

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                                createSingleQueryArgs(bundle),
                                PeopleContractInternal.UriType.PERSON));
    }

    private static Bundle createSingleQueryArgs(Bundle subQuery) {
        Bundle queryArgs = new Bundle();
        queryArgs.putParcelableArrayList(
                PeopleContract.QUERY_ARG_QUERIES, new ArrayList<>(List.of(subQuery)));
        return queryArgs;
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
    public void fromQueryArgsBundle_validPersonUri_returnsSubQueryList() {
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
                PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                        Uri.parse("content://com.example.app/persons"), queryArgsBundle);

        assertThat(restoredQueries).isEqualTo(queries);
    }

    @Test
    public void fromQueryArgsBundle_validGroupUri_returnsSubQueryList() {
        PeopleContractInternal.SubQuery sq =
                new PeopleContractInternal.SubQuery(
                        "com.example.app",
                        PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY,
                        List.of("group_1"));

        Bundle queryArgsBundle = PeopleContractInternal.SubQuery.toQueryArgsBundle(List.of(sq));
        List<PeopleContractInternal.SubQuery> restoredQueries =
                PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                        Uri.parse("content://com.example.app/groups"), queryArgsBundle);

        assertThat(restoredQueries).containsExactly(sq);
    }

    @Test
    public void fromQueryArgsBundle_nullBundle_throwsIllegalArgumentException() {
        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                                        null, PeopleContractInternal.UriType.PERSON));
        assertThat(e).hasMessageThat().contains("Query arguments bundle cannot be null");
    }

    @Test
    public void fromQueryArgsBundle_missingQueriesKey_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                                bundle, PeopleContractInternal.UriType.PERSON));
    }

    @Test
    public void fromQueryArgsBundle_emptyQueriesList_throwsIllegalArgumentException() {
        Bundle bundle = new Bundle();
        bundle.putParcelableArrayList(PeopleContract.QUERY_ARG_QUERIES, new ArrayList<Bundle>());

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        PeopleContractInternal.SubQuery.fromQueryArgsBundle(
                                bundle, PeopleContractInternal.UriType.PERSON));
    }
}
