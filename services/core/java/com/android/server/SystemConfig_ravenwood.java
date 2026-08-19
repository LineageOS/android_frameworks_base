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
package com.android.server;

import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.Xml;

import com.android.modules.utils.ravenwood.RavenwoodHelper;

import org.xmlpull.v1.XmlPullParser;

import java.io.File;

/**
 * Ravenwood redirection companion class for {@link SystemConfig}.
 */
@RavenwoodKeepWholeClass
public class SystemConfig_ravenwood {
    private static final int ALLOW_ALL = ~0;

    /**
     * Called by {@link SystemConfig#isSystemProcess()}.
     *
     * On Ravenwood, SystemConfig is accessed by host unit tests running as the test process.
     */
    static boolean isSystemProcess() {
        return true;
    }

    /**
     * Called by {@link SystemConfig#readAllPermissionsFromXml()}.
     *
     * Reads only core platform XMLs from the merged Ravenwood runtime sysconfig directory:
     * - {@code <ravenwood-runtime>/sysconfig/}
     */
    static void readAllPermissionsFromXml(SystemConfig instance) {
        final XmlPullParser parser = Xml.newPullParser();
        String runtimePath = RavenwoodHelper.getRavenwoodRuntimePath();

        instance.readPermissions(parser, new File(runtimePath, "sysconfig"), ALLOW_ALL);
    }

    /**
     * Called by {@link SystemConfig#readPublicNativeLibrariesList()}.
     *
     * Reads core native public libraries from:
     * - {@code <ravenwood-runtime>/ravenwood-data/public.libraries.txt}
     */
    static void readPublicNativeLibrariesList(SystemConfig instance) {
        String runtimePath = RavenwoodHelper.getRavenwoodRuntimePath();
        File listFile = new File(runtimePath, "ravenwood-data/public.libraries.txt");
        instance.readPublicLibrariesListFile(listFile);
    }
}
