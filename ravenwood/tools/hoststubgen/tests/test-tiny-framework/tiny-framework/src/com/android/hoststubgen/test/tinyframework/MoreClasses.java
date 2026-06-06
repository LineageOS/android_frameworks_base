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
package com.android.hoststubgen.test.tinyframework;

class ThrowClassTest {
    static {
        // This method should be deleted.
        if (true) {
            throw new RuntimeException();
        }
    }

    public int mValue;

    public ThrowClassTest() {
        mValue = 1;
    }

    public int foo() {
        return 2;
    }

    // This method should be kept
    public native void bar();
}

class IgnoreClassTest {
    public static int sValue;

    static {
        sValue = 5;
    }

    public int mValue;

    public IgnoreClassTest() {
        mValue = 1;
    }

    public int foo() {
        return 2;
    }
}
