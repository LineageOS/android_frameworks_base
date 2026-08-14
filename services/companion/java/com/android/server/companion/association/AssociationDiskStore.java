/*
 * Copyright (C) 2021 The Android Open Source Project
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

package com.android.server.companion.association;

import static com.android.internal.util.XmlUtils.readBooleanAttribute;
import static com.android.internal.util.XmlUtils.readByteArrayAttribute;
import static com.android.internal.util.XmlUtils.readIntAttribute;
import static com.android.internal.util.XmlUtils.readLongAttribute;
import static com.android.internal.util.XmlUtils.readStringAttribute;
import static com.android.internal.util.XmlUtils.writeBooleanAttribute;
import static com.android.internal.util.XmlUtils.writeByteArrayAttribute;
import static com.android.internal.util.XmlUtils.writeIntAttribute;
import static com.android.internal.util.XmlUtils.writeLongAttribute;
import static com.android.internal.util.XmlUtils.writeStringAttribute;
import static com.android.server.companion.utils.AssociationUtils.getFirstAssociationIdForUser;
import static com.android.server.companion.utils.DataStoreUtils.createStorageFileForUser;
import static com.android.server.companion.utils.DataStoreUtils.fileToByteArray;
import static com.android.server.companion.utils.DataStoreUtils.isEndOfTag;
import static com.android.server.companion.utils.DataStoreUtils.isStartOfTag;
import static com.android.server.companion.utils.DataStoreUtils.writeToFileSafely;
import static com.android.server.companion.utils.Utils.generateRandom128BitKey;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.companion.AssociationInfo;
import android.companion.DeviceId;
import android.graphics.drawable.Icon;
import android.net.MacAddress;
import android.os.Environment;
import android.os.PersistableBundle;
import android.text.TextUtils;
import android.util.AtomicFile;
import android.util.Slog;
import android.util.Xml;

import com.android.internal.util.CollectionUtils;
import com.android.internal.util.XmlUtils;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;
import org.xmlpull.v1.XmlSerializer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * IMPORTANT: This class should NOT be directly used except {@link AssociationStore}
 *
 * The class responsible for persisting Association records and other related information (such as
 * previously used IDs) to a disk, and reading the data back from the disk.
 *
 * <p>
 * Before Android T the data was stored in "companion_device_manager_associations.xml" file in
 * {@link Environment#getUserSystemDirectory(int) /data/system/user/}.
 *
 * See {@link #getBaseLegacyStorageFileForUser(int) getBaseLegacyStorageFileForUser()}.
 *
 * <p>
 * Before Android T the data was stored using the v0 schema. See:
 * <ul>
 * <li>{@link #readAssociationsV0(TypedXmlPullParser, int) readAssociationsV0()}.
 * <li>{@link #readAssociationV0(TypedXmlPullParser, int, int) readAssociationV0()}.
 * </ul>
 *
 * The following snippet is a sample of a file that is using v0 schema.
 * <pre>{@code
 * <associations>
 *   <association
 *     package="com.sample.companion.app"
 *     device="AA:BB:CC:DD:EE:00"
 *     time_approved="1634389553216" />
 *   <association
 *     package="com.another.sample.companion.app"
 *     device="AA:BB:CC:DD:EE:01"
 *     profile="android.app.role.COMPANION_DEVICE_WATCH"
 *     notify_device_nearby="false"
 *     time_approved="1634389752662" />
 * </associations>
 * }</pre>
 *
 * <p>
 * Since Android T the data is stored to "companion_device_manager.xml" file in
 * {@link Environment#getDataSystemDeDirectory(int) /data/system_de/}.
 *
 * <p>
 * Since Android T the data is stored using the v1 schema.
 *
 * In the v1 schema, a list of the previously used IDs is stored along with the association
 * records.
 *
 * V1 schema adds a new optional "display_name" attribute, and makes the "mac_address" attribute
 * optional.
 * <ul>
 * <li> {@link #CURRENT_PERSISTENCE_VERSION}
 * <li> {@link #readAssociationsV1(TypedXmlPullParser, int) readAssociationsV1()}
 * <li> {@link #readAssociationV1(TypedXmlPullParser, int) readAssociationV1()}
 * </ul>
 *
 * The following snippet is a sample of a file that is using v1 schema.
 * <pre>{@code
 * <state persistence-version="1">
 *     <associations max-id="3">
 *         <association
 *             id="1"
 *             package="com.sample.companion.app"
 *             mac_address="AA:BB:CC:DD:EE:00"
 *             self_managed="false"
 *             notify_device_nearby="false"
 *             revoked="false"
 *             last_time_connected="1634641160229"
 *             time_approved="1634389553216"
 *             system_data_sync_flags="0"
 *             transport_flags="0">
 *             <device_id
 *                 custom_device_id="1234"/>
 *             <packages_to_notify
 *                 package_to_notify="com.sample.anotherCompanion.app"/>
 *         </association>
 *         <association
 *             id="3"
 *             profile="android.app.role.COMPANION_DEVICE_WATCH"
 *             package="com.sample.companion.another.app"
 *             display_name="John's Watch"
 *             self_managed="true"
 *             notify_device_nearby="false"
 *             revoked="false"
 *             last_time_connected="1634641160229"
 *             time_approved="1634641160229"
 *             system_data_sync_flags="1"
 *             transport_flags="0">
 *             <device_id
 *                 custom_device_id="1234"/>
 *             <packages_to_notify
 *                 package_to_notify="com.example.app1|com.example.app2"/>
 *             <metadata>
 *                 <pbundle_as_map name="feature1">
 *                     <int name="version">1</string>
 *                     <string name="data">test</string>
 *                 </pbundle_as_map>
 *             </metadata>
 *         </association>
 *     </associations>
 * </state>
 * }</pre>
 */
