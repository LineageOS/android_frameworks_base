/*
 * Copyright (C) 2017 The Android Open Source Project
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
 * limitations under the License
 */

package android.service.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.InsetsSource;
import android.view.InsetsState;
import android.view.WindowInsets;

import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@SmallTest
@RunWith(JUnit4.class)
public class WallpaperServiceTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void testDeliversAmbientModeChanged() {
        int[] ambientModeChangedCount = {0};
        WallpaperService service = new WallpaperService() {
            @Override
            public Engine onCreateEngine() {
                return new Engine() {
                    @Override
                    public void onAmbientModeChanged(boolean inAmbientMode, long duration) {
                        ambientModeChangedCount[0]++;
                    }
                };
            }
        };
        WallpaperService.Engine engine = service.onCreateEngine();
        engine.setCreated(true);

        engine.doAmbientModeChanged(false, 0);
        assertFalse("ambient mode should be false", engine.isInAmbientMode());
        assertEquals("onAmbientModeChanged should have been called",
                ambientModeChangedCount[0], 1);

        engine.doAmbientModeChanged(true, 0);
        assertTrue("ambient mode should be false", engine.isInAmbientMode());
        assertEquals("onAmbientModeChanged should have been called",
                ambientModeChangedCount[0], 2);
    }

    @Test
    public void testDeliversZoomChanged() {
        int[] zoomChangedCount = {0};
        WallpaperService service = new WallpaperService() {
            @Override
            public Engine onCreateEngine() {
                return new Engine() {
                    @Override
                    public void onZoomChanged(float zoom) {
                        super.onZoomChanged(zoom);
                        zoomChangedCount[0]++;
                    }
                };
            }
        };
        WallpaperService.Engine engine = service.onCreateEngine();
        engine.setCreated(true);

        engine.setZoom(.5f);
        assertEquals("engine scale was not updated", .5f, engine.getZoom(), .001f);
        assertEquals("onZoomChanged should have been called", 1, zoomChangedCount[0]);

        engine.setZoom(0);
        assertEquals("engine scale was not updated", 0, engine.getZoom(), .001f);
        assertEquals("onAmbientModeChanged should have been called", 2, zoomChangedCount[0]);
    }

    @Test
    public void testNotifyColorsOfDestroyedEngine_doesntCrash() {
        WallpaperService service = new WallpaperService() {
            @Override
            public Engine onCreateEngine() {
                return new Engine();
            }
        };
        WallpaperService.Engine engine = service.onCreateEngine();
        engine.detach();

        engine.notifyColorsChanged();
    }

    @Test
    public void testSetObservedInsetsTypes_flagDisabled_doesNotApplyInsets() {
        mSetFlagsRule.disableFlags(android.view.flags.Flags.FLAG_WALLPAPER_OBSERVED_INSETS);
        int[] applyWindowInsetsCount = {0};
        WallpaperService service = new WallpaperService() {
            @Override
            public Engine onCreateEngine() {
                return new WallpaperService.Engine() {
                    @Override
                    public void onApplyWindowInsets(WindowInsets insets) {
                        super.onApplyWindowInsets(insets);
                        applyWindowInsetsCount[0]++;
                    }
                };
            }
        };
        WallpaperService.Engine engine = service.onCreateEngine();
        engine.setObservedInsetsTypes(WindowInsets.Type.tappableElement());
        engine.setWindowFrame(new Rect(0, 0, 500, 500));

        InsetsState state = new InsetsState();
        InsetsSource source = new InsetsSource(0, WindowInsets.Type.tappableElement());
        source.setFrame(0, 400, 500, 500);
        source.setVisible(true);
        state.addSource(source);

        engine.handleInsetsChangedDirectly(state);

        assertEquals("onApplyWindowInsets should NOT be called when observed insets flag is off",
                0, applyWindowInsetsCount[0]);
    }

    @Test
    public void testSetObservedInsetsTypes_flagEnabled_appliesObservedInsets() {
        mSetFlagsRule.enableFlags(android.view.flags.Flags.FLAG_WALLPAPER_OBSERVED_INSETS);
        int[] applyWindowInsetsCount = {0};
        WindowInsets[] receivedInsets = {null};
        WallpaperService service = new WallpaperService() {
            @Override
            public Engine onCreateEngine() {
                return new WallpaperService.Engine() {
                    @Override
                    public void onApplyWindowInsets(WindowInsets insets) {
                        super.onApplyWindowInsets(insets);
                        applyWindowInsetsCount[0]++;
                        receivedInsets[0] = insets;
                    }
                };
            }
        };
        WallpaperService.Engine engine = service.onCreateEngine();
        engine.setObservedInsetsTypes(WindowInsets.Type.tappableElement());
        engine.setWindowFrame(new Rect(0, 0, 500, 500));

        InsetsState state = new InsetsState();
        InsetsSource source = new InsetsSource(0, WindowInsets.Type.tappableElement());
        source.setFrame(0, 400, 500, 500);
        source.setVisible(true);
        state.addSource(source);

        engine.handleInsetsChangedDirectly(state);

        assertEquals("onApplyWindowInsets should be called when observed insets change",
                1, applyWindowInsetsCount[0]);
        assertNotNull(receivedInsets[0]);
        assertEquals(100, receivedInsets[0].getInsets(WindowInsets.Type.tappableElement()).bottom);
    }

    @Test
    public void testSetObservedInsetsTypes_onlyIrrelevantInsetsChange_doesNotApplyInsets() {
        mSetFlagsRule.enableFlags(android.view.flags.Flags.FLAG_WALLPAPER_OBSERVED_INSETS);
        int[] applyWindowInsetsCount = {0};
        WallpaperService service = new WallpaperService() {
            @Override
            public Engine onCreateEngine() {
                return new WallpaperService.Engine() {
                    @Override
                    public void onApplyWindowInsets(WindowInsets insets) {
                        super.onApplyWindowInsets(insets);
                        applyWindowInsetsCount[0]++;
                    }
                };
            }
        };
        WallpaperService.Engine engine = service.onCreateEngine();
        engine.setObservedInsetsTypes(WindowInsets.Type.tappableElement());
        engine.setWindowFrame(new Rect(0, 0, 500, 500));

        // 1. Dispatch observed inset (tappableElement)
        InsetsState state1 = new InsetsState();
        InsetsSource source1 = new InsetsSource(0, WindowInsets.Type.tappableElement());
        source1.setFrame(0, 400, 500, 500);
        source1.setVisible(true);
        state1.addSource(source1);

        engine.handleInsetsChangedDirectly(state1);
        assertEquals(1, applyWindowInsetsCount[0]);

        // 2. Dispatch same observed inset + new irrelevant inset (statusBars)
        InsetsState state2 = new InsetsState(state1, true /* copySources */);
        InsetsSource source2 = new InsetsSource(1, WindowInsets.Type.statusBars());
        source2.setFrame(0, 0, 500, 50);
        source2.setVisible(true);
        state2.addSource(source2);

        engine.handleInsetsChangedDirectly(state2);

        assertEquals("onApplyWindowInsets should NOT be called when only irrelevant insets change",
                1, applyWindowInsetsCount[0]);
    }
}
