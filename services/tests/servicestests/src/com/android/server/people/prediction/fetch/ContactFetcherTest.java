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

package com.android.server.people.prediction.fetch;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.people.EntityId;
import android.app.people.FeatureId;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.res.Resources;
import android.os.Bundle;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.location.Country;
import android.location.CountryDetector;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Event;
import android.provider.ContactsContract.CommonDataKinds.Nickname;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.Relation;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.RawContacts;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.android.server.people.prediction.fetch.ContactFetcher;
import com.android.server.people.prediction.utils.Normalizer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Instant;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RunWith(JUnit4.class)
public final class ContactFetcherTest {

    @Mock private Context mContext;
    @Mock private ContentProvider mMockProvider;
    @Mock private Cursor mDataCursor;
    @Mock private CountryDetector mMockCountryDetector;

    private ContactFetcher mContactFetcher;
    private RequestContext mRequestContext;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        ContentResolver wrappedResolver = ContentResolver.wrap(mMockProvider);
        when(mContext.getContentResolver()).thenReturn(wrappedResolver);
        when(mContext.getResources()).thenReturn(Resources.getSystem());
        when(mContext.getSystemServiceName(CountryDetector.class))
                .thenReturn(Context.COUNTRY_DETECTOR);
        when(mContext.getSystemService(Context.COUNTRY_DETECTOR)).thenReturn(mMockCountryDetector);
        Country country = new Country("US", Country.COUNTRY_SOURCE_NETWORK);
        when(mMockCountryDetector.detectCountry()).thenReturn(country);
        mContactFetcher = ContactFetcher.getInstance();
        mRequestContext =
                new RequestContext(mContext, mContext, Instant.now(), Collections.emptySet());
    }

    private MatrixCursor setupContactCursor() {
        String[] columns =
                new String[] {
                    Data.CONTACT_ID,
                    Data.DISPLAY_NAME,
                    Data.MIMETYPE,
                    StructuredName.GIVEN_NAME,
                    StructuredName.FAMILY_NAME,
                    Phone.NUMBER,
                    Phone.TYPE,
                    Email.ADDRESS,
                    Email.TYPE,
                    Event.START_DATE,
                    Event.TYPE,
                    Nickname.NAME,
                    StructuredPostal.FORMATTED_ADDRESS,
                    StructuredPostal.TYPE,
                    Relation.NAME,
                    Relation.TYPE,
                    Data.IS_PRIMARY,
                    Data.STARRED,
                    Data.PHOTO_THUMBNAIL_URI,
                    Data.CUSTOM_RINGTONE,
                    Data.SEND_TO_VOICEMAIL,
                    Data.PINNED
                };
        MatrixCursor cursor = new MatrixCursor(columns);

        // Contact 1: Comprehensive
        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .add(StructuredName.GIVEN_NAME, "John")
                .add(StructuredName.FAMILY_NAME, "Doe")
                .add(Data.STARRED, 1)
                .add(Data.PHOTO_THUMBNAIL_URI, "photo_uri")
                .add(Data.CUSTOM_RINGTONE, "ringtone_uri")
                .add(Data.SEND_TO_VOICEMAIL, 1)
                .add(Data.PINNED, 2L);

        // Add VIP row for Contact 1
        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, "vnd.android.cursor.item/bestie");

        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                .add(Phone.NUMBER, "6502530000")
                .add(Phone.TYPE, Phone.TYPE_MOBILE)
                .add(Data.IS_PRIMARY, 1);

        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                .add(Email.ADDRESS, "john.doe@EXAMPLE.COM")
                .add(Email.TYPE, Email.TYPE_HOME)
                .add(Data.IS_PRIMARY, 1);

        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
                .add(Event.START_DATE, "2000-01-01")
                .add(Event.TYPE, Event.TYPE_BIRTHDAY);

        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, Event.CONTENT_ITEM_TYPE)
                .add(Event.START_DATE, "2020-01-01")
                .add(Event.TYPE, Event.TYPE_ANNIVERSARY);

        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, Nickname.CONTENT_ITEM_TYPE)
                .add(Nickname.NAME, "Johnny");

        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, StructuredPostal.CONTENT_ITEM_TYPE)
                .add(StructuredPostal.FORMATTED_ADDRESS, "1600 Amphitheatre Pkwy")
                .add(StructuredPostal.TYPE, StructuredPostal.TYPE_WORK);

        cursor.newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, Relation.CONTENT_ITEM_TYPE)
                .add(Relation.NAME, "Jane Doe")
                .add(Relation.TYPE, Relation.TYPE_MOTHER);

        // Contact 2: Only Name and Phone
        cursor.newRow()
                .add(Data.CONTACT_ID, 2L)
                .add(Data.DISPLAY_NAME, "Jane Smith")
                .add(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .add(StructuredName.GIVEN_NAME, "Jane")
                .add(StructuredName.FAMILY_NAME, "Smith");
        cursor.newRow()
                .add(Data.CONTACT_ID, 2L)
                .add(Data.DISPLAY_NAME, "Jane Smith")
                .add(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                .add(Phone.NUMBER, "6502530001")
                .add(Phone.TYPE, Phone.TYPE_HOME);

        // Contact 3: Only Name and Email
        cursor.newRow()
                .add(Data.CONTACT_ID, 3L)
                .add(Data.DISPLAY_NAME, "Bob Johnson")
                .add(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .add(StructuredName.GIVEN_NAME, "Bob")
                .add(StructuredName.FAMILY_NAME, "Johnson");
        cursor.newRow()
                .add(Data.CONTACT_ID, 3L)
                .add(Data.DISPLAY_NAME, "Bob Johnson")
                .add(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                .add(Email.ADDRESS, "bob.johnson@EXAMPLE.COM")
                .add(Email.TYPE, Email.TYPE_WORK);

        return cursor;
    }

    @Test
    public void testFetchSpecific_validatesQueryParameters() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        MatrixCursor emptyCursor = new MatrixCursor(new String[] {Data.CONTACT_ID});
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(emptyCursor);

        mContactFetcher.fetchSpecific(
                mRequestContext, Set.of(EntityId.contactId(1L), EntityId.contactId(2L)));

        ArgumentCaptor<String[]> projectionCaptor = ArgumentCaptor.forClass(String[].class);
        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);

        verify(mMockProvider)
                .query(
                        eq(Data.CONTENT_URI),
                        projectionCaptor.capture(),
                        bundleCaptor.capture(),
                        any());

        Bundle bundle = bundleCaptor.getValue();
        String selection = bundle.getString(ContentResolver.QUERY_ARG_SQL_SELECTION);
        String[] selectionArgs =
                bundle.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS);
        String sortOrder = bundle.getString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER);

        assertTrue(selection.contains("display_name IS NOT NULL"));
        assertTrue(
                selection.contains(Data.CONTACT_ID + " IN (1,2)")
                        || selection.contains(Data.CONTACT_ID + " IN (2,1)"));

        assertThat(selectionArgs).isNull();

        assertEquals(Data.STARRED + " DESC, " + Data.CONTACT_ID + " DESC", sortOrder);
    }

    @Test
    public void testFetchAll_comprehensive() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        MatrixCursor dataCursor = setupContactCursor();
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(dataCursor);

        MatrixCursor rawContactsCursor =
                new MatrixCursor(
                        new String[] {
                            RawContacts.CONTACT_ID,
                            RawContacts.ACCOUNT_NAME,
                            RawContacts.ACCOUNT_TYPE
                        });
        rawContactsCursor.addRow(new Object[] {1L, "account@gmail.com", "com.google"});
        when(mMockProvider.query(eq(RawContacts.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(rawContactsCursor);

        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.now(),
                        Set.of(
                                FeatureId.FEATURE_CONTACT_PHONE_NUMBERS,
                                FeatureId.FEATURE_CONTACT_PHONE_LABELS,
                                FeatureId.FEATURE_CONTACT_EMAIL_ADDRESSES,
                                FeatureId.FEATURE_CONTACT_EMAIL_LABELS,
                                FeatureId.FEATURE_CONTACT_BIRTHDAY,
                                FeatureId.FEATURE_CONTACT_ANNIVERSARIES,
                                FeatureId.FEATURE_CONTACT_NICKNAME,
                                FeatureId.FEATURE_CONTACT_POSTAL_ADDRESSES,
                                FeatureId.FEATURE_CONTACT_POSTAL_LABELS,
                                FeatureId.FEATURE_CONTACT_RELATIONS,
                                FeatureId.FEATURE_CONTACT_RELATION_LABELS,
                                FeatureId.FEATURE_CONTACT_IS_STARRED,
                                FeatureId.FEATURE_CONTACT_AVATAR,
                                FeatureId.FEATURE_CONTACT_CUSTOM_RINGTONE,
                                FeatureId.FEATURE_CONTACT_SENT_TO_VOICEMAIL,
                                FeatureId.FEATURE_CONTACT_PINNED_POSITION,
                                FeatureId.FEATURE_CONTACT_IS_VIP,
                                FeatureId.FEATURE_CONTACT_METHOD_IS_PRIMARY,
                                FeatureId.FEATURE_CONTACT_METHOD_LABEL,
                                FeatureId.FEATURE_CONTACT_ACCOUNT_NAMES,
                                FeatureId.FEATURE_CONTACT_ACCOUNT_TYPES,
                                FeatureId.FEATURE_CONTACT_DISPLAY_NAME));

        EntityStore.Builder storeBuilder = mContactFetcher.fetchAll(requestContext);
        assertNotNull(storeBuilder);

        // Verify Contact 1
        EntityInternal contactEntity1 = storeBuilder.getEntity(EntityId.contactId(1L)).build();
        assertNotNull(contactEntity1);
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME)
                                .getStringValues())
                .containsExactly("John Doe");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_EMAIL_ADDRESSES)
                                .getStringValues())
                .containsExactly("john.doe@example.com");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_PHONE_NUMBERS)
                                .getStringValues())
                .containsExactly("+16502530000");
        assertThat(contactEntity1.getFeature(FeatureId.FEATURE_CONTACT_BIRTHDAY).getStringValues())
                .containsExactly("2000-01-01");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_ANNIVERSARIES)
                                .getStringValues())
                .containsExactly("2020-01-01");
        assertThat(contactEntity1.getFeature(FeatureId.FEATURE_CONTACT_NICKNAME).getStringValues())
                .containsExactly("Johnny");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_POSTAL_ADDRESSES)
                                .getStringValues())
                .containsExactly("1600 Amphitheatre Pkwy");
        assertThat(contactEntity1.getFeature(FeatureId.FEATURE_CONTACT_RELATIONS).getStringValues())
                .containsExactly("Jane Doe");

        // Verify labels
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_PHONE_LABELS)
                                .getLongValues())
                .containsExactly((long) Phone.TYPE_MOBILE);
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_EMAIL_LABELS)
                                .getLongValues())
                .containsExactly((long) Email.TYPE_HOME);
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_RELATION_LABELS)
                                .getLongValues())
                .containsExactly((long) Relation.TYPE_MOTHER);

        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_IS_STARRED)
                                .getBooleanValues())
                .containsExactly(true);
        assertThat(contactEntity1.getFeature(FeatureId.FEATURE_CONTACT_AVATAR).getStringValues())
                .containsExactly("photo_uri");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_CUSTOM_RINGTONE)
                                .getStringValues())
                .containsExactly("ringtone_uri");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_SENT_TO_VOICEMAIL)
                                .getBooleanValues())
                .containsExactly(true);
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_PINNED_POSITION)
                                .getDoubleValues())
                .containsExactly(2.0);
        assertThat(contactEntity1.getFeature(FeatureId.FEATURE_CONTACT_IS_VIP).getBooleanValues())
                .containsExactly(true);

        // Verify account info
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_ACCOUNT_NAMES)
                                .getStringValues())
                .containsExactly("account@gmail.com");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_ACCOUNT_TYPES)
                                .getStringValues())
                .containsExactly("com.google");

        // Verify Contact 2
        EntityInternal contactEntity2 = storeBuilder.getEntity(EntityId.contactId(2L)).build();
        assertNotNull(contactEntity2);
        assertThat(
                        contactEntity2
                                .getFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME)
                                .getStringValues())
                .containsExactly("Jane Smith");
        assertThat(
                        contactEntity2
                                .getFeature(FeatureId.FEATURE_CONTACT_PHONE_NUMBERS)
                                .getStringValues())
                .containsExactly("+16502530001");

        // Verify Contact 3
        EntityInternal contactEntity3 = storeBuilder.getEntity(EntityId.contactId(3L)).build();
        assertNotNull(contactEntity3);
        assertThat(
                        contactEntity3
                                .getFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME)
                                .getStringValues())
                .containsExactly("Bob Johnson");
        assertThat(
                        contactEntity3
                                .getFeature(FeatureId.FEATURE_CONTACT_EMAIL_ADDRESSES)
                                .getStringValues())
                .containsExactly("bob.johnson@example.com");

        // Verify separate Phone entities are created
        EntityInternal phoneEntity1 =
                storeBuilder.getEntity(EntityId.phoneNumber("+16502530000")).build();
        assertNotNull(phoneEntity1);
        assertThat(
                        phoneEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_METHOD_IS_PRIMARY)
                                .getBooleanValues())
                .containsExactly(true);
        assertThat(phoneEntity1.getFeature(FeatureId.FEATURE_CONTACT_METHOD_LABEL).getLongValues())
                .containsExactly((long) Phone.TYPE_MOBILE);

        assertNotNull(storeBuilder.getEntity(EntityId.phoneNumber("+16502530001")));

        // Verify separate Email entities are created
        EntityInternal emailEntity1 =
                storeBuilder.getEntity(EntityId.emailAddress("john.doe@example.com")).build();
        assertNotNull(emailEntity1);
        assertThat(
                        emailEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_METHOD_IS_PRIMARY)
                                .getBooleanValues())
                .containsExactly(true);
        assertThat(emailEntity1.getFeature(FeatureId.FEATURE_CONTACT_METHOD_LABEL).getLongValues())
                .containsExactly((long) Email.TYPE_HOME);

        assertNotNull(storeBuilder.getEntity(EntityId.emailAddress("bob.johnson@example.com")));
    }

    @Test
    public void testFetchAll_permissionDenied() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        EntityStore.Builder builder = mContactFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertThat(store.getEntities()).isEmpty();
    }

    @Test
    public void testFetchSpecific_successful() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        // Mock Data table query
        MatrixCursor dataCursor =
                new MatrixCursor(
                        new String[] {
                            Data.CONTACT_ID, Data.DISPLAY_NAME, Data.MIMETYPE, Data.DATA1
                        });
        dataCursor.addRow(new Object[] {1L, "John Doe", StructuredName.CONTENT_ITEM_TYPE, "John"});
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(dataCursor);

        // Mock RawContacts table query
        MatrixCursor rawContactsCursor =
                new MatrixCursor(
                        new String[] {
                            RawContacts.CONTACT_ID,
                            RawContacts.ACCOUNT_NAME,
                            RawContacts.ACCOUNT_TYPE
                        });
        rawContactsCursor.addRow(new Object[] {1L, "account@gmail.com", "com.google"});
        when(mMockProvider.query(eq(RawContacts.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(rawContactsCursor);

        EntityStore.Builder builder =
                mContactFetcher.fetchSpecific(mRequestContext, Set.of(EntityId.contactId(1L)));
        assertNotNull(builder);
        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntities();
        assertEquals(1, entities.size());
        assertEquals(EntityId.contactId(1L), entities.get(0).getCore().getId());
    }

    @Test
    public void testFetchSpecific_emptyTargetList() {
        EntityStore.Builder builder =
                mContactFetcher.fetchSpecific(mRequestContext, Collections.emptySet());
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertThat(store.getEntities()).isEmpty();
    }

    @Test
    public void testFetchAll_onlyPhoneFeatures() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.now(),
                        Set.of(
                                FeatureId.FEATURE_CONTACT_PHONE_NUMBERS,
                                FeatureId.FEATURE_CONTACT_PHONE_LABELS));

        MatrixCursor dataCursor = setupContactCursor();
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(dataCursor);

        EntityStore.Builder storeBuilder = mContactFetcher.fetchAll(requestContext);
        assertNotNull(storeBuilder);

        ArgumentCaptor<String[]> projectionCaptor = ArgumentCaptor.forClass(String[].class);

        verify(mMockProvider)
                .query(eq(Data.CONTENT_URI), projectionCaptor.capture(), any(Bundle.class), any());

        String[] projection = projectionCaptor.getValue();
        assertThat(projection)
                .asList()
                .containsExactly(Data.CONTACT_ID, Data.MIMETYPE, Phone.NUMBER, Phone.TYPE);

        // Verify Contact 1 has ONLY phone features
        EntityInternal contactEntity1 = storeBuilder.getEntity(EntityId.contactId(1L)).build();
        assertNotNull(contactEntity1);
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_PHONE_NUMBERS)
                                .getStringValues())
                .containsExactly("+16502530000");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_PHONE_LABELS)
                                .getLongValues())
                .containsExactly((long) Phone.TYPE_MOBILE);
        assertThat(contactEntity1.getFeature(FeatureId.FEATURE_CONTACT_EMAIL_ADDRESSES)).isNull();

        // Verify separate Phone entities are NOT created (since no field-level features requested)
        assertThat(storeBuilder.getEntity(EntityId.phoneNumber("+16502530000"))).isNull();

        // Verify separate Email entities are NOT created
        assertThat(storeBuilder.getEntity(EntityId.emailAddress("john.doe@example.com"))).isNull();
    }

    @Test
    public void testFetchAll_onlyEmailFeatures() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.now(),
                        Set.of(
                                FeatureId.FEATURE_CONTACT_EMAIL_ADDRESSES,
                                FeatureId.FEATURE_CONTACT_EMAIL_LABELS));

        MatrixCursor dataCursor = setupContactCursor();
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(dataCursor);

        EntityStore.Builder storeBuilder = mContactFetcher.fetchAll(requestContext);
        assertNotNull(storeBuilder);

        ArgumentCaptor<String[]> projectionCaptor = ArgumentCaptor.forClass(String[].class);

        verify(mMockProvider)
                .query(eq(Data.CONTENT_URI), projectionCaptor.capture(), any(Bundle.class), any());

        String[] projection = projectionCaptor.getValue();
        assertThat(projection)
                .asList()
                .containsExactly(Data.CONTACT_ID, Data.MIMETYPE, Email.ADDRESS, Email.TYPE);

        // Verify Contact 1 has ONLY email features
        EntityInternal contactEntity1 = storeBuilder.getEntity(EntityId.contactId(1L)).build();
        assertNotNull(contactEntity1);
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_EMAIL_ADDRESSES)
                                .getStringValues())
                .containsExactly("john.doe@example.com");
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_EMAIL_LABELS)
                                .getLongValues())
                .containsExactly((long) Email.TYPE_HOME);
        assertThat(contactEntity1.getFeature(FeatureId.FEATURE_CONTACT_PHONE_NUMBERS)).isNull();

        // Verify separate Email entities are NOT created (since no field-level features requested)
        assertThat(storeBuilder.getEntity(EntityId.emailAddress("john.doe@example.com"))).isNull();

        // Verify separate Phone entities are NOT created
        assertThat(storeBuilder.getEntity(EntityId.phoneNumber("+16502530000"))).isNull();
    }

    @Test
    public void testFetchAll_onlyDisplayName() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.now(),
                        Set.of(FeatureId.FEATURE_CONTACT_DISPLAY_NAME));

        MatrixCursor dataCursor = setupContactCursor();
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(dataCursor);

        EntityStore.Builder storeBuilder = mContactFetcher.fetchAll(requestContext);
        assertNotNull(storeBuilder);

        ArgumentCaptor<String[]> projectionCaptor = ArgumentCaptor.forClass(String[].class);

        verify(mMockProvider)
                .query(eq(Data.CONTENT_URI), projectionCaptor.capture(), any(Bundle.class), any());

        String[] projection = projectionCaptor.getValue();
        assertThat(projection)
                .asList()
                .containsExactly(Data.CONTACT_ID, Data.MIMETYPE, Data.DISPLAY_NAME);

        EntityInternal contactEntity1 = storeBuilder.getEntity(EntityId.contactId(1L)).build();
        assertNotNull(contactEntity1);
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME)
                                .getStringValues())
                .containsExactly("John Doe");

        EntityInternal contactEntity2 = storeBuilder.getEntity(EntityId.contactId(2L)).build();
        assertNotNull(contactEntity2);
        assertThat(
                        contactEntity2
                                .getFeature(FeatureId.FEATURE_CONTACT_DISPLAY_NAME)
                                .getStringValues())
                .containsExactly("Jane Smith");
    }

    @Test
    public void testFetchAll_queryThrowsException() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenThrow(new IllegalArgumentException("Test exception"));

        EntityStore.Builder builder = mContactFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertThat(store.getEntities()).isEmpty();
    }

    @Test
    public void testFetchAll_nullCursor() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(null);

        EntityStore.Builder builder = mContactFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertThat(store.getEntities()).isEmpty();
    }

    @Test
    public void testFetchAll_rawContactsQueryFails() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        // Data table succeeds
        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(mDataCursor);
        when(mDataCursor.moveToNext()).thenReturn(true, false);
        when(mDataCursor.getColumnIndex(Data.CONTACT_ID)).thenReturn(0);
        when(mDataCursor.getLong(0)).thenReturn(1L);
        when(mDataCursor.getColumnIndex(Data.DISPLAY_NAME)).thenReturn(1);
        when(mDataCursor.getString(1)).thenReturn("John Doe");
        when(mDataCursor.getColumnIndex(Data.MIMETYPE)).thenReturn(2);
        when(mDataCursor.getString(2)).thenReturn(StructuredName.CONTENT_ITEM_TYPE);
        when(mDataCursor.getColumnIndex(StructuredName.GIVEN_NAME)).thenReturn(3);
        when(mDataCursor.getString(3)).thenReturn("John");

        // RawContacts table throws exception
        when(mMockProvider.query(eq(RawContacts.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenThrow(new IllegalArgumentException("Raw contacts query failed"));

        EntityStore.Builder builder = mContactFetcher.fetchAll(mRequestContext);
        EntityStore store = builder.build();

        // Contacts from Data table should still be returned
        List<EntityInternal> entities = store.getEntities();
        assertEquals(1, entities.size());
        assertEquals(EntityId.contactId(1L), entities.get(0).getCore().getId());
    }

    @Test
    public void testFetchAll_capsAtMaxContacts() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CONTACTS))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        MatrixCursor dataCursor =
                new MatrixCursor(
                        new String[] {Data.CONTACT_ID, Data.MIMETYPE, StructuredName.GIVEN_NAME});

        // Add 2501 contacts to trigger the cap!
        for (long i = 1; i <= 2501; i++) {
            dataCursor.addRow(new Object[] {i, StructuredName.CONTENT_ITEM_TYPE, "Contact " + i});
        }

        when(mMockProvider.query(eq(Data.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(dataCursor);

        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.now(),
                        Set.of(FeatureId.FEATURE_CONTACT_FIRST_NAME));
        EntityStore.Builder builder = mContactFetcher.fetchAll(requestContext);
        EntityStore store = builder.build();

        List<EntityInternal> entities = store.getEntities();
        assertThat(entities).hasSize(2500);

        // Verify features are extracted for fetched contacts
        EntityInternal.Builder contactBuilder1 = builder.getEntity(EntityId.contactId(1L));
        assertNotNull(contactBuilder1);
        EntityInternal contactEntity1 = contactBuilder1.build();
        assertThat(
                        contactEntity1
                                .getFeature(FeatureId.FEATURE_CONTACT_FIRST_NAME)
                                .getStringValues())
                .containsExactly("Contact 1");

        Set<Long> foundIds =
                entities.stream()
                        .map(e -> e.getCore().getId().getContactId())
                        .collect(Collectors.toSet());

        List<Long> expectedIds = new ArrayList<>();
        for (long i = 1; i <= 2500; i++) {
            expectedIds.add(i);
        }
        assertThat(foundIds).containsExactlyElementsIn(expectedIds);
        assertThat(foundIds).doesNotContain(2501L);
    }
}
