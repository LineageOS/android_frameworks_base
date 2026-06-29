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

package com.android.test.graphics.hagcdemo.common

import android.content.Context
import android.util.Log
import com.google.gson.GsonBuilder
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Helper class to dump HAGC metadata to a JSON file in app-specific external storage. */
object MetadataDumper {
  private const val TAG = "HdrHagcMetadataDumper"

  @Suppress("GlobalCoroutineDispatchers")
  suspend fun dumpMetadata(context: Context, metadata: HdrHagcMetadataFromJson): String? =
    withContext(Dispatchers.IO) {
      val gson = GsonBuilder().setPrettyPrinting().create()
      val jsonString = gson.toJson(metadata)

      val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
      val fileName = "hagc_metadata_$timestamp.json"
      val storageDir = context.getExternalFilesDir(null)

      if (storageDir == null) {
        Log.e(TAG, "External files directory is null")
        return@withContext null
      }

      val file = File(storageDir, fileName)
      try {
        FileOutputStream(file).use { it.write(jsonString.toByteArray()) }
        Log.i(TAG, "Metadata dumped to ${file.absolutePath}")
        file.absolutePath
      } catch (e: Exception) {
        Log.e(TAG, "Failed to dump metadata to ${file.absolutePath}", e)
        null
      }
    }
}