@SuppressLint("LongLogTag")
public final class AssociationDiskStore {
    private static final String TAG = "CDM_AssociationDiskStore";

    private static final String DELIMITER = "|";
    private static final String REGEX = "\\|";

    private static final int CURRENT_PERSISTENCE_VERSION = 1;

    private static final String FILE_NAME_LEGACY = "companion_device_manager_associations.xml";
    private static final String FILE_NAME = "companion_device_manager.xml";
    private static final String FILE_NAME_LAST_REMOVED_ASSOCIATION = "last_removed_association.txt";

    private static final String XML_TAG_STATE = "state";
    private static final String XML_TAG_ASSOCIATIONS = "associations";
    private static final String XML_TAG_ASSOCIATION = "association";
    private static final String XML_TAG_DEVICE_ID = "device_id";
    private static final String XML_TAG_PACKAGES_TO_NOTIFY = "packages_to_notify";
    private static final String XML_TAG_METADATA = "metadata";

    private static final String XML_ATTR_PERSISTENCE_VERSION = "persistence-version";
    private static final String XML_ATTR_MAX_ID = "max-id";
    private static final String XML_ATTR_ID = "id";
    private static final String XML_ATTR_PACKAGE = "package";
    private static final String XML_ATTR_MAC_ADDRESS = "mac_address";
    private static final String XML_ATTR_DISPLAY_NAME = "display_name";
    private static final String XML_ATTR_PROFILE = "profile";
    private static final String XML_ATTR_SELF_MANAGED = "self_managed";
    private static final String XML_ATTR_NOTIFY_DEVICE_NEARBY = "notify_device_nearby";
    private static final String XML_ATTR_REVOKED = "revoked";
    private static final String XML_ATTR_PENDING = "pending";
    private static final String XML_ATTR_TRUSTED = "device_trusted";
    private static final String XML_ATTR_TIME_APPROVED = "time_approved";
    private static final String XML_ATTR_LAST_TIME_CONNECTED = "last_time_connected";
    private static final String XML_ATTR_SYSTEM_DATA_SYNC_FLAGS = "system_data_sync_flags";
    private static final String XML_ATTR_TRANSPORT_FLAGS = "transport_flags";
    private static final String XML_ATTR_DEVICE_ICON = "device_icon";
    private static final String XML_ATTR_CUSTOM_DEVICE_ID = "custom_device_id";
    private static final String XML_ATTR_MAC_ADDRESS_DEVICE_ID = "mac_address_device_id";
    private static final String XML_ATTR_KEY_DEVICE_ID = "key_device_id";
    private static final String XML_ATTR_ASSOCIATION_TOKEN = "association_token";
    private static final String XML_ATTR_PACKAGE_TO_NOTIFY = "package_to_notify";
    private static final String XML_ATTR_METADATA = "metadata";
    private static final String XML_ATTR_TIME_METADATA_SENT = "time_metadata_sent";
    private static final String XML_ATTR_EXTRA_PERMISSIONS = "extra_permissions";
    private static final String XML_ATTR_AI_AGENT_SUPPORTED = "support_ai_agent";
    private static final String XML_ATTR_TRUST_TYPES = "trust_types";
    private static final String XML_ATTR_REQUESTED_TRUST_TYPES = "requested_trust_types";
    private static final String XML_ATTR_PACKAGE_CERTIFICATE_DIGEST = "package_certificate_digest";

