/*
 * Copyright (C) 2024 The Android Open Source Project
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
package android.platform.test.ravenwood;

/**
 * Class to host all the JNI methods used in ravenwood runtime.
 */
public class RavenwoodRuntimeNative {
    private RavenwoodRuntimeNative() {
    }

    public static native void reloadNativeLibrary(String libFile);

    public static native boolean isatty(int fd);

    public static native String getSystemProperty(String key);

    public static native boolean setSystemProperty(String key, String value);

    public static native boolean removeSystemProperty(String key);

    public static native int getAndroidUidForName(String name);

    public static void clearSystemProperties() {
        removeSystemProperty(null);
    }
}
