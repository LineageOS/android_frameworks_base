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

/**
 * Model class representing a parsed test target (module, class, and method).
 */
public class TestTarget {
    public final String mModuleName;
    public final String mClassName; // Nullable
    public final String mMethodName; // Nullable

    /**
     * Constructs a new TestTarget.
     *
     * @param moduleName The name of the test module.
     * @param className The name of the test class (optional, nullable).
     * @param methodName The name of the test method (optional, nullable).
     */
    public TestTarget(String moduleName, String className, String methodName) {
        mModuleName = moduleName;
        mClassName = className;
        mMethodName = methodName;
    }

    /**
     * Parses a raw command-line target string (e.g. MODULE:CLASS#METHOD).
     *
     * @param arg The raw target string.
     * @return The parsed TestTarget object.
     */
    public static TestTarget parse(String arg) {
        String moduleName;
        String className = null;
        String methodName = null;

        int colon = arg.indexOf(':');
        if (colon == -1) {
            moduleName = arg;
        } else {
            moduleName = arg.substring(0, colon);
            String classAndMethod = arg.substring(colon + 1);
            int hash = classAndMethod.indexOf('#');
            if (hash == -1) {
                className = classAndMethod;
            } else {
                className = classAndMethod.substring(0, hash);
                methodName = classAndMethod.substring(hash + 1);
            }
        }
        return new TestTarget(moduleName, className, methodName);
    }
}
