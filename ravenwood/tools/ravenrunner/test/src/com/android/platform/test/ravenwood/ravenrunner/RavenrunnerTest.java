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

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;

import java.io.File;
import java.net.URL;
import java.util.List;

public class RavenrunnerTest {

    public static boolean sIsStaticInitializerCalled = false;

    @Test
    public void testFindTestClasses() throws Exception {
        URL url = RavenrunnerTest.class.getProtectionDomain().getCodeSource().getLocation();
        File jarFile = new File(url.toURI());

        if (jarFile.isFile() && jarFile.getName().endsWith(".jar")) {
            List<String> testClasses = TestScanner.findTestClasses(
                    jarFile, RavenrunnerTest.class.getClassLoader());
            assertThat(testClasses).contains(RavenrunnerTest.class.getName());
            assertThat(testClasses).doesNotContain(TestScanner.class.getName());
            assertThat(testClasses).doesNotContain(Ravenrunner.class.getName());
            assertThat(sIsStaticInitializerCalled).isFalse();
        } else {
            System.out.println("Test is not running from a JAR file: " + jarFile);
        }
    }

    @Test
    public void testFormatStatusLine() {
        assertThat(Ravenrunner.formatStatusLine(111, 112, 1, 321, 32))
                .isEqualTo("Completed 111/112 classes, 1 running  (321 tests passed, 32 failed)");
        assertThat(Ravenrunner.formatStatusLine(0, 0, 0, 0, 0))
                .isEqualTo("Preparing...");
    }
}
