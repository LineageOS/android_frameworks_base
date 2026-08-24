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
package com.android.hoststubgen.visitors

import com.android.hoststubgen.asm.isObjectMethod
import com.android.hoststubgen.filters.OutputFilter
import com.android.hoststubgen.log
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Opcodes.INVOKESTATIC
import org.objectweb.asm.Type

/**
 * A ClassVisitor that wraps methods with enter/exit logging calls.
 */
class MethodLoggingWrapperClassVisitor(
    cv: ClassVisitor,
    private val currentClassName: String,
    methodEnterHookStr: String,
    methodExitHookStr: String,
    private val filter: OutputFilter
) : ClassVisitor(Opcodes.ASM9, cv) {

    private val enterClass: String
    private val enterMethod: String
    private val exitClass: String
    private val exitMethod: String

    init {
        val (enClass, enMethod) = methodEnterHookStr.parseClassMethod()
        enterClass = enClass
        enterMethod = enMethod

        val (exClass, exMethod) = methodExitHookStr.parseClassMethod()
        exitClass = exClass
        exitMethod = exMethod
    }



    private fun isEligibleForLogging(name: String, descriptor: String, access: Int): Boolean {
        // Exclude abstract and native methods
        if ((access and Opcodes.ACC_ABSTRACT) != 0 || (access and Opcodes.ACC_NATIVE) != 0) {
            return false
        }
        // Exclude synthetic methods
        if ((access and Opcodes.ACC_SYNTHETIC) != 0) {
            return false
        }
        // Exclude standard Object methods (trivial methods)
        if (isObjectMethod(name, descriptor)) {
            return false
        }
        return filter.shouldMethodCallEnterExitLog(currentClassName, name, descriptor)
    }

    private fun isInitializer(name: String): Boolean {
        return name == "<init>" || name == "<clinit>"
    }

    override fun visitMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<String>?,
    ): MethodVisitor? {
        if (isEligibleForLogging(name, descriptor, access)) {
            if (isInitializer(name)) {
                // <init> and <clinit> cannot be renamed into wrapper delegates due to JVM bytecode
                // verifier constraints on constructors (e.g. direct super constructor calls, 'this'
                // initialization state). Wrapping them with full try-finally exit handling would require
                // complex inline bytecode rewriting, so we only inject enter-only logging at method entry.
                log.d("Injecting enter-only log into initializer: %s%s in %s", name, descriptor,
                    currentClassName)
                val isStatic = (access and Opcodes.ACC_STATIC) != 0
                val mv = super.visitMethod(access, name, descriptor, signature, exceptions)
                return createEnterOnlyMethodVisitor(mv, name, descriptor, isStatic)
            } else {
                val originalName = "$name\$original"
                log.d("Wrapping method: %s%s in %s as %s", name, descriptor, currentClassName,
                    originalName)

                // 1. Visit the renamed original method (it will receive the original body)
                val mvOriginal = super.visitMethod(access, originalName, descriptor, signature,
                    exceptions)

                // 2. Generate the wrapper method
                generateWrapperMethod(access, name, descriptor, signature, exceptions, originalName)

                return mvOriginal
            }
        }
        return super.visitMethod(access, name, descriptor, signature, exceptions)
    }

    private fun createEnterOnlyMethodVisitor(
        mv: MethodVisitor?,
        name: String,
        descriptor: String,
        isStatic: Boolean,
    ): MethodVisitor? {
        if (mv == null) return null
        return object : MethodVisitor(Opcodes.ASM9, mv) {
            override fun visitCode() {
                super.visitCode()

                val argumentTypes = Type.getArgumentTypes(descriptor)

                // Call enterClass.enterMethod(Class, Object, String, String, Object[])
                mv.visitLdcInsn(Type.getType("L$currentClassName;"))

                // For initializers (<init> and <clinit>), pass null for the instance reference
                // because <clinit> is static and <init> has not completed its super constructor call yet.
                mv.visitInsn(Opcodes.ACONST_NULL)

                mv.visitLdcInsn(name)
                mv.visitLdcInsn(descriptor)

                emitCreateAndPopulateArgsArray(mv, argumentTypes, isStatic)

                mv.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    enterClass,
                    enterMethod,
                    "(Ljava/lang/Class;Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;)J",
                    false
                )

                // Discard the token returned by the enter hook since exit logging is omitted for initializers.
                mv.visitInsn(Opcodes.POP2)
            }
        }
    }

    private fun generateWrapperMethod(
        access: Int,
        name: String,
        descriptor: String,
        signature: String?,
        exceptions: Array<String>?,
        originalName: String,
    ) {
        val mv = super.visitMethod(access, name, descriptor, signature, exceptions) ?: return
        mv.visitCode()

        val isStatic = (access and Opcodes.ACC_STATIC) != 0
        val argumentTypes = Type.getArgumentTypes(descriptor)
        val returnType = Type.getReturnType(descriptor)

        val startLabel = Label()
        val endLabel = Label()
        val handlerLabel = Label()

        // Wrap the call in try-catch
        mv.visitTryCatchBlock(startLabel, endLabel, handlerLabel, "java/lang/Throwable")

        // --- METHOD ENTER LOGGING ---
        // Call RavenwoodHelperBridge.enterMethod
        mv.visitLdcInsn(Type.getType("L$currentClassName;"))

        if (isStatic) {
            mv.visitInsn(Opcodes.ACONST_NULL)
        } else {
            mv.visitVarInsn(Opcodes.ALOAD, 0)
        }

        mv.visitLdcInsn(name)
        mv.visitLdcInsn(descriptor)

        emitCreateAndPopulateArgsArray(mv, argumentTypes, isStatic)

        mv.visitMethodInsn(
            Opcodes.INVOKESTATIC,
            enterClass,
            enterMethod,
            "(Ljava/lang/Class;Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;)J",
            false
        )

        // Store token (long) in local variable
        val tokenSlot = getNextAvailableSlot(argumentTypes, isStatic)
        mv.visitVarInsn(Opcodes.LSTORE, tokenSlot)

        // --- START OF TRY BLOCK ---
        mv.visitLabel(startLabel)

        // Call original method
        if (!isStatic) {
            mv.visitVarInsn(Opcodes.ALOAD, 0)
        }
        var slot = if (isStatic) 0 else 1
        for (type in argumentTypes) {
            mv.visitVarInsn(type.getOpcode(Opcodes.ILOAD), slot)
            slot += type.size
        }

        val isPrivate = (access and Opcodes.ACC_PRIVATE) != 0
        val invokeOpcode = when {
            isStatic -> Opcodes.INVOKESTATIC
            isPrivate -> Opcodes.INVOKESPECIAL
            else -> Opcodes.INVOKEVIRTUAL
        }

        mv.visitMethodInsn(
            invokeOpcode,
            currentClassName,
            originalName,
            descriptor,
            false
        )

        // Store return value in temp slot
        val returnValSlot = tokenSlot + 2
        if (returnType != Type.VOID_TYPE) {
            mv.visitVarInsn(returnType.getOpcode(Opcodes.ISTORE), returnValSlot)
        }

        // --- METHOD EXIT LOGGING (NORMAL) ---
        mv.visitVarInsn(Opcodes.LLOAD, tokenSlot)
        mv.visitLdcInsn(Type.getType("L$currentClassName;"))
        if (isStatic) {
            mv.visitInsn(Opcodes.ACONST_NULL)
        } else {
            mv.visitVarInsn(Opcodes.ALOAD, 0)
        }
        mv.visitLdcInsn(name)
        mv.visitLdcInsn(descriptor)

        if (returnType == Type.VOID_TYPE) {
            mv.visitInsn(Opcodes.ACONST_NULL)
        } else {
            mv.visitVarInsn(returnType.getOpcode(Opcodes.ILOAD), returnValSlot)
            emitBox(mv, returnType)
        }

        mv.visitMethodInsn(
            Opcodes.INVOKESTATIC,
            exitClass,
            exitMethod,
            "(JLjava/lang/Class;Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)V",
            false
        )

        // Return
        if (returnType != Type.VOID_TYPE) {
            mv.visitVarInsn(returnType.getOpcode(Opcodes.ILOAD), returnValSlot)
        }
        mv.visitInsn(returnType.getOpcode(Opcodes.IRETURN))

        // --- END OF TRY BLOCK ---
        mv.visitLabel(endLabel)

        // --- EXCEPTION HANDLER ---
        mv.visitLabel(handlerLabel)

        // --- Stack Map Frame for Handler ---
        val locals = mutableListOf<Any>()
        if (!isStatic) {
            locals.add(currentClassName)
        }
        for (type in argumentTypes) {
            locals.add(getFrameType(type))
        }
        locals.add(Opcodes.LONG) // token

        mv.visitFrame(
            Opcodes.F_NEW,
            locals.size,
            locals.toTypedArray(),
            1,
            arrayOf("java/lang/Throwable")
        )

        // Store exception in temp slot
        val exceptionSlot = returnValSlot + returnType.size
        mv.visitVarInsn(Opcodes.ASTORE, exceptionSlot)

        mv.visitVarInsn(Opcodes.LLOAD, tokenSlot)
        mv.visitLdcInsn(Type.getType("L$currentClassName;"))
        if (isStatic) {
            mv.visitInsn(Opcodes.ACONST_NULL)
        } else {
            mv.visitVarInsn(Opcodes.ALOAD, 0)
        }
        mv.visitLdcInsn(name)
        mv.visitLdcInsn(descriptor)
        mv.visitInsn(Opcodes.ACONST_NULL) // ret is null
        mv.visitVarInsn(Opcodes.ALOAD, exceptionSlot) // th

        mv.visitMethodInsn(
            Opcodes.INVOKESTATIC,
            exitClass,
            exitMethod,
            "(JLjava/lang/Class;Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Throwable;)V",
            false
        )

        // Rethrow
        mv.visitVarInsn(Opcodes.ALOAD, exceptionSlot)
        mv.visitInsn(Opcodes.ATHROW)

        mv.visitMaxs(0, 0)
        mv.visitEnd()
    }

    private fun emitCreateAndPopulateArgsArray(mv: MethodVisitor, argumentTypes: Array<Type>, isStatic: Boolean) {
        mv.visitIntInsn(Opcodes.BIPUSH, argumentTypes.size)
        mv.visitTypeInsn(Opcodes.ANEWARRAY, "java/lang/Object")

        var slot = if (isStatic) 0 else 1
        for (i in argumentTypes.indices) {
            val type = argumentTypes[i]
            mv.visitInsn(Opcodes.DUP)
            mv.visitIntInsn(Opcodes.BIPUSH, i)

            mv.visitVarInsn(type.getOpcode(Opcodes.ILOAD), slot)
            slot += type.size

            emitBox(mv, type)

            mv.visitInsn(Opcodes.AASTORE)
        }
    }

    private fun emitBox(mv: MethodVisitor, type: Type) {
        when (type.sort) {
            Type.BOOLEAN -> mv.visitMethodInsn(INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false)
            Type.BYTE -> mv.visitMethodInsn(INVOKESTATIC, "java/lang/Byte", "valueOf", "(B)Ljava/lang/Byte;", false)
            Type.CHAR -> mv.visitMethodInsn(INVOKESTATIC, "java/lang/Character", "valueOf", "(C)Ljava/lang/Character;", false)
            Type.SHORT -> mv.visitMethodInsn(INVOKESTATIC, "java/lang/Short", "valueOf", "(S)Ljava/lang/Short;", false)
            Type.INT -> mv.visitMethodInsn(INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false)
            Type.FLOAT -> mv.visitMethodInsn(INVOKESTATIC, "java/lang/Float", "valueOf", "(F)Ljava/lang/Float;", false)
            Type.LONG -> mv.visitMethodInsn(INVOKESTATIC, "java/lang/Long", "valueOf", "(J)Ljava/lang/Long;", false)
            Type.DOUBLE -> mv.visitMethodInsn(INVOKESTATIC, "java/lang/Double", "valueOf", "(D)Ljava/lang/Double;", false)
        }
    }

    private fun getNextAvailableSlot(argumentTypes: Array<Type>, isStatic: Boolean): Int {
        var slot = if (isStatic) 0 else 1
        for (type in argumentTypes) {
            slot += type.size
        }
        return slot
    }

    private fun getFrameType(type: Type): Any {
        return when (type.sort) {
            Type.BOOLEAN, Type.BYTE, Type.CHAR, Type.SHORT, Type.INT -> Opcodes.INTEGER
            Type.FLOAT -> Opcodes.FLOAT
            Type.LONG -> Opcodes.LONG
            Type.DOUBLE -> Opcodes.DOUBLE
            Type.OBJECT, Type.ARRAY -> type.internalName
            else -> throw IllegalArgumentException("Unsupported type sort: ${type.sort}")
        }
    }

    private fun String.parseClassMethod(): Pair<String, String> {
        val split = lastIndexOf('.')
        if (split < 0) {
            throw IllegalArgumentException(
                "Unable to find class and method name: malformed string \"$this\"")
        }
        return substring(0, split).replace('.', '/') to substring(split + 1)
    }
}
