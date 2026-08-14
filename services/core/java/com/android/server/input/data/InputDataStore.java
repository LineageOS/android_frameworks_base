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
import android.hardware.input.InputGestureData;
import android.os.Environment;
import android.util.AtomicFile;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import org.xmlpull.v1.XmlPullParserException;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages persistent state recorded by the input manager service as a set of XML files.
 * This class is thread-safe; it synchronizes its own internal state.
 */
public final class InputDataStore {
    private static final String TAG = "InputDataStore";

    private static final String INPUT_MANAGER_DIRECTORY = "input";

    /** Internal lock to prevent external classes from interfering with synchronization. */
    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final Map<Class<?>, PersistedData<?>> mPersistedDataMap = new HashMap<>();

    @GuardedBy("mLock")
    private final FileInjector mFileInjector;

    public InputDataStore() {
        this(new FileInjector());
    }

    @VisibleForTesting
    InputDataStore(FileInjector fileInjector) {
        mFileInjector = fileInjector;
        mPersistedDataMap.put(InputGestureData.class, new InputGesturePersistedData());
        mPersistedDataMap.put(InputDeviceRemappingData.class,
                new InputDeviceRemappingPersistedData());
    }

    /**
     * Reads from the local disk storage the list of {@link PersistedData}.
     *
     * @param userId The user id to fetch the data for.
     * @return List of {@link PersistedData}.
     */
    public <T> List<T> loadData(int userId, Class<T> dataType) {
        synchronized (mLock) {
            PersistedData<T> persistedData = getPersistedDataForType(dataType);
            if (persistedData == null) {
                return List.of();
            }
            return loadData(userId, persistedData);
        }
    }

    /**
     * Reads from the local disk storage using the provided {@link PersistedData} configuration.
     *
     * @param userId The user id to fetch the data for.
     * @param persistedData The persistent data configuration specifying the file to read.
     * @return List of parsed data objects, or an empty list if the file is missing or invalid.
     */
    public <T> List<T> loadData(int userId, PersistedData<T> persistedData) {
        final String fileName = persistedData.getFileName();
        final PersistedData.StorageType storageType = persistedData.getStorageType();
        synchronized (mLock) {
            try (InputStream inputStream = mFileInjector.openRead(userId, fileName, storageType)) {
                return persistedData.readData(inputStream, false);
            } catch (FileNotFoundException exception) {
                // There are valid reasons for the file to be missing, such as shortcuts having not
                // been registered by the user.
                return List.of();
            } catch (IOException exception) {
                // In case we are unable to read from the file on disk or another IO operation
                // error, fail gracefully.
                Slog.e(TAG, "Failed to read from "
                        + mFileInjector.getAtomicFileForUserId(userId, fileName, storageType),
                    exception);
                return List.of();
            } catch (Exception exception) {
                // In the case of any other exception, we want it to bubble up as this would be due
                // to malformed trusted XML data.
                throw new RuntimeException("Failed to read from "
                    + mFileInjector.getAtomicFileForUserId(userId, fileName, storageType),
                    exception);
            }
        }
    }

    /**
     * Writes to the local disk storage the list of {@link PersistedData} provided as a param.
     *
     * @param userId    The user id to store the data list under.
     * @param dataList  The list of {@link PersistedData} for the given {@code userId}.
     */
    public <T> void saveData(int userId, @NonNull List<T> dataList, Class<T> dataType) {
        synchronized (mLock) {
            PersistedData<T> persistedData = getPersistedDataForType(dataType);
            if (persistedData != null) {
                saveData(userId, dataList, persistedData);
            }
        }
    }

    /**
     * Writes data to the local disk storage using the provided {@link PersistedData} configuration.
     *
     * @param userId The user id to store the data list under.
     * @param dataList The list of data objects to serialize and save.
     * @param persistedData The persistent data configuration specifying the file to write to.
     */
    public <T> void saveData(int userId, List<T> dataList,
                             PersistedData<T> persistedData) {
        final String fileName = persistedData.getFileName();
        final PersistedData.StorageType storageType = persistedData.getStorageType();
        FileOutputStream outputStream = null;
        synchronized (mLock) {
            try {
                outputStream = mFileInjector.startWrite(userId, fileName, storageType);
                persistedData.writeData(outputStream, false, dataList);
                mFileInjector.finishWrite(userId, fileName, outputStream, true, storageType);
            } catch (IOException e) {
                Slog.e(TAG,
                    "Failed to write to file " + mFileInjector.getAtomicFileForUserId(
                            userId, persistedData.getFileName(), storageType), e);
                mFileInjector.finishWrite(userId, fileName, outputStream, false, storageType);
            }
        }
    }

