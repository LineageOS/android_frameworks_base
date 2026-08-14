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
 * limitations under the License
 */

package android.provider;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Internal utility class and POJO models for validating and processing {@link PeopleContract} query
 * arguments at the IPC boundary.
 *
 * @hide
 */
@Hide
@FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
public final class PeopleContractInternal {
    private PeopleContractInternal() {}

    /**
     * Strongly-typed representation of a single sub-query request targeting a specific package.
     *
     * @hide
     */
    @Hide
    public record SubQuery(
            @NonNull String packageName,
            @NonNull String selectionType,
            @NonNull List<String> selectionValues) {

        public SubQuery {
            Objects.requireNonNull(packageName);
            Objects.requireNonNull(selectionType);
            Objects.requireNonNull(selectionValues);
            selectionValues = List.copyOf(selectionValues);
        }

        /** Converts this {@link SubQuery} back into a Bundle representation. */
        @NonNull
        public Bundle toBundle() {
            Bundle bundle = new Bundle();
            bundle.putString(PeopleContract.QUERY_ARG_PACKAGE, packageName);
            bundle.putString(PeopleContract.QUERY_ARG_SELECTION_TYPE, selectionType);
            bundle.putStringArray(
                    PeopleContract.QUERY_ARG_SELECTION_VALUE,
                    selectionValues.toArray(String[]::new));
            return bundle;
        }

        /** Converts a list of {@link SubQuery} POJOs back into a queryArgs Bundle. */
        @NonNull
        public static Bundle toQueryArgsBundle(@NonNull List<SubQuery> subQueries) {
            ArrayList<Bundle> list = new ArrayList<>(subQueries.size());
            for (SubQuery subQuery : subQueries) {
                list.add(subQuery.toBundle());
            }
            Bundle bundle = new Bundle();
            bundle.putParcelableArrayList(PeopleContract.QUERY_ARG_QUERIES, list);
            return bundle;
        }

        /** Parses a single sub-query Bundle into a validated {@link SubQuery} POJO. */
        @NonNull
        public static SubQuery fromBundle(@Nullable Bundle query) {
            if (query == null) {
                throw new IllegalArgumentException(
                        "Query argument sub-query bundle cannot be null");
            }
            String targetPackage = query.getString(PeopleContract.QUERY_ARG_PACKAGE);
            if (targetPackage == null || targetPackage.isEmpty()) {
                throw new IllegalArgumentException(
                        "Query argument package name missing in query arguments");
            }
            String selectionType = query.getString(PeopleContract.QUERY_ARG_SELECTION_TYPE);
            if (selectionType == null || !SUPPORTED_SELECTION_TYPES.contains(selectionType)) {
                throw new IllegalArgumentException(
                        "Unsupported or missing selection type: " + selectionType);
            }
            String[] selectionValues =
                    query.getStringArray(PeopleContract.QUERY_ARG_SELECTION_VALUE);
            if (selectionValues == null || selectionValues.length == 0) {
                throw new IllegalArgumentException(
                        "Selection values array cannot be null or empty for selection type: "
                                + selectionType);
            }
            List<String> valList = Arrays.asList(selectionValues);
            if (valList.contains(null)) {
                throw new IllegalArgumentException(
                        "Selection values cannot contain null for selection type: "
                                + selectionType);
            }
            return new SubQuery(targetPackage, selectionType, valList);
        }

        /** Parses raw queryArgs Bundle into validated {@link SubQuery} POJOs. */
        @NonNull
        public static List<SubQuery> fromQueryArgsBundle(@Nullable Bundle queryArgs) {
            if (queryArgs == null) {
                throw new IllegalArgumentException("Query arguments bundle cannot be null");
            }
            ArrayList<Bundle> queries =
                    queryArgs.getParcelableArrayList(
                            PeopleContract.QUERY_ARG_QUERIES, Bundle.class);
            if (queries == null || queries.isEmpty()) {
                throw new IllegalArgumentException(
                        "Quries in " + PeopleContract.QUERY_ARG_QUERIES + " cannot be empty");
            }
            return queries.stream().map(SubQuery::fromBundle).toList();
        }
    }

    private static final Set<String> SUPPORTED_SELECTION_TYPES =
            Stream.of(
                    PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                    PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL,
                    PeopleContract.Persons.Query.SELECTION_TYPE_GROUP_LOOKUP_KEY,
                    PeopleContract.Persons.Query.SELECTION_TYPE_LOOKUP_KEY,
                    PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY)
            .collect(Collectors.toUnmodifiableSet());
}