    private static final String LEGACY_XML_ATTR_DEVICE = "device";

    private final @NonNull ConcurrentMap<Integer, AtomicFile> mUserIdToStorageFile =
            new ConcurrentHashMap<>();

    /**
     * Read all associations for given users
     */
    public Map<Integer, Associations> readAssociationsByUsers(@NonNull List<Integer> userIds) {
        Map<Integer, Associations> userToAssociationsMap = new HashMap<>();
        for (int userId : userIds) {
            userToAssociationsMap.put(userId, readAssociationsByUser(userId));
        }
        return userToAssociationsMap;
    }

    /**
     * Reads previously persisted data for the given user "into" the provided containers.
     *
     * Note that {@link AssociationInfo#getAssociatedDevice()} will always be {@code null} after
     * retrieval from this datastore because it is not persisted (by design). This means that
     * persisted data is not guaranteed to be identical to the initial data that was stored at the
     * time of association.
     */
    @NonNull
    private Associations readAssociationsByUser(@UserIdInt int userId) {
        Slog.i(TAG, "Reading associations for user " + userId + " from disk.");
        final AtomicFile file = getStorageFileForUser(userId);
        Associations associations;

        // getStorageFileForUser() ALWAYS returns the SAME OBJECT, which allows us to synchronize
        // accesses to the file on the file system using this AtomicFile object.
        synchronized (file) {
            File legacyBaseFile = null;
            final AtomicFile readFrom;
            final String rootTag;
            if (!file.getBaseFile().exists()) {
                legacyBaseFile = getBaseLegacyStorageFileForUser(userId);
                if (!legacyBaseFile.exists()) {
                    return new Associations();
                }

                readFrom = new AtomicFile(legacyBaseFile);
                rootTag = XML_TAG_ASSOCIATIONS;
            } else {
                readFrom = file;
                rootTag = XML_TAG_STATE;
            }

            associations = readAssociationsFromFile(userId, readFrom, rootTag);

            if (legacyBaseFile != null || associations.getVersion() < CURRENT_PERSISTENCE_VERSION) {
                // The data is either in the legacy file or in the legacy format, or both.
                // Save the data to right file in using the current format.
                writeAssociationsToFile(file, associations);

                if (legacyBaseFile != null) {
                    // We saved the data to the right file, can delete the old file now.
                    legacyBaseFile.delete();
                }
            }
        }
        return associations;
    }

    /**
     * Write associations to disk for the user.
     */
    public void writeAssociationsForUser(@UserIdInt int userId,
            @NonNull Associations associations) {
        Slog.i(TAG, "Writing associations for user " + userId + " to disk");

        final AtomicFile file = getStorageFileForUser(userId);
        // getStorageFileForUser() ALWAYS returns the SAME OBJECT, which allows us to synchronize
        // accesses to the file on the file system using this AtomicFile object.
        synchronized (file) {
            writeAssociationsToFile(file, associations);
        }
    }

    /**
     * Read the last removed association from disk.
     */
    public String readLastRemovedAssociation(@UserIdInt int userId) {
        final AtomicFile file = createStorageFileForUser(
                userId, FILE_NAME_LAST_REMOVED_ASSOCIATION, true);
        StringBuilder sb = new StringBuilder();
        int c;
        try (FileInputStream fis = file.openRead()) {
            while ((c = fis.read()) != -1) {
                sb.append((char) c);
            }
            fis.close();
            return sb.toString();
        } catch (FileNotFoundException e) {
            Slog.e(TAG, "File " + file + " for user=" + userId + " doesn't exist.");
            return null;
        } catch (IOException e) {
            Slog.e(TAG, "Can't read file " + file + " for user=" + userId);
            return null;
        }
    }

    /**
     * Write the last removed association to disk.
     */
    public void writeLastRemovedAssociation(AssociationInfo association, String reason) {
        Slog.i(TAG, "Writing last removed association=" + association.getId() + " to disk...");

        // Remove indirect identifier i.e. Mac Address
        AssociationInfo.Builder builder = new AssociationInfo.Builder(association)
                .setDeviceMacAddress(null);
        // Set a placeholder display name if it's null because Mac Address and display name can't be
        // both null.
        if (association.getDisplayName() == null) {
            builder.setDisplayName("");
        }
        AssociationInfo redactedAssociation = builder.build();

        final AtomicFile file = createStorageFileForUser(
                redactedAssociation.getUserId(), FILE_NAME_LAST_REMOVED_ASSOCIATION, true);
        writeToFileSafely(file, out -> {
            out.write(String.valueOf(System.currentTimeMillis()).getBytes());
            out.write(' ');
            out.write(reason.getBytes());
            out.write(' ');
            out.write(redactedAssociation.toString().getBytes());
        });
    }

