/*
 * Copyright (C) 2018 The Android Open Source Project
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

package android.view.inputmethod;

import static android.view.Display.DEFAULT_DISPLAY;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.AdditionalMatchers.not;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.InsetsController;
import android.view.View;
import android.view.WindowInsetsController;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Duration;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class InputMethodManagerTest {
    private InputMethodManager mImm;

    @Before
    public void setUp() {
        mImm =
                InstrumentationRegistry.getInstrumentation()
                        .getTargetContext()
                        .getSystemService(InputMethodManager.class);
    }

    @Test
    public void testGetImeAnimationDurationOverrides() {
        var mockView = createMockView();
        var mockInsetsController = mockView.getWindowInsetsController();
        var inOrder = inOrder(mockInsetsController);

        when(mockInsetsController.getImeShowAnimationDurationOverride()).thenReturn(345L);
        when(mockInsetsController.getImeHideAnimationDurationOverride()).thenReturn(-1L);
        assertEquals(Duration.ofMillis(345), mImm.getImeShowAnimationDurationOverride(mockView));
        assertNull(mImm.getImeHideAnimationDurationOverride(mockView));

        when(mockInsetsController.getImeShowAnimationDurationOverride()).thenReturn(-1L);
        when(mockInsetsController.getImeHideAnimationDurationOverride()).thenReturn(876L);
        assertNull(mImm.getImeShowAnimationDurationOverride(mockView));
        assertEquals(Duration.ofMillis(876), mImm.getImeHideAnimationDurationOverride(mockView));
    }

    @Test
    public void testSetImeAnimationDurationOverrides() {
        var mockView = createMockView();
        var mockInsetsController = mockView.getWindowInsetsController();
        var inOrder = inOrder(mockInsetsController);

        mImm.setImeShowAnimationDurationOverride(mockView, Duration.ofMillis(500));
        inOrder.verify(mockInsetsController).setImeShowAnimationDurationOverride(500);

        mImm.setImeHideAnimationDurationOverride(mockView, Duration.ofSeconds(2));
        inOrder.verify(mockInsetsController).setImeHideAnimationDurationOverride(2000);

        mImm.setImeShowAnimationDurationOverride(mockView, null);
        inOrder.verify(mockInsetsController)
                .setImeShowAnimationDurationOverride(
                        WindowInsetsController.NO_ANIMATION_DURATION_OVERRIDE);

        mImm.setImeHideAnimationDurationOverride(mockView, null);
        inOrder.verify(mockInsetsController)
                .setImeHideAnimationDurationOverride(
                        WindowInsetsController.NO_ANIMATION_DURATION_OVERRIDE);

        inOrder.verifyNoMoreInteractions();
    }

    @Test
    public void testSetLargeImeAnimationDurationOverrides() {
        var mockView = createMockView();
        var mockInsetsController = mockView.getWindowInsetsController();
        var inOrder = inOrder(mockInsetsController);

        mImm.setImeShowAnimationDurationOverride(mockView, Duration.ofHours(1));
        inOrder.verify(mockInsetsController)
                .setImeShowAnimationDurationOverride(
                        InputMethodManager.MAX_IME_ANIMATION_DURATION_OVERRIDE.toMillis());

        mImm.setImeHideAnimationDurationOverride(mockView, Duration.ofDays(3000));
        inOrder.verify(mockInsetsController)
                .setImeHideAnimationDurationOverride(
                        InputMethodManager.MAX_IME_ANIMATION_DURATION_OVERRIDE.toMillis());

        inOrder.verifyNoMoreInteractions();
    }

    @Test
    public void testSetInvalidImeAnimationDurationOverrides() {
        var mockView = createMockView();
        var mockInsetsController = mockView.getWindowInsetsController();

        assertThrows(
                IllegalArgumentException.class,
                () -> mImm.setImeShowAnimationDurationOverride(mockView, Duration.ofSeconds(-5)));
        verify(mockInsetsController, never())
                .setImeShowAnimationDurationOverride(
                        not(eq(WindowInsetsController.NO_ANIMATION_DURATION_OVERRIDE)));

        assertThrows(
                IllegalArgumentException.class,
                () -> mImm.setImeHideAnimationDurationOverride(mockView, Duration.ofSeconds(-12)));
        verify(mockInsetsController, never())
                .setImeHideAnimationDurationOverride(
                        not(eq(WindowInsetsController.NO_ANIMATION_DURATION_OVERRIDE)));
    }

    private View createMockView() {
        var mockInsetsController = mock(InsetsController.class);

        var mockView = mock(View.class);
        when(mockView.getWindowInsetsController()).thenReturn(mockInsetsController);

        return mockView;
    }

    @Test
    public void testPrivateApiGetInstance() throws Exception {
        final InputMethodManager globalImm = InputMethodManager.getInstance();
        assertNotNull("InputMethodManager.getInstance() still needs to work due to"
                + " @UnsupportedAppUsage", globalImm);
        assertEquals("InputMethodManager.peekInstance() still needs to work due to"
                + " @UnsupportedAppUsage", globalImm, InputMethodManager.peekInstance());

        final Context testContext = InstrumentationRegistry.getInstrumentation()
                .getTargetContext();

        final DisplayManager dm = testContext.getSystemService(DisplayManager.class);
        final Context defaultDisplayContext =
                testContext.createDisplayContext(dm.getDisplay(DEFAULT_DISPLAY));
        final InputMethodManager imm =
                defaultDisplayContext.getSystemService(InputMethodManager.class);
        assertEquals("InputMethodManager.getInstance() always returns the instance for the default"
                + " display.", globalImm, imm);
    }
}
