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

/**
 * Command-line option definitions and parser for the "trivial-finder" subcommand.
 *
 * Configures input Soong modules, JSON dependency file paths, direct input JARs,
 * filtering rules, and report/policy output settings.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.android.hoststubgen.ArgumentsException
import com.android.hoststubgen.utils.ArgIterator
import com.android.hoststubgen.utils.BaseOptions
import com.android.hoststubgen.utils.IntSetOnce
import com.android.hoststubgen.utils.SetOnce
import com.android.hoststubgen.utils.ensureFileExists

class TrivialFinderOptions : BaseOptions() {

    /** Target Soong modules to inspect (e.g. framework-minus-apex-for-host) */
    val soongModules: MutableList<String> = mutableListOf()

    /** Path to module_bp_java_deps.json */
    val soongDepsJson: SetOnce<String?> = SetOnce(null)

    /** Direct input JAR files (alternative or supplement to soongModules) */
    val inJars: MutableList<String> = mutableListOf()

    /** Supported API CSV file from HostStubGen for already-supported and Tier 2 evaluation */
    val supportedApisCsv: SetOnce<String?> = SetOnce(null)

    /** Package prefixes to include (empty means include all) */
    val includePackages: MutableList<String> = mutableListOf()

    /** Package prefixes to exclude */
    val excludePackages: MutableList<String> = mutableListOf()

    /** Maximum candidate tier to include in output reports (default: 1) */
    val maxTier: IntSetOnce = IntSetOnce(1)

    /** Output format: summary, list, policy, json, csv (default: summary) */
    val outFormat: SetOnce<String> = SetOnce("summary")

    /** Output file for the report (stdout if null) */
    val outFile: SetOnce<String?> = SetOnce(null)

    /** Output file for generated policy file snippet */
    val generatePolicyFile: SetOnce<String?> = SetOnce(null)

    /** Number of parallel shards for reading zip/jar files */
    val numShards: IntSetOnce = IntSetOnce(1)

    override fun parseOption(option: String, args: ArgIterator): Boolean {
        fun nextArg(): String = args.nextArgRequired(option)

        when (option) {
            "-h", "--help" -> {
                println(usage())
                System.exit(0)
            }

            "--soong-module" -> soongModules.add(nextArg())
            "--soong-deps-json" -> soongDepsJson.set(nextArg().ensureFileExists())
            "--in-jar" -> inJars.add(nextArg().ensureFileExists())

            "--supported-apis-csv" -> supportedApisCsv.set(nextArg().ensureFileExists())

            "--include-package" -> includePackages.add(nextArg())
            "--exclude-package" -> excludePackages.add(nextArg())

            "--max-tier" -> maxTier.set(nextArg())
            "--out-format" -> {
                val fmt = nextArg().lowercase()
                if (fmt !in setOf("summary", "list", "policy", "json", "csv")) {
                    throw ArgumentsException(
                        "Invalid --out-format '$fmt'. Supported: summary, list, policy, json, csv"
                    )
                }
                outFormat.set(fmt)
            }

            "--out" -> outFile.set(nextArg())
            "--generate-policy" -> generatePolicyFile.set(nextArg())

            "--num-shards", "-j" -> numShards.set(nextArg())

            else -> return false
        }
        return true
    }

    override fun checkArgs() {
        super.checkArgs()
        if (soongModules.isEmpty() && inJars.isEmpty()) {
            throw ArgumentsException(
                "Either --soong-module or --in-jar must be specified."
            )
        }
        if (maxTier.get < 0 || maxTier.get > 3) {
            throw ArgumentsException(
                "Invalid --max-tier ${maxTier.get}. Must be between 0 and 3."
            )
        }
    }

    override fun dumpFields(): String {
        return """
            soongModules=$soongModules,
            soongDepsJson=$soongDepsJson,
            inJars=$inJars,
            supportedApisCsv=$supportedApisCsv,
            includePackages=$includePackages,
            excludePackages=$excludePackages,
            maxTier=$maxTier,
            outFormat=$outFormat,
            outFile=$outFile,
            generatePolicyFile=$generatePolicyFile,
            numShards=$numShards
        """.trimIndent()
    }

    companion object {
        fun usage(): String {
            return """
                Usage: ravenhelper trivial-finder [options]

                Options:
                  --soong-module <name>       Target Soong module name (e.g. framework-minus-apex-for-host)
                  --soong-deps-json <path>    Path to module_bp_java_deps.json
                  --in-jar <path>             Direct input JAR file to inspect
                  --supported-apis-csv <path> Supported API CSV file (from HSG)
                  --include-package <prefix>  Only inspect classes starting with this package prefix
                  --exclude-package <prefix>  Exclude classes starting with this package prefix
                  --max-tier <0..3>           Maximum candidate tier to report (0 to 3, default: 1)
                  --out-format <format>       Output format: summary, list, policy, json, csv (default: summary)
                  --out <path>                Output report file path (default: stdout)
                  --generate-policy <path>    Output policy file with 'class <name> keepclass'
                  --num-shards, -j <n>        Parallel processing shards (default: 1)
            """.trimIndent()
        }
    }
}
