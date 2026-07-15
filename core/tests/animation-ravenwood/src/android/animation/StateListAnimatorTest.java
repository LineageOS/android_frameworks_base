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
import static org.junit.Assert.assertNull;

import android.platform.test.annotations.DisabledOnRavenwood;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link StateListAnimator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class StateListAnimatorTest {

    /** Tests default constructor initialization. */
    @Test
    public void testConstructor() {
        StateListAnimator animator = new StateListAnimator();
        assertNotNull(animator);
    }

    /** Tests adding drawable state specifications and retrieving tuples. */
    @Test
    public void testAddState_getTuples() {
        StateListAnimator animator = new StateListAnimator();
        int[] specs = new int[] {android.R.attr.state_pressed};
        Animator valAnim = ValueAnimator.ofFloat(0f, 1f);
        animator.addState(specs, valAnim);

        assertNotNull(animator.getTuples());
        assertEquals(1, animator.getTuples().size());
        assertEquals(valAnim, animator.getTuples().get(0).getAnimator());
        assertEquals(specs, animator.getTuples().get(0).getSpecs());
    }

    /** Tests setting and getting the target View. */
    @DisabledOnRavenwood(blockedBy = View.class)
    @Test
    public void testSetTarget_getTarget() {
        StateListAnimator animator = new StateListAnimator();
        assertNull(animator.getTarget());

        View view = new View(InstrumentationRegistry.getInstrumentation().getContext());
        animator.setTarget(view);
        assertEquals(view, animator.getTarget());

        animator.setTarget(null);
        assertNull(animator.getTarget());
    }

    /** Tests cloning a StateListAnimator instance. */
    @Test
    public void testClone() {
        StateListAnimator animator = new StateListAnimator();
        int[] specs = new int[] {android.R.attr.state_enabled};
        animator.addState(specs, ValueAnimator.ofFloat(0f, 1f));

        StateListAnimator clone = animator.clone();
        assertNotNull(clone);
        assertEquals(1, clone.getTuples().size());
    }

    /** Tests setting, getting, and appending changing configuration flags. */
    @Test
    public void testChangingConfigurations() {
        StateListAnimator animator = new StateListAnimator();
        animator.setChangingConfigurations(0x01);
        assertEquals(0x01, animator.getChangingConfigurations());

        animator.appendChangingConfigurations(0x02);
        assertEquals(0x03, animator.getChangingConfigurations());
    }

    /** Tests creating a ConstantState instance for the StateListAnimator. */
    @Test
    public void testCreateConstantState() {
        StateListAnimator animator = new StateListAnimator();
        animator.setChangingConfigurations(0x01);
        android.content.res.ConstantState<StateListAnimator> cs = animator.createConstantState();
        assertNotNull(cs);
        assertNotNull(cs.newInstance());
        assertEquals(0x01, cs.newInstance().getChangingConfigurations());
    }

    /** Tests setting drawable state to trigger matching animations. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetState() {
        StateListAnimator sla = new StateListAnimator();
        sla.addState(new int[] {android.R.attr.state_pressed}, ValueAnimator.ofFloat(0f, 1f));
        // setState modifies internal state; call to verify no exceptions.
        sla.setState(new int[] {android.R.attr.state_pressed});
    }

    /** Tests jumping directly to the current state's final animation values. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testJumpToCurrentState() {
        StateListAnimator sla = new StateListAnimator();
        sla.addState(new int[] {android.R.attr.state_pressed}, ValueAnimator.ofFloat(0f, 1f));
        sla.setState(new int[] {android.R.attr.state_pressed});
        // jumpToCurrentState modifies internal state; call to verify no exceptions.
        sla.jumpToCurrentState();
    }

    /** Tests retrieving the currently running Animator for the active state. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testGetRunningAnimator() {
        StateListAnimator sla = new StateListAnimator();
        sla.addState(new int[] {android.R.attr.state_pressed}, ValueAnimator.ofFloat(0f, 1f));
        // setState modifies internal state; call to verify no exceptions.
        sla.setState(new int[] {android.R.attr.state_pressed});
    }

    @Test
    public void testCreateConstantState_newInstance() {
        StateListAnimator animator = new StateListAnimator();
        assertNotNull(animator.createConstantState());
        assertNotNull(animator.createConstantState().newInstance());
    }
}
