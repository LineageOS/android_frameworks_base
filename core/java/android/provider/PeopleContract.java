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
import android.annotation.SdkConstant;
import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Defines the contract between client applications, People Directory applications (such as VoIP and
 * messaging services), and the system's People Provider.
 *
 * <p>The People Provider acts as a central aggregator and caching repository for person and group
 * identities across installed applications known as "People Directories". This contract establishes
 * standard procedures for two primary developer audiences:
 *
 * <ul>
 *   <li><b>People Directory applications (VoIP and Messaging Applications):</b> Applications that
 *       supply contact definitions to the system by declaring a {@link
 *       android.content.ContentProvider} registered with the manifest property {@link
 *       Directory#DIRECTORY_PROPERTY}. People Directory applications notify the system of data
 *       changes via {@link Directory#notifyChange} and handle interaction requests via {@link
 *       Intents#ACTION_START_PEOPLE_INTERACTION}.
 *   <li><b>Client applications (Queriers):</b> Applications (such as dialers, contacts apps, or
 *       system UI) that query available directories, retrieve aggregated person and group records,
 *       observe data changes, and request secure interaction intents (such as messaging, audio
 *       calling, or video calling).
 * </ul>
 *
 * <h3>Overview</h3>
 *
 * <p>The interaction between People Directories, the People Provider, and client applications
 * follows a standard lifecycle:
 *
 * <ol>
 *   <li><b>Query:</b> A client application queries the People Provider with {@link
 *       Persons#CONTENT_URI} or {@link Groups#CONTENT_URI} for person or group records.
 *   <li><b>Database lookup and fetch:</b> The People Provider immediately returns any records from
 *       the local database. If target records from a specific People Directory are missing or
 *       expired, the People Provider triggers debounced, scheduled background maintenance jobs to
 *       fetch data from the registered People Directory. Note that these scheduled jobs may not run
 *       immediately.
 *   <li><b>Backfill and notify:</b> The People Provider stores the returned records in its local
 *       database and alerts the client application via a {@link android.database.ContentObserver}
 *       on the notification URI (see {@link #EXTRA_NOTIFICATION_URI}). The client application then
 *       re-queries to retrieve the updated records from the local database.
 *   <li><b>Interaction:</b> To start an interaction (such as messaging, audio calling, or video
 *       calling), the client application requests a {@link PendingIntent} from the People Provider
 *       (see {@link #createPeopleInteractionRequest}), which routes the request securely to the
 *       target People Directory application's interaction Activity.
 * </ol>
 *
 * <h3>Implementing a People Directory</h3>
 *
 * <p>For applications wishing to integrate as a People Directory and surface their user network in
 * system calling and messaging flows, follow these implementation requirements:
 *
 * <ol>
 *   <li><b>Manifest Declaration:</b> Declare an exported {@link android.content.ContentProvider} in
 *       your package manifest. Within the provider declaration, include a {@code <property>} tag
 *       for {@link Directory#DIRECTORY_PROPERTY} set to {@code true} so the system discovers your
 *       service during app scanning:
 *       <pre>{@code
 * <provider android:name=".MyPeopleDirectoryProvider"
 *           android:authorities="com.example.app.people"
 *           android:exported="true">
 *     <property android:name="android.content.PeopleDirectory" android:value="true" />
 * </provider>
 * }</pre>
 *       You could also use {@code
 *       android:readPermission="android.permission.BIND_DIRECTORY_SEARCH"} to restrict access to
 *       the directory to the system only.
 *       <p><b>Note:</b> An application may register at most one People Directory. Packages
 *       declaring multiple directory providers are ignored by the system.
 *   <li><b>Fulfilling Queries:</b> When the system queries your provider, it invokes {@link
 *       ContentProvider#query(Uri, String[], Bundle, CancellationSignal)} against paths matching
 *       {@link Persons#CONTENT_URI} or {@link Groups#CONTENT_URI} under your authority. The query
 *       bundle contains {@link #QUERY_ARG_QUERIES}, a list of sub-query argument bundles specifying
 *       the matching criteria (for example, phone numbers, email addresses, or lookup keys via
 *       {@link #QUERY_ARG_SELECTION_TYPE} and {@link #QUERY_ARG_SELECTION_VALUE}). Your provider
 *       must match these criteria against its app database and return a {@link
 *       android.database.Cursor} populating standard columns:
 *       <ul>
 *         <li>For {@link Persons#CONTENT_URI}, return: {@link Persons#LOOKUP_KEY} (required, stable
 *             opaque key), {@link Persons#DISPLAY_NAME}, {@link Persons#PHOTO_URI}, {@link
 *             Persons#CAPABILITY} (bitmask of {@link Capability} flags), as well as {@link
 *             #QUERY_ARG_SELECTION_TYPE} and {@link #QUERY_ARG_SELECTION_VALUE} corresponding to
 *             the matched query request.
 *         <li>For {@link Groups#CONTENT_URI}, return: {@link Groups#LOOKUP_KEY}, {@link
 *             Groups#DISPLAY_NAME}, along with {@link #QUERY_ARG_SELECTION_TYPE} and {@link
 *             #QUERY_ARG_SELECTION_VALUE}.
 *       </ul>
 *   <li><b>Change Notifications:</b> Call {@link Directory#notifyChange(Context, Uri, Bundle,
 *       CancellationSignal)} whenever a person or group record is added, modified, or removed in
 *       your service so the provider can update its local database. Call {@link
 *       Directory#requestRefresh(Context, CancellationSignal)} after large-scale state changes
 *       (such as completing an account sync or user log-outs).
 *   <li><b>Handling User Interactions:</b> Declare an {@link android.app.Activity} in your manifest
 *       with an intent filter matching {@link Intents#ACTION_START_PEOPLE_INTERACTION}. This
 *       Activity must declare {@code android:exported="true"} in the manifest to allow the People
 *       Provider to discover and launch it. It is highly recommended to protect this Activity with
 *       {@code android:readPermission="android.permission.BIND_DIRECTORY_SEARCH"} to restrict the
 *       creation of the Activity's {@link PendingIntent} to the system only, so that it shares the
 *       same restriction as queries to the People Directory.
 *       <p>When launched by a client's {@link PendingIntent}, read {@link
 *       Intents#EXTRA_PEOPLE_INTERACTION_TYPE} (such as voice call, video call, or message) and
 *       {@link Intents#EXTRA_PEOPLE_QUERY_ARGS} from the intent. To extract the target record from
 *       the query arguments bundle, retrieve the query list via {@code
 *       bundle.getParcelableArrayList(QUERY_ARG_QUERIES, Bundle.class)} and inspect {@link
 *       #QUERY_ARG_SELECTION_TYPE} and {@link #QUERY_ARG_SELECTION_VALUE} to route the user
 *       directly into the communication session.
 * </ol>
 *
 * <h3>Query and notification</h3>
 *
 * <p>Unlike traditional content providers that accept SQL-style selection strings, the People
 * Provider provides a unified, read-only query interface. Clients <b>must</b> perform queries using
 * {@link ContentResolver#query(Uri, String[], Bundle, CancellationSignal)}, passing structured
 * query arguments (constructed via {@link Persons.Query.Builder} or {@link Groups.Query.Builder})
 * in the query {@link Bundle}. Traditional selection-string query overloads (i.e. those using
 * selection and selectionArgs instead of the query Bundle), as well as modification operations
 * ({@code insert}, {@code update}, and {@code delete}), are unsupported and will throw an {@link
 * UnsupportedOperationException}.
 *
 * <p><b>Background maintenance mechanism:</b> When a client performs a query, the People Provider
 * returns records from its local database immediately. If the requested data is missing or expired,
 * the provider enqueues debounced, scheduled maintenance jobs to backfill data from the target
 * People Directory into the local database. These scheduled jobs may not run immediately; for
 * example, global directory syncs and heavy targeted refreshes may be deferred to run when the
 * device is idle and charging. Because initial query results may be empty or incomplete prior to
 * maintenance job completion, client applications may register a {@link
 * android.database.ContentObserver} on the URI returned in the cursor's extras under {@link
 * #EXTRA_NOTIFICATION_URI} (or on {@link #CONTENT_NOTIFICATION_URI}). When the local database is
 * updated, the observer is notified, allowing the client to re-query and display the updated
 * records.
 *
 * <h3>Permissions</h3>
 *
 * <p>Reading data from the People Provider requires the {@link
 * android.Manifest.permission#MANAGE_CONTACTS} permission.
 */
@FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
public final class PeopleContract {
    private PeopleContract() {}

    /** The authority for the People Provider. */
    public static final String AUTHORITY = "com.android.people";

    /** A content:// style URI to the authority for the People Provider. */
    @NonNull public static final Uri AUTHORITY_URI = Uri.parse("content://" + AUTHORITY);

    /**
     * A content:// style URI for receiving general change notifications from the People Provider.
     *
     * <p><b>For client applications:</b> Clients can register a {@link
     * android.database.ContentObserver} on this URI to be notified when directory data, person
     * records, or group records change across any directory. This observer will trigger when the
     * local database changes due to maintenance jobs or when People Directory applications report
     * updates.
     *
     * <p><b>For People Directory applications:</b> People Directory applications trigger
     * notifications on this URI indirectly by invoking {@link Directory#notifyChange(Context, Uri,
     * Bundle, CancellationSignal)} whenever their backing user records are modified.
     *
     * <p>Note: People Directory applications should not invoke {@link
     * ContentResolver#notifyChange(Uri, android.database.ContentObserver)} on this URI directly.
     * Doing so will not update the People Provider local database or propagate changes to client
     * applications.
     */
    @NonNull
    public static final Uri CONTENT_NOTIFICATION_URI =
            Uri.withAppendedPath(AUTHORITY_URI, "notification");

    /**
     * Key for an extra in the {@link android.database.Cursor} {@link Bundle} containing a
     * query-specific notification URI.
     *
     * <p>This URI is generated by the People Provider and is unique to each query.
     *
     * <p><b>For client applications:</b> Clients can extract this URI when a cursor is returned
     * from a query and register a {@link android.database.ContentObserver} via {@link
     * ContentResolver#registerContentObserver(Uri, boolean, android.database.ContentObserver)} to
     * stay updated on data changes. Because initial queries may return partial or empty results
     * while background maintenance jobs run, observing this URI allows the client to be notified
     * when the local database is updated so that it can re-query and update the UI.
     *
     * <p><b>For People Directory applications:</b> People Directory implementations do not use this
     * key.
     */
    public static final String EXTRA_NOTIFICATION_URI = "android.provider.extra.NOTIFICATION_URI";

    /**
     * Query argument key used to pass a structured list of query requests to the People Provider.
     *
     * <p>The value must be an {@link ArrayList} of {@link Bundle} objects, where each bundle
     * represents selection criteria targeting a specific directory package.
     *
     * <p><b>For client applications:</b> Rather than constructing these bundles manually, clients
     * should use {@link Persons.Query.Builder} or {@link Groups.Query.Builder} to create the query
     * bundle.
     *
     * <p><b>For People Directory applications:</b> When the People Provider dispatches query
     * requests to a People Directory application, it passes query argument bundles containing this
     * key so the application can inspect and fulfill the requested criteria.
     */
    public static final String QUERY_ARG_QUERIES = "android:query-arg-queries";

    /**
     * Query argument key specifying the package name of the target People Directory for a
     * sub-query.
     */
    public static final String QUERY_ARG_PACKAGE = "android:query-arg-package";

    /**
     * Query argument key specifying the selection criterion type (for example, {@link
     * Persons.Query#SELECTION_TYPE_PHONE} for phone number, {@link
     * Persons.Query#SELECTION_TYPE_EMAIL} for email address, etc.).
     *
     * <p>In query argument bundles, this key maps to a string specifying which attribute to search
     * in the directory (e.g., phone numbers or email addresses).
     *
     * <p>In query cursors returned by a People Directory, this must be included as a {@code TEXT}
     * column containing the selection criterion type string that caused that record to match.
     */
    public static final String QUERY_ARG_SELECTION_TYPE = "android:query-arg-selection-type";

    /**
     * Query argument key specifying the array of values to match against for a given {@link
     * #QUERY_ARG_SELECTION_TYPE}.
     *
     * <p>In query argument bundles, this key maps to an array of strings ({@code String[]})
     * containing the target criteria to search for in the directory (e.g., a list of phone
     * numbers).
     *
     * <p>In query cursors returned by a People Directory, this must be included as a {@code TEXT}
     * column containing the single matching string (e.g., the specific phone number) that matched
     * the record.
     */
    public static final String QUERY_ARG_SELECTION_VALUE = "android:query-arg-selection-value";

    /**
     * Internal query argument key used to convey URI dependency information during data refreshes.
     */
    @Hide public static final String QUERY_ARG_DEPENDENCY_URI = "android:query-arg-dependency-uri";

    /**
     * Creates a {@link PendingIntent} that allows a client application to initiate an interactive
     * communication session (such as messaging, audio calling, or video calling) with a person or
     * group in a target People Directory application.
     *
     * <p><b>For client applications:</b> Clients invoke this method with the desired interaction
     * type and a {@code queryArgs} bundle identifying the target person or group. The {@code
     * queryArgs} bundle must be constructed using {@link Persons.Query.Builder} and contain exactly
     * one target sub-query targeting a single People Directory application. Clients can identify
     * targets using:
     *
     * <ul>
     *   <li>{@link Persons.Query.Builder#addLookupQuery(String, List)}: To target a specific person
     *       by their lookup key.
     *   <li>{@link Persons.Query.Builder#addPhoneQuery(String, List)}: To target a person by phone
     *       number.
     *   <li>{@link Persons.Query.Builder#addEmailQuery(String, List)}: To target a person by email
     *       address.
     *   <li>{@link Persons.Query.Builder#addGroupQuery(String, List)}: To target a communication
     *       session with a group by group lookup key.
     * </ul>
     *
     * The returned {@link PendingIntent} is minted under the People Provider's identity, enabling
     * secure initiation of communication flows.
     *
     * <p><b>For People Directory applications:</b> People Directory applications do not call this
     * method. To support interaction requests, People Directory applications must declare an
     * Activity in their manifest capable of handling {@link
     * Intents#ACTION_START_PEOPLE_INTERACTION}. When the generated {@link PendingIntent} is
     * launched by a client, the People Directory application receives an Intent containing {@link
     * Intents#EXTRA_PEOPLE_INTERACTION_TYPE} and {@link Intents#EXTRA_PEOPLE_QUERY_ARGS}. Based
     * upon the {@link Intents#EXTRA_PEOPLE_INTERACTION_TYPE} and {@link
     * Intents#EXTRA_PEOPLE_QUERY_ARGS}, People Directory applications should inspect the selection
     * type and values to start the desired communication session for the matching person or group.
     *
     * @param resolver The {@link ContentResolver} used to interact with the People Provider.
     * @param interactionType The desired type of communication, which must be one of the {@code
     *     PEOPLE_INTERACTION_TYPE_*} constants defined in {@link Intents}.
     * @param queryArgs A query arguments {@link Bundle} identifying the target person or group.
     *     This bundle must contain exactly one target sub-query generated using {@link
     *     Persons.Query.Builder} (e.g. via {@link Persons.Query.Builder#addLookupQuery}, {@link
     *     Persons.Query.Builder#addPhoneQuery}, {@link Persons.Query.Builder#addEmailQuery}, or
     *     {@link Persons.Query.Builder#addGroupQuery}).
     * @return A {@link PendingIntent} configured to launch the interaction Activity in the target
     *     directory application, or {@code null} if the request could not be processed.
     * @throws NullPointerException if any argument is null.
     * @throws IllegalArgumentException if {@code queryArgs} is malformed, does not contain exactly
     *     one target sub-query, or specifies a target package that is not recognized as a
     *     registered People Directory or does not handle {@link
     *     Intents#ACTION_START_PEOPLE_INTERACTION}.
     */
    @SuppressLint("PackageLayering")
    @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
    @Nullable
    public static PendingIntent createPeopleInteractionRequest(
            @NonNull ContentResolver resolver,
            @NonNull String interactionType,
            @NonNull Bundle queryArgs) {
        Objects.requireNonNull(resolver, "resolver cannot be null");
        Objects.requireNonNull(interactionType, "interactionType cannot be null");
        Objects.requireNonNull(queryArgs, "queryArgs cannot be null");

        Bundle extras = new Bundle();
        extras.putString(Intents.EXTRA_PEOPLE_INTERACTION_TYPE, interactionType);
        extras.putParcelable(Intents.EXTRA_PEOPLE_QUERY_ARGS, queryArgs);

        Bundle result =
                resolver.call(
                        AUTHORITY_URI, Intents.METHOD_CREATE_INTERACTION_INTENT, null, extras);
        if (result == null) {
            return null;
        }
        PendingIntent pendingIntent =
                result.getParcelable(
                        Intents.EXTRA_PEOPLE_INTERACTION_PENDING_INTENT, PendingIntent.class);
        return pendingIntent;
    }

    /**
     * Constants and utilities for registering and discovering People Directories.
     *
     * <p>A People Directory is an application (such as a VoIP calling or chat messaging service)
     * that provides person and group identity definitions to the system.
     *
     * <p><b>For People Directory applications:</b> To implement a People Directory, see
     * "Implementing a People Directory" in {@link PeopleContract}.
     *
     * <p><b>For client applications:</b> Clients can query {@link #CONTENT_URI} to discover all
     * registered and active directory applications currently installed on the device.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
    public static final class Directory {

        private Directory() {}

        /** The content:// style URI for querying the list of registered People Directories. */
        @NonNull
        public static final Uri CONTENT_URI = Uri.withAppendedPath(AUTHORITY_URI, "directories");

        /** The MIME type of a {@link #CONTENT_URI} subdirectory of a single People Directory. */
        @NonNull
        public static final String CONTENT_ITEM_TYPE = "vnd.android.cursor.item/people_directory";

        /** The MIME type of {@link #CONTENT_URI} providing a directory of People Directories. */
        @NonNull
        public static final String CONTENT_TYPE = "vnd.android.cursor.dir/people_directories";

        /**
         * Column name for the authority of the People Directory application.
         *
         * <p>Type: TEXT
         */
        public static final String DIRECTORY_AUTHORITY = "authority";

        /**
         * Column name for the package name of the application providing the People Directory.
         *
         * <p>Type: TEXT
         */
        public static final String PACKAGE_NAME = "package_name";

        /**
         * Manifest property name that a {@link android.content.ContentProvider} must define in a
         * {@code <property>} tag within its manifest declaration to register itself as a People
         * Directory with the system.
         */
        public static final String DIRECTORY_PROPERTY = "android.content.PeopleDirectory";

        /**
         * Notifies the People Provider that specific records within a directory have changed,
         * enqueuing a debounced targeted maintenance job to update the local database and notify
         * observing client applications.
         *
         * <p><b>For People Directory applications:</b> People Directory applications should invoke
         * this method whenever a person or group record is added, updated, or removed. This method
         * must be invoked by the application package that owns the directory provider. Specifying
         * the exact URI and matching query arguments allows the system to efficiently update its
         * local database and backfill data for interested clients.
         *
         * <p><b>For client applications:</b> Clients do not invoke this method. When a People
         * Directory application calls this method, the system refreshes local database entries and
         * notifies any {@link android.database.ContentObserver} registered on {@link
         * #CONTENT_NOTIFICATION_URI} or query-specific notification URIs.
         *
         * @param context The {@link Context} used to access the {@link ContentResolver}.
         * @param uri The URI corresponding to the modified data (for example, {@link
         *     Persons#CONTENT_URI} or {@link Groups#CONTENT_URI}).
         * @param queryArgs A query arguments {@link Bundle} constructed using {@link
         *     Persons.Query.Builder} or {@link Groups.Query.Builder} containing selection criteria
         *     that match the modified data records.
         * @param cancellationSignal An optional {@link CancellationSignal} to cancel the refresh
         *     operation, or {@code null}.
         * @return {@code true} if the change notification was sent and refresh initiated, {@code
         *     false} if the calling package is not a registered People Directory.
         * @throws IllegalArgumentException if {@code uri} or {@code queryArgs} are null, or if
         *     {@code uri} or {@code queryArgs} contain invalid arguments.
         */
        public static boolean notifyChange(
                @NonNull Context context,
                @NonNull Uri uri,
                @Nullable Bundle queryArgs,
                @Nullable CancellationSignal cancellationSignal) {
            Objects.requireNonNull(context, "context cannot be null");
            List<PeopleContractInternal.SubQuery> queries =
                    PeopleContractInternal.SubQuery.fromQueryArgsBundle(uri, queryArgs);
            Bundle refreshBundle = new Bundle();
            refreshBundle.putParcelable(QUERY_ARG_DEPENDENCY_URI, uri);
            refreshBundle.putAll(PeopleContractInternal.SubQuery.toQueryArgsBundle(queries));
            return context.getContentResolver()
                    .refresh(AUTHORITY_URI, refreshBundle, cancellationSignal);
        }

        /**
         * Requests the system to refresh records in the local database across all registered People
         * Directories.
         *
         * <p><b>For People Directory applications:</b> People Directory applications can call this
         * method after significant, large-scale state changes (such as completing an initial
         * account synchronization or resetting database storage) to prompt the system to schedule a
         * package-level refresh job to rebuild directory records in its local database. This method
         * must be invoked by the application package that owns the directory provider.
         *
         * <p>This method is an expensive operation and should not be used as a general alternative
         * to {@link #notifyChange(Context, Uri, Bundle, CancellationSignal)} for incremental
         * changes.
         *
         * <p>Note that this request acts as a hint to the system; the exact timing and execution of
         * database updates depend on system conditions such as available memory and overall device
         * state, and immediate execution is not guaranteed.
         *
         * <p><b>For client applications:</b> Clients do not invoke this method.
         *
         * @param context The {@link Context} used to access the {@link ContentResolver}.
         * @param cancellationSignal An optional {@link CancellationSignal} to cancel the refresh
         *     request, or {@code null}.
         * @return {@code true} if the refresh request was successfully accepted, {@code false} if
         *     the calling package is not a registered People Directory or the request could not be
         *     processed.
         */
        public static boolean requestRefresh(
                @NonNull Context context, @Nullable CancellationSignal cancellationSignal) {
            return context.getContentResolver().refresh(AUTHORITY_URI, null, cancellationSignal);
        }
    }

    /**
     * Constants, URI definitions, and query utilities for person identity records aggregated from
     * People Directories.
     *
     * <p><b>For client applications:</b> Clients query {@link #CONTENT_URI} using structured query
     * arguments created via {@link Query.Builder}. Each row in the resulting {@link
     * android.database.Cursor} represents a person record supplied by a specific directory,
     * including standard columns such as {@link #LOOKUP_KEY}, {@link #DISPLAY_NAME}, {@link
     * #PHOTO_URI}, and {@link #CAPABILITY}, as well as directory metadata from {@link
     * Directory#DIRECTORY_AUTHORITY} and {@link Directory#PACKAGE_NAME}.
     *
     * <p>To ensure accurate and fresh data, see {@link PeopleContract#EXTRA_NOTIFICATION_URI}.
     *
     * <p><b>For People Directory applications:</b> When the system queries a People Directory
     * application for person records, it expects cursors returned by the directory to populate
     * these standard column names, as well as {@link PeopleContract#QUERY_ARG_SELECTION_TYPE} and
     * {@link PeopleContract#QUERY_ARG_SELECTION_VALUE} indicating the exact selection criterion
     * that matched each row.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
    public static final class Persons {

        private Persons() {}

        /** The MIME type of a {@link #CONTENT_URI} subdirectory of a single person record. */
        @NonNull
        public static final String CONTENT_ITEM_TYPE = "vnd.android.cursor.item/people_person";

        /** The MIME type of {@link #CONTENT_URI} providing a directory of person records. */
        @NonNull public static final String CONTENT_TYPE = "vnd.android.cursor.dir/people_persons";

        /**
         * The content:// style URI for querying person records aggregated from People Directories.
         *
         * <p>Queries against this URI must be executed via {@link ContentResolver#query(Uri,
         * String[], Bundle, CancellationSignal)} using structured query arguments constructed with
         * {@link Query.Builder}. Traditional SQL selection strings are not supported.
         */
        @NonNull
        public static final Uri CONTENT_URI = Uri.withAppendedPath(AUTHORITY_URI, "persons");

        /**
         * The content:// style base URI for persistently referencing a person record by its lookup
         * key.
         *
         * <p>To construct a stable reference to a person identity in storages like call log
         * entries, append the person's {@link #LOOKUP_KEY} to this URI using
         * {@link Uri.Builder} or {@link Uri#withAppendedPath(Uri, String)}. For example, if a
         * person's lookup key is {@code "foo"}, then the persistent reference would be
         * {@code content://com.android.people/persons/lookup/foo}.
         *
         * <p><b>Note:</b> This URI is intended exclusively for persistent identification and
         * referencing across system components. Direct queries against this URI on the People
         * Provider are unsupported; to resolve a person by lookup key, client applications must
         * query {@link #CONTENT_URI} using {@link Query.Builder#addLookupQuery(String, List)}.
         */
        @NonNull
        public static final Uri CONTENT_LOOKUP_URI = Uri.withAppendedPath(CONTENT_URI, "lookup");

        /**
         * Column name for the primary display name of the person.
         *
         * <p>Type: TEXT
         */
        public static final String DISPLAY_NAME = "display_name";

        /**
         * Column name for a URI pointing to the person's photo or avatar image.
         *
         * <p>People Directory applications are responsible for hosting photo URIs. Due to
         * performance reasons, using {@code content://} URIs is not allowed; standard web URLs
         * (such as {@code https://}) are strongly recommended instead. The Android system does not
         * guarantee access to {@code content://} URIs.
         *
         * <p>Type: TEXT
         */
        public static final String PHOTO_URI = "photo_uri";

        /**
         * Column name for an opaque, stable string key that uniquely identifies this person record
         * within its originating People Directory.
         *
         * <p>Type: TEXT
         */
        public static final String LOOKUP_KEY = "lookup_key";

        /**
         * Column name for a bitmask representing the communication modes supported by this person,
         * composed of flags from {@link Capability}.
         *
         * <p>Type: INTEGER
         */
        public static final String CAPABILITY = "capability";

        /**
         * Indicates whether the person is a known contact or connection in the People Directory
         * application's system.
         *
         * <p>If a People Directory does not return this, it should be treated as {@code false} by
         * default.
         *
         * <p>TYPE: INTEGER (boolean) (Optional)
         */
        public static final String IS_KNOWN = "is_known";

        /** Constants and builder utilities for constructing person query argument bundles. */
        @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
        public static final class Query {

            private Query() {}

            /**
             * Selection criterion type indicating a query matching person records by phone number.
             */
            public static final String SELECTION_TYPE_PHONE = "selection-type-phone";

            /**
             * Selection criterion type indicating a query matching person records by email address.
             */
            public static final String SELECTION_TYPE_EMAIL = "selection-type-email";

            /**
             * Selection criterion type indicating a query matching person records that belong to
             * the specified group lookup key.
             */
            public static final String SELECTION_TYPE_GROUP_LOOKUP_KEY =
                    "selection-type-group-lookup-key";

            /**
             * Selection criterion type indicating a query matching person records explicitly by
             * their unique lookup key.
             */
            public static final String SELECTION_TYPE_LOOKUP_KEY = "selection-type-lookup-key";

            /**
             * Helper class for building structured query argument bundles to pass into {@link
             * ContentResolver#query(Uri, String[], Bundle, CancellationSignal)} when querying
             * {@link Persons#CONTENT_URI}, or when minting interaction requests with {@link
             * PeopleContract#createPeopleInteractionRequest(ContentResolver, String, Bundle)}.
             *
             * <p>When querying {@link Persons#CONTENT_URI}, multiple sub-queries targeting
             * different directory packages or selection criteria can be combined onto a single
             * builder instance before calling {@link #build()}. When used with {@link
             * #createPeopleInteractionRequest}, exactly one sub-query targeting a single People
             * Directory application must be configured.
             */
            @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
            public static final class Builder {
                private final ArrayList<Bundle> mRequests = new ArrayList<>();

                /** Constructs a new empty instance of {@link Builder}. */
                public Builder() {}

                /**
                 * Adds a sub-query searching for person records that match the given list of phone
                 * numbers within the specified directory package.
                 *
                 * @param packageName The package name of the target directory application.
                 * @param phones A list of phone number strings to search for. Required to be in
                 *     E.164 standard format.
                 * @return This builder instance for method chaining.
                 */
                @NonNull
                @SuppressLint("MissingGetterMatchingBuilder")
                public Builder addPhoneQuery(
                        @NonNull String packageName, @NonNull List<String> phones) {
                    Bundle request = new Bundle();
                    request.putString(QUERY_ARG_PACKAGE, packageName);
                    request.putString(QUERY_ARG_SELECTION_TYPE, SELECTION_TYPE_PHONE);
                    request.putStringArray(
                            QUERY_ARG_SELECTION_VALUE, phones.toArray(new String[0]));
                    mRequests.add(request);
                    return this;
                }

                /**
                 * Adds a sub-query searching for person records that match the given list of email
                 * addresses within the specified directory package.
                 *
                 * @param packageName The package name of the target directory application.
                 * @param emailAddresses A list of email address strings to search for.
                 * @return This builder instance for method chaining.
                 */
                @NonNull
                @SuppressLint("MissingGetterMatchingBuilder")
                public Builder addEmailQuery(
                        @NonNull String packageName, @NonNull List<String> emailAddresses) {
                    Bundle request = new Bundle();
                    request.putString(QUERY_ARG_PACKAGE, packageName);
                    request.putString(QUERY_ARG_SELECTION_TYPE, SELECTION_TYPE_EMAIL);
                    request.putStringArray(
                            QUERY_ARG_SELECTION_VALUE, emailAddresses.toArray(new String[0]));
                    mRequests.add(request);
                    return this;
                }

                /**
                 * Adds a sub-query searching for person records that are members of groups matching
                 * the given list of group lookup keys within the specified directory package.
                 *
                 * @param packageName The package name of the target directory application.
                 * @param groupLookupKeys A list of group lookup key strings to search within.
                 * @return This builder instance for method chaining.
                 */
                @NonNull
                @SuppressLint("MissingGetterMatchingBuilder")
                public Builder addGroupQuery(
                        @NonNull String packageName, @NonNull List<String> groupLookupKeys) {
                    Bundle request = new Bundle();
                    request.putString(QUERY_ARG_PACKAGE, packageName);
                    request.putString(QUERY_ARG_SELECTION_TYPE, SELECTION_TYPE_GROUP_LOOKUP_KEY);
                    request.putStringArray(
                            QUERY_ARG_SELECTION_VALUE, groupLookupKeys.toArray(new String[0]));
                    mRequests.add(request);
                    return this;
                }

                /**
                 * Adds a sub-query searching for specific person records matching the given list of
                 * opaque lookup keys within the specified directory package.
                 *
                 * @param packageName The package name of the target directory application.
                 * @param lookupKeys A list of person lookup key strings to resolve.
                 * @return This builder instance for method chaining.
                 */
                @NonNull
                @SuppressLint("MissingGetterMatchingBuilder")
                public Builder addLookupQuery(
                        @NonNull String packageName, @NonNull List<String> lookupKeys) {
                    Bundle request = new Bundle();
                    request.putString(QUERY_ARG_PACKAGE, packageName);
                    request.putString(QUERY_ARG_SELECTION_TYPE, SELECTION_TYPE_LOOKUP_KEY);
                    request.putStringArray(
                            QUERY_ARG_SELECTION_VALUE, lookupKeys.toArray(new String[0]));
                    mRequests.add(request);
                    return this;
                }

                /**
                 * Generates the final query arguments {@link Bundle} containing all configured
                 * sub-queries.
                 *
                 * <p>The returned bundle can be passed directly as the query arguments parameter to
                 * {@link ContentResolver#query(Uri, String[], Bundle, CancellationSignal)}.
                 *
                 * @return A {@link Bundle} containing the accumulated query requests under {@link
                 *     #QUERY_ARG_QUERIES}.
                 */
                @NonNull
                public Bundle build() {
                    Bundle queryArgs = new Bundle();
                    queryArgs.putParcelableArrayList(QUERY_ARG_QUERIES, mRequests);
                    return queryArgs;
                }
            }
        }
    }

    /**
     * Constants, URI definitions, and query utilities for group records aggregated from People
     * Directories.
     *
     * <p><b>For client applications:</b> Clients query {@link #CONTENT_URI} using structured query
     * arguments created via {@link Query.Builder}. Each row in the resulting {@link
     * android.database.Cursor} represents a user group supplied by a specific directory, including
     * {@link #LOOKUP_KEY} and {@link #DISPLAY_NAME}, as well as directory metadata from {@link
     * Directory#DIRECTORY_AUTHORITY} and {@link Directory#PACKAGE_NAME}.
     *
     * <p>To ensure accurate and fresh data, see {@link PeopleContract#EXTRA_NOTIFICATION_URI}.
     *
     * <p><b>For People Directory applications:</b> When the system queries a People Directory
     * application for group records, cursors returned by the directory must populate these standard
     * column names, as well as {@link PeopleContract#QUERY_ARG_SELECTION_TYPE} and {@link
     * PeopleContract#QUERY_ARG_SELECTION_VALUE} indicating the exact selection criterion that
     * matched each row.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
    public static final class Groups {

        private Groups() {}

        /** The MIME type of a {@link #CONTENT_URI} subdirectory of a single group record. */
        @NonNull
        public static final String CONTENT_ITEM_TYPE = "vnd.android.cursor.item/people_group";

        /** The MIME type of {@link #CONTENT_URI} providing a directory of group records. */
        @NonNull public static final String CONTENT_TYPE = "vnd.android.cursor.dir/people_groups";

        /**
         * The content:// style URI for querying group records aggregated from People Directories.
         *
         * <p>Queries against this URI must be executed via {@link ContentResolver#query(Uri,
         * String[], Bundle, CancellationSignal)} using structured query arguments constructed with
         * {@link Query.Builder}. Traditional SQL selection strings are not supported.
         */
        @NonNull
        public static final Uri CONTENT_URI = Uri.withAppendedPath(AUTHORITY_URI, "groups");

        /**
         * The content:// style base URI for persistently referencing a group record by its lookup
         * key.
         *
         * <p>To construct a stable reference to a group identity in storages like call log
         * entries, append the group's {@link #LOOKUP_KEY} to this URI using
         * {@link Uri.Builder} or {@link Uri#withAppendedPath(Uri, String)}. For example, if a
         * group's lookup key is {@code "foo"}, then the persistent reference would be
         * {@code content://com.android.people/groups/lookup/foo}.
         *
         * <p><b>Note:</b> Direct queries against this URI on the People Provider are unsupported;
         * to resolve a group by lookup key, client applications must query {@link #CONTENT_URI}
         * using {@link Query.Builder#addLookupQuery(String, List)}.
         */
        @NonNull
        public static final Uri CONTENT_LOOKUP_URI = Uri.withAppendedPath(CONTENT_URI, "lookup");

        /**
         * Column name for the display name of the group.
         *
         * <p>Type: TEXT
         */
        public static final String DISPLAY_NAME = "display_name";

        /**
         * Column name for an opaque, stable string key that uniquely identifies this group record
         * within its originating People Directory.
         *
         * <p>Type: TEXT
         */
        public static final String LOOKUP_KEY = "lookup_key";

        /** Constants and builder utilities for constructing group query argument bundles. */
        @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
        public static final class Query {

            private Query() {}

            /**
             * Selection criterion type indicating a query matching group records explicitly by
             * their unique lookup key.
             */
            public static final String SELECTION_TYPE_LOOKUP_KEY = "selection-type-lookup-key";

            /**
             * Helper class for building structured query argument bundles to pass into {@link
             * ContentResolver#query(Uri, String[], Bundle, CancellationSignal)} when querying
             * {@link Groups#CONTENT_URI}.
             *
             * <p>Multiple sub-queries targeting different directory packages or selection criteria
             * can be combined onto a single builder instance before calling {@link #build()}.
             */
            @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
            public static final class Builder {
                private final ArrayList<Bundle> mRequests = new ArrayList<>();

                /** Constructs a new empty instance of {@link Builder}. */
                public Builder() {}

                /**
                 * Adds a sub-query searching for specific group records matching the given list of
                 * opaque lookup keys within the specified directory package.
                 *
                 * @param packageName The package name of the target directory application.
                 * @param lookupKeys A list of group lookup key strings to resolve.
                 * @return This builder instance for method chaining.
                 */
                @NonNull
                @SuppressLint("MissingGetterMatchingBuilder")
                public Builder addLookupQuery(
                        @NonNull String packageName, @NonNull List<String> lookupKeys) {
                    Bundle request = new Bundle();
                    request.putString(QUERY_ARG_PACKAGE, packageName);
                    request.putString(QUERY_ARG_SELECTION_TYPE, SELECTION_TYPE_LOOKUP_KEY);
                    request.putStringArray(
                            QUERY_ARG_SELECTION_VALUE, lookupKeys.toArray(new String[0]));
                    mRequests.add(request);
                    return this;
                }

                /**
                 * Generates the final query arguments {@link Bundle} containing all configured
                 * group sub-queries.
                 *
                 * <p>The returned bundle can be passed directly as the query arguments parameter to
                 * {@link ContentResolver#query(Uri, String[], Bundle, CancellationSignal)}.
                 *
                 * @return A {@link Bundle} containing the accumulated query requests under {@link
                 *     #QUERY_ARG_QUERIES}.
                 */
                @NonNull
                public Bundle build() {
                    Bundle queryArgs = new Bundle();
                    queryArgs.putParcelableArrayList(QUERY_ARG_QUERIES, mRequests);
                    return queryArgs;
                }
            }
        }
    }

    /**
     * Bitmask flags indicating the types of communication reached or supported by a user identity
     * in a People Directory.
     *
     * <p><b>For People Directory applications:</b> People Directory applications should evaluate
     * user capabilities and combine appropriate reachability flags via bitwise OR when populating
     * the {@link Persons#CAPABILITY} column.
     *
     * <p><b>For client applications:</b> Clients inspect these bitmask flags on returned person
     * records to determine which interaction types (such as audio calling, video calling, or
     * messaging) are supported before presenting communication actions or calling {@link
     * #createPeopleInteractionRequest}:
     *
     * <ul>
     *   <li>{@link #TEXT_REACHABILITY} indicates support for {@link
     *       Intents#PEOPLE_INTERACTION_TYPE_MESSAGE}.
     *   <li>{@link #VOICE_REACHABILITY} indicates support for {@link
     *       Intents#PEOPLE_INTERACTION_TYPE_VOICE}.
     *   <li>{@link #VIDEO_REACHABILITY} indicates support for {@link
     *       Intents#PEOPLE_INTERACTION_TYPE_VIDEO}.
     * </ul>
     */
    @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
    public static final class Capability {

        private Capability() {}

        /** Flag indicating that the person supports voice communication (such as audio calling). */
        public static final int VOICE_REACHABILITY = 1 << 0;

        /** Flag indicating that the person supports video communication (such as video calling). */
        public static final int VIDEO_REACHABILITY = 1 << 1;

        /**
         * Flag indicating that the person supports text communication (such as instant messaging).
         */
        public static final int TEXT_REACHABILITY = 1 << 2;
    }

    /**
     * Standard intent actions, extras, and interaction constants used to bridge client applications
     * with communication flows in People Directory applications.
     *
     * <p><b>For People Directory applications:</b> To support initiating interactions from system
     * UI, dialers, or contacts apps, directory applications must declare an Activity in their
     * manifest with an intent filter matching {@link #ACTION_START_PEOPLE_INTERACTION}. When
     * launched, the Activity should read {@link #EXTRA_PEOPLE_INTERACTION_TYPE} and {@link
     * #EXTRA_PEOPLE_QUERY_ARGS} to connect the user with the target person or group.
     *
     * <p><b>For client applications:</b> Clients do not send these intents directly. Instead,
     * clients call {@link #createPeopleInteractionRequest(ContentResolver, String, Bundle)} to
     * obtain a pre-configured, secure {@link PendingIntent} from the system that launches the
     * target directory's interaction Activity.
     */
    @FlaggedApi(Flags.FLAG_ENABLE_PEOPLE_CONTRACT)
    public static final class Intents {

        private Intents() {}

        /**
         * Activity Action: Initiates an interactive communication session (such as text messaging,
         * voice calling, or video calling) with a person or group within a People Directory
         * application.
         *
         * <p>Input: {@link #EXTRA_PEOPLE_INTERACTION_TYPE} specifies the requested interaction type
         * (one of the {@code PEOPLE_INTERACTION_TYPE_*} constants). {@link
         * #EXTRA_PEOPLE_QUERY_ARGS} specifies a query arguments {@link Bundle} identifying the
         * target person or group record.
         *
         * <p><b>For client applications:</b> Obtain a {@link PendingIntent} for this action by
         * calling {@link PeopleContract#createPeopleInteractionRequest(ContentResolver, String,
         * Bundle)}.
         *
         * <p><b>For People Directory applications:</b> Declare an Activity handling this action to
         * receive communication requests from clients and system components. This Activity must
         * declare {@code android:exported="true"} in its manifest to be launchable by the
         * system-minted {@link PendingIntent}.
         */
        @SdkConstant(SdkConstant.SdkConstantType.ACTIVITY_INTENT_ACTION)
        public static final String ACTION_START_PEOPLE_INTERACTION =
                "android.provider.action.START_PEOPLE_INTERACTION";

        /**
         * Intent extra key used with {@link #ACTION_START_PEOPLE_INTERACTION} specifying the type
         * of communication to start.
         *
         * <p>Type: TEXT (must be one of {@link #PEOPLE_INTERACTION_TYPE_MESSAGE}, {@link
         * #PEOPLE_INTERACTION_TYPE_VOICE}, or {@link #PEOPLE_INTERACTION_TYPE_VIDEO}).
         */
        public static final String EXTRA_PEOPLE_INTERACTION_TYPE =
                "android.provider.extra.PEOPLE_INTERACTION_TYPE";

        /**
         * Intent extra key used with {@link #ACTION_START_PEOPLE_INTERACTION} specifying the target
         * person or group for the interaction.
         *
         * <p>To identify the target person or group record, retrieve the query arguments bundle
         * using {@code intent.getBundleExtra(Intents.EXTRA_PEOPLE_QUERY_ARGS)}, then extract the
         * list of query bundles using {@code queryArgs.getParcelableArrayList(QUERY_ARG_QUERIES,
         * Bundle.class)}. Inspect each bundle for {@link PeopleContract#QUERY_ARG_SELECTION_TYPE}
         * (e.g., {@link Persons.Query#SELECTION_TYPE_LOOKUP_KEY} for an individual person or
         * {@link Persons.Query#SELECTION_TYPE_GROUP_LOOKUP_KEY} for a group) and its matching
         * string array under {@link PeopleContract#QUERY_ARG_SELECTION_VALUE}.
         *
         * <p>This bundle must contain exactly one target sub-query generated using {@link
         * Persons.Query.Builder}.
         *
         * <p>Type: Bundle (constructed using {@link Persons.Query.Builder}).
         */
        public static final String EXTRA_PEOPLE_QUERY_ARGS =
                "android.provider.extra.PEOPLE_QUERY_ARGS";

        /**
         * Internal method name used with {@link ContentResolver#call(Uri, String, String, Bundle)}
         * to mint interaction requests.
         */
        @Hide
        public static final String METHOD_CREATE_INTERACTION_INTENT = "create_interaction_intent";

        /**
         * Internal bundle key used to return generated interaction {@link PendingIntent} objects.
         */
        @Hide
        public static final String EXTRA_PEOPLE_INTERACTION_PENDING_INTENT =
                "android.provider.extra.PEOPLE_INTERACTION_PENDING_INTENT";

        /** Interaction type indicating a request to initiate a text or chat messaging session. */
        @SuppressLint("IntentName")
        public static final String PEOPLE_INTERACTION_TYPE_MESSAGE =
                "com.android.people.PEOPLE_INTERACTION_TYPE_MESSAGE";

        /** Interaction type indicating a request to initiate an audio or voice calling session. */
        @SuppressLint("IntentName")
        public static final String PEOPLE_INTERACTION_TYPE_VOICE =
                "com.android.people.PEOPLE_INTERACTION_TYPE_VOICE";

        /** Interaction type indicating a request to initiate a video calling session. */
        @SuppressLint("IntentName")
        public static final String PEOPLE_INTERACTION_TYPE_VIDEO =
                "com.android.people.PEOPLE_INTERACTION_TYPE_VIDEO";
    }
}
