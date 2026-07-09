/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.hoststubgen.visitors

import com.android.hoststubgen.asm.CTOR_NAME
import com.android.hoststubgen.asm.prependArgTypeToMethodDescriptor
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Opcodes.INVOKESPECIAL
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Opcodes.INVOKEVIRTUAL

private const val JDK_PATCH_CLASS = "android/platform/test/ravenwood/RavenwoodJdkPatch"
private const val JDK_REDIRECT_PKG = "com/android/ravenwood/jdkpatch"

// These are either new classes defined in libcore that have their package names exist in the
// java.base module, or the classes have to be completely re-implemented from scratch.
// Handle these classes directly by the ASM builtin ClassRemapper.
val jdkPatchClassRemap = mapOf(
    "java/nio/NioUtils" to "$JDK_REDIRECT_PKG/NioUtils",
    "java/lang/StringFactory" to "$JDK_REDIRECT_PKG/StringFactory",
    "sun/util/locale/provider/CalendarDataUtility" to "$JDK_REDIRECT_PKG/CalendarDataUtility",
)

// These are classes that inherits a JDK class to add or modify them to match libcore behavior.
// The idea is to have all patched code to always go through these subclasses instead of
// directly calling or inheriting the JDK classes.
private val classInherits = mapOf(
    "java/io/FileInputStream" to "$JDK_REDIRECT_PKG/FileInputStream",
    "java/io/FileOutputStream" to "$JDK_REDIRECT_PKG/FileOutputStream",
    "java/net/InetSocketAddress" to "$JDK_REDIRECT_PKG/InetSocketAddress",
    "java/nio/charset/CharsetEncoder" to "$JDK_REDIRECT_PKG/CharsetEncoder",
)

private val methodRemap = mapOf(
    "java/io/FileDescriptor" to mapOf(
        "getInt\$" to "getInt\$",
        "setInt\$" to "setInt\$",
        "release\$" to "release\$",
        "isSocket\$" to "isSocket\$",
    ),
    "java/net/Socket" to mapOf(
        "getFileDescriptor\$" to "getFileDescriptor\$",
    ),
    "java/net/DatagramSocket" to mapOf(
        "getFileDescriptor\$" to "getFileDescriptor\$",
    ),
    "java/net/ServerSocket" to mapOf(
        "getFileDescriptor\$" to "getFileDescriptor\$",
        "getImpl" to "getImpl",
    ),
    "java/net/SocketImpl" to mapOf(
        "getFD\$" to "getFD\$",
    ),
    "java/net/InetAddress" to mapOf(
        "getHostAddress" to "getHostAddress",
    ),
    "java/net/Inet6Address" to mapOf(
        "getHostAddress" to "getHostAddress",
    ),
    "java/net/Inet4Address" to mapOf(
        "getHostAddress" to "getHostAddress",
    ),
    "java/util/LinkedHashMap" to mapOf(
        "eldest" to "eldest",
    ),
    "java/util/TimeZone" to mapOf(
        "setDefault" to "setDefaultTimeZone",
    ),
    "java/util/regex/Pattern" to mapOf(
        "compile" to "compilePattern",
    ),
    "java/lang/System" to mapOf(
        "logE" to "logE",
        "logI" to "logI",
        "logW" to "logW",
    ),
    "java/text/DateFormat" to mapOf(
        "set24HourTimePref" to "set24HourTimePref",
    ),
    "javax/xml/parsers/DocumentBuilderFactory" to mapOf(
        "newInstance" to "newInstance",
    ),
)

private val fieldRemap = mapOf(
    "java/net/Inet6Address" to mapOf(
        "ANY" to "Inet6Address_ANY",
        "LOOPBACK" to "Inet6Address_LOOPBACK",
    ),
    "java/net/Inet4Address" to mapOf(
        "ANY" to "Inet4Address_ANY",
        "LOOPBACK" to "Inet4Address_LOOPBACK",
        "ALL" to "Inet4Address_ALL",
    ),
    "java/text/DateFormat" to mapOf(
        "is24Hour" to "DateFormat_is24Hour",
    ),
)

class JdkPatchVisitor(cv: ClassVisitor) : ClassVisitor(Opcodes.ASM9, cv) {

    override fun visit(
        version: Int,
        access: Int,
        name: String,
        signature: String?,
        superName: String?,
        interfaces: Array<String>?
    ) {
        if (superName != null) {
            val newSuper = classInherits.getOrDefault(superName, superName)
            super.visit(version, access, name, signature, newSuper, interfaces)
        } else {
            super.visit(version, access, name, signature, null, interfaces)
        }
    }

    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<String>?
    ): MethodVisitor {
        return MethodCallRewrite(super.visitMethod(access, name, descriptor, signature, exceptions))
    }

    class MethodCallRewrite(mv: MethodVisitor) : MethodVisitor(Opcodes.ASM9, mv) {

        override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
            if (opcode == Opcodes.GETSTATIC || opcode == Opcodes.PUTSTATIC) {
                fieldRemap[owner]?.let { it[name] }?.let { newName ->
                    super.visitFieldInsn(opcode, JDK_PATCH_CLASS, newName, descriptor)
                    return
                }
            }
            super.visitFieldInsn(opcode, owner, name, descriptor)
        }

        override fun visitTypeInsn(opcode: Int, type: String) {
            // We only care about NEW and JDK classes
            if (opcode == Opcodes.NEW && type.startsWith("java/")) {
                super.visitTypeInsn(opcode, classInherits.getOrDefault(type, type))
            } else {
                super.visitTypeInsn(opcode, type)
            }
        }

        override fun visitMethodInsn(
            opcode: Int,
            owner: String,
            name: String,
            descriptor: String,
            isInterface: Boolean
        ) {
            if (!owner.startsWith("java/")
                && !owner.startsWith("javax/")
                && !owner.startsWith("sun/")) {
                // We only care about patching JDK methods
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                return
            }

            val remappedOwner = classInherits.getOrDefault(owner, owner)

            when (opcode) {
                INVOKEVIRTUAL -> {
                    methodRemap[owner]?.let { it[name] }?.let { newName ->
                        val desc = prependArgTypeToMethodDescriptor(descriptor, owner)
                        super.visitMethodInsn(
                            INVOKESTATIC, JDK_PATCH_CLASS, newName, desc, isInterface)
                        return
                    }
                    // Do NOT use remappedOwner for INVOKEVIRTUAL default case
                    super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                    return
                }
                INVOKESTATIC -> {
                    methodRemap[owner]?.let { it[name] }?.let { newName ->
                        super.visitMethodInsn(
                            INVOKESTATIC, JDK_PATCH_CLASS, newName, descriptor, isInterface)
                        return
                    }
                    // Use remappedOwner for INVOKESTATIC default case
                    super.visitMethodInsn(opcode, remappedOwner, name, descriptor, isInterface)
                    return
                }
                INVOKESPECIAL -> {
                    if (name == CTOR_NAME) {
                        super.visitMethodInsn(opcode, remappedOwner, name, descriptor, isInterface)
                        return
                    }
                }
            }

            // Default to call super
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
        }
    }
}
