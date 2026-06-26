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

import static com.android.ravenwood.common.RavenwoodInternalUtils.RAVENWOOD_VERBOSE_LOGGING;
import static com.android.ravenwood.common.RavenwoodInternalUtils.getRavenwoodRuntimePath;

import android.util.Log;

import androidx.annotation.VisibleForTesting;

import com.android.ravenwood.RavenwoodRuntimeNative;
import com.android.ravenwood.common.RavenwoodInternalUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A class to manage the core default system properties of the Ravenwood environment.
 * <p>
 * For details about how system properties are initialized and overridden, see:
 * {@code $ANDROID_BUILD_TOP/frameworks/base/ravenwood/doc/Ravenwood-sysprops.md}
 */
public class RavenwoodSystemProperties {
    private static final String TAG = RavenwoodInternalUtils.TAG;

    /** We pull in properties from this file. */
    private static final String RAVENWOOD_BUILD_PROP = "ravenwood-data/ravenwood-build.prop";

    /** This is the actual build.prop we use to build the device (contents depends on lunch). */
    private static final String DEVICE_BUILD_PROP = "ravenwood-data/build.prop";

    /** The default values. */
    static final Map<String, String> sDefaultValues = new HashMap<>();

    static final Set<String> sReadableKeys = new HashSet<>();
    static final Set<String> sWritableKeys = new HashSet<>();

    private static final String[] PARTITIONS = {
            "bootimage",
            "odm",
            "oem",
            "product",
            "system",
            "system_ext",
            "vendor",
            "vendor_dlkm",
    };

