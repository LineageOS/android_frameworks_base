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

import com.android.hoststubgen.GeneralUserErrorException
import com.android.hoststubgen.HostStubGenErrors
import com.android.hoststubgen.asm.ClassNodes
import com.android.hoststubgen.asm.findAnyAnnotation
import com.android.hoststubgen.asm.findAnnotationValueAsObject
import com.android.hoststubgen.asm.findAnnotationValueAsString
import com.android.hoststubgen.asm.findAnnotationValueAsType
import com.android.hoststubgen.asm.isStatic
import com.android.hoststubgen.asm.toHumanReadableClassName
import com.android.hoststubgen.asm.toHumanReadableMethodSignature
import com.android.hoststubgen.asm.toJvmClassName
import com.android.hoststubgen.asm.zipEntryNameToClassName
import com.android.hoststubgen.hosthelper.HostStubGenProcessedAsRedirect
import com.android.hoststubgen.log
import com.android.hoststubgen.utils.ConcurrentZipProcessor
import com.android.hoststubgen.utils.FileOrResource
import com.android.platform.test.ravenwood.ravenhelper.SubcommandHandler
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.ClassNode

class RuntimeCheckHandler : SubcommandHandler {

    companion object {
        val HOST_STUB_GEN_PROCESSED_AS_REDIRECT_DESC =
            HostStubGenProcessedAsRedirect.CLASS_DESCRIPTOR
    }

    override fun handle(args: List<String>, errors: HostStubGenErrors) {
        val options = RuntimeCheckOptions().apply { parseArgs(args) }
        log.i("Options: $options")

        val inputJars = options.classpathFile.ifSet { cpFile ->
            sortInJarsByClasspathFile(options.inJars, cpFile)
        } ?: options.inJars

        val inJar = ConcurrentZipProcessor(inputJars, options.numShards.get)

        // Parse all classes and store the result before checking.
        val allClasses = ClassNodes.loadClassStructures(inJar, checkDuplicates = false)

        val errors = ConcurrentLinkedQueue<String>()

        // Perform check in shards.
        inJar.parallelForEach { entry ->
            val className = zipEntryNameToClassName(entry.name) ?: return@parallelForEach
            val classNode = allClasses.findClass(className) ?: return@parallelForEach

            checkClass(classNode, allClasses, errors)
        }

        if (errors.isNotEmpty()) {
            log.e("Ravenwood runtime integrity check failed with ${errors.size} error(s):")
            val messageBuilder = StringBuilder("Ravenwood runtime integrity check failed:\n")
            errors.forEach { err ->
                log.e("  - $err")
                messageBuilder.append("  - ").append(err).append("\n")
            }
            throw GeneralUserErrorException(messageBuilder.toString().trimEnd())
        }

        log.i("Ravenwood runtime integrity check passed successfully.")
        options.out.ifSet { outPath ->
            val outFile = File(outPath)
            outFile.parentFile?.mkdirs()
            outFile.writeText("OK\n")
        }
    }

