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
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.net.Uri;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Internal utility class and POJO models for validating and processing {@link PeopleContract} query
 * arguments and URIs at the IPC boundary.
 */
@android.annotation.Hide
@FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
public final class PeopleContractInternal {
    private PeopleContractInternal() {}

    private static final Set<String> PERSON_SELECTION_TYPES =
            Set.of(
                    PeopleContract.Persons.Query.SELECTION_TYPE_PHONE,
                    PeopleContract.Persons.Query.SELECTION_TYPE_EMAIL,
                    PeopleContract.Persons.Query.SELECTION_TYPE_GROUP_LOOKUP_KEY,
                    PeopleContract.Persons.Query.SELECTION_TYPE_LOOKUP_KEY);

    private static final Set<String> GROUP_SELECTION_TYPES =
            Set.of(PeopleContract.Groups.Query.SELECTION_TYPE_LOOKUP_KEY);

    private static final String[] PERSON_PROJECTION = {
        PeopleContract.Persons.LOOKUP_KEY,
        PeopleContract.Persons.PHOTO_URI,
        PeopleContract.Persons.DISPLAY_NAME,
        PeopleContract.Persons.CAPABILITY,
        PeopleContract.Persons.IS_KNOWN,
        PeopleContract.QUERY_ARG_SELECTION_VALUE,
        PeopleContract.QUERY_ARG_SELECTION_TYPE
    };

    private static final String[] GROUP_PROJECTION = {
        PeopleContract.Groups.LOOKUP_KEY,
        PeopleContract.Groups.DISPLAY_NAME,
        PeopleContract.QUERY_ARG_SELECTION_VALUE,
        PeopleContract.QUERY_ARG_SELECTION_TYPE
    };

    private static final String[] DIRECTORY_PROJECTION = {
        PeopleContract.Directory.DIRECTORY_AUTHORITY, PeopleContract.Directory.PACKAGE_NAME
    };

    /**
     * Enumerates supported URI types in the People Provider ecosystem, along with their allowed
     * selection criteria and projections.
     */
    @android.annotation.SuppressLint("Enum")
    public enum UriType {
        PERSON("/persons", PERSON_SELECTION_TYPES, PERSON_PROJECTION),
        GROUP("/groups", GROUP_SELECTION_TYPES, GROUP_PROJECTION),
        DIRECTORIES("/directories", /* supportedSelectionTypes= */ null, DIRECTORY_PROJECTION);

        private static final Map<String, UriType> PATH_TO_TYPE = new HashMap<>();

        static {
            for (UriType type : values()) {
                PATH_TO_TYPE.put(type.mPath, type);
                PATH_TO_TYPE.put(type.mPath + "/", type);
            }
        }

        @NonNull private final String mPath;
        @NonNull private final String[] mProjection;
        @Nullable private final Set<String> mSupportedSelectionTypes;

        UriType(
                @NonNull String path,
                @Nullable Set<String> supportedSelectionTypes,
                @NonNull String[] projection) {
            this.mPath = Objects.requireNonNull(path, "path cannot be null");
            this.mSupportedSelectionTypes = supportedSelectionTypes;
            this.mProjection = Objects.requireNonNull(projection, "projection cannot be null");
        }

        @NonNull
        private String getPath() {
            return mPath;
        }

        /**
         * Returns the supported selection types for this URI type.
         *
         * @throws IllegalStateException if called on {@link #DIRECTORIES}, as it does not support
         *     selection criteria.
         */
        @NonNull
        public Set<String> getSupportedSelectionTypes() {
            if (this == DIRECTORIES) {
                throw new IllegalStateException(
                        "DIRECTORIES URI type does not support selection types");
            }
            return mSupportedSelectionTypes;
        }

        /** Returns {@code true} if this URI type supports sub-queries and selection criteria. */
        private boolean supportsSubQueries() {
            return mSupportedSelectionTypes != null;
        }

        /** Checks if the given selection criterion is supported by this URI type. */
        public boolean isValidSelectionType(@Nullable String selectionType) {
            return mSupportedSelectionTypes != null
                    && selectionType != null
                    && mSupportedSelectionTypes.contains(selectionType);
        }

        /** Returns the default projection columns for this URI type. */
        @NonNull
        public String[] getProjection() {
            return mProjection;
        }

        /** Matches a URI to a {@link UriType} based on its path. */
        @Nullable
        public static UriType matchUri(@Nullable Uri uri) {
            if (uri == null) return null;
            String path = uri.getPath();
            return path != null ? PATH_TO_TYPE.get(path) : null;
        }

