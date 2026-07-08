/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.i18n.timezone;

import com.android.ravenwood.common.RavenwoodInternalUtils;

import java.io.File;
import java.io.IOException;

/**
 * Re-implementation of libcore's TimeZoneDataFiles for Ravenwood.
 * Redirect several file paths to Ravenwood specific locations.
 */
public final class TimeZoneDataFiles {
    private TimeZoneDataFiles() {}

    private static File getFlatFile(String fileName) {
        File dataDir = new File(RavenwoodInternalUtils.getRavenwoodRuntimePath(), "tzdata");
        File file = new File(dataDir, fileName);
        if (!file.exists()) {
            throw new IllegalStateException(
                    "Timezone data file not found: " + file.getAbsolutePath());
        }
        return file;
    }

    public static String[] getTimeZoneFilePaths(String fileName) {
        return new String[] { getTimeZoneModuleTzFile(fileName) };
    }

    public static String getTimeZoneModuleTzFile(String fileName) {
        return getFlatFile(fileName).getAbsolutePath();
    }

    public static String getTimeZoneModuleTzVersionFile() {
        return getTimeZoneModuleTzFile(TzDataSetVersion.DEFAULT_FILE_NAME);
    }

    public static TzDataSetVersion readTimeZoneModuleVersion()
            throws IOException, TzDataSetVersion.TzDataSetException {
        String tzVersionFileName = getTimeZoneModuleTzFile(TzDataSetVersion.DEFAULT_FILE_NAME);
        return TzDataSetVersion.readFromFile(new File(tzVersionFileName));
    }

    public static String getTimeZoneModuleFile(String fileName) {
        return getFlatFile(fileName).getAbsolutePath();
    }

    public static String getSystemTzFile(String fileName) {
        return getFlatFile(fileName).getAbsolutePath();
    }

    public static String getSystemIcuFile(String fileName) {
        return "/system/usr/icu/" + fileName;
    }
}
