/*
 * Copyright 2024 The Android Open Source Project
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


package android.view.input;

import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.view.MotionEvent.ACTION_DOWN;
import static android.view.MotionEvent.ACTION_MOVE;
import static android.view.MotionEvent.ACTION_UP;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.InputEvent;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import androidx.annotation.NonNull;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.window.flags.Flags;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for {@link LetterboxScrollProcessor}
 *
 * Build/Install/Run:
 *  atest FrameworksCoreTests:LetterboxScrollProcessorTest
 */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@Presubmit
public class LetterboxScrollProcessorTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private LetterboxScrollProcessor mLetterboxScrollProcessor;
    private Context mContext;

    // Constant delta used when comparing coordinates (floats).
    private static final float EPSILON = 0.1f;

    private static final Rect APP_BOUNDS =
            new Rect(/* left= */ 200, /* top= */ 200, /* right= */ 600, /* bottom= */ 1000);

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();

        // Set app bounds as if it was letterboxed.
        mContext.getResources().getConfiguration().windowConfiguration.setBounds(APP_BOUNDS);
        mContext.getResources().getConfiguration().windowConfiguration.setWindowingMode(
                WINDOWING_MODE_FULLSCREEN);

        // Recreate to reset LetterboxScrollProcessor state.
        mLetterboxScrollProcessor = new LetterboxScrollProcessor(mContext,
                new Handler(Looper.getMainLooper()));
    }

    @DisableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testCompatibilityNeededIfFlagIsDisabled() {
        assertThat(LetterboxScrollProcessor.isCompatibilityNeeded(mContext)).isFalse();
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testCompatibilityNeededIfInFreeform() {
        mContext.getResources().getConfiguration().windowConfiguration.setWindowingMode(
                WINDOWING_MODE_FREEFORM);

        assertThat(LetterboxScrollProcessor.isCompatibilityNeeded(mContext)).isFalse();
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testCompatibilityNeededIfFlagIsEnabled() {
        assertThat(LetterboxScrollProcessor.isCompatibilityNeeded(mContext)).isTrue();
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testGestureInBoundsHasNoAdjustments() {
        // Tap-like gesture in bounds (non-scroll).
        final List<MotionEvent> tapGestureEvents = createTapGestureEvents(
                /* startX= */ 0f, /* startY= */ 0f);

        // Get processed events from Letterbox Scroll Processor.
        final List<InputEvent> processedEvents = processMotionEvents(tapGestureEvents);

        // Ensure no changes are made to events after processing - event locations should not be
        // adjusted because the gesture started in the app's bounds (for all gestures).
        assertEventLocationsAreNotAdjusted(tapGestureEvents, processedEvents);
        // Ensure all of these events should be finished (expect no generated events).
        assertMotionEventsShouldBeFinished(processedEvents);
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testGestureInAppBoundsButOutsideTopWindowAlsoForwardedToTheApp() {
        final Rect dialogBounds =
                new Rect(/* left= */ 300, /* top= */ 500, /* right= */ 500, /* bottom= */ 700);
        // Tap-like gesture outside the dialog, but in app bounds.
        List<MotionEvent> tapGestureEvents = createTapGestureEventsWithCoordinateSystem(0f, 0f,
                dialogBounds);

        // Get processed events from Letterbox Scroll Processor.
        List<InputEvent> processedEvents = processMotionEvents(tapGestureEvents);

        // Ensure no changes are made to events after processing - the event should be forwarded as
        // normal.
        assertEventLocationsAreNotAdjusted(tapGestureEvents, processedEvents);
        // Ensure all of these events should be finished (expect no generated events).
        assertMotionEventsShouldBeFinished(processedEvents);
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testGestureOutsideBoundsIsIgnored() {
        // Tap-like gesture outside bounds (non-scroll).
        final List<MotionEvent> tapGestureEvents = createTapGestureEvents(
                /* startX= */ -100f, /* startY= */ -100f);

        // Get processed events from Letterbox Scroll Processor.
        final List<InputEvent> processedEvents = processMotionEvents(tapGestureEvents);

        // All events should be ignored since it was a non-scroll gesture and out of bounds.
        assertEquals(0, processedEvents.size());
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testScrollGestureInBoundsHasNoAdjustments() {
        // Scroll gesture in bounds (non-scroll).
        final List<MotionEvent> scrollGestureEvents = createScrollGestureEvents(
                /* startX= */ 0f, /* startY= */ 0f);

        // Get processed events from Letterbox Scroll Processor.
        final List<InputEvent> processedEvents = processMotionEvents(scrollGestureEvents);

        // Ensure no changes are made to events after processing - event locations should not be
        // adjusted because the gesture started in the app's bounds (for all gestures).
        assertEventLocationsAreNotAdjusted(scrollGestureEvents, processedEvents);
        // Ensure all of these events should be finished (expect no generated events).
        assertMotionEventsShouldBeFinished(processedEvents);
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testScrollGestureInBoundsThenLeavesBoundsHasNoAdjustments() {
        // Scroll gesture in bounds (non-scroll) that moves out of bounds.
        final List<MotionEvent> scrollGestureEvents = createScrollGestureEvents(
                /* startX= */ 390f, /* startY= */ 790f);

        // Get processed events from Letterbox Scroll Processor.
        final List<InputEvent> processedEvents = processMotionEvents(scrollGestureEvents);

        // Ensure no changes are made to events after processing - event locations should not be
        // adjusted because the gesture started in the app's bounds (for all gestures), even if it
        // leaves the apps bounds.
        assertEventLocationsAreNotAdjusted(scrollGestureEvents, processedEvents);
        // Ensure all of these events should be finished (expect no generated events).
        assertMotionEventsShouldBeFinished(processedEvents);
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testScrollGestureOutsideBoundsIsStartedInBounds() {
        // Scroll gesture outside bounds.
        List<MotionEvent> scrollGestureEvents = createScrollGestureEvents(
                /* startX= */ -100f, /* startY= */ 0f);

        // Get processed events from Letterbox Scroll Processor.
        List<InputEvent> processedEvents = processMotionEvents(scrollGestureEvents);

        // When a scroll occurs outside bounds: once detected as a scroll, the ACTION_DOWN is
        // expected to be received again but with an offset so it is over the app's bounds.

        // Ensure offset ACTION_DOWN is first event received.
        MotionEvent firstProcessedEvent = (MotionEvent) processedEvents.getFirst();
        assertEquals(ACTION_DOWN, firstProcessedEvent.getAction());
        assertEquals(0, firstProcessedEvent.getX(), EPSILON);
        assertEquals(0, firstProcessedEvent.getY(), EPSILON);
        // Ensure this event is not finished (because it was generated by LetterboxScrollProcessor).
        assertNull(mLetterboxScrollProcessor.processInputEventBeforeFinish(firstProcessedEvent));
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testEventOnDifferentDisplay_noChangeToScrollGesture() {
        // Scroll gesture outside bounds.
        final List<MotionEvent> scrollGestureEvents = createScrollGestureEvents(
                /* startX= */ -100f, /* startY= */ 0f, /* sameDisplay= */ false);

        // Get processed events from Letterbox Scroll Processor.
        final List<InputEvent> processedEvents = processMotionEvents(scrollGestureEvents);

        // Ensure no changes are made to events after processing - event locations should not be
        // adjusted because the app is not letterboxed.
        assertEventLocationsAreNotAdjusted(scrollGestureEvents, processedEvents);
        // Ensure all of these events should be finished (expect no generated events).
        assertMotionEventsShouldBeFinished(processedEvents);
    }

    @EnableFlags(Flags.FLAG_SCROLLING_FROM_LETTERBOX)
    @Test
    public void testScrollGestureOutsideBoundsIsMovedInBounds() {
        // Scroll gesture outside bounds.
        final List<MotionEvent> scrollGestureEvents = createScrollGestureEvents(
                /* startX= */ -100f, /* startY= */ 0f);

        // Get processed events from Letterbox Scroll Processor.
        final List<InputEvent> processedEvents = processMotionEvents(scrollGestureEvents);

        // When a scroll occurs outside bounds: once detected as a scroll, an offset ACTION_DOWN is
        // placed and then the rest of the gesture is offset also. Some ACTION_MOVE events may be
        // ignored until the gesture is 'detected as a scroll'.
        // For this test, we expect the first ACTION_MOVE event to be ignored:
        scrollGestureEvents.remove(/* index= */ 1);

        // Ensure all processed events (that are not ignored) are offset over the app.
        assertXCoordinatesAdjustedToZero(scrollGestureEvents, processedEvents);

        // The first event is synthesized event. Ensure it is recycled in the processor.
        // Mockito cannot mock final class, the event is faked by returning the same ID.
        final InputEvent mockEvent = Mockito.mock(InputEvent.class);
        when(mockEvent.getId()).thenReturn(processedEvents.getFirst().getId());
        final InputEvent firstEventToBeFinished =
                mLetterboxScrollProcessor.processInputEventBeforeFinish(mockEvent);
        verify(mockEvent).recycleIfNeededAfterDispatch();
        assertNull(firstEventToBeFinished);

        // Except the first generated ACTION_DOWN event, ensure the following events should be
        // finished (these events should not be generated).
        assertMotionEventsShouldBeFinished(processedEvents.subList(1, processedEvents.size()));
    }

    @NonNull
    private List<InputEvent> processMotionEvents(@NonNull List<MotionEvent> motionEvents) {
        final List<InputEvent> processedEvents = new ArrayList<>();
        for (MotionEvent motionEvent : motionEvents) {
            MotionEvent clonedEvent = MotionEvent.obtain(motionEvent);
            List<InputEvent> letterboxScrollCompatEvents =
                    mLetterboxScrollProcessor.processInputEventForCompatibility(clonedEvent);
            if (letterboxScrollCompatEvents == null) {
                // Use original event if null returned (no adjustments made).
                processedEvents.add(clonedEvent);
            } else {
                // Otherwise, use adjusted events.
                processedEvents.addAll(letterboxScrollCompatEvents);
            }
        }
        return processedEvents;
    }
    /**
     * Creates and returns a tap gesture with X and Y in reference to the app bounds (top left
     * corner is x=0, y=0).
     */
    @NonNull
    private List<MotionEvent> createTapGestureEvents(float startX, float startY) {
        return createTapGestureEvents(startX, startY, /*sameDisplay=*/ true);
    }
    /**
     * Creates and returns a tap gesture with X and Y in reference to the app bounds (top left
     * corner is x=0, y=0).
     */
    @NonNull
    private List<MotionEvent> createTapGestureEvents(float startX, float startY,
            boolean sameDisplay) {
        return createTapGestureEventsWithCoordinateSystem(startX, startY, APP_BOUNDS, sameDisplay);
    }

    /**
     * @param referenceWindowBounds the amount the event will be translated by.
     */
    private List<MotionEvent> createTapGestureEventsWithCoordinateSystem(float startX, float startY,
            @NonNull Rect referenceWindowBounds) {
        return createTapGestureEventsWithCoordinateSystem(startX, startY, referenceWindowBounds,
                /*sameDisplay=*/ true);
    }

    /**
     * @param referenceWindowBounds the amount the event will be translated by.
     */
    private List<MotionEvent> createTapGestureEventsWithCoordinateSystem(float startX, float startY,
            @NonNull Rect referenceWindowBounds, boolean sameDisplay) {
        // Events for tap-like gesture (non-scroll)
        final long downTime = SystemClock.uptimeMillis();
        final List<MotionEvent> motionEvents = new ArrayList<>();
        motionEvents.add(createBasicMotionEventWithCoordinateSystem(downTime, downTime, ACTION_DOWN,
                startX, startY, referenceWindowBounds, sameDisplay));
        motionEvents.add(createBasicMotionEventWithCoordinateSystem(downTime, downTime + 10,
                ACTION_UP, startX, startY, referenceWindowBounds, sameDisplay));
        return motionEvents;
    }

    @NonNull
    private List<MotionEvent> createScrollGestureEvents(float startX, float startY) {
        return createScrollGestureEvents(startX, startY, /*sameDisplay=*/ true);
    }

    @NonNull
    private List<MotionEvent> createScrollGestureEvents(float startX, float startY,
            boolean sameDisplay) {
        final float touchSlop = (float) ViewConfiguration.get(mContext).getScaledTouchSlop();

        final long downTime = SystemClock.uptimeMillis();
        // Events for scroll gesture (starts at (startX, startY) then moves down-right.
        final List<MotionEvent> motionEvents = new ArrayList<>();
        motionEvents.add(createBasicMotionEvent(downTime, downTime, ACTION_DOWN, startX, startY,
                sameDisplay));
        motionEvents.add(createBasicMotionEvent(downTime, downTime + 10, ACTION_MOVE,
                startX + touchSlop / 2, startY + touchSlop / 2, sameDisplay));
        // Below event is first event in the scroll gesture where distance > touchSlop.
        motionEvents.add(createBasicMotionEvent(downTime, downTime + 20, ACTION_MOVE,
                startX + touchSlop * 2, startY + touchSlop * 2, sameDisplay));
        motionEvents.add(createBasicMotionEvent(downTime, downTime + 30, ACTION_MOVE,
                startX + touchSlop * 3, startY + touchSlop * 3, sameDisplay));
        motionEvents.add(createBasicMotionEvent(downTime, downTime + 40, ACTION_UP,
                startX + touchSlop * 3, startY + touchSlop * 3, sameDisplay));
        return motionEvents;
    }

    /**
     * Creates and returns an event with X and Y in reference to the app bounds (top left corner is
     * x=0, y=0).
     */
    @NonNull
    private MotionEvent createBasicMotionEvent(long downTime, long eventTime, int action, float x,
            float y, boolean sameDisplay) {
        return createBasicMotionEventWithCoordinateSystem(downTime, eventTime, action, x, y,
                APP_BOUNDS, sameDisplay);
    }

    /**
     * @param referenceWindowBounds the amount the event will be translated by.
     */
    @NonNull
    private MotionEvent createBasicMotionEventWithCoordinateSystem(long downTime, long eventTime,
            int action, float x, float y, @NonNull Rect referenceWindowBounds,
            boolean sameDisplay) {
        final float rawX = referenceWindowBounds.left + x;
        final float rawY = referenceWindowBounds.top + y;
        // RawX and RawY cannot be changed once the event is created. Therefore, pass rawX and rawY
        // according to the app's bounds on the display, and then offset to make X and Y relative to
        // the app's bounds.
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, rawX, rawY, 0);
        event.offsetLocation(-referenceWindowBounds.left, -referenceWindowBounds.top);
        event.setDisplayId(sameDisplay ? mContext.getDisplayId() : mContext.getDisplayId() + 1);
        return event;
    }

    private void assertEventLocationsAreNotAdjusted(
            @NonNull List<MotionEvent> originalEvents,
            @NonNull List<InputEvent> processedEvents) {
        assertEquals("MotionEvent arrays are not the same size",
                originalEvents.size(), processedEvents.size());

        for (int i = 0; i < originalEvents.size(); i++) {
            assertEquals("X coordinates was unexpectedly adjusted at index " + i,
                    originalEvents.get(i).getX(), ((MotionEvent) processedEvents.get(i)).getX(),
                    EPSILON);
            assertEquals("Y coordinates was unexpectedly adjusted at index " + i,
                    originalEvents.get(i).getY(), ((MotionEvent) processedEvents.get(i)).getY(),
                    EPSILON);
        }
    }

    private void assertXCoordinatesAdjustedToZero(
            @NonNull List<MotionEvent> originalEvents,
            @NonNull List<InputEvent> processedEvents) {
        assertEquals("MotionEvent arrays are not the same size",
                originalEvents.size(), processedEvents.size());

        for (int i = 0; i < originalEvents.size(); i++) {
            assertEquals("X coordinate was not adjusted to 0 at index " + i,
                    0, ((MotionEvent) processedEvents.get(i)).getX(), EPSILON);
            assertEquals("Y coordinate was unexpectedly adjusted at index " + i,
                    originalEvents.get(i).getY(), ((MotionEvent) processedEvents.get(i)).getY(),
                    EPSILON);
        }
    }

    private void assertMotionEventsShouldBeFinished(@NonNull List<InputEvent> processedEvents) {
        for (InputEvent processedEvent : processedEvents) {
            assertNotNull(mLetterboxScrollProcessor.processInputEventBeforeFinish(processedEvent));
        }
    }
}