    @NonNull
    private static Associations readAssociationsFromFile(@UserIdInt int userId,
            @NonNull AtomicFile file, @NonNull String rootTag) {
        try (FileInputStream in = file.openRead()) {
            return readAssociationsFromInputStream(userId, in, rootTag);
        } catch (XmlPullParserException | IOException e) {
            Slog.e(TAG, "Error while reading associations file", e);
            return new Associations();
        }
    }

    @NonNull
    public static Associations readAssociationsFromInputStream(@UserIdInt int userId,
            @NonNull InputStream in, @NonNull String rootTag)
            throws XmlPullParserException, IOException {
        final TypedXmlPullParser parser = Xml.resolvePullParser(in);
        XmlUtils.beginDocument(parser, rootTag);

        final int version = readIntAttribute(parser, XML_ATTR_PERSISTENCE_VERSION, 0);
        Associations associations = new Associations();

        switch (version) {
            case 0:
                associations = readAssociationsV0(parser, userId);
                break;
            case 1:
                while (true) {
                    parser.nextTag();
                    if (isEndOfTag(parser, rootTag)) {
                        break;
                    }
                    if (isStartOfTag(parser, XML_TAG_ASSOCIATIONS)) {
                        associations = readAssociationsV1(parser, userId);
                    } else {
                        Slog.e(TAG, "Unexpected tag " + parser.getName()
                                + " inside <" + rootTag + "> for user " + userId);
                        XmlUtils.skipCurrentTag(parser);
                    }
                }
                break;
        }
        return associations;
    }

    private void writeAssociationsToFile(@NonNull AtomicFile file,
            @NonNull Associations associations) {
        // Writing to file could fail, for example, if the user has been recently removed and so was
        // their DE (/data/system_de/<user-id>/) directory.
        writeToFileSafely(file, out -> {
            final TypedXmlSerializer serializer = Xml.resolveSerializer(out);
            serializer.setFeature("http://xmlpull.org/v1/doc/features.html#indent-output", true);
            serializer.startDocument("UTF-8", true);
            serializer.startTag(null, XML_TAG_STATE);
            writeIntAttribute(serializer,
                    XML_ATTR_PERSISTENCE_VERSION, CURRENT_PERSISTENCE_VERSION);
            writeAssociations(serializer, associations);
            serializer.endTag(null, XML_TAG_STATE);
            serializer.endDocument();
        });
    }

    /**
     * Creates and caches {@link AtomicFile} object that represents the back-up file for the given
     * user.
     *
     * IMPORTANT: the method will ALWAYS return the same {@link AtomicFile} object, which makes it
     * possible to synchronize reads and writes to the file using the returned object.
     */
    @NonNull
    private AtomicFile getStorageFileForUser(@UserIdInt int userId) {
        return mUserIdToStorageFile.computeIfAbsent(userId,
                u -> createStorageFileForUser(userId, FILE_NAME, true));
    }

    /**
     * Get associations backup payload from disk
     */
    public byte[] getBackupPayload(@UserIdInt int userId) {
        Slog.i(TAG, "Fetching stored state data for user " + userId + " from disk");
        final AtomicFile file = getStorageFileForUser(userId);

        synchronized (file) {
            return fileToByteArray(file);
        }
    }

    /**
     * Convert payload to a set of associations
     */
    public static Associations readAssociationsFromPayload(byte[] payload, @UserIdInt int userId) {
        try (ByteArrayInputStream in = new ByteArrayInputStream(payload)) {
            return readAssociationsFromInputStream(userId, in, XML_TAG_STATE);
        } catch (XmlPullParserException | IOException e) {
            Slog.e(TAG, "Error while reading associations file", e);
            return new Associations();
        }
    }

    private static @NonNull File getBaseLegacyStorageFileForUser(@UserIdInt int userId) {
        return new File(Environment.getUserSystemDirectory(userId), FILE_NAME_LEGACY);
    }

