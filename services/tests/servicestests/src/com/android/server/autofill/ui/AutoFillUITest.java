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

package com.android.server.autofill.ui;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.IntentSender;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.autofill.FillResponse;
import android.service.autofill.SaveInfo;
import android.service.autofill.ValueFinder;
import android.view.WindowManager;
import android.view.autofill.AutofillId;
import android.view.autofill.IAutoFillManagerClient;
import android.widget.RemoteViews;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.LocalServices;
import com.android.server.UiModeManagerInternal;
import com.android.server.UiThread;
import com.android.server.autofill.SaveEventLogger;
import com.android.window.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(JUnit4.class)
public class AutoFillUITest {

    private static final int DEFAULT_DISPLAY_ID = 0;
    private static final int EXTERNAL_DISPLAY_ID = 100;
    private static final int TEST_SESSION_ID = 123;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private UiModeManagerInternal mMockUiModeMgr;
    @Mock
    private AutofillUiPresenter.PresenterCallback mMockCallback;
    @Mock
    private Drawable mMockServiceIcon;
    @Mock
    private IntentSender mMockAuthentication;
    @Mock
    private RemoteViews mMockPresentation;
    @Mock
    private ValueFinder mMockValueFinder;
    @Mock
    private IBinder mMockToken;
    @Mock
    private IAutoFillManagerClient mMockClient;
    @Mock
    private SaveEventLogger mMockSaveEventLogger;

    private AutoCloseable mMockitoSession;
    private TestContext mDefaultContext;
    private TestContext mDialogContext;
    private AutoFillUI mAutoFillUI;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);

        LocalServices.removeAllServicesForTest();
        LocalServices.addService(UiModeManagerInternal.class, mMockUiModeMgr);

        Context targetContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mDefaultContext = new TestContext(targetContext, DEFAULT_DISPLAY_ID);
        mDialogContext = new TestContext(targetContext, EXTERNAL_DISPLAY_ID);
        mDefaultContext.setWindowContext(mDialogContext);

        mAutoFillUI = new AutoFillUI(mDefaultContext);
        mAutoFillUI.setCallback(mMockCallback);
        waitHandlerIdle(UiThread.getHandler());
    }

    @After
    public void tearDown() throws Exception {
        LocalServices.removeServiceForTest(UiModeManagerInternal.class);
        if (mMockitoSession != null) {
            mMockitoSession.close();
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_DISPLAY_AWARE_AUTOFILL_DIALOG)
    public void testShowFillDialog_displayAwareAutofillDialogEnabled_usesWindowContextDisplayId()
            throws Exception {
        AutofillId focusedId = new AutofillId(1);
        FillResponse response = new FillResponse.Builder()
                .setAuthentication(
                        new AutofillId[] { focusedId }, mMockAuthentication, mMockPresentation)
                .build();
        ComponentName componentName = new ComponentName("test.package", "TestClass");

        mAutoFillUI.showFillDialog(
                focusedId,
                response,
                /* filterText= */ null,
                "test.package",
                componentName,
                mMockServiceIcon,
                mMockCallback,
                mDefaultContext,
                TEST_SESSION_ID,
                /* compatMode= */ false,
                /* presentationStatsEventLogger= */ null,
                new Object());
        waitHandlerIdle(UiThread.getHandler());

        assertThat(mDefaultContext.mCreateWindowContextCalled).isTrue();
        verify(mMockUiModeMgr).isNightMode(eq(EXTERNAL_DISPLAY_ID));
    }

    @Test
    @DisableFlags(Flags.FLAG_DISPLAY_AWARE_AUTOFILL_DIALOG)
    public void testShowFillDialog_displayAwareAutofillDialogDisabled_usesDefaultDisplayId()
            throws Exception {
        AutofillId focusedId = new AutofillId(1);
        FillResponse response = new FillResponse.Builder()
                .setAuthentication(
                        new AutofillId[] { focusedId }, mMockAuthentication, mMockPresentation)
                .build();
        ComponentName componentName = new ComponentName("test.package", "TestClass");

        mAutoFillUI.showFillDialog(
                focusedId,
                response,
                /* filterText= */ null,
                "test.package",
                componentName,
                mMockServiceIcon,
                mMockCallback,
                mDefaultContext,
                TEST_SESSION_ID,
                /* compatMode= */ false,
                /* presentationStatsEventLogger= */ null,
                new Object());
        waitHandlerIdle(UiThread.getHandler());

        assertThat(mDefaultContext.mCreateWindowContextCalled).isFalse();
        verify(mMockUiModeMgr).isNightMode(eq(DEFAULT_DISPLAY_ID));
    }

    @Test
    @EnableFlags(Flags.FLAG_DISPLAY_AWARE_AUTOFILL_DIALOG)
    public void testShowSaveUi_displayAwareAutofillDialogEnabled_usesWindowContextDisplayId()
            throws Exception {
        SaveInfo info = new SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_GENERIC).build();
        ComponentName componentName = new ComponentName("test.package", "TestClass");
        PendingUi pendingUi = new PendingUi(mMockToken, TEST_SESSION_ID, mMockClient);

        try {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .adoptShellPermissionIdentity();
            mAutoFillUI.showSaveUi(
                    "TestService",
                    mMockServiceIcon,
                    "test.package",
                    info,
                    mMockValueFinder,
                    componentName,
                    mMockCallback,
                    mDefaultContext,
                    pendingUi,
                    /* isUpdate= */ false,
                    /* compatMode= */ false,
                    /* showServiceIcon= */ false,
                    mMockSaveEventLogger);
            waitHandlerIdle(UiThread.getHandler());
        } finally {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .dropShellPermissionIdentity();
        }

        assertThat(mDefaultContext.mCreateWindowContextCalled).isTrue();
        verify(mMockUiModeMgr).isNightMode(eq(EXTERNAL_DISPLAY_ID));
    }

    @Test
    @DisableFlags(Flags.FLAG_DISPLAY_AWARE_AUTOFILL_DIALOG)
    public void testShowSaveUi_displayAwareAutofillDialogDisabled_usesDefaultDisplayId()
            throws Exception {
        SaveInfo info = new SaveInfo.Builder(SaveInfo.SAVE_DATA_TYPE_GENERIC).build();
        ComponentName componentName = new ComponentName("test.package", "TestClass");
        PendingUi pendingUi = new PendingUi(mMockToken, TEST_SESSION_ID, mMockClient);

        try {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .adoptShellPermissionIdentity();
            mAutoFillUI.showSaveUi(
                    "TestService",
                    mMockServiceIcon,
                    "test.package",
                    info,
                    mMockValueFinder,
                    componentName,
                    mMockCallback,
                    mDefaultContext,
                    pendingUi,
                    /* isUpdate= */ false,
                    /* compatMode= */ false,
                    /* showServiceIcon= */ false,
                    mMockSaveEventLogger);
            waitHandlerIdle(UiThread.getHandler());
        } finally {
            InstrumentationRegistry.getInstrumentation()
                    .getUiAutomation()
                    .dropShellPermissionIdentity();
        }

        assertThat(mDefaultContext.mCreateWindowContextCalled).isFalse();
        verify(mMockUiModeMgr).isNightMode(eq(DEFAULT_DISPLAY_ID));
    }

    private static void waitHandlerIdle(Handler handler) {
        handler.runWithScissors(() -> { }, 0 /* timeout */);
    }

    private static class TestContext extends ContextWrapper {
        private final int mDisplayId;
        private Context mWindowContext;
        private boolean mCreateWindowContextCalled;

        TestContext(Context base, int displayId) {
            super(base);
            mDisplayId = displayId;
        }

        void setWindowContext(Context windowContext) {
            mWindowContext = windowContext;
        }

        @Override
        public int getDisplayId() {
            return mDisplayId;
        }

        @Override
        public Context createWindowContext(int type, Bundle options) {
            if (type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
                mCreateWindowContextCalled = true;
                return mWindowContext != null ? mWindowContext : this;
            }
            return super.createWindowContext(type, options);
        }

        @Override
        public Context createContextAsUser(UserHandle user, int flags) {
            return this;
        }
    }
}