        /**
         * Validates that a directory URI is valid for sub-queries and returns its {@link UriType}.
         */
        @NonNull
        private static UriType validateAndMatchDirectoryUri(@Nullable Uri uri) {
            if (uri == null) {
                throw new IllegalArgumentException("Directory URI cannot be null");
            }
            String authority = uri.getAuthority();
            if (authority == null || authority.isEmpty()) {
                throw new IllegalArgumentException(
                        "Directory URI authority cannot be null or empty: " + uri);
            }
            UriType type = matchUri(uri);
            if (type == null || !type.supportsSubQueries()) {
                throw new IllegalArgumentException(
                        "Unsupported directory URI path: " + uri.getPath());
            }
            return type;
        }

        /** Builds the target ContentProvider URI given a directory's authority. */
        @NonNull
        public Uri buildDirectoryUri(@NonNull String authority) {
            return switch (this) {
                case PERSON ->
                        PeopleContract.Persons.CONTENT_URI.buildUpon().authority(authority).build();
                case GROUP ->
                        PeopleContract.Groups.CONTENT_URI.buildUpon().authority(authority).build();
                case DIRECTORIES ->
                        throw new IllegalStateException(
                                "Cannot build remote directory URI for DIRECTORIES type");
            };
        }
    }

    /**
     * Validates that a directory URI is non-null, has a non-empty authority, and uses a supported
     * path for sub-queries.
     */
    public static void validateDirectoryUri(@Nullable Uri uri) {
        UriType.validateAndMatchDirectoryUri(uri);
    }

    /**
     * Strongly-typed representation of a single sub-query request targeting a specific package.
     */
    public record SubQuery(
            @NonNull String packageName,
            @NonNull String selectionType,
            @NonNull List<String> selectionValues) {

        public SubQuery {
            Objects.requireNonNull(packageName, "packageName cannot be null");
            Objects.requireNonNull(selectionType, "selectionType cannot be null");
            Objects.requireNonNull(selectionValues, "selectionValues cannot be null");
            selectionValues = List.copyOf(selectionValues);
        }

        /** Converts this {@link SubQuery} back into a Bundle representation. */
        @NonNull
        private Bundle toBundle() {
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
            Objects.requireNonNull(subQueries, "subQueries cannot be null");
            ArrayList<Bundle> list = new ArrayList<>(subQueries.size());
            for (int i = 0; i < subQueries.size(); i++) {
                list.add(subQueries.get(i).toBundle());
            }
            Bundle bundle = new Bundle();
            bundle.putParcelableArrayList(PeopleContract.QUERY_ARG_QUERIES, list);
            return bundle;
        }

        /**
         * Parses a single sub-query Bundle and validates that its selection type is supported by
         * the target {@link UriType}.
         */
        @NonNull
        private static SubQuery fromBundle(@Nullable Bundle query, @NonNull UriType uriType) {
            Objects.requireNonNull(uriType, "uriType cannot be null");
            if (!uriType.supportsSubQueries()) {
                throw new IllegalArgumentException(
                        "UriType " + uriType + " does not support sub-queries");
            }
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
            if (!uriType.isValidSelectionType(selectionType)) {
                throw new IllegalArgumentException(
                        "Unsupported or missing selection type for "
                                + uriType
                                + ": "
                                + selectionType);
            }
            String[] selectionValues =
                    query.getStringArray(PeopleContract.QUERY_ARG_SELECTION_VALUE);
            if (selectionValues == null || selectionValues.length == 0) {
                throw new IllegalArgumentException(
                        "Selection values array cannot be null or empty for selection type: "
                                + selectionType);
            }
            for (String val : selectionValues) {
                if (val == null) {
                    throw new IllegalArgumentException(
                            "Selection values cannot contain null for selection type: "
                                    + selectionType);
                }
            }
            return new SubQuery(targetPackage, selectionType, Arrays.asList(selectionValues));
        }

        /** Parses raw queryArgs Bundle against a specific {@link UriType}. */
        @NonNull
        public static List<SubQuery> fromQueryArgsBundle(
                @Nullable Bundle queryArgs, @NonNull UriType uriType) {
            if (queryArgs == null) {
                throw new IllegalArgumentException("Query arguments bundle cannot be null");
            }
            ArrayList<Bundle> queries =
                    queryArgs.getParcelableArrayList(
                            PeopleContract.QUERY_ARG_QUERIES, Bundle.class);
            if (queries == null || queries.isEmpty()) {
                throw new IllegalArgumentException(
                        "Queries in " + PeopleContract.QUERY_ARG_QUERIES + " cannot be empty");
            }
            List<SubQuery> result = new ArrayList<>(queries.size());
            for (int i = 0; i < queries.size(); i++) {
                result.add(fromBundle(queries.get(i), uriType));
            }
            return result;
        }

        /**
         * Validates the given directory URI and parses the queryArgs Bundle against the selection
         * types allowed for that URI.
         */
        @NonNull
        public static List<SubQuery> fromQueryArgsBundle(
                @NonNull Uri uri, @Nullable Bundle queryArgs) {
            UriType uriType = UriType.validateAndMatchDirectoryUri(uri);
            return fromQueryArgsBundle(queryArgs, uriType);
        }
    }
}