    private static Associations readAssociationsV0(@NonNull TypedXmlPullParser parser,
            @UserIdInt int userId)
            throws XmlPullParserException, IOException {
        requireStartOfTag(parser, XML_TAG_ASSOCIATIONS);

        // Before Android T Associations didn't have IDs, so when we are upgrading from S (reading
        // from V0) we need to generate and assign IDs to the existing Associations.
        // It's safe to do it here, because CDM cannot create new Associations before it reads
        // existing ones from the backup files. And the fact that we are reading from a V0 file,
        // means that CDM hasn't assigned any IDs yet, so we can just start from the first available
        // id for each user (eg. 1 for user 0; 100 001 - for user 1; 200 001 - for user 2; etc).
        int associationId = getFirstAssociationIdForUser(userId);
        Associations associations = new Associations();
        associations.setVersion(0);

        while (true) {
            parser.nextTag();
            if (isEndOfTag(parser, XML_TAG_ASSOCIATIONS)) break;
            if (!isStartOfTag(parser, XML_TAG_ASSOCIATION)) continue;

            associations.addAssociation(readAssociationV0(parser, userId, associationId++));
        }

        associations.setMaxId(associationId - 1);

        return associations;
    }

    private static AssociationInfo readAssociationV0(@NonNull TypedXmlPullParser parser,
            @UserIdInt int userId, int associationId)
            throws XmlPullParserException {
        requireStartOfTag(parser, XML_TAG_ASSOCIATION);

        final String appPackage = readStringAttribute(parser, XML_ATTR_PACKAGE);
        final String deviceAddress = readStringAttribute(parser, LEGACY_XML_ATTR_DEVICE);
        final String profile = readStringAttribute(parser, XML_ATTR_PROFILE);
        final boolean notify = readBooleanAttribute(parser, XML_ATTR_NOTIFY_DEVICE_NEARBY);
        final long timeApproved = readLongAttribute(parser, XML_ATTR_TIME_APPROVED, 0L);

        return new AssociationInfo.Builder(associationId, userId, appPackage)
                .setDeviceMacAddress(MacAddress.fromString(deviceAddress))
                .setDeviceProfile(profile)
                .setNotifyOnDeviceNearby(notify)
                .setTimeApproved(timeApproved)
                .setSystemDataSyncFlags(0)
                .build();
    }

    private static Associations readAssociationsV1(@NonNull TypedXmlPullParser parser,
            @UserIdInt int userId)
            throws XmlPullParserException, IOException {
        requireStartOfTag(parser, XML_TAG_ASSOCIATIONS);

        // For old builds that don't have max-id attr,
        // default maxId to 0 and get the maxId out of all association ids.
        int maxId = readIntAttribute(parser, XML_ATTR_MAX_ID, 0);
        Associations associations = new Associations();
        associations.setVersion(1);

        while (true) {
            parser.nextTag();
            if (isEndOfTag(parser, XML_TAG_ASSOCIATIONS)) {
                break;
            }
            if (isStartOfTag(parser, XML_TAG_ASSOCIATION)) {
                AssociationInfo association = readAssociationV1(parser, userId);
                associations.addAssociation(association);
                maxId = Math.max(maxId, association.getId());
            } else {
                Slog.e(TAG, "Unexpected tag " + parser.getName()
                        + " inside <" + XML_TAG_ASSOCIATIONS + "> for user " + userId);
                XmlUtils.skipCurrentTag(parser);
            }
        }

        associations.setMaxId(maxId);

        return associations;
    }

