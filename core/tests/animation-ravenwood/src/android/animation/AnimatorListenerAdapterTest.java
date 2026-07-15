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

package android.animation;

import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link AnimatorListenerAdapter}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AnimatorListenerAdapterTest {

    /** Just make sure all AnimatorListenerAdapter() methods are available. */
    @Test
    public void testAllAdapterMethods() {
        boolean[] called = new boolean[6];
        AnimatorListenerAdapter adapter =
                new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationCancel(Animator animation) {
                        super.onAnimationCancel(animation);
                        called[0] = true;
                    }

                    @Override
                    public void onAnimationEnd(Animator animation) {
                        super.onAnimationEnd(animation);
                        called[1] = true;
                    }

                    @Override
                    public void onAnimationRepeat(Animator animation) {
                        super.onAnimationRepeat(animation);
                        called[2] = true;
                    }

                    @Override
                    public void onAnimationStart(Animator animation) {
                        super.onAnimationStart(animation);
                        called[3] = true;
                    }

                    @Override
                    public void onAnimationPause(Animator animation) {
                        super.onAnimationPause(animation);
                        called[4] = true;
                    }

                    @Override
                    public void onAnimationResume(Animator animation) {
                        super.onAnimationResume(animation);
                        called[5] = true;
                    }
                };

        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        adapter.onAnimationCancel(anim);
        adapter.onAnimationEnd(anim);
        adapter.onAnimationRepeat(anim);
        adapter.onAnimationStart(anim);
        adapter.onAnimationPause(anim);
        adapter.onAnimationResume(anim);

        for (boolean c : called) {
            assertTrue(c);
        }
    }
}
