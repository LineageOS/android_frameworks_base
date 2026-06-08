/**
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.people.prediction.fetch;

import static android.provider.ContactsContract.PinnedPositions.UNPINNED;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.people.Constants;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Event;
import android.provider.ContactsContract.CommonDataKinds.Nickname;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.Relation;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.RawContacts;
import android.text.TextUtils;
import android.util.Log;
import android.util.LongSparseArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.android.server.people.prediction.utils.CursorUtils;
import com.android.server.people.prediction.utils.Normalizer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Fetches contact data from ContactsProvider (CP2). */
public class ContactFetcher implements Fetcher {
    private static final String TAG = "ContactFetcher";

    private static final List<String> COMMON_PROJECTION_LIST =
            List.of(Data.CONTACT_ID, Data.MIMETYPE);

    private static final String[] RAW_CONTACTS_PROJECTION =
            new String[] {
                RawContacts.CONTACT_ID, RawContacts.ACCOUNT_NAME, RawContacts.ACCOUNT_TYPE
            };

    private static final String DATA_SORT_ORDER =
            Data.STARRED + " DESC, " + Data.CONTACT_ID + " DESC";

    private static final int MAX_CONTACTS_TO_FETCH = 2500;

    private static final String CONTACT_VIP_MIMETYPE = "vnd.android.cursor.item/bestie";

    /** Holds the parameters and state for a fetch operation. */
    private static final class FetchParams {
        @NonNull final Set<Integer> requiredFeatures;
        @NonNull final Cursor cursor;
        @NonNull final Normalizer normalizer;
        @Nullable String mimeType = null;

        FetchParams(
                @NonNull Set<Integer> requiredFeatures,
                @NonNull Cursor cursor,
                @NonNull Normalizer normalizer) {
            this.requiredFeatures = requiredFeatures;
            this.cursor = cursor;
            this.normalizer = normalizer;
        }

        void setMimeType(@Nullable String mimeType) {
            this.mimeType = mimeType;
        }
    }

    /** A consumer that extracts data from the cursor and adds it to the entity builder. */
    @FunctionalInterface
    private interface CursorConsumer {
        void extract(@NonNull FetchParams params, @NonNull EntityInternal.Builder builder);
    }

    /**
     * Represents a feature extractor that handles a set of related features, requires a set of CP2
     * columns.
     */
    private static class FeatureExtractor {
        // The list of feature keys that this extractor can handle.
        @NonNull final List<Integer> featureKeys;
        // The list of CP2 columns needed by this extractor.
        @NonNull final List<String> cp2Columns;
        // The consumer that extracts data from the cursor.
        @NonNull final CursorConsumer cursorConsumer;

        FeatureExtractor(
                @NonNull List<Integer> featureKeys,
                @NonNull List<String> cp2Columns,
                @NonNull CursorConsumer cursorConsumer) {
            this.featureKeys = featureKeys;
            this.cp2Columns = cp2Columns;
            this.cursorConsumer = cursorConsumer;
        }
    }