    private static AssociationInfo readAssociationV1(@NonNull TypedXmlPullParser parser,
            @UserIdInt int userId)
            throws XmlPullParserException, IOException {
        requireStartOfTag(parser, XML_TAG_ASSOCIATION);

        final int associationId = readIntAttribute(parser, XML_ATTR_ID);
        final String profile = readStringAttribute(parser, XML_ATTR_PROFILE);
        final String appPackage = readStringAttribute(parser, XML_ATTR_PACKAGE);
        final MacAddress macAddress = stringToMacAddress(
                readStringAttribute(parser, XML_ATTR_MAC_ADDRESS));
        final String displayName = readStringAttribute(parser, XML_ATTR_DISPLAY_NAME);
        final boolean selfManaged = readBooleanAttribute(parser, XML_ATTR_SELF_MANAGED);
        final boolean notify = readBooleanAttribute(parser, XML_ATTR_NOTIFY_DEVICE_NEARBY);
        final boolean revoked = readBooleanAttribute(parser, XML_ATTR_REVOKED, false);
        final boolean pending = readBooleanAttribute(parser, XML_ATTR_PENDING, false);
        final boolean trusted = readBooleanAttribute(parser, XML_ATTR_TRUSTED, false);
        final long timeApproved = readLongAttribute(parser, XML_ATTR_TIME_APPROVED, 0L);
        final long lastTimeConnected = readLongAttribute(
                parser, XML_ATTR_LAST_TIME_CONNECTED, Long.MAX_VALUE);
        final int systemDataSyncFlags = readIntAttribute(parser,
                XML_ATTR_SYSTEM_DATA_SYNC_FLAGS, 0);
        final int transportFlags = readIntAttribute(parser,
                XML_ATTR_TRANSPORT_FLAGS, 0);
        final Icon deviceIcon = byteArrayToIcon(
                readByteArrayAttribute(parser, XML_ATTR_DEVICE_ICON));
        final String permissionsString = readStringAttribute(parser, XML_ATTR_EXTRA_PERMISSIONS);
        final Set<String> extraPermissions = deserializeExtraPermissions(permissionsString);
        final long timeMetadataSent = readLongAttribute(parser, XML_ATTR_TIME_METADATA_SENT, 0L);
        final boolean isRemoteAiAgentSupported = readBooleanAttribute(parser,
                XML_ATTR_AI_AGENT_SUPPORTED, false);
        final String trustTypesString = readStringAttribute(parser, XML_ATTR_TRUST_TYPES);
        final int[] trustTypes = deserializeIntArray(trustTypesString);
        final String requestedTrustTypesString = readStringAttribute(
                parser, XML_ATTR_REQUESTED_TRUST_TYPES);
        final int[] requestedTrustTypes = deserializeIntArray(requestedTrustTypesString);
        final String certDigest = readStringAttribute(parser, XML_ATTR_PACKAGE_CERTIFICATE_DIGEST);
        final String associationTokenStr = readStringAttribute(parser, XML_ATTR_ASSOCIATION_TOKEN);
        UUID associationToken;
        if (TextUtils.isEmpty(associationTokenStr)) {
            associationToken = UUID.randomUUID();
        } else {
            try {
                associationToken = UUID.fromString(associationTokenStr);
            } catch (IllegalArgumentException e) {
                Slog.e(TAG, "Failed to parse association_token: " + associationTokenStr, e);
                associationToken = UUID.randomUUID();
            }
        }

        // Read nested tags
        DeviceId deviceId = null;
        List<String> packagesToNotify = null;
        PersistableBundle metadata = new PersistableBundle();
        while (true) {
            parser.nextTag();
            if (isEndOfTag(parser, XML_TAG_ASSOCIATION)) {
                break;
            }
            if (isStartOfTag(parser, XML_TAG_DEVICE_ID)) {
                deviceId = readDeviceId(parser);
            } else if (isStartOfTag(parser, XML_TAG_PACKAGES_TO_NOTIFY)) {
                packagesToNotify = readPackagesToNotify(parser);
            } else if (isStartOfTag(parser, XML_TAG_METADATA)) {
                metadata = readMetadata(parser);
            } else {
                Slog.e(TAG, "Unexpected tag " + parser.getName()
                        + " inside <" + XML_TAG_ASSOCIATION + "> for user " + userId);
                XmlUtils.skipCurrentTag(parser);
            }
        }

        return new AssociationInfo.Builder(associationId, userId, appPackage)
                .setDeviceMacAddress(macAddress)
                .setDisplayName(displayName)
                .setDeviceProfile(profile)
                .setSelfManaged(selfManaged)
                .setNotifyOnDeviceNearby(notify)
                .setRevoked(revoked)
                .setPending(pending)
                .setTrusted(trusted)
                .setTimeApproved(timeApproved)
                .setLastTimeConnected(lastTimeConnected)
                .setSystemDataSyncFlags(systemDataSyncFlags)
                .setTransportFlags(transportFlags)
                .setDeviceIcon(deviceIcon)
                .setDeviceId(deviceId)
                .setAssociationToken(associationToken)
                .setPackagesToNotify(packagesToNotify)
                .setMetadata(metadata)
                .setTimeMetadataSent(timeMetadataSent)
                .setExtraPermissions(extraPermissions)
                .setRemoteAiAgentSupported(isRemoteAiAgentSupported)
                .setTrustTypes(trustTypes)
                .setRequestedTrustTypes(requestedTrustTypes)
                .setPackageCertificateDigest(certDigest)
                .build();
    }

    private static List<String> readPackagesToNotify(@NonNull TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        String packageNames = readStringAttribute(parser, XML_ATTR_PACKAGE_TO_NOTIFY);

        // Manually move to the END tag of XML_TAG_PACKAGES_TO_NOTIFY.
        parser.nextTag();

        return deserializePackagesToNotify(packageNames);
    }

