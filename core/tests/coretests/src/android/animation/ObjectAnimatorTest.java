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

import android.content.Context;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ObjectAnimatorTest {

    @Test
    public void getNameForTrace_withObjectTarget_returnsClassNameAndProperty() {
        Object target = new Object();
        ObjectAnimator anim = ObjectAnimator.ofFloat(target, "alpha", 0f, 1f);
        assertEquals("animator:Object:alpha", anim.getNameForTrace());
    }

    @Test
    public void getNameForTrace_withNullTarget_returnsOnlyProperty() {
        ObjectAnimator animNull = ObjectAnimator.ofFloat(null, "alpha", 0f, 1f);
        assertEquals("animator:alpha", animNull.getNameForTrace());
    }

    @Test
    public void getNameForTrace_withViewTarget_returnsViewNameAndId() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        View view = new View(context);
        view.setId(android.R.id.content);

        ObjectAnimator anim = ObjectAnimator.ofFloat(view, "translationX", 0f, 1f);
        assertEquals("animator:View(id/content):translationX", anim.getNameForTrace());
    }
}