    static Map<String, String> readProperties(String propFile) {
        // Use an ordered map just for cleaner dump log.
        try {
            return readProperties(Files.readAllLines(Path.of(propFile)));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static Map<String, String> readProperties(List<String> propLines) {
        if (propLines == null || propLines.isEmpty()) {
            return new HashMap<>();
        }
        // Use an ordered map just for cleaner dump log.
        final Map<String, String> ret = new LinkedHashMap<>();
        propLines.stream()
                .map(String::trim)
                .filter(s -> !s.startsWith("#"))
                .map(s -> s.split("\\s*=\\s*", 2))
                .filter(a -> a.length == 2 && a[1].length() > 0)
                .forEach(a -> ret.put(a[0], a[1]));
        return ret;
    }

    /**
     * Load default sysprops from {@link #RAVENWOOD_BUILD_PROP}. We also pull in
     * certain properties from the acutual device's build.prop {@link #DEVICE_BUILD_PROP} too.
     *
     * More info about property file loading: system/core/init/property_service.cpp
     * In the following logic, the only partition we would need to consider is "system",
     * since we only read from system-build.prop
     */
    static void initialize() {
        var runtimePath = getRavenwoodRuntimePath();
        var ravenwoodProps = readProperties(runtimePath + RAVENWOOD_BUILD_PROP);
        var deviceProps = readProperties(runtimePath + DEVICE_BUILD_PROP);

        // TODO(b/450069205): Use of "exists" is a bad recipe for incremental builds... Make sure
        // ravenwood.go empties it if not specified.
        final var perTestSyspropFle = RavenwoodEnvironment.getInstance().perTestSyspropFile();
        var testProps = Files.exists(Path.of(perTestSyspropFle)) ? readProperties(perTestSyspropFle)
                : new HashMap<String, String>();

        Log.i(TAG, "Default system properties:");
        ravenwoodProps.forEach((key, origValue) -> {
            final String value;

            if (origValue.startsWith("$$$")) {
                // If a value starts with "$$$", then:
                // - If it's "$$$r", the key is allowed to read.
                // - If it's "$$$w", the key is allowed to write.
                // - Otherwise, it's a reference to the device-side value.
                // In case of $$$r and $$$w, if the key ends with a '.', then it'll be treaded
                // as a prefix match.
                var deviceKey = origValue.substring(3);
                if ("r".equals(deviceKey)) {
                    sReadableKeys.add(key);
                    Log.i(TAG, key + " (readable)");
                    return;
                } else if ("w".equals(deviceKey)) {
                    sWritableKeys.add(key);
                    Log.i(TAG, key + " (writable)");
                    return;
                }

                var deviceValue = deviceProps.get(deviceKey);
                if (deviceValue == null) {
                    throw new RuntimeException("Failed to initialize system properties. Key '"
                            + deviceKey + "' doesn't exist in the device side build.prop");
                }
                value = deviceValue;
            } else {
                value = origValue;
            }
            Log.i(TAG, key + "=" + value);
            sDefaultValues.put(key, value);
        });

        // Copy ro.product.* and ro.build.* to all partitions, just in case
        // We don't want to log these because these are just a lot of duplicate values
        for (var entry : Set.copyOf(sDefaultValues.entrySet())) {
            var key = entry.getKey();
            if (key.startsWith("ro.product.") || key.startsWith("ro.build.")) {
                var name = key.substring(3);
                for (String partition : PARTITIONS) {
                    var newKey = "ro." + partition + "." + name;
                    if (!sDefaultValues.containsKey(newKey)) {
                        sDefaultValues.put(newKey, entry.getValue());
                    }
                }
            }
        }

        Log.i(TAG, "Per-test properties:");
        testProps.forEach((key, origValue) -> {
            Log.i(TAG, key + "=" + origValue);
            sDefaultValues.put(key, origValue);
        });

        readFromJavaProperties(sDefaultValues);

        Log.i(TAG, "Env override properties:");
        var envOverride = RavenwoodEnvironment.getInstance().getArrayEnvVar(
                "RAVENWOOD_SYSPROP_OVERRIDE");
        var envProps = readProperties(Arrays.asList(envOverride));

        envProps.forEach((key, origValue) -> {
            Log.i(TAG, key + "=" + origValue);
            sDefaultValues.put(key, origValue);
        });

        Log.i(TAG, "Done reading properties");

        if (RAVENWOOD_VERBOSE_LOGGING) {
            // Dump all properties for local debugging.
            Log.v(TAG, "All system properties:");
            for (var key : sDefaultValues.keySet().stream().sorted().toList()) {
                Log.v(TAG, "" + key + "=" + sDefaultValues.get(key));
            }
        }

        sDefaultValues.forEach((k, v) -> {
            // Actually set the system properties
            RavenwoodRuntimeNative.setSystemProperty(k, v);

            // Also set it to Java properties, so we can access them without
            // using Android APIs.
            // TODO: We should intercept SystemProperties.set() and do it too.
            System.setProperty("android.ravenwood.prop." + k, v);
        });
    }

    private static boolean checkAllowedInner(String key, Set<String> allowed) {
        if (allowed.contains(key)) {
            return true;
        }

        // Also search for a prefix match.
        for (var k : allowed) {
            if (k.endsWith(".") && key.startsWith(k)) {
                return true;
            }
        }
        return false;
    }

    private static boolean checkAllowed(String key, Set<String> allowed) {
        return checkAllowedInner(key, allowed) || checkAllowedInner(getKeyRoot(key), allowed);
    }

    private static boolean isKeyReadable(String key) {
        // All core values should be readable
        if (sDefaultValues.containsKey(key)) {
            return true;
        }
        // Any keys starting with "ravenwood." are readable. (but not writable.)
        if (key.startsWith("ravenwood.")) {
            return true;
        }
        if (checkAllowed(key, sReadableKeys)) {
            return true;
        }
        // All writable keys are also readable
        return isKeyWritable(key);
    }

    private static boolean isKeyWritable(String key) {
        return checkAllowed(key, sWritableKeys);
    }

    static boolean isKeyAccessible(String key, boolean write) {
        return write ? isKeyWritable(key) : isKeyReadable(key);
    }

    /**
     * Return the "root" of the given property key, stripping away any modifier prefix such as
     * {@code ro.} or {@code persist.}.
     */
    private static String getKeyRoot(String key) {
        if (key.startsWith("ro.")) {
            return key.substring(3);
        } else if (key.startsWith("persist.")) {
            return key.substring(8);
        } else {
            return key;
        }
    }

    @VisibleForTesting
    public static void overrideWithJavaProperties(Map<String, String> props, String prefix) {
        // Look for Java system properties that start with prefix, and set the value to the map.
        // For example, if the prefix is "xxx.", and properties "xxx.a=1" and "xxx.b=2" are set,
        // then it'll store "a" -> "1" and "b" -> "2" to the map.
        System.getProperties().forEach((key, value) -> {
            var k = key.toString();
            if (k.startsWith(prefix)) {
                props.put(k.substring(prefix.length()), value.toString());
            }
        });
    }

    /**
     * Read all properties from the java property file "ravenwood.properties" and make them
     * available as Android SystemProperties.
     */
    private static void readFromJavaProperties(Map<String, String> defaultValues) {
        try (var is = RavenwoodSystemProperties.class.getClassLoader()
                .getResourceAsStream("ravenwood.properties")) {
            if (is != null) {
                var props = new java.util.Properties();
                props.load(is);
                Log.i(TAG, "Per-test from ravenwood.properties");
                for (String key : props.stringPropertyNames()) {
                    String value = props.getProperty(key);
                    Log.i(TAG, key + "=" + value);
                    defaultValues.put(key, value);
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