    private static DeviceId readDeviceId(@NonNull TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        final String customDeviceId = readStringAttribute(
                parser, XML_ATTR_CUSTOM_DEVICE_ID);
        final MacAddress macAddress = stringToMacAddress(
                readStringAttribute(parser, XML_ATTR_MAC_ADDRESS_DEVICE_ID));
        if (customDeviceId == null && macAddress == null) {
            return null;
        }
        byte[] key = readByteArrayAttribute(parser, XML_ATTR_KEY_DEVICE_ID);
        if (key == null) {
            key = generateRandom128BitKey();
        }

        // Manually move to the END tag of XML_TAG_DEVICE_ID.
        parser.nextTag();

        return new DeviceId.Builder()
                .setCustomId(customDeviceId)
                .setMacAddress(macAddress)
                .setKey(key)
                .build();
    }

    private static PersistableBundle readMetadata(@NonNull TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        try {
            return PersistableBundle.restoreFromXml(parser);
        } catch (XmlPullParserException e) {
            Slog.w(TAG, "Error while reading metadata of association", e);
        }
        return new PersistableBundle();
    }

    private static void writeAssociations(@NonNull XmlSerializer parent,
            @NonNull Associations associations)
            throws IOException {
        final XmlSerializer serializer = parent.startTag(null, XML_TAG_ASSOCIATIONS);
        writeIntAttribute(serializer, XML_ATTR_MAX_ID, associations.getMaxId());
        for (AssociationInfo association : associations.getAssociations()) {
            writeAssociation(serializer, association);
        }
        serializer.endTag(null, XML_TAG_ASSOCIATIONS);
    }

    private static void writeAssociation(@NonNull XmlSerializer parent, @NonNull AssociationInfo a)
            throws IOException {
        final XmlSerializer serializer = parent.startTag(null, XML_TAG_ASSOCIATION);

        writeIntAttribute(serializer, XML_ATTR_ID, a.getId());
        writeStringAttribute(serializer, XML_ATTR_PROFILE, a.getDeviceProfile());
        writeStringAttribute(serializer, XML_ATTR_PACKAGE, a.getPackageName());
        writeStringAttribute(serializer, XML_ATTR_MAC_ADDRESS, a.getDeviceMacAddressAsString());
        writeStringAttribute(serializer, XML_ATTR_DISPLAY_NAME, a.getDisplayName());
        writeBooleanAttribute(serializer, XML_ATTR_SELF_MANAGED, a.isSelfManaged());
        writeBooleanAttribute(
                serializer, XML_ATTR_NOTIFY_DEVICE_NEARBY, a.isNotifyOnDeviceNearby());
        writeBooleanAttribute(serializer, XML_ATTR_REVOKED, a.isRevoked());
        writeBooleanAttribute(serializer, XML_ATTR_PENDING, a.isPending());
        writeBooleanAttribute(serializer, XML_ATTR_TRUSTED, a.isTrusted());
        writeLongAttribute(serializer, XML_ATTR_TIME_APPROVED, a.getTimeApprovedMs());
        writeLongAttribute(
                serializer, XML_ATTR_LAST_TIME_CONNECTED, a.getLastTimeConnectedMs());
        writeIntAttribute(serializer, XML_ATTR_SYSTEM_DATA_SYNC_FLAGS, a.getSystemDataSyncFlags());
        writeIntAttribute(serializer, XML_ATTR_TRANSPORT_FLAGS, a.getTransportFlags());
        writeByteArrayAttribute(
                serializer, XML_ATTR_DEVICE_ICON, iconToByteArray(a.getDeviceIcon()));
        writeLongAttribute(serializer, XML_ATTR_TIME_METADATA_SENT, a.getMetadataSentTimestamp());
        Set<String> extraPermissions = a.getExtraPermissions();
        if (!CollectionUtils.isEmpty(extraPermissions)) {
            writeStringAttribute(serializer, XML_ATTR_EXTRA_PERMISSIONS,
                    String.join(DELIMITER, extraPermissions));
        }
        writeBooleanAttribute(serializer, XML_ATTR_AI_AGENT_SUPPORTED,
                a.isRemoteAiAgentSupported());
        if (a.getAssociationToken() != null) {
            writeStringAttribute(serializer, XML_ATTR_ASSOCIATION_TOKEN, a.getAssociationToken().toString());
        }
        writeStringAttribute(serializer, XML_ATTR_TRUST_TYPES,
                serializeIntArray(a.getTrustTypes()));
        writeStringAttribute(serializer, XML_ATTR_REQUESTED_TRUST_TYPES,
                serializeIntArray(a.getRequestedTrustTypes()));
        if (a.getPackageCertificateDigest() != null) {
            writeStringAttribute(serializer, XML_ATTR_PACKAGE_CERTIFICATE_DIGEST,
                    a.getPackageCertificateDigest());
        }

        if (a.getDeviceId() != null) {
            writeDeviceId(serializer, a);
        }
        if (a.getPackagesToNotify() != null && !a.getPackagesToNotify().isEmpty()) {
            writePackagesToNotify(serializer, a);
        }
        if (!a.getMetadata().isEmpty()) {
            writeMetadata(serializer, a);
        }
        serializer.endTag(null, XML_TAG_ASSOCIATION);
    }