    /**
     * Extractors for features that populate the main Contact entity. Some extractors combine
     * multiple features (like number and label) to avoid processing the same row multiple times.
     */
    private static final List<FeatureExtractor> CONTACT_EXTRACTORS =
            List.of(
                    new FeatureExtractor(
                            List.of(
                                    Constants.CONTACT_PHONE_NUMBERS,
                                    Constants.CONTACT_PHONE_LABELS),
                            List.of(Phone.NUMBER, Phone.TYPE),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (!Phone.CONTENT_ITEM_TYPE.equals(mimeType)) {
                                    return;
                                }
                                extractAlignedPair(
                                        params,
                                        builder,
                                        Phone.NUMBER,
                                        Phone.TYPE,
                                        Constants.CONTACT_PHONE_NUMBERS,
                                        Constants.CONTACT_PHONE_LABELS,
                                        params.normalizer::normalizePhoneNumberOrUseRaw);
                            }),
                    new FeatureExtractor(
                            List.of(
                                    Constants.CONTACT_EMAIL_ADDRESSES,
                                    Constants.CONTACT_EMAIL_LABELS),
                            List.of(Email.ADDRESS, Email.TYPE),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (!Email.CONTENT_ITEM_TYPE.equals(mimeType)) {
                                    return;
                                }
                                extractAlignedPair(
                                        params,
                                        builder,
                                        Email.ADDRESS,
                                        Email.TYPE,
                                        Constants.CONTACT_EMAIL_ADDRESSES,
                                        Constants.CONTACT_EMAIL_LABELS,
                                        params.normalizer::normalizeEmailAddressOrUseRaw);
                            }),
                    new FeatureExtractor(
                            List.of(
                                    Constants.CONTACT_BIRTHDAY,
                                    Constants.CONTACT_ANNIVERSARIES,
                                    Constants.CONTACT_OTHER_DATES),
                            List.of(Event.START_DATE, Event.TYPE),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (!Event.CONTENT_ITEM_TYPE.equals(mimeType)) {
                                    return;
                                }
                                Integer type = CursorUtils.getIntOrNull(params.cursor, Event.TYPE);
                                String date =
                                        CursorUtils.getStringOrNull(
                                                params.cursor, Event.START_DATE);
                                if (type == null || date == null) {
                                    return;
                                }

                                switch (type) {
                                    case Event.TYPE_BIRTHDAY -> {
                                        if (params.requiredFeatures.contains(
                                                Constants.CONTACT_BIRTHDAY)) {
                                            builder.addOrMergeFeature(
                                                    Constants.CONTACT_BIRTHDAY,
                                                    Feature.stringFeature(date));
                                        }
                                    }
                                    case Event.TYPE_ANNIVERSARY -> {
                                        if (params.requiredFeatures.contains(
                                                Constants.CONTACT_ANNIVERSARIES)) {
                                            builder.addOrMergeFeature(
                                                    Constants.CONTACT_ANNIVERSARIES,
                                                    Feature.stringFeature(date));
                                        }
                                    }
                                    default -> {
                                        if (params.requiredFeatures.contains(
                                                Constants.CONTACT_OTHER_DATES)) {
                                            builder.addOrMergeFeature(
                                                    Constants.CONTACT_OTHER_DATES,
                                                    Feature.stringFeature(date));
                                        }
                                    }
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_FIRST_NAME),
                            List.of(StructuredName.GIVEN_NAME),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (!StructuredName.CONTENT_ITEM_TYPE.equals(mimeType)) {
                                    return;
                                }
                                String givenName =
                                        CursorUtils.getStringOrNull(
                                                params.cursor, StructuredName.GIVEN_NAME);
                                if (givenName != null && !givenName.isEmpty()) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_FIRST_NAME,
                                            Feature.stringFeature(givenName));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_LAST_NAME),
                            List.of(StructuredName.FAMILY_NAME),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (!StructuredName.CONTENT_ITEM_TYPE.equals(mimeType)) {
                                    return;
                                }
                                String familyName =
                                        CursorUtils.getStringOrNull(
                                                params.cursor, StructuredName.FAMILY_NAME);
                                if (familyName != null && !familyName.isEmpty()) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_LAST_NAME,
                                            Feature.stringFeature(familyName));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_NICKNAME),
                            List.of(Nickname.NAME),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (!Nickname.CONTENT_ITEM_TYPE.equals(mimeType)) {
                                    return;
                                }
                                String nickname =
                                        CursorUtils.getStringOrNull(params.cursor, Nickname.NAME);
                                if (nickname != null && !nickname.isEmpty()) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_NICKNAME,
                                            Feature.stringFeature(nickname));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_IS_STARRED),
                            List.of(Data.STARRED),
                            (params, builder) -> {
                                Integer starred =
                                        CursorUtils.getIntOrNull(params.cursor, Data.STARRED);
                                if (starred != null && starred != 0) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_IS_STARRED,
                                            Feature.booleanFeature(true));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_AVATAR),
                            List.of(Data.PHOTO_THUMBNAIL_URI),
                            (params, builder) -> {
                                String uri =
                                        CursorUtils.getStringOrNull(
                                                params.cursor, Data.PHOTO_THUMBNAIL_URI);
                                if (uri != null && !uri.isEmpty()) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_AVATAR, Feature.stringFeature(uri));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_CUSTOM_RINGTONE),
                            List.of(Data.CUSTOM_RINGTONE),
                            (params, builder) -> {
                                String uri =
                                        CursorUtils.getStringOrNull(
                                                params.cursor, Data.CUSTOM_RINGTONE);
                                if (uri != null && !uri.isEmpty()) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_CUSTOM_RINGTONE,
                                            Feature.stringFeature(uri));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_SENT_TO_VOICEMAIL),
                            List.of(Data.SEND_TO_VOICEMAIL),
                            (params, builder) -> {
                                Integer sendToVoicemail =
                                        CursorUtils.getIntOrNull(
                                                params.cursor, Data.SEND_TO_VOICEMAIL);
                                if (sendToVoicemail != null && sendToVoicemail != 0) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_SENT_TO_VOICEMAIL,
                                            Feature.booleanFeature(true));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_PINNED_POSITION),
                            List.of(Data.PINNED),
                            (params, builder) -> {
                                Integer pinned =
                                        CursorUtils.getIntOrNull(params.cursor, Data.PINNED);
                                if (pinned != null && pinned != UNPINNED) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_PINNED_POSITION,
                                            Feature.doubleFeature(pinned.doubleValue()));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_IS_VIP),
                            List.of(),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (CONTACT_VIP_MIMETYPE.equals(mimeType)) {
                                    builder.addOrMergeFeature(
                                            Constants.CONTACT_IS_VIP, Feature.booleanFeature(true));
                                }
                            }),
                    new FeatureExtractor(
                            List.of(
                                    Constants.CONTACT_POSTAL_ADDRESSES,
                                    Constants.CONTACT_POSTAL_LABELS),
                            List.of(StructuredPostal.FORMATTED_ADDRESS, StructuredPostal.TYPE),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (!StructuredPostal.CONTENT_ITEM_TYPE.equals(mimeType)) {
                                    return;
                                }
                                extractAlignedPair(
                                        params,
                                        builder,
                                        StructuredPostal.FORMATTED_ADDRESS,
                                        StructuredPostal.TYPE,
                                        Constants.CONTACT_POSTAL_ADDRESSES,
                                        Constants.CONTACT_POSTAL_LABELS,
                                        /* normalizer= */ null);
                            }),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_RELATIONS, Constants.CONTACT_RELATION_LABELS),
                            List.of(Relation.NAME, Relation.TYPE),
                            (params, builder) -> {
                                String mimeType = params.mimeType;
                                if (!Relation.CONTENT_ITEM_TYPE.equals(mimeType)) {
                                    return;
                                }
                                extractAlignedPair(
                                        params,
                                        builder,
                                        Relation.NAME,
                                        Relation.TYPE,
                                        Constants.CONTACT_RELATIONS,
                                        Constants.CONTACT_RELATION_LABELS,
                                        /* normalizer= */ null);
                            }));

    /* Extractors for features that populate separate Phone entities. */
    private static final List<FeatureExtractor> PHONE_EXTRACTORS =
            List.of(
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_METHOD_IS_PRIMARY),
                            List.of(Data.IS_PRIMARY),
                            (params, builder) -> extractIsPrimary(params, builder)),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_METHOD_LABEL),
                            List.of(Phone.TYPE),
                            (params, builder) ->
                                    extractLabel(
                                            params,
                                            builder,
                                            Constants.CONTACT_METHOD_LABEL,
                                            Phone.TYPE)));

    /* Extractors for features that populate separate Email entities. */
    private static final List<FeatureExtractor> EMAIL_EXTRACTORS =
            List.of(
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_METHOD_IS_PRIMARY),
                            List.of(Data.IS_PRIMARY),
                            (params, builder) -> extractIsPrimary(params, builder)),
                    new FeatureExtractor(
                            List.of(Constants.CONTACT_METHOD_LABEL),
                            List.of(Email.TYPE),
                            (params, builder) ->
                                    extractLabel(
                                            params,
                                            builder,
                                            Constants.CONTACT_METHOD_LABEL,
                                            Email.TYPE)));

    private static ContactFetcher sInstance;
    private final Context mSystemContext;

    private ContactFetcher(Context systemContext) {
        mSystemContext = systemContext;
    }

    @NonNull
    public static synchronized ContactFetcher getInstance(Context systemContext) {
        if (sInstance == null) {
            sInstance = new ContactFetcher(systemContext);
        }
        return sInstance;
    }

    @VisibleForTesting
    static synchronized void resetInstance() {
        sInstance = null;
    }

    @Override
    @NonNull
    public EntityStore.Builder fetchAll(@NonNull RequestContext requestContext) {
        return fetchContacts(requestContext, /* contactIds= */ null);
    }

    @Override
    @NonNull
    public EntityStore.Builder fetchSpecific(
            @NonNull RequestContext requestContext, @NonNull Set<EntityId> targetEntities) {
        Set<Long> contactIds = new HashSet<>();
        for (EntityId entityId : targetEntities) {
            if (entityId.getType() == EntityId.TYPE_CONTACT_ID) {
                contactIds.add(entityId.getContactId());
            }
        }

        if (contactIds.isEmpty()) {
            return new EntityStore.Builder();
        }
        return fetchContacts(requestContext, contactIds);
    }

    @NonNull
    private String[] buildProjection(@NonNull List<FeatureExtractor> extractors) {
        Set<String> projection = new HashSet<>(COMMON_PROJECTION_LIST);
        for (FeatureExtractor extractor : extractors) {
            projection.addAll(extractor.cp2Columns);
        }
        return projection.toArray(new String[0]);
    }

    /* Fetches contacts and their associated data from CP2.
     *
     * This method uses a hybrid approach to build entities:
     * - It accumulates contact-level features in a map of builders to avoid repeated merging.
     * - It builds and adds Phone and Email entities directly to the store builder in the loop,
     *   as they typically have fewer rows per contact.
     */
    private EntityStore.Builder fetchContacts(
            @NonNull RequestContext requestContext, @Nullable Set<Long> contactIds) {
        if (mSystemContext.checkCallingOrSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "READ_CONTACTS permission not granted.");
            return new EntityStore.Builder();
        }

        Set<Integer> requiredFeatures = requestContext.getRequiredFeatures();

        List<FeatureExtractor> activeContactExtractors = new ArrayList<>();
        List<FeatureExtractor> activePhoneExtractors = new ArrayList<>();
        List<FeatureExtractor> activeEmailExtractors = new ArrayList<>();
        List<FeatureExtractor> allActiveExtractors = new ArrayList<>();

        for (FeatureExtractor extractor : CONTACT_EXTRACTORS) {
            for (Integer key : extractor.featureKeys) {
                if (requiredFeatures.contains(key)) {
                    activeContactExtractors.add(extractor);
                    allActiveExtractors.add(extractor);
                    break;
                }
            }
        }

        for (FeatureExtractor extractor : PHONE_EXTRACTORS) {
            for (Integer key : extractor.featureKeys) {
                if (requiredFeatures.contains(key)) {
                    activePhoneExtractors.add(extractor);
                    allActiveExtractors.add(extractor);
                    break;
                }
            }
        }

        for (FeatureExtractor extractor : EMAIL_EXTRACTORS) {
            for (Integer key : extractor.featureKeys) {
                if (requiredFeatures.contains(key)) {
                    activeEmailExtractors.add(extractor);
                    allActiveExtractors.add(extractor);
                    break;
                }
            }
        }

        String[] projection = buildProjection(allActiveExtractors);

        String selection = Data.DISPLAY_NAME + " IS NOT NULL";

        String[] selectionArgs = null;

        if (contactIds != null) {
            selection = buildSelectionWithContactIds(selection, contactIds, Data.CONTACT_ID);
        }

        EntityStore.Builder storeBuilder = new EntityStore.Builder();
        LongSparseArray<EntityInternal.Builder> contactBuilders = new LongSparseArray<>();
        try (Cursor dataCursor =
                requestContext
                        .getCallingContext()
                        .getContentResolver()
                        .query(
                                Data.CONTENT_URI,
                                projection,
                                selection,
                                selectionArgs,
                                DATA_SORT_ORDER)) {

            if (dataCursor == null) {
                Log.e(TAG, "Failed to query ContactsProvider Data table.");
                return new EntityStore.Builder();
            }

            Normalizer normalizer = Normalizer.getInstance(mSystemContext);
            FetchParams fetchParams = new FetchParams(requiredFeatures, dataCursor, normalizer);
            EntityInternal.Builder currentBuilder = null;

            while (dataCursor.moveToNext()) {
                Long contactId = CursorUtils.getLongOrNull(dataCursor, Data.CONTACT_ID);
                if (contactId == null) continue;

                if (currentBuilder == null
                        || contactId != currentBuilder.getCore().getId().getContactId()) {
                    if (contactBuilders.size() >= MAX_CONTACTS_TO_FETCH) {
                        break;
                    }
                    currentBuilder = new EntityInternal.Builder(EntityId.contactId(contactId));
                    contactBuilders.put(contactId, currentBuilder);
                }

                String mimeType = CursorUtils.getStringOrNull(dataCursor, Data.MIMETYPE);
                fetchParams.setMimeType(mimeType);

                for (FeatureExtractor extractor : activeContactExtractors) {
                    extractor.cursorConsumer.extract(fetchParams, currentBuilder);
                }

                // Now check if we need to create Phone/Email entities.
                switch (mimeType) {
                    case Phone.CONTENT_ITEM_TYPE -> {
                        if (!activePhoneExtractors.isEmpty()) {
                            extractSeparateEntity(
                                    fetchParams,
                                    storeBuilder,
                                    Phone.NUMBER,
                                    EntityId::phoneNumber,
                                    activePhoneExtractors,
                                    fetchParams.normalizer::normalizePhoneNumberOrUseRaw);
                        }
                    }
                    case Email.CONTENT_ITEM_TYPE -> {
                        if (!activeEmailExtractors.isEmpty()) {
                            extractSeparateEntity(
                                    fetchParams,
                                    storeBuilder,
                                    Email.ADDRESS,
                                    EntityId::emailAddress,
                                    activeEmailExtractors,
                                    fetchParams.normalizer::normalizeEmailAddressOrUseRaw);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching contacts from Data table: " + e.getMessage(), e);
        }

        if (contactBuilders.size() > 0
                && (requiredFeatures.contains(Constants.CONTACT_ACCOUNT_NAMES)
                        || requiredFeatures.contains(Constants.CONTACT_ACCOUNT_TYPES))) {
            Set<Long> activeContactIds = new HashSet<>();
            for (int i = 0; i < contactBuilders.size(); i++) {
                activeContactIds.add(contactBuilders.keyAt(i));
            }
            fetchAndMergeAccountInfo(
                    requestContext, contactBuilders, activeContactIds, requiredFeatures);
        }

        for (int i = 0; i < contactBuilders.size(); i++) {
            storeBuilder.addOrMergeEntity(contactBuilders.valueAt(i).build());
        }

        return storeBuilder;
    }

    private void fetchAndMergeAccountInfo(
            @NonNull RequestContext requestContext,
            @NonNull LongSparseArray<EntityInternal.Builder> contactBuilders,
            @NonNull Set<Long> contactIds,
            @NonNull Set<Integer> requiredFeatures) {
        String rawContactsSelection =
                buildSelectionWithContactIds(null, contactIds, RawContacts.CONTACT_ID);
        try (Cursor rawContactsCursor =
                requestContext
                        .getCallingContext()
                        .getContentResolver()
                        .query(
                                RawContacts.CONTENT_URI,
                                RAW_CONTACTS_PROJECTION,
                                rawContactsSelection,
                                null,
                                null)) {

            if (rawContactsCursor == null) {
                Log.e(TAG, "Failed to query ContactsProvider RawContacts table.");
                return;
            }

            while (rawContactsCursor.moveToNext()) {
                Long contactId =
                        CursorUtils.getLongOrNull(rawContactsCursor, RawContacts.CONTACT_ID);
                if (contactId == null) continue;

                EntityInternal.Builder builder = contactBuilders.get(contactId);
                if (builder == null) continue;

                String accountName =
                        CursorUtils.getStringOrNull(rawContactsCursor, RawContacts.ACCOUNT_NAME);
                String accountType =
                        CursorUtils.getStringOrNull(rawContactsCursor, RawContacts.ACCOUNT_TYPE);

                boolean wantName = requiredFeatures.contains(Constants.CONTACT_ACCOUNT_NAMES);
                boolean wantType = requiredFeatures.contains(Constants.CONTACT_ACCOUNT_TYPES);

                boolean hasName = accountName != null && !accountName.isEmpty();
                boolean hasType = accountType != null && !accountType.isEmpty();

                // Extract name if requested and present.
                if (wantName && hasName) {
                    // If type is also requested, we only extract name if type is also present
                    // (enforcing alignment). If type is not requested, we extract name
                    // independently.
                    if (!wantType || hasType) {
                        builder.addOrMergeFeature(
                                Constants.CONTACT_ACCOUNT_NAMES,
                                Feature.stringFeature(accountName));
                    }
                }
                // Extract type if requested and present.
                if (wantType && hasType) {
                    // If name is also requested, we only extract type if name is also present
                    // (enforcing alignment). If name is not requested, we extract type
                    // independently.
                    if (!wantName || hasName) {
                        builder.addOrMergeFeature(
                                Constants.CONTACT_ACCOUNT_TYPES,
                                Feature.stringFeature(accountType));
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error fetching account info: " + e.getMessage(), e);
        }
    }

    @NonNull
    private static String buildSelectionWithContactIds(
            @Nullable String baseSelection,
            @NonNull Set<Long> contactIds,
            @NonNull String idColumnName) {
        StringBuilder selectionBuilder = new StringBuilder();
        if (baseSelection != null) {
            selectionBuilder.append("(").append(baseSelection).append(") AND ");
        }
        selectionBuilder.append(idColumnName).append(" IN (");
        // TODO: b/503390194 - Maybe apply batching here.
        selectionBuilder.append(TextUtils.join(", ", contactIds)).append(")");
        return selectionBuilder.toString();
    }

    private static void extractIsPrimary(
            @NonNull FetchParams params, @NonNull EntityInternal.Builder builder) {
        if (!params.requiredFeatures.contains(Constants.CONTACT_METHOD_IS_PRIMARY)) {
            return;
        }
        Integer isPrimary = CursorUtils.getIntOrNull(params.cursor, Data.IS_PRIMARY);
        if (isPrimary != null && isPrimary != 0) {
            builder.addOrMergeFeature(
                    Constants.CONTACT_METHOD_IS_PRIMARY, Feature.booleanFeature(true));
        }
    }

    private static void extractLabel(
            @NonNull FetchParams params,
            @NonNull EntityInternal.Builder builder,
            int featureKey,
            String typeColumn) {
        if (!params.requiredFeatures.contains(featureKey)) {
            return;
        }
        Integer type = CursorUtils.getIntOrNull(params.cursor, typeColumn);
        if (type != null) {
            builder.addOrMergeFeature(featureKey, Feature.longFeature((long) type));
        }
    }

    private static void extractAlignedPair(
            @NonNull FetchParams params,
            @NonNull EntityInternal.Builder builder,
            @NonNull String stringColumn,
            @NonNull String labelColumn,
            int stringFeatureKey,
            int labelFeatureKey,
            @Nullable Function<String, String> normalizer) {
        String stringValue = CursorUtils.getStringOrNull(params.cursor, stringColumn);
        Integer labelValue = CursorUtils.getIntOrNull(params.cursor, labelColumn);

        if (stringValue != null && normalizer != null) {
            stringValue = normalizer.apply(stringValue);
        }

        boolean hasString = stringValue != null && !stringValue.isEmpty();
        boolean hasLabel = labelValue != null;

        boolean wantString = params.requiredFeatures.contains(stringFeatureKey);
        boolean wantLabel = params.requiredFeatures.contains(labelFeatureKey);

        // Extract string field if requested and present.
        if (wantString && hasString) {
            // If label is also requested, we only extract string if label is also present
            // (enforcing alignment). If label is not requested, we extract string independently.
            if (!wantLabel || hasLabel) {
                builder.addOrMergeFeature(stringFeatureKey, Feature.stringFeature(stringValue));
            }
        }
        // Extract label field if requested and present.
        if (wantLabel && hasLabel) {
            // If string is also requested, we only extract label if string is also present
            // (enforcing alignment). If string is not requested, we extract label independently.
            if (!wantString || hasString) {
                builder.addOrMergeFeature(labelFeatureKey, Feature.longFeature((long) labelValue));
            }
        }
    }

    private static void extractSeparateEntity(
            @NonNull FetchParams params,
            @NonNull EntityStore.Builder storeBuilder,
            @NonNull String stringColumn,
            @NonNull Function<String, EntityId> idFactory,
            @NonNull List<FeatureExtractor> activeExtractors,
            @Nullable Function<String, String> normalizer) {

        String value = CursorUtils.getStringOrNull(params.cursor, stringColumn);
        if (value != null && !value.isEmpty()) {
            if (normalizer != null) {
                value = normalizer.apply(value);
            }
            EntityId entityId = idFactory.apply(value);
            EntityInternal.Builder builder = new EntityInternal.Builder(entityId);
            for (FeatureExtractor extractor : activeExtractors) {
                extractor.cursorConsumer.extract(params, builder);
            }
            storeBuilder.addOrMergeEntity(builder.build());
        }
    }
}