    fun checkClass(
        classNode: ClassNode,
        allClasses: ClassNodes,
        errors: ConcurrentLinkedQueue<String>,
    ) {
        val classAnnot = classNode.findAnyAnnotation(setOf(HOST_STUB_GEN_PROCESSED_AS_REDIRECT_DESC))
        if (classAnnot == null && classNode.methods?.none { it.findAnyAnnotation(setOf(HOST_STUB_GEN_PROCESSED_AS_REDIRECT_DESC)) != null } != false) {
            return
        }

        for (methodNode in classNode.methods ?: emptyList()) {
            val redirectAnnot = methodNode.findAnyAnnotation(setOf(HOST_STUB_GEN_PROCESSED_AS_REDIRECT_DESC))
                ?: continue

            val targetClass =
                findAnnotationValueAsType(redirectAnnot, HostStubGenProcessedAsRedirect.TARGET_CLASS_FIELD)
            val targetMethod =
                findAnnotationValueAsString(redirectAnnot, HostStubGenProcessedAsRedirect.TARGET_METHOD_FIELD)
            val targetArgs =
                findAnnotationValueAsObject(
                    redirectAnnot,
                    HostStubGenProcessedAsRedirect.TARGET_ARGS_FIELD,
                    "List<Class>",
                ) {
                    @Suppress("UNCHECKED_CAST")
                    (it as? List<*>)?.filterIsInstance<Type>()
                }
            val targetReturnType =
                findAnnotationValueAsType(redirectAnnot, HostStubGenProcessedAsRedirect.TARGET_RETURN_TYPE_FIELD)

            if (targetClass == null || targetMethod.isNullOrEmpty() || targetArgs == null || targetReturnType == null) {
                errors.add(
                    "Method ${toHumanReadableMethodSignature(classNode.name, methodNode.name, methodNode.desc)} " +
                            "is annotated with @RavenwoodRedirect, but target info is missing or incomplete " +
                            "(targetClass=\"$targetClass\", targetMethod=\"$targetMethod\", targetArgs=\"$targetArgs\", targetReturnType=\"$targetReturnType\")."
                )
                continue
            }

            val targetDescStr = Type.getMethodDescriptor(
                targetReturnType,
                *targetArgs.toTypedArray(),
            )
            val targetJvmName = targetClass.className.toJvmClassName()
            val targetClassNode = allClasses.findClass(targetJvmName)
            if (targetClassNode == null) {
                errors.add(
                    "Method ${toHumanReadableMethodSignature(classNode.name, methodNode.name, methodNode.desc)} " +
                            "is annotated with @RavenwoodRedirect -> ${toHumanReadableMethodSignature(targetJvmName, targetMethod, targetDescStr)}, " +
                            "but target class ${targetJvmName.toHumanReadableClassName()} does not exist."
                )
                continue
            }

            val targetMethodNode = allClasses.findMethod(
                targetClassNode.name,
                targetMethod,
                targetDescStr,
            )
            if (targetMethodNode == null) {
                errors.add(
                    "Method ${toHumanReadableMethodSignature(classNode.name, methodNode.name, methodNode.desc)} " +
                            "is annotated with @RavenwoodRedirect -> ${toHumanReadableMethodSignature(targetJvmName, targetMethod, targetDescStr)}, " +
                            "but target method ${toHumanReadableMethodSignature(targetMethod, targetDescStr)} was not found in class ${targetClassNode.name.toHumanReadableClassName()}."
                )
            } else if (!targetMethodNode.isStatic()) {
                errors.add(
                    "Redirection target method ${toHumanReadableMethodSignature(targetClassNode.name, targetMethod, targetDescStr)} " +
                            "for ${toHumanReadableMethodSignature(classNode.name, methodNode.name, methodNode.desc)} must be static."
                )
            } else if ((targetMethodNode.access and Opcodes.ACC_PRIVATE) != 0) {
                errors.add(
                    "Redirection target method ${toHumanReadableMethodSignature(targetClassNode.name, targetMethod, targetDescStr)} " +
                            "for ${toHumanReadableMethodSignature(classNode.name, methodNode.name, methodNode.desc)} must not be private."
                )
            }
        }
    }
}

fun sortInJarsByClasspathFile(inJars: List<String>, classpathFilePath: String): List<String> {
    val orderMap = FileOrResource(classpathFilePath).open().use { reader ->
        reader.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("{") }
            .withIndex()
            .associate { it.value to it.index }
    }

    fun findOrderIndex(path: String): Int? {
        val name = File(path).name
        orderMap[name]?.let { return it }
        if (name.contains("-for-host")) {
            orderMap[name.replace("-for-host", "")]?.let { return it }
        }
        return null
    }

    val missingJars = inJars.filter { findOrderIndex(it) == null }
    if (missingJars.isNotEmpty()) {
        throw GeneralUserErrorException(
            "The following jar file(s) specified on the command line are not present in classpath file '$classpathFilePath': " +
                    missingJars.joinToString(", ") { "'${File(it).name}' ($it)" }
        )
    }

    return inJars.sortedWith(Comparator { path1, path2 ->
        val idx1 = findOrderIndex(path1)!!
        val idx2 = findOrderIndex(path2)!!
        if (idx1 != idx2) {
            idx1.compareTo(idx2)
        } else {
            path1.compareTo(path2)
        }
    })
}
