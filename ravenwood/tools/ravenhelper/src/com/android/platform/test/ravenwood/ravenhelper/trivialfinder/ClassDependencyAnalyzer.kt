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
 * Bytecode analyzer for extracting class dependencies, native flags, and <clinit> safety.
 *
 * Walks ASM ClassNodes to collect all type descriptors referenced by superclasses,
 * interfaces, fields, methods, and bytecode instructions. Annotations are explicitly
 * ignored during dependency scanning.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.android.hoststubgen.asm.ClassNodes
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldInsnNode
import org.objectweb.asm.tree.InvokeDynamicInsnNode
import org.objectweb.asm.tree.LdcInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MultiANewArrayInsnNode
import org.objectweb.asm.tree.TypeInsnNode

data class ClassAnalysisResult(
    val internalName: String,
    val referencedClasses: Set<String>,
    val hasNativeMethods: Boolean,
    val hasUnsafeClinit: Boolean,
    val isInterface: Boolean,
    val isEnum: Boolean,
    val isAbstract: Boolean,
    val isAnnotation: Boolean = false,
    val isException: Boolean = false,
)

object ClassDependencyAnalyzer {

    private val THROWABLE_BASE_CLASSES = setOf(
        "java/lang/Throwable",
        "java/lang/Exception",
        "java/lang/RuntimeException",
        "java/lang/Error",
    )

    /**
     * Analyzes a ClassNode and returns its dependency set and structural characteristics.
     */
    fun analyze(cn: ClassNode, allClasses: ClassNodes? = null): ClassAnalysisResult {
        val referenced = mutableSetOf<String>()
        val internalName = cn.name

        // 1. Superclass and Interfaces
        cn.superName?.let { addInternalClassName(it, referenced) }
        cn.interfaces?.forEach { addInternalClassName(it, referenced) }

        // 2. Fields
        cn.fields?.forEach { field ->
            addTypeDescriptor(field.desc, referenced)
        }

        // 3. Methods & Instructions
        var hasNative = false
        var hasUnsafeClinit = false

        cn.methods?.forEach { method ->
            if ((method.access and Opcodes.ACC_NATIVE) != 0) {
                hasNative = true
            }

            addMethodDescriptor(method.desc, referenced)
            method.exceptions?.forEach { addInternalClassName(it, referenced) }

            val isClinit = method.name == "<clinit>"
            method.instructions?.iterator()?.forEach { insn ->
                analyzeInstruction(insn, referenced)
                if (isClinit && isUnsafeClinitInstruction(insn)) {
                    hasUnsafeClinit = true
                }
            }
        }

        // Self and inner class references are internal to the class bundle
        referenced.remove(internalName)

        val isInterface = (cn.access and Opcodes.ACC_INTERFACE) != 0
        val isEnum = (cn.access and Opcodes.ACC_ENUM) != 0
        val isAbstract = (cn.access and Opcodes.ACC_ABSTRACT) != 0
        val isAnnotation = (cn.access and Opcodes.ACC_ANNOTATION) != 0
        val isException = isThrowableSubclass(cn, allClasses)

        return ClassAnalysisResult(
            internalName = internalName,
            referencedClasses = referenced,
            hasNativeMethods = hasNative,
            hasUnsafeClinit = hasUnsafeClinit,
            isInterface = isInterface,
            isEnum = isEnum,
            isAbstract = isAbstract,
            isAnnotation = isAnnotation,
            isException = isException,
        )
    }

    private fun isThrowableSubclass(cn: ClassNode, allClasses: ClassNodes?): Boolean {
        var current: ClassNode? = cn
        val visited = mutableSetOf<String>()
        while (current != null) {
            val superName = current.superName ?: break
            if (superName in THROWABLE_BASE_CLASSES) {
                return true
            }
            if (!visited.add(superName)) {
                break
            }
            current = allClasses?.findClass(superName)
        }
        return cn.superName?.endsWith("Exception") == true || cn.superName?.endsWith("Error") == true
    }

    private fun analyzeInstruction(insn: AbstractInsnNode, out: MutableSet<String>) {
        when (insn) {
            is TypeInsnNode -> {
                addInternalClassName(insn.desc, out)
            }
            is FieldInsnNode -> {
                addInternalClassName(insn.owner, out)
                addTypeDescriptor(insn.desc, out)
            }
            is MethodInsnNode -> {
                addInternalClassName(insn.owner, out)
                addMethodDescriptor(insn.desc, out)
            }
            is LdcInsnNode -> {
                if (insn.cst is Type) {
                    addType(insn.cst as Type, out)
                }
            }
            is MultiANewArrayInsnNode -> {
                addTypeDescriptor(insn.desc, out)
            }
            is InvokeDynamicInsnNode -> {
                addMethodDescriptor(insn.desc, out)
                addInternalClassName(insn.bsm.owner, out)
                insn.bsmArgs?.forEach { bsmArg ->
                    if (bsmArg is Type) {
                        addType(bsmArg, out)
                    }
                }
            }
        }
    }

    private fun isUnsafeClinitInstruction(insn: AbstractInsnNode): Boolean {
        if (insn is MethodInsnNode) {
            if (insn.owner == "java/lang/System" && insn.name == "loadLibrary") {
                return true
            }
            if (insn.owner == "java/lang/Runtime" && (insn.name == "loadLibrary" || insn.name == "load")) {
                return true
            }
        }
        return false
    }

    private fun addInternalClassName(rawName: String, out: MutableSet<String>) {
        var clean = rawName
        if (clean.startsWith("[")) {
            addTypeDescriptor(clean, out)
            return
        }
        if (clean.startsWith("L") && clean.endsWith(";")) {
            clean = clean.substring(1, clean.length - 1)
        }
        if (clean.isNotEmpty()) {
            out.add(clean)
        }
    }

    private fun addTypeDescriptor(desc: String, out: MutableSet<String>) {
        try {
            val type = Type.getType(desc)
            addType(type, out)
        } catch (_: Exception) {
            // Ignore malformed descriptors
        }
    }

    private fun addMethodDescriptor(desc: String, out: MutableSet<String>) {
        try {
            val type = Type.getMethodType(desc)
            addType(type.returnType, out)
            type.argumentTypes.forEach { addType(it, out) }
        } catch (_: Exception) {
            // Ignore malformed descriptors
        }
    }

    private fun addType(type: Type, out: MutableSet<String>) {
        when (type.sort) {
            Type.OBJECT -> out.add(type.internalName)
            Type.ARRAY -> addType(type.elementType, out)
            Type.METHOD -> {
                addType(type.returnType, out)
                type.argumentTypes.forEach { addType(it, out) }
            }
        }
    }
}
