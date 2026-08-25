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

package android.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.platform.test.ravenwood.RavenwoodDeviceState;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;

/**
 * Tests for {@link Instrumentation} lifecycle callbacks and exposed methods.
 */
public class RavenwoodInstrumentationTest {
    private Instrumentation mInstrumentation;
    private Activity mActivity;

    @Before
    public void setUp() {
        mInstrumentation = new Instrumentation();
        mActivity = mock(Activity.class);
    }

    @Test
    public void testCallActivityOnCreate() {
        Bundle bundle = new Bundle();
        mInstrumentation.callActivityOnCreate(mActivity, bundle);
        verify(mActivity).performCreate(bundle);
    }

    @Test
    public void testCallActivityOnCreate_withPersistentState() {
        Bundle bundle = new Bundle();
        PersistableBundle persistentState = new PersistableBundle();
        mInstrumentation.callActivityOnCreate(mActivity, bundle, persistentState);
        verify(mActivity).performCreate(bundle, persistentState);
    }

    @Test
    public void testCallActivityOnDestroy() {
        mInstrumentation.callActivityOnDestroy(mActivity);
        verify(mActivity).performDestroy();
    }

    @Test
    public void testCallActivityOnRestoreInstanceState() {
        Bundle bundle = new Bundle();
        mInstrumentation.callActivityOnRestoreInstanceState(mActivity, bundle);
        verify(mActivity).performRestoreInstanceState(bundle);
    }

    @Test
    public void testCallActivityOnRestoreInstanceState_withPersistentState() {
        Bundle bundle = new Bundle();
        PersistableBundle persistentState = new PersistableBundle();
        mInstrumentation.callActivityOnRestoreInstanceState(mActivity, bundle, persistentState);
        verify(mActivity).performRestoreInstanceState(bundle, persistentState);
    }

    @Test
    public void testCallActivityOnPostCreate() {
        Bundle bundle = new Bundle();
        mInstrumentation.callActivityOnPostCreate(mActivity, bundle);
        verify(mActivity).onPostCreate(bundle);
    }

    @Test
    public void testCallActivityOnPostCreate_withPersistentState() {
        Bundle bundle = new Bundle();
        PersistableBundle persistentState = new PersistableBundle();
        mInstrumentation.callActivityOnPostCreate(mActivity, bundle, persistentState);
        verify(mActivity).onPostCreate(bundle, persistentState);
    }

    @Test
    public void testCallActivityOnNewIntent() {
        Intent intent = new Intent();
        mInstrumentation.callActivityOnNewIntent(mActivity, intent);
        verify(mActivity).performNewIntent(eq(intent), any());
    }

    @Test
    public void testCallActivityOnNewIntent_withCaller() {
        Intent intent = new Intent();
        ComponentCaller caller = new ComponentCaller(null, null);
        mInstrumentation.callActivityOnNewIntent(mActivity, intent, caller);
        verify(mActivity).performNewIntent(intent, caller);
    }

    @Test
    public void testCallActivityOnStart() {
        mInstrumentation.callActivityOnStart(mActivity);
        verify(mActivity).onStart();
    }

    @Test
    public void testCallActivityOnRestart() {
        mInstrumentation.callActivityOnRestart(mActivity);
        verify(mActivity).onRestart();
    }

    @Test
    public void testCallActivityOnResume() {
        mInstrumentation.callActivityOnResume(mActivity);
        verify(mActivity).onResume();
    }

    @Test
    public void testCallActivityOnStop() {
        mInstrumentation.callActivityOnStop(mActivity);
        verify(mActivity).onStop();
    }

    @Test
    public void testCallActivityOnSaveInstanceState() {
        Bundle bundle = new Bundle();
        mInstrumentation.callActivityOnSaveInstanceState(mActivity, bundle);
        verify(mActivity).performSaveInstanceState(bundle);
    }

    @Test
    public void testCallActivityOnSaveInstanceState_withPersistentState() {
        Bundle bundle = new Bundle();
        PersistableBundle persistentState = new PersistableBundle();
        mInstrumentation.callActivityOnSaveInstanceState(mActivity, bundle, persistentState);
        verify(mActivity).performSaveInstanceState(bundle, persistentState);
    }

    @Test
    public void testCallActivityOnPause() {
        mInstrumentation.callActivityOnPause(mActivity);
        verify(mActivity).performPause();
    }

    @Test
    public void testCallActivityOnUserLeaving() {
        mInstrumentation.callActivityOnUserLeaving(mActivity);
        verify(mActivity).performUserLeaving();
    }

    @Test
    public void testCallActivityOnPictureInPictureRequested() {
        mInstrumentation.callActivityOnPictureInPictureRequested(mActivity);
        verify(mActivity).onPictureInPictureRequested();
    }

    @Test
    public void testSetInTouchMode() {
        var ds = RavenwoodDeviceState.getInstance();
        var inst = InstrumentationRegistry.getInstrumentation();

        inst.setInTouchMode(true);
        assertTrue(ds.isInTouchMode());

        inst.setInTouchMode(false);
        assertFalse(ds.isInTouchMode());
    }

    @Test
    public void testResetInTouchMode() {
        var ds = RavenwoodDeviceState.getInstance();
        var inst = InstrumentationRegistry.getInstrumentation();

        boolean defaultInTouch = inst.getContext().getResources().getBoolean(
                com.android.internal.R.bool.config_defaultInTouchMode);

        inst.setInTouchMode(!defaultInTouch);
        assertEquals(!defaultInTouch, ds.isInTouchMode());

        inst.resetInTouchMode();
        assertEquals(defaultInTouch, ds.isInTouchMode());
    }

    @Test
    public void testActivityResult() {
        Intent intent = new Intent("test.action");
        Instrumentation.ActivityResult result =
                new Instrumentation.ActivityResult(Activity.RESULT_OK, intent);
        assertEquals(Activity.RESULT_OK, result.getResultCode());
        assertEquals(intent, result.getResultData());
    }

    @Test
    public void testActivityMonitor() {
        IntentFilter filter = new IntentFilter("test.action");
        Instrumentation.ActivityMonitor monitor =
                mInstrumentation.addMonitor(filter, null, false);
        assertEquals(0, monitor.getHits());
        assertEquals(filter, monitor.getFilter());
        mInstrumentation.removeMonitor(monitor);
    }
}
