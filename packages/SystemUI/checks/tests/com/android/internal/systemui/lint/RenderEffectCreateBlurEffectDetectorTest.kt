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

package com.android.internal.systemui.lint

import com.android.tools.lint.checks.infrastructure.TestFiles
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Issue
import org.junit.Test

class RenderEffectCreateBlurEffectDetectorTest : SystemUILintDetectorTest() {

    override fun getDetector(): Detector = RenderEffectCreateBlurEffectDetector()

    override fun getIssues(): List<Issue> = listOf(RenderEffectCreateBlurEffectDetector.ISSUE)

    private val renderEffectStub = TestFiles.java(
        """
        package android.graphics;

        public class RenderEffect {
            public static RenderEffect createBlurEffect(float radiusX, float radiusY,
                android.graphics.Shader.TileMode edgeTreatment) {
                return null;
            }
            public static RenderEffect createColorFilterEffect(
                android.graphics.ColorFilter colorFilter) {
                return null;
            }
        }
        """
    ).indented()

    private val wrapperRenderEffectStub = TestFiles.java(
        """
        package com.android.systemui.blur;

        public class RenderEffect {
            public static RenderEffect createBlurEffect(float radiusX, float radiusY,
                android.graphics.Shader.TileMode edgeTreatment) {
                return null;
            }
        }
        """
    ).indented()

    @Test
    fun testDirectCreateBlurEffectCall() {
        lint()
            .files(
                TestFiles.java(
                    """
                    package test.pkg;

                    import android.graphics.RenderEffect;

                    public class TestClass {
                        public void bind() {
                            RenderEffect.createBlurEffect(10f, 10f, null);
                        }
                    }
                    """
                ).indented(),
                renderEffectStub,
                *androidStubs
            )
            .issues(RenderEffectCreateBlurEffectDetector.ISSUE)
            .run()
            .expect(
                """
                src/test/pkg/TestClass.java:7: Warning: Avoid using android.graphics.RenderEffect.createBlurEffect directly. Please use the RenderEffect wrapper in com.android.systemui.blur package if you care about tracing. [RenderEffectCreateBlurEffect]
                        RenderEffect.createBlurEffect(10f, 10f, null);
                                     ~~~~~~~~~~~~~~~~
                0 errors, 1 warnings
                """
            )
    }

    @Test
    fun testSuppressCreateBlurEffectCall() {
        lint()
            .files(
                TestFiles.java(
                    """
                    package test.pkg;

                    import android.graphics.RenderEffect;

                    @SuppressWarnings("RenderEffectCreateBlurEffect")
                    public class TestClass {
                        public void bind() {
                            RenderEffect.createBlurEffect(10f, 10f, null);
                        }
                    }
                    """
                ).indented(),
                renderEffectStub,
                *androidStubs
            )
            .issues(RenderEffectCreateBlurEffectDetector.ISSUE)
            .run()
            .expectClean()
    }

    @Test
    fun testOtherRenderEffectMethodNoWarning() {
        lint()
            .files(
                TestFiles.java(
                    """
                    package test.pkg;

                    import android.graphics.RenderEffect;

                    public class TestClass {
                        public void bind() {
                            RenderEffect.createColorFilterEffect(null);
                        }
                    }
                    """
                ).indented(),
                renderEffectStub,
                *androidStubs
            )
            .issues(RenderEffectCreateBlurEffectDetector.ISSUE)
            .run()
            .expectClean()
    }

    @Test
    fun testWrapperRenderEffectCreateBlurEffectNoWarning() {
        lint()
            .files(
                TestFiles.java(
                    """
                    package test.pkg;

                    import com.android.systemui.blur.RenderEffect;

                    public class TestClass {
                        public void bind() {
                            RenderEffect.createBlurEffect(10f, 10f, null);
                        }
                    }
                    """
                ).indented(),
                wrapperRenderEffectStub,
                *androidStubs
            )
            .issues(RenderEffectCreateBlurEffectDetector.ISSUE)
            .run()
            .expectClean()
    }
}
