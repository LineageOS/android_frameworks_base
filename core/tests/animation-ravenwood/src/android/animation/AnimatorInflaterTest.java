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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link AnimatorInflater}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AnimatorInflaterTest {

    @Test
    public void testLoadAnimator() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        Animator anim =
                AnimatorInflater.loadAnimator(
                        context, com.android.frameworks.animationtests.R.anim.test_animator);

        assertNotNull(anim);
        assertTrue(anim instanceof AnimatorSet);
        assertEquals(3, ((AnimatorSet) anim).getChildAnimations().size());
        assertEquals(100L, ((AnimatorSet) anim).getChildAnimations().get(0).getDuration());
        assertEquals(100L, ((AnimatorSet) anim).getChildAnimations().get(1).getDuration());
        assertEquals(100L, ((AnimatorSet) anim).getChildAnimations().get(2).getDuration());
        assertNotNull(anim.clone());
    }

    @Test
    public void testLoadStateListAnimator() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        StateListAnimator sla =
                AnimatorInflater.loadStateListAnimator(
                        context,
                        com.android.frameworks.animationtests.R.anim.test_state_list_animator);
        assertNotNull(sla);
        assertNotNull(sla.createConstantState());
    }
}
