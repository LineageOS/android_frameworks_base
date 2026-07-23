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

public class TestScannerTest {

    @Test
    public void testMatchesClassOrPackage_nullTarget() {
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.AutofillValueTest", null))
                .isTrue();
    }

    @Test
    public void testMatchesClassOrPackage_exactClass() {
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.AutofillValueTest",
                "android.view.autofill.AutofillValueTest")).isTrue();

        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.AutofillValueTest",
                "android.view.autofill.AutofillValueTes")).isFalse();
    }

    @Test
    public void testMatchesClassOrPackage_classSuffix() {
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.AutofillValueTest",
                "AutofillValueTest")).isTrue();

        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.AutofillValueTest",
                "AutofillValueTes")).isFalse();
    }

    @Test
    public void testMatchesClassOrPackage_packageMatch() {
        // Matches classes directly under package
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.AutofillValueTest",
                "android.view.autofill")).isTrue();

        // Matches classes in subpackages
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.subpackage.SubTest",
                "android.view.autofill")).isTrue();

        // Matches package with trailing dot
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.AutofillValueTest",
                "android.view.autofill.")).isTrue();

        // Matches partial package path
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofill.AutofillValueTest",
                "view.autofill")).isTrue();
    }

    @Test
    public void testMatchesClassOrPackage_nonMatchingPackage() {
        // Different package
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.cts.ViewTest",
                "android.view.autofill")).isFalse();

        // Package prefix matching similar package name should be false
        // (e.g. autofilled vs autofill)
        assertThat(TestScanner.matchesClassOrPackage(
                "android.view.autofilled.OtherTest",
                "android.view.autofill")).isFalse();
    }
}
