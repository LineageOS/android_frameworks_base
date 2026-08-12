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

package com.android.hoststubgen.filters

import com.android.hoststubgen.HostStubGenErrors
import com.android.hoststubgen.asm.ClassNodes
import com.android.hoststubgen.utils.ClassPredicate
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.objectweb.asm.tree.AnnotationNode
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.FieldNode
import org.objectweb.asm.tree.MethodNode

class AnnotationBasedFilterTest {
    private val ANNOT_KEEP = "com.android.hoststubgen.test.Keep"
    private val ANNOT_KEEP_CLASS = "com.android.hoststubgen.test.KeepClass"
    private val ANNOT_REMOVE = "com.android.hoststubgen.test.Remove"
    private val ANNOT_PARTIAL = "com.android.hoststubgen.test.PartiallyAllowlisted"

    private val ANNOT_KEEP_DESC = "Lcom/android/hoststubgen/test/Keep;"
    private val ANNOT_KEEP_CLASS_DESC = "Lcom/android/hoststubgen/test/KeepClass;"
    private val ANNOT_REMOVE_DESC = "Lcom/android/hoststubgen/test/Remove;"
    private val ANNOT_PARTIAL_DESC = "Lcom/android/hoststubgen/test/PartiallyAllowlisted;"

    private class TestHostStubGenErrors : HostStubGenErrors() {
        val deferredErrors = mutableListOf<String>()
        val fatalErrors = mutableListOf<String>()

        override fun onDeferrableErrorFound(message: String) {
            deferredErrors.add(message)
        }

        override fun onErrorFound(message: String) {
            fatalErrors.add(message)
        }
    }

    private lateinit var errors: TestHostStubGenErrors
    private lateinit var classNodes: ClassNodes
    private val fallbackFilter = ConstantFilter(FilterPolicy.KeepClass.withReason("fallback"))

    @Before
    fun setUp() {
        errors = TestHostStubGenErrors()
        classNodes = ClassNodes()
    }

    private fun createFilter(
        allowedClasses: ClassPredicate = ClassPredicate.newConstantPredicate(true),
        ensureOutermost: Boolean = false,
        annotationAllowedMembers: OutputFilter = ConstantFilter(FilterPolicy.Remove.withReason("default disallowed")),
    ): AnnotationBasedFilter {
        val filter = AnnotationBasedFilter(
            errors = errors,
            classes = classNodes,
            keepAnnotations_ = setOf(ANNOT_KEEP),
            keepClassAnnotations_ = setOf(ANNOT_KEEP_CLASS),
            throwAnnotations_ = emptySet(),
            throwButSupportedAnnotations_ = emptySet(),
            removeAnnotations_ = setOf(ANNOT_REMOVE),
            ignoreAnnotations_ = emptySet(),
            substituteAnnotations_ = emptySet(),
            redirectAnnotations_ = emptySet(),
            redirectionClassAnnotations_ = emptySet(),
            classLoadHookAnnotations_ = emptySet(),
            partiallyAllowlistedClassAnnotations_ = setOf(ANNOT_PARTIAL),
            keepStaticInitializerAnnotations_ = emptySet(),
            annotationAllowedClassesFilter = allowedClasses,
            ensureOutermostClassAnnotation = ensureOutermost,
            substituteSuffix = "_host",
            fallback = fallbackFilter,
        )
        filter.annotationAllowedMembers = annotationAllowedMembers
        return filter
    }

    private fun addClassNode(name: String, vararg annotDescs: String): ClassNode {
        val cn = ClassNode()
        cn.name = name
        if (annotDescs.isNotEmpty()) {
            cn.visibleAnnotations = annotDescs.map { AnnotationNode(it) }
        }
        classNodes.addClass(cn)
        return cn
    }

    @Test
    fun testDisallowedClassWithAnnotationDefersError() {
        val className = "com/example/DisallowedClass"
        addClassNode(className, ANNOT_KEEP_DESC)

        val filter = createFilter(allowedClasses = ClassPredicate.newConstantPredicate(false))
        val policy = filter.getPolicyForClass(className)

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("is not allowed to have Ravenwood annotations")
        assertThat(policy.policy).isEqualTo(FilterPolicy.KeepClass)
    }

    @Test
    fun testMultipleVisibilityAnnotationsDefersError() {
        val className = "com/example/MultiAnnotClass"
        addClassNode(className, ANNOT_KEEP_DESC, ANNOT_REMOVE_DESC)

        val filter = createFilter(allowedClasses = ClassPredicate.newConstantPredicate(true))
        filter.getPolicyForClass(className)

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("Found more than one visibility annotations")
    }

