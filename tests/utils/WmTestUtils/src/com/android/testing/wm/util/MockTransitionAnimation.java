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

package com.android.testing.wm.util;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.view.animation.Animation;

import com.android.internal.policy.TransitionAnimation;

public class MockTransitionAnimation {

    /**
     * Create a Transition Animation mock for testing.
     */
    public static TransitionAnimation createMockTransitionAnimation() {
        TransitionAnimation mockAnim = mock(TransitionAnimation.class);
        Animation fakeWinAnim = mock(Animation.class);
        when(fakeWinAnim.getExtensionEdges()).thenReturn(0x0);
        when(mockAnim.loadDefaultAnimationAttr(anyInt(), anyBoolean())).thenReturn(fakeWinAnim);
        when(mockAnim.loadKeyguardExitAnimation(anyInt(), anyBoolean())).thenReturn(fakeWinAnim);
        when(mockAnim.loadKeyguardUnoccludeAnimation(anyInt())).thenReturn(fakeWinAnim);

        return mockAnim;
    }
}