    /**
     * Reads from the provided input stream, the list of {@link PersistedData}.
     *
     * @param stream stream of the input payload of XML data
     * @param utf8Encoded whether or not the data is UTF-8 encoded
     * @return List of {@link PersistedData} pulled from the payload.
     * @throws XmlPullParserException If there is an issue parsing the XML.
     * @throws IOException            If there is an issue reading from the stream.
     */
    public <T> List<T> readData(InputStream stream, boolean utf8Encoded, Class<T> dataType)
            throws XmlPullParserException, IOException {
        synchronized (mLock) {
            PersistedData<T> persistedData = getPersistedDataForType(dataType);
            if (persistedData == null) {
                return List.of();
            }
            return persistedData.readData(stream, utf8Encoded);
        }
    }

    /**
     * Deletes the local disk storage file associated with the provided {@link PersistedData}.
     *
     * @param userId The user id associated with the data to delete.
     * @param persistedData The persistent data configuration specifying the file to delete.
     */
    public <T> void deleteData(int userId, PersistedData<T> persistedData) {
        final String fileName = persistedData.getFileName();
        final PersistedData.StorageType storageType = persistedData.getStorageType();
        synchronized (mLock) {
            mFileInjector.deleteFile(userId, fileName, storageType);
        }
    }

    /**
     * Serializes the given list of {@link PersistedData} objects to XML in the provided output
     * stream.
     *
     * @param stream        output stream to put serialized data.
     * @param utf8Encoded   whether or not to encode the serialized data in UTF-8 format.
     * @param dataList      the list of {@link PersistedData} objects to serialize.
     * @throws IOException  if there is an issue reading from the stream.
     */
    public <T> void writeData(OutputStream stream, boolean utf8Encoded, @NonNull List<T> dataList,
            Class<T> dataType) throws IOException {
        synchronized (mLock) {
            PersistedData<T> persistedData = getPersistedDataForType(dataType);
            if (persistedData == null) {
                return;
            }
            persistedData.writeData(stream, utf8Encoded, dataList);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> PersistedData<T> getPersistedDataForType(Class<T> dataType) {
        return (PersistedData<T>) mPersistedDataMap.get(dataType);
    }

    @VisibleForTesting
    static class FileInjector {
        private final Map<String, AtomicFile> mAtomicFileMap = new HashMap<>();

        private InputStream openRead(int userId, String fileName,
                PersistedData.StorageType storageType) throws FileNotFoundException {
            return getAtomicFileForUserId(userId, fileName, storageType).openRead();
        }

        private FileOutputStream startWrite(int userId, String fileName,
                PersistedData.StorageType storageType) throws IOException {
            return getAtomicFileForUserId(userId, fileName, storageType).startWrite();
        }

        private void finishWrite(int userId, String fileName, FileOutputStream stream,
                boolean success, PersistedData.StorageType storageType) {
            AtomicFile file = getAtomicFileForUserId(userId, fileName, storageType);
            if (success) {
                file.finishWrite(stream);
            } else {
                file.failWrite(stream);
            }
        }

        void deleteFile(int userId, String fileName, PersistedData.StorageType storageType) {
            AtomicFile atomicFile = getAtomicFileForUserId(userId, fileName, storageType);
            atomicFile.delete();
        }

        AtomicFile getAtomicFileForUserId(int userId, String fileName,
                PersistedData.StorageType storageType) {
            String key = userId + "_" + fileName;
            File expectedDirectory = (storageType == PersistedData.StorageType.CREDENTIAL_ENCRYPTED)
                    ? Environment.getDataSystemCeDirectory(userId)
                    : Environment.getDataSystemDeDirectory(userId);
            File expectedFile = new File(
                    Environment.buildPath(expectedDirectory, INPUT_MANAGER_DIRECTORY),
                    fileName + ".xml");

            if (mAtomicFileMap.containsKey(key)) {
                AtomicFile cachedFile = mAtomicFileMap.get(key);
                if (!cachedFile.getBaseFile().equals(expectedFile)) {
                    throw new IllegalStateException("Conflict: Filename '" + fileName
                        + "' is already cached in a different storage location. "
                        + "Cached: " + cachedFile.getBaseFile().getAbsolutePath()
                        + ", Requested: " + expectedFile.getAbsolutePath());
                }
                return cachedFile;
            }

            AtomicFile atomicFile = new AtomicFile(expectedFile);
            mAtomicFileMap.put(key, atomicFile);
            return atomicFile;
        }
    }
}
