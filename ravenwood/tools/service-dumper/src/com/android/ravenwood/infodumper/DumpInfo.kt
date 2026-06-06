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
package com.android.ravenwood.infodumper

import android.annotation.SuppressLint
import android.content.Context
import android.os.IBinder
import android.util.ArrayMap
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.PrintWriter
import kotlin.collections.iterator

@SuppressLint("BlockedPrivateApi")
class DumpInfo {

    lateinit var mContext: Context

    @Before
    fun setup() {
        mContext = InstrumentationRegistry.getInstrumentation().context
    }

    @Test
    fun dumpSystemServices() {
        val map = run {
            val clz = Class.forName("android.app.SystemServiceRegistry")
            val field = clz.getDeclaredField("SYSTEM_SERVICE_NAMES")
            field.isAccessible = true
            HashMap(field.get(null) as ArrayMap<Class<*>, String>)
        }
        PrintWriter(File(mContext.getExternalFilesDir(null), "services.txt")).use { pr ->
            for ((svcClass, name) in map.entries.sortedBy { it.value }) {
                val svc = runCatching { mContext.getSystemService(name) }.getOrNull()
                if (svc != null) {
                    val impl = svc.javaClass.name
                    pr.printf("%s,%s,%s\n", name, svcClass.name, impl)
                } else {
                    pr.printf("%s,%s,null\n", name, svcClass.name)
                }
            }
        }
    }

    @Test
    fun dumpBinderServices() {
        val map = run {
            val clz = Class.forName("android.os.ServiceManager")
            val listServices = clz.getDeclaredMethod("listServices")
            val list = listServices.invoke(null) as Array<String>
            val getService = clz.getDeclaredMethod("getService", String::class.java)
            val map = mutableMapOf<String, String>()
            list.forEach { name ->
                val binder = getService.invoke(null, name) as IBinder?
                binder?.interfaceDescriptor?.let {
                    if (it.isNotEmpty()) map[name] = it
                }
            }
            map
        }
        PrintWriter(File(mContext.getExternalFilesDir(null), "binders.txt")).use { pr ->
            for ((k, v) in map.entries.sortedBy { it.key }) {
                pr.printf("%s,%s\n", k, v)
            }
        }
    }

}