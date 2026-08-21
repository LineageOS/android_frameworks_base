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

package android.content;

import static android.content.Context.DEVICE_ID_DEFAULT;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;
import static android.hardware.display.DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.app.Activity;
import android.app.ActivityThread;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Log;
import android.view.Display;
import android.view.autofill.AutofillManager.AutofillClient;
import android.window.WindowTokenClient;
import android.window.WindowTokenClientController;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.util.GcUtils;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

/**
 *  Build/Install/Run:
 *   atest FrameworksCoreTests:ContextTest
 */
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ContextTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void testInstrumentationContext() {
        // Confirm that we have a valid Context
        assertNotNull(InstrumentationRegistry.getInstrumentation().getContext());
    }

    @Test
    public void testInstrumentationTargetContext() {
        // Confirm that we have a valid Context
        assertNotNull(InstrumentationRegistry.getInstrumentation().getTargetContext());
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testDisplayIdForSystemContext() {
        final Context systemContext =
                ActivityThread.currentActivityThread().getSystemContext();

        assertEquals(systemContext.getDisplay().getDisplayId(), systemContext.getDisplayId());
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testDisplayIdForSystemUiContext() {
        final Context systemUiContext =
                ActivityThread.currentActivityThread().getSystemUiContext();

        assertEquals(systemUiContext.getDisplay().getDisplayId(), systemUiContext.getDisplayId());
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testDisplayIdForTestContext() {
        final Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();

        assertEquals(testContext.getDisplayNoVerify().getDisplayId(), testContext.getDisplayId());
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testDisplayIdForDefaultDisplayContext() {
        final Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        final DisplayManager dm = testContext.getSystemService(DisplayManager.class);
        final Context defaultDisplayContext =
                testContext.createDisplayContext(dm.getDisplay(DEFAULT_DISPLAY));

        assertEquals(defaultDisplayContext.getDisplay().getDisplayId(),
                defaultDisplayContext.getDisplayId());
    }

    @Test(expected = NullPointerException.class)
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testStartActivityAsUserNullIntentNullUser() {
        final Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        testContext.startActivityAsUser(null, null);
    }

    @Test(expected = NullPointerException.class)
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testStartActivityAsUserNullIntentNonNullUser() {
        final Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        testContext.startActivityAsUser(null, new UserHandle(UserHandle.USER_ALL));
    }

    @Test(expected = NullPointerException.class)
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testStartActivityAsUserNonNullIntentNullUser() {
        final Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        testContext.startActivityAsUser(new Intent(), null);
    }

    @Test(expected = RuntimeException.class)
    public void testStartActivityAsUserNonNullIntentNonNullUser() {
        final Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        testContext.startActivityAsUser(new Intent(), new UserHandle(UserHandle.USER_ALL));
    }

    @Test
    public void testIsUiContext_appContext_returnsFalse() {
        final Context appContext = ApplicationProvider.getApplicationContext();

        assertThat(appContext.isUiContext()).isFalse();
    }

    @Test
    public void testIsUiContext_systemContext_returnsTrue() {
        final Context systemContext =
                ActivityThread.currentActivityThread().getSystemContext();

        assertThat(systemContext.isUiContext()).isTrue();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testIsUiContext_systemUiContext_returnsTrue() {
        final Context systemUiContext =
                ActivityThread.currentActivityThread().getSystemUiContext();

        assertThat(systemUiContext.isUiContext()).isTrue();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testGetDisplayFromDisplayContextDerivedContextOnPrimaryDisplay() {
        verifyGetDisplayFromDisplayContextDerivedContext(false /* onSecondaryDisplay */);
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testGetDisplayFromDisplayContextDerivedContextOnSecondaryDisplay() {
        verifyGetDisplayFromDisplayContextDerivedContext(true /* onSecondaryDisplay */);
    }

    private static void verifyGetDisplayFromDisplayContextDerivedContext(
            boolean onSecondaryDisplay) {
        final Context appContext = ApplicationProvider.getApplicationContext();
        final DisplayManager displayManager = appContext.getSystemService(DisplayManager.class);
        final Display display;
        if (onSecondaryDisplay) {
            display = getSecondaryDisplay(displayManager);
        } else {
            display = displayManager.getDisplay(DEFAULT_DISPLAY);
        }
        final Context context = appContext.createDisplayContext(display)
                .createConfigurationContext(new Configuration());
        assertEquals(display, context.getDisplay());
    }

    private static Display getSecondaryDisplay(DisplayManager displayManager) {
        final int width = 800;
        final int height = 480;
        final int density = 160;
        ImageReader reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888,
                2 /* maxImages */);
        VirtualDisplay virtualDisplay = displayManager.createVirtualDisplay(
                ContextTest.class.getName(), width, height, density, reader.getSurface(),
                VIRTUAL_DISPLAY_FLAG_PUBLIC | VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
        return virtualDisplay.getDisplay();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testIsUiContext_ContextWrapper() {
        ContextWrapper wrapper = new ContextWrapper(null /* base */);

        assertFalse(wrapper.isUiContext());

        wrapper = new ContextWrapper(createUiContext());

        assertTrue(wrapper.isUiContext());
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testIsUiContext_UiContextDerivedContext() {
        final Context uiContext = createUiContext();
        Context context = uiContext.createAttributionContext(null /* attributionTag */);

        assertTrue(context.isUiContext());

        context = uiContext.createConfigurationContext(new Configuration());

        assertTrue(context.isUiContext());
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testIsUiContext_UiContextDerivedDisplayContext() {
        final Context uiContext = createUiContext();
        final Display secondaryDisplay =
                getSecondaryDisplay(uiContext.getSystemService(DisplayManager.class));
        final Context context = uiContext.createDisplayContext(secondaryDisplay);

        assertFalse(context.isUiContext());
    }

    @Test
    public void testDeviceIdForSystemContext() {
        final Context systemContext =
                ActivityThread.currentActivityThread().getSystemContext();

        assertEquals(systemContext.getDeviceId(), DEVICE_ID_DEFAULT);
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testDeviceIdForSystemUiContext() {
        final Context systemUiContext =
                ActivityThread.currentActivityThread().getSystemUiContext();

        assertEquals(systemUiContext.getDeviceId(), DEVICE_ID_DEFAULT);
    }

    @Test
    public void testDeviceIdForTestContext() {
        final Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();

        assertEquals(testContext.getDeviceId(), DEVICE_ID_DEFAULT);
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testStartActivity_systemContext_doesNotForceDefaultDisplay() throws Exception {
        final Context systemContext =
                ActivityThread.currentActivityThread().getSystemContext();

        // Mock Instrumentation
        android.app.Instrumentation mockInstrumentation = mock(android.app.Instrumentation.class);
        ActivityThread activityThread = ActivityThread.currentActivityThread();
        android.app.Instrumentation originalInstrumentation = activityThread.getInstrumentation();

        // Use reflection to set mock instrumentation
        java.lang.reflect.Field field = ActivityThread.class.getDeclaredField("mInstrumentation");
        field.setAccessible(true);
        field.set(activityThread, mockInstrumentation);

        try {
            Intent intent = new Intent();
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); // Required for SystemContext
            systemContext.startActivity(intent);

            org.mockito.ArgumentCaptor<Bundle> bundleCaptor = org.mockito.ArgumentCaptor.forClass(
                    Bundle.class);
            verify(mockInstrumentation).execStartActivity(
                    any(), any(), any(), (Activity) org.mockito.ArgumentMatchers.isNull(), any(),
                    anyInt(), bundleCaptor.capture());

            Bundle capturedBundle = bundleCaptor.getValue();
            if (capturedBundle != null) {
                android.app.ActivityOptions options = android.app.ActivityOptions.fromBundle(
                        capturedBundle);
                // Verify that launch display ID is not forced to DEFAULT_DISPLAY (0)
                assertThat(options.getLaunchDisplayId()).isEqualTo(
                        android.view.Display.INVALID_DISPLAY);
            }
        } finally {
            // Restore original instrumentation
            field.set(activityThread, originalInstrumentation);
        }
    }

    private Context createUiContext() {
        final Context appContext = ApplicationProvider.getApplicationContext();
        final DisplayManager displayManager = appContext.getSystemService(DisplayManager.class);
        final Display display = displayManager.getDisplay(DEFAULT_DISPLAY);
        return appContext.createDisplayContext(display)
                .createWindowContext(TYPE_APPLICATION_OVERLAY, null /* options */);
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testSysUiContextRegisterComponentCallbacks() {
        final Context systemUiContext = ActivityThread.currentActivityThread()
                .createSystemUiContextForTesting(DEFAULT_DISPLAY);
        final TestComponentCallbacks2 callbacks = new TestComponentCallbacks2();
        final Configuration config = Configuration.EMPTY;

        systemUiContext.registerComponentCallbacks(callbacks);

        final WindowTokenClient windowTokenClient =
                (WindowTokenClient) systemUiContext.getWindowContextToken();
        windowTokenClient.onConfigurationChanged(config, DEFAULT_DISPLAY);

        assertWithMessage("ComponentCallbacks should delegate to SystemUiContext.")
                .that(callbacks.mConfiguration).isEqualTo(config);
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    public void testSystemUiContextCleanUp() {
        final WindowTokenClientController origController =
                WindowTokenClientController.getInstance();
        final WindowTokenClientController mockController = mock(WindowTokenClientController.class);
        doReturn(true).when(mockController).attachToDisplayContent(any(), anyInt());
        doNothing().when(mockController).detachIfNeeded(any());
        WindowTokenClientController.overrideForTesting(mockController);

        try {
            // Note that we explicitly move temporary Context creation into a standalone method
            // to avoid any local references that might otherwise interfere with GC.
            final WindowTokenClient token = createAndGetSystemUiContextToken();

            GcUtils.runGcAndFinalizersSync();

            verify(mockController).detachIfNeeded(eq(token));
        } finally {
            WindowTokenClientController.overrideForTesting(origController);
        }
    }

    private WindowTokenClient createAndGetSystemUiContextToken() {
        Context context = ActivityThread.currentActivityThread()
                .createSystemUiContextForTesting(DEFAULT_DISPLAY);
        return (WindowTokenClient) context.getWindowContextToken();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Context.class)
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetCacheDir_withLogIssues() {
        Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();
        File cacheDir = testContext.getCacheDir();

        File uncheckedCacheDir = testContext.getCacheDir(/* logIssues= */ true);
        File uncheckedCacheDir2 = testContext.getCacheDir(/* logIssues= */ false);

        if (cacheDir == null) {
            assertWithMessage("getCacheDir(true) when cache dir is null")
                    .that(uncheckedCacheDir).isNull();
            assertWithMessage("getCacheDir(false) when cache dir is null")
                    .that(uncheckedCacheDir2).isNull();
        } else {
            assertWithMessage("path of getCacheDir(true) when cache dir is not null")
                    .that(uncheckedCacheDir.getAbsolutePath())
                    .isEqualTo(cacheDir.getAbsolutePath());
            assertWithMessage("path of getCacheDir(false) when cache dir is not null")
                    .that(uncheckedCacheDir2.getAbsolutePath())
                    .isEqualTo(cacheDir.getAbsolutePath());
        }
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetCacheDir_withLogIssues_flagDisabled() {
        Context testContext =
                InstrumentationRegistry.getInstrumentation().getTargetContext();

        assertThrows(UnsupportedOperationException.class,
                () -> testContext.getCacheDir(/* logIssues= */ true));
    }

    @Test
    public void testSetAutofillClient() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        var ac = mock(AutofillClient.class);

        var orig = context.getAutofillClient();
        context.setAutofillClient(ac);
        try {
            assertThat(context.getAutofillClient()).isSameInstanceAs(ac);
        } finally {
            context.setAutofillClient(orig);
        }
    }

    @Test
    public void testAutofillMethods() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        context.setAutofillOptions(new AutofillOptions(Log.VERBOSE, true));
        assertThat(context.isAutofillCompatibilityEnabled()).isTrue();
        var options = context.getAutofillOptions();

        assertThat(options.compatModeEnabled).isTrue();
    }

    @Test
    public void testGetNextAutofillId() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        var id1 = context.getNextAutofillId();
        var id2 = context.getNextAutofillId();

        assertThat(id1).isNotEqualTo(id2);
    }
}