    private static void writePackagesToNotify(
            XmlSerializer parent, @NonNull AssociationInfo a) throws IOException {
        final XmlSerializer serializer = parent.startTag(null, XML_TAG_PACKAGES_TO_NOTIFY);
        String packagesToNotify = serializePackagesToNotify(a.getPackagesToNotify());
        writeStringAttribute(serializer, XML_ATTR_PACKAGE_TO_NOTIFY, packagesToNotify);
        serializer.endTag(null, XML_TAG_PACKAGES_TO_NOTIFY);
    }

    private static void writeDeviceId(XmlSerializer parent, @NonNull AssociationInfo a)
            throws IOException {
        final XmlSerializer serializer = parent.startTag(null, XML_TAG_DEVICE_ID);
        writeStringAttribute(
                serializer,
                XML_ATTR_CUSTOM_DEVICE_ID,
                a.getDeviceId().getCustomId()
        );
        writeStringAttribute(
                serializer,
                XML_ATTR_MAC_ADDRESS_DEVICE_ID,
                a.getDeviceId().getMacAddressAsString()
        );
        writeByteArrayAttribute(
                serializer,
                XML_ATTR_KEY_DEVICE_ID,
                a.getDeviceId().getKey()
        );
        serializer.endTag(null, XML_TAG_DEVICE_ID);
    }

    private static void writeMetadata(XmlSerializer parent, @NonNull AssociationInfo a)
            throws IOException {
        final XmlSerializer serializer = parent.startTag(null, XML_TAG_METADATA);
        try {
            a.getMetadata().saveToXml(serializer);
        } catch (XmlPullParserException e) {
            Slog.w(TAG, "Error while writing metadata of association " + a.getId(), e);
        }
        serializer.endTag(null, XML_TAG_METADATA);
    }

    private static void requireStartOfTag(@NonNull XmlPullParser parser, @NonNull String tag)
            throws XmlPullParserException {
        if (isStartOfTag(parser, tag)) return;
        throw new XmlPullParserException(
                "Should be at the start of \"" + tag + "\" tag");
    }

    private static @Nullable MacAddress stringToMacAddress(@Nullable String address) {
        return address != null ? MacAddress.fromString(address) : null;
    }

    private static byte[] iconToByteArray(Icon deviceIcon)
            throws IOException {
        if (deviceIcon == null) {
            return null;
        }

        ByteArrayOutputStream byteStream = new ByteArrayOutputStream();
        deviceIcon.writeToStream(byteStream);
        return byteStream.toByteArray();
    }

    private static Icon byteArrayToIcon(byte[] bytes) throws IOException {
        if (bytes == null) {
            return null;
        }

        ByteArrayInputStream byteStream = new ByteArrayInputStream(bytes);
        return Icon.createFromStream(byteStream);
    }

    private static String serializePackagesToNotify(List<String> packagesToNotify) {
        if (packagesToNotify == null) {
            return "";
        }
        return String.join(DELIMITER, packagesToNotify);
    }

    private static List<String> deserializePackagesToNotify(String serializedString) {
        if (serializedString == null) {
            return null;
        }
        String[] stringArray = serializedString.split(REGEX);
        return Arrays.asList(stringArray);
    }

    private static Set<String> deserializeExtraPermissions(String serializedString) {
        if (serializedString == null || serializedString.isEmpty()) {
            return new HashSet<>();
        }

        String[] stringArray = serializedString.split(REGEX);
        return new HashSet<>(Arrays.asList(stringArray));
    }

    private static String serializeIntArray(int[] array) {
        if (array == null || array.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < array.length; i++) {
            if (i > 0) {
                sb.append(DELIMITER);
            }
            sb.append(array[i]);
        }
        return sb.toString();
    }

    private static int[] deserializeIntArray(String serializedString) {
        if (TextUtils.isEmpty(serializedString)) {
            return new int[0];
        }
        String[] stringArray = serializedString.split(REGEX);
        int[] intArray = new int[stringArray.length];
        for (int i = 0; i < stringArray.length; i++) {
            try {
                intArray[i] = Integer.parseInt(stringArray[i]);
            } catch (NumberFormatException e) {
                Slog.e(TAG, "Error parsing int in deserializeIntArray: " + stringArray[i], e);
            }
        }
        return intArray;
    }
}
