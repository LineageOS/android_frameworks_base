/*
 * Copyright 2025 The Android Open Source Project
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

package com.android.server.input.data;

import android.annotation.NonNull;
import android.util.Xml;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Abstract base class for creating and managing persistent data.
 */
abstract class PersistedData<T> {
    private final String mFileName;

    PersistedData(String fileName) {
        mFileName = fileName;
    }

    public String getFileName() {
        return mFileName;
    }

    /**
     * Reads data from the given input stream.
     *
     * @param stream      The input stream to read from.
     * @param utf8Encoded Whether the stream is UTF-8 encoded.
     * @return A list of data objects.
     * @throws XmlPullParserException If there is an issue parsing the XML.
     * @throws IOException            If there is an issue reading from the stream.
     */
    List<T> readData(InputStream stream, boolean utf8Encoded)
            throws XmlPullParserException, IOException {
        TypedXmlPullParser parser;
        if (utf8Encoded) {
            parser = Xml.newFastPullParser();
            parser.setInput(stream, StandardCharsets.UTF_8.name());
        } else {
            parser = Xml.resolvePullParser(stream);
        }
        return readListFromXml(parser);
    }

    /**
     * Writes data to the given output stream.
     *
     * @param stream      The output stream to write to.
     * @param utf8Encoded Whether to encode the stream in UTF-8.
     * @param dataList    The list of data objects to write.
     * @throws IOException If there is an issue writing to the stream.
     */
    void writeData(OutputStream stream, boolean utf8Encoded, @NonNull List<T> dataList)
            throws IOException {
        final TypedXmlSerializer serializer;
        if (utf8Encoded) {
            serializer = Xml.newFastSerializer();
            serializer.setOutput(stream, StandardCharsets.UTF_8.name());
        } else {
            serializer = Xml.resolveSerializer(stream);
        }
        writeListToXml(serializer, dataList);
    }

    /**
     * Indicates the system directory where this data should be stored.
     *
     * * @return the {@link StorageType} to use, defaulting to DE storage
     */
    public abstract StorageType getStorageType();

    protected abstract List<T> readListFromXml(TypedXmlPullParser parser)
            throws XmlPullParserException, IOException;

    protected abstract void writeListToXml(
            @NonNull TypedXmlSerializer serializer, @NonNull List<T> dataList) throws IOException;

    /**
     * Defines the type of storage to use for the persisted data.
     *
     * <ul>
     *     <li>{@code DEVICE_ENCRYPTED}: Storage that is accessible before the user unlocks the
     *     device. This should be used for data that is needed early in the boot process or
     *     is not tied to user credentials.</li>
     *     <li>{@code CREDENTIAL_ENCRYPTED}: Storage that is only accessible after the user
     *     has unlocked the device. This should be used for sensitive user data or settings
     *     that do not need to be available before unlock. Generally, new input settings should
     *     prefer {@code CREDENTIAL_ENCRYPTED} unless there is a specific need for
     *     device-encrypted storage.</li>
     * </ul>
     */
    public enum StorageType {
        DEVICE_ENCRYPTED,
        CREDENTIAL_ENCRYPTED
    }
}
