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
package com.android.platform.test.ravenwood.ravenhelper.runtimecheck

import com.android.hoststubgen.ArgumentsException
import com.android.hoststubgen.HostStubGenClassProcessorOptions
import com.android.hoststubgen.utils.ArgIterator
import com.android.hoststubgen.utils.DEFAULT_SHARD_COUNT
import com.android.hoststubgen.utils.IntSetOnce
import com.android.hoststubgen.utils.SetOnce
import com.android.hoststubgen.utils.ensureFileExists

class RuntimeCheckOptions(
    val numShards: IntSetOnce = IntSetOnce(DEFAULT_SHARD_COUNT),
    val out: SetOnce<String?> = SetOnce(null),
    val classpathFile: SetOnce<String?> = SetOnce(null),
) : HostStubGenClassProcessorOptions() {

    override fun parseOption(option: String, args: ArgIterator): Boolean {
        fun nextArg(): String = args.nextArgRequired(option)

        when (option) {
            "-h", "--help" -> TODO("Help is not implemented yet")

            "--num-shards" -> numShards.set(nextArg()).also {
                if (it < 1) {
                    throw ArgumentsException("$option must be a positive integer")
                }
            }

            "--out", "--out-file" -> out.set(nextArg())

            "--classpath-file" -> classpathFile.set(nextArg().ensureFileExists())

            else -> {
                if (!option.startsWith("-")) {
                    inJars.add(option.ensureFileExists())
                    return true
                }
                return super.parseOption(option, args)
            }
        }

        return true
    }

    override fun dumpFields(): String {
        return """
            numShards=$numShards,
            out=$out,
            classpathFile=$classpathFile,
        """.trimIndent() + '\n' + super.dumpFields()
    }
}
