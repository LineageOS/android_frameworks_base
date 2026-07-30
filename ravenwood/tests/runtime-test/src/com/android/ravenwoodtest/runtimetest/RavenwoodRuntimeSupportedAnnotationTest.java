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
package com.android.ravenwoodtest.runtimetest;

import static com.google.common.truth.Truth.assertThat;

import android.ravenwood.annotation.RavenwoodIgnore;
import android.ravenwood.annotation.RavenwoodKeep;
import android.ravenwood.annotation.RavenwoodRedirect;
import android.ravenwood.annotation.RavenwoodSupported;
import android.ravenwood.annotation.RavenwoodSupported.RavenwoodProvidingImplementation;

import org.junit.Test;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * Test to verify {@link android.ravenwood.annotation.RavenwoodSupported}
 * and {@link RavenwoodProvidingImplementation} are used correctly.
 */
public class RavenwoodRuntimeSupportedAnnotationTest {

    /** Ravenwood annotations that mark methods as "available"  */
    private static final ArrayList<Class<? extends Annotation>> RAVENWOOD_AVAILABLE_ANNOTS =
            new ArrayList<>();
    static {
        RAVENWOOD_AVAILABLE_ANNOTS.add(RavenwoodKeep.class);
        RAVENWOOD_AVAILABLE_ANNOTS.add(RavenwoodRedirect.class);
        RAVENWOOD_AVAILABLE_ANNOTS.add(RavenwoodIgnore.class);
        // We need to use the HostStubGenProcessedAsSubstitute annotation for RavenwoodReplace,
        // because the method to be replaced will actually be removed, losing the annotation.
        RAVENWOOD_AVAILABLE_ANNOTS.add(getSubstituteAnnotation() /* RavenwoodReplace */);
    }

    /** Test if a method has any of {@link #RAVENWOOD_AVAILABLE_ANNOTS}. */
    private static final Predicate<Method> sWithAvailableAnnotation = (m) -> {
        for (var annot : RAVENWOOD_AVAILABLE_ANNOTS) {
            if (m.getAnnotation(annot) != null) {
                return true;
            }
        }
        return false;
    };

    private static final Predicate<Method> sAllMethods = (m) -> true;

    @Test
    public void testContext() throws Exception {
        check("android.content.Context", "android.app.ContextImpl",
                // Compare to methods with @RavenwoodKeep, etc
                sWithAvailableAnnotation
        );
    }

    @Test
    public void testPackageManager() throws Exception {
        check("android.content.pm.PackageManager", "android.app.ApplicationPackageManager",
                // Compare to methods with @RavenwoodKeep, etc
                sWithAvailableAnnotation
        );
    }

    @Test
    public void testContentResolver() throws Exception {
        check("android.content.ContentResolver",
                "android.app.ContextImpl$ApplicationContentResolver",
                // Compare to methods with @RavenwoodKeep, etc
                sWithAvailableAnnotation
        );
    }

    @Test
    public void testPermissionEnforcer() throws Exception {
        check("android.os.PermissionEnforcer",
                "android.platform.test.ravenwood.RavenwoodPermissionEnforcer",
                sAllMethods // RavenwoodPermissionEnforcer doesn't use @RavenwoodKeep, etc
        );
    }

    @SuppressWarnings("unchecked")
    private static Class<? extends Annotation> getSubstituteAnnotation() {
        try {
            return (Class<? extends Annotation>) Class.forName(
                    "com.android.hoststubgen.hosthelper.HostStubGenProcessedAsSubstitute");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void check(String baseClass, String subclass,
            Predicate<Method> methodFilter) throws Exception {
        check(Class.forName(baseClass), Class.forName(subclass), methodFilter);
    }

    /** Build a simple method signature. (method name + arg types only) */
    private static String getMethodSignature(Method method) {
        var sb = new StringBuilder();

        sb.append(method.getName());

        sb.append("(");
        for (var p : method.getParameterTypes()) {
            sb.append(p.getName());
            sb.append(",");
        }
        sb.append(")");

        return sb.toString();
    }


    /** Return all methods (including super and interfaces' ones) from a given type. */
    private static List<Method> findAllMethods(Class<?> cls) {
        var ret = new ArrayList<Method>();
        collectAllMethods(cls, ret);
        return ret;
    }

    /** Collect methods from a given type into {@code methods}. */
    private static void collectAllMethods(Class<?> cls, List<Method> methods) {
        if (cls == null || cls == Object.class) {
            return;
        }
        Arrays.stream(cls.getDeclaredMethods())
                .filter(m -> !Modifier.isStatic(m.getModifiers()) && !m.isSynthetic())
                .forEach(methods::add);

        // Collect super methods.
        collectAllMethods(cls.getSuperclass(), methods);

        // Collect interface methods.
        for (var i : cls.getInterfaces()) {
            collectAllMethods(i, methods);
        }
    }

    /**
     * Find methods declared in {@code subclass} that's also in its super class.
     */
    private static List<String> findOverridingMethods(Class<?> subclass,
            List<Method> superMethods, Predicate<Method> methodFilter) {
        var ret = new ArrayList<String>();
        for (var m : superMethods) {
            try {
                var override = subclass.getDeclaredMethod(m.getName(), m.getParameterTypes());
                if (methodFilter.test(override)) {
                    ret.add(getMethodSignature(override));
                }
            } catch (NoSuchMethodException e) {
                // Not overridden
            }
        }
        return ret;
    }

    /**
     * Actual test method
     * @param baseClass target (base) class
     * @param subclass subclass that provides the implementation.
     */
    private static void check(Class<?> baseClass, Class<?> subclass,
            Predicate<Method> methodFilter) {
        // First, check the class's annotation too.
        var anot = subclass.getAnnotation(RavenwoodProvidingImplementation.class);
        assertThat(anot).isNotNull();
        assertThat(anot.target()).isEqualTo(baseClass);

        // List all the methods from the target (== base) class.
        var baseMethods = findAllMethods(baseClass);

        // Extract only methods with @RavenwoodSupported.
        var supportedBaseMethods = baseMethods.stream()
                .filter(m -> m.isAnnotationPresent(RavenwoodSupported.class))
                .map(RavenwoodRuntimeSupportedAnnotationTest::getMethodSignature)
                .sorted()
                .toList();

        var supportedOrKeptBasedMethods = baseMethods.stream()
                .filter(m -> m.isAnnotationPresent(RavenwoodSupported.class)
                        || m.isAnnotationPresent(RavenwoodKeep.class))
                .map(RavenwoodRuntimeSupportedAnnotationTest::getMethodSignature)
                .sorted()
                .toList();


        // Find the implementation methods.
        var overridingMethods = findOverridingMethods(subclass, baseMethods, methodFilter);
        overridingMethods.sort(null);

        // Now check

        // All the @Supported methods in the base class should have corresponding @Keep methods
        // in the subclass.
        assertThat(overridingMethods).containsAtLeastElementsIn(supportedBaseMethods);

        // All the @Keep methods in the subclass should have corresponding methods in the base
        // class with either @Supported or @Keep.
        assertThat(supportedOrKeptBasedMethods).containsAtLeastElementsIn(overridingMethods);
    }
}