    @Test
    fun testClassWideAnnotationOnPartiallyAllowlistedClassDefersError() {
        val className = "com/example/PartialClass"
        addClassNode(className, ANNOT_KEEP_CLASS_DESC, ANNOT_PARTIAL_DESC)

        val partialFilter = object : DelegatingFilter(fallbackFilter) {
            override fun getPolicyForClass(className: String): FilterPolicyWithReason {
                return FilterPolicy.AnnotationAllowed.withReason("partially allowed")
            }
        }
        val filter = createFilter(annotationAllowedMembers = partialFilter)
        filter.getPolicyForClass(className)

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("has class wide annotation")
    }

    @Test
    fun testPartiallyAllowlistedAnnotationWithoutAllowedPolicyDefersError() {
        val className = "com/example/NotAllowedPartialClass"
        addClassNode(className, ANNOT_PARTIAL_DESC)

        val filter = createFilter(
            annotationAllowedMembers = ConstantFilter(FilterPolicy.Remove.withReason("disallowed")),
        )
        filter.getPolicyForClass(className)

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("doesn't have 'allow-annotation' policy")
    }

    @Test
    fun testPartiallyAllowlistedClassMissingPartialAnnotationDefersError() {
        val className = "com/example/MissingPartialAnnotClass"
        addClassNode(className, ANNOT_KEEP_DESC)

        val partialFilter = object : DelegatingFilter(fallbackFilter) {
            override fun getPolicyForClass(className: String): FilterPolicyWithReason {
                return FilterPolicy.AnnotationAllowed.withReason("partially allowed")
            }
        }
        val filter = createFilter(annotationAllowedMembers = partialFilter)
        filter.getPolicyForClass(className)

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("must have com.android.hoststubgen.test.PartiallyAllowlisted to use annotations")
    }

    @Test
    fun testMethodInPartiallyAllowlistedClassNotAllowedDefersError() {
        val className = "com/example/PartialMethodClass"
        val cn = addClassNode(className, ANNOT_PARTIAL_DESC)
        val methodNode = MethodNode(0, "unallowedMethod", "()V", null, null)
        methodNode.visibleAnnotations = listOf(AnnotationNode(ANNOT_KEEP_DESC))
        cn.methods = listOf(methodNode)

        val partialFilter = object : DelegatingFilter(fallbackFilter) {
            override fun getPolicyForClass(className: String): FilterPolicyWithReason {
                return FilterPolicy.AnnotationAllowed.withReason("partially allowed")
            }
            override fun getPolicyForMethod(className: String, methodName: String, descriptor: String): FilterPolicyWithReason {
                return FilterPolicy.Remove.withReason("method disallowed")
            }
        }
        val filter = createFilter(annotationAllowedMembers = partialFilter)
        filter.getPolicyForMethod(className, "unallowedMethod", "()V")

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("is not allowed to have Ravenwood annotations. (Class is partially allowlisted.)")
    }

    @Test
    fun testEnsureOutermostClassAnnotationMissingDefersError() {
        val outerClassName = "com/example/OuterClass"
        val innerClassName = "com/example/OuterClass\$InnerClass"

        addClassNode(outerClassName)
        val innerCn = addClassNode(innerClassName, ANNOT_KEEP_DESC)
        innerCn.nestHostClass = outerClassName

        val filter = createFilter(ensureOutermost = true)
        val policy = filter.getPolicyForClass(innerClassName)

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("has annotations(s) but the outer-most class has no annotations")
        assertThat(policy.policy).isEqualTo(FilterPolicy.KeepClass)
    }

    @Test
    fun testEnsureOutermostFieldAnnotationMissingDefersError() {
        val outerClassName = "com/example/OuterClassField"
        val cn = addClassNode(outerClassName)

        val fieldNode = FieldNode(0, "myField", "I", null, null)
        fieldNode.visibleAnnotations = listOf(AnnotationNode(ANNOT_KEEP_DESC))
        cn.fields = listOf(fieldNode)

        val filter = createFilter(ensureOutermost = true)
        filter.getPolicyForField(outerClassName, "myField")

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("Field com.example.OuterClassField.myField has annotations(s) but the (outer-most) class has no annotations")
    }

    @Test
    fun testEnsureOutermostMethodAnnotationMissingDefersError() {
        val outerClassName = "com/example/OuterClassMethod"
        val cn = addClassNode(outerClassName)

        val methodNode = MethodNode(0, "myMethod", "()V", null, null)
        methodNode.visibleAnnotations = listOf(AnnotationNode(ANNOT_KEEP_DESC))
        cn.methods = listOf(methodNode)

        val filter = createFilter(ensureOutermost = true)
        filter.getPolicyForMethod(outerClassName, "myMethod", "()V")

        assertThat(errors.deferredErrors).hasSize(1)
        assertThat(errors.deferredErrors[0]).contains("Method com.example.OuterClassMethod.myMethod()V has annotations(s) but the (outer-most) class has no annotations")
    }
}
