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

package com.android.server.input.data

import android.util.AtomicFile
import java.io.File

class TestDataStore {

    private val fakeFileInjector = FakeFileInjector()
    private val inputDataStore = InputDataStore(fakeFileInjector)

    private class FakeFileInjector : InputDataStore.FileInjector() {
        private val fileMap: MutableMap<String, AtomicFile> = mutableMapOf()
        private val storageTypeMap: MutableMap<String, PersistedData.StorageType> = mutableMapOf()

        override fun getAtomicFileForUserId(
            userId: Int,
            fileName: String,
            storageType: PersistedData.StorageType,
        ): AtomicFile {
            val key = "${userId}_$fileName"

            if (fileMap.containsKey(key)) {
                val existingType = storageTypeMap[key]
                if (existingType != storageType) {
                    throw IllegalStateException(
                        "Conflict: Filename '$fileName' is already cached with storage type " +
                            "$existingType, but requested with $storageType"
                    )
                }
                return fileMap[key]!!
            }

            val file = AtomicFile(File.createTempFile(fileName, ".xml"))
            fileMap[key] = file
            storageTypeMap[key] = storageType
            return file
        }

        fun getFile(userId: Int, fileName: String, storageType: PersistedData.StorageType): File {
            return getAtomicFileForUserId(userId, fileName, storageType).baseFile
        }

        fun clear() {
            for (file in fileMap.values) {
                file.delete()
            }
            fileMap.clear()
            storageTypeMap.clear()
        }
    }

    fun getDataStore(): InputDataStore {
        return inputDataStore
    }

    fun loadPeripheralCustomizations(
        userId: Int,
        vendorId: Int,
        productId: Int,
    ): List<PeripheralCustomizationRecord> {
        val persistedData = PeripheralCustomizationPersistedData(vendorId, productId)
        return inputDataStore.loadData(userId, persistedData)
    }

    fun savePeripheralCustomizations(
        userId: Int,
        vendorId: Int,
        productId: Int,
        records: List<PeripheralCustomizationRecord>,
    ) {
        val persistedData = PeripheralCustomizationPersistedData(vendorId, productId)
        inputDataStore.saveData(userId, records, persistedData)
    }

    internal fun getDataStoreFile(userId: Int, persistedData: PersistedData<*>): File {
        return fakeFileInjector.getFile(userId, persistedData.fileName, persistedData.storageType)
    }

    fun clear() {
        fakeFileInjector.clear()
    }
}
