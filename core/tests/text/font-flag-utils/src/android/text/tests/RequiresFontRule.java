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

package android.text.tests;

import android.graphics.fonts.Font;
import android.graphics.fonts.FontFileUtil;
import android.graphics.fonts.SystemFonts;

import org.junit.Assume;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * JUnit Rule to skip tests if the required font is not present or has a mismatching version.
 */
public class RequiresFontRule implements TestRule {

    private static Map<String, String> sFontVersionMap = null;

    private static synchronized String getVersionString(String psName) {
        if (sFontVersionMap == null) {
            Map<String, String> versionMap = new HashMap<>();
            for (Font font : SystemFonts.getAvailableFonts()) {
                final ByteBuffer buffer = font.getBuffer();
                final int index = font.getTtcIndex();
                final String name = FontFileUtil.getPostScriptName(buffer, index);

                if (name == null) {
                    continue;
                }

                long rawRevision = FontFileUtil.getRevision(buffer, index);
                double revision = rawRevision / 65536.0;
                String formattedVersion = String.format(Locale.US, "%.3f", revision);
                versionMap.put(name, formattedVersion);
            }
            sFontVersionMap = Collections.unmodifiableMap(versionMap);
        }
        return sFontVersionMap.get(psName);
    }

    @Override
    public Statement apply(Statement base, Description description) {
        return new Statement() {
            @Override
            public void evaluate() throws Throwable {
                RequiresFont annotation = description.getAnnotation(RequiresFont.class);
                if (annotation == null) {
                    // Method level annotation not found, check class level
                    annotation = description.getTestClass().getAnnotation(RequiresFont.class);
                }

                if (annotation != null) {
                    String targetPostScriptName = annotation.postScriptName();
                    String targetVersion = annotation.version();

                    String formattedVersion = getVersionString(targetPostScriptName);

                    Assume.assumeTrue(
                            "Font not found: " + targetPostScriptName,
                            formattedVersion != null
                    );
                    Assume.assumeTrue(
                            "Font version mismatch for " + targetPostScriptName
                                    + ". Expected: " + targetVersion
                                    + ", Found: " + formattedVersion,
                            targetVersion.equals(formattedVersion)
                    );
                }

                base.evaluate();
            }
        };
    }
}
