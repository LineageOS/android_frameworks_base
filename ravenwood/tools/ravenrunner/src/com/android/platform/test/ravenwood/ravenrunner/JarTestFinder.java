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

package com.android.platform.test.ravenwood.ravenrunner;

import junit.framework.TestCase;

import org.junit.runners.Suite.SuiteClasses;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public class JarTestFinder {

    /**
     * Finds all test classes in the given JAR file.
     */
    public static List<String> findTestClasses(File jarFile) throws IOException {
        List<String> testClasses = new ArrayList<>();
        URL[] urls = {new URL(String.format("jar:file:%s!/", jarFile.getAbsolutePath()))};
        // Use the current class loader as parent to have access to JUnit etc.
        try (URLClassLoader cl = URLClassLoader.newInstance(
                     urls, JarTestFinder.class.getClassLoader());
                JarFile jar = new JarFile(jarFile)) {

            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (!name.endsWith(".class")) {
                    continue;
                }
                if (name.contains("$")) {
                    continue; // Skip inner classes
                }
                if (name.startsWith("META-INF/")) {
                    continue;
                }

                String className = getClassName(name);
                if (isTestClass(className, cl)) {
                    testClasses.add(className);
                }
            }
        }
        return testClasses;
    }

    private static String getClassName(String fileName) {
        return fileName.substring(0, fileName.length() - 6).replace('/', '.');
    }

    private static boolean isTestClass(String className, ClassLoader cl) {
        try {
            // Pass false to initialize to avoid running static initializers
            Class<?> cls = Class.forName(className, false, cl);
            int modifiers = cls.getModifiers();
            if (Modifier.isStatic(modifiers)
                    || Modifier.isPrivate(modifiers)
                    || Modifier.isProtected(modifiers)
                    || Modifier.isInterface(modifiers)
                    || Modifier.isAbstract(modifiers)) {
                return false;
            }
            return hasJUnitAnnotation(cls);
        } catch (ClassNotFoundException | NoClassDefFoundError | VerifyError
                 | IncompatibleClassChangeError e) {
            // Silently ignore classes that fail to load or resolve
            return false;
        } catch (UnsatisfiedLinkError e) {
            // Also ignore JNI errors during class loading if any
            return false;
        }
    }

    private static boolean hasJUnitAnnotation(Class<?> classObj) {
        var runWith = classObj.getAnnotation(org.junit.runner.RunWith.class);
        if (runWith != null) {
            try {
                Class<? extends org.junit.runner.Runner> runnerClass = runWith.value();
                if ("android.platform.test.ravenwood.RavenwoodAwareTestRunner"
                        .equals(runnerClass.getName())) {
                    return true;
                }
                for (Method m : classObj.getMethods()) {
                    if (m.isAnnotationPresent(org.junit.Test.class)) {
                        return true;
                    }
                }
                return false;
            } catch (TypeNotPresentException | NoClassDefFoundError e) {
                // If the runner class is not present, assume it is a test (e.g. Ravenwood runner)
                return true;
            }
        } else if (!classObj.isAnnotationPresent(org.junit.runner.RunWith.class)) {
            if (classObj.isAnnotationPresent(SuiteClasses.class)) {
                return true;
            }
            for (Method m : classObj.getMethods()) {
                if (m.isAnnotationPresent(org.junit.Test.class)) {
                    return true;
                }
            }
            if (TestCase.class.isAssignableFrom(classObj)) {
                for (Method m : classObj.getDeclaredMethods()) {
                    int modifiers = m.getModifiers();
                    if (Modifier.isPublic(modifiers)
                            && !Modifier.isStatic(modifiers)
                            && m.getName().startsWith("test")) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
