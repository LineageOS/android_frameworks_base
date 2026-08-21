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

package android.view;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;

import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Binder;
import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;
import android.window.InputTransferToken;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Method;

/**
 * Tests for {@link WindowlessWindowManager} transparency verification state aggregation.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class WindowlessWindowManagerTest {
    private SurfaceControl mRootSurface;
    private WindowlessWindowManager mWwm;
    private ISurfaceControlViewHostParent mParentInterface;

    @Before
    public void setUp() {
        mRootSurface = new SurfaceControl.Builder().setName("RootSurface").build();
        mWwm = new WindowlessWindowManager(
                new Configuration(), mRootSurface, new InputTransferToken());
        mParentInterface = mock(ISurfaceControlViewHostParent.class);
    }

    @After
    public void tearDown() {
        mRootSurface.release();
    }

    private void setParentInterface(WindowlessWindowManager wwm,
            ISurfaceControlViewHostParent parent) {
        try {
            Method method = WindowlessWindowManager.class.getDeclaredMethod(
                    "setParentInterface", ISurfaceControlViewHostParent.class);
            method.setAccessible(true);
            method.invoke(wwm, parent);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private IWindow addWindow(String title, IBinder parentToken) {
        IBinder token = new Binder();
        IWindow window = mock(IWindow.class);
        org.mockito.Mockito.when(window.asBinder()).thenReturn(token);
        WindowManager.LayoutParams attrs = new WindowManager.LayoutParams();
        attrs.setTitle(title);
        attrs.token = parentToken;
        attrs.format = PixelFormat.TRANSLUCENT;
        mWwm.addToDisplay(window, attrs, View.VISIBLE, 0, 0);
        return window;
    }

    private IWindow addWindow(String title) {
        return addWindow(title, null);
    }

    @Test
    public void testTransparencyVerification_singleWindow() throws RemoteException {
        setParentInterface(mWwm, mParentInterface);
        reset(mParentInterface);

        IWindow window = addWindow("Window1");
        mWwm.requestTransparencyVerification(window, true);
        verify(mParentInterface).setTransparencyVerificationRequired(eq(true), eq(false));

        reset(mParentInterface);
        mWwm.setVerifiedRegionInputDispatchEnabled(window, true);
        verify(mParentInterface).setTransparencyVerificationRequired(eq(true), eq(true));

        reset(mParentInterface);
        mWwm.requestTransparencyVerification(window, false);
        mWwm.setVerifiedRegionInputDispatchEnabled(window, false);
        verify(mParentInterface).setTransparencyVerificationRequired(eq(false), eq(false));
    }

    @Test
    public void testTransparencyVerification_multiWindowAggregation() throws RemoteException {
        setParentInterface(mWwm, mParentInterface);
        reset(mParentInterface);

        IWindow window1 = addWindow("Window1");
        IWindow window2 = addWindow("Window2", window1.asBinder());

        // Window1 requests verification; Window2 does not
        mWwm.requestTransparencyVerification(window1, true);
        verify(mParentInterface).setTransparencyVerificationRequired(eq(true), eq(false));

        // Window2 sets dispatch input
        reset(mParentInterface);
        mWwm.setVerifiedRegionInputDispatchEnabled(window2, true);
        verify(mParentInterface).setTransparencyVerificationRequired(eq(true), eq(true));

        // Window1 clears verification -> required is still true because dispatchInput
        // is true for Window2
        reset(mParentInterface);
        mWwm.requestTransparencyVerification(window1, false);
        verify(mParentInterface).setTransparencyVerificationRequired(eq(true), eq(true));

        // Window2 clears dispatch input -> both now false
        reset(mParentInterface);
        mWwm.setVerifiedRegionInputDispatchEnabled(window2, false);
        verify(mParentInterface).setTransparencyVerificationRequired(eq(false), eq(false));
    }

    @Test
    public void testSetParentInterface_reSynchronizesState() throws RemoteException {
        IWindow window = addWindow("Window1");
        mWwm.requestTransparencyVerification(window, true);

        // Setting parent interface after state was set should immediately update the parent
        setParentInterface(mWwm, mParentInterface);
        verify(mParentInterface).setTransparencyVerificationRequired(eq(true), eq(false));
    }
}
