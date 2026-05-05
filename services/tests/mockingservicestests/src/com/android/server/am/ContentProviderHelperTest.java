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

package com.android.server.am;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.app.ApplicationExitInfo;
import android.app.IApplicationThread;
import android.content.ComponentName;
import android.content.Context;
import android.content.IContentProvider;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ProviderInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Process;
import android.os.UserHandle;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.LocalServices;
import com.android.server.ServiceThread;
import com.android.server.am.psc.PlatformCompatCache;
import com.android.server.appop.AppOpsService;
import com.android.server.compat.PlatformCompat;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

/**
 * Tests for {@link ContentProviderHelper}.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ContentProviderHelperTest {
    @Rule public final MockitoRule mockito = MockitoJUnit.rule();

    private static final String TEST_PACKAGE_NAME = "com.test.package";
    private static final String TEST_PROCESS_NAME = "test-proc";
    private static final int TEST_UID = 10001;
    private static final String TEST_SYSTEM_UI_COMPONENT = "com.test.systemui/.SystemUIService";

    @Mock private PackageManagerInternal mPmi;
    @Mock private PlatformCompat mPlatformCompat;

    private ActivityManagerService mAms;
    private ContentProviderHelper mHelper;
    private ServiceThread mHandlerThread;

    @Before
    public void setUp() {
        PlatformCompatCache.resetForTesting();
        final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

        doReturn(ComponentName.unflattenFromString(TEST_SYSTEM_UI_COMPONENT))
                .when(mPmi).getSystemUiServiceComponent();
        LocalServices.addService(PackageManagerInternal.class, mPmi);

        mHandlerThread = new ServiceThread("TestThread", Process.THREAD_PRIORITY_DEFAULT,
                /* allowIo= */ false);
        mHandlerThread.start();
        mAms = spy(new ActivityManagerService(new TestInjector(context), mHandlerThread));
        mAms.mActivityTaskManager = spy(new ActivityTaskManagerService(context));
        mAms.mAtmInternal = spy(mAms.mActivityTaskManager.getAtmInternal());
        mAms.mPackageManagerInt = mPmi;
        mHelper = new ContentProviderHelper(mAms, false);
    }

    @After
    public void tearDown() {
        PlatformCompatCache.resetForTesting();
        LocalServices.removeAllServicesForTest();
        if (mHandlerThread != null) {
            mHandlerThread.quit();
        }
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUnstableProviderDied_usesCorrectAppExitReason() {
        final ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = TEST_PACKAGE_NAME;
        ai.uid = TEST_UID;

        final ProcessRecord proc = spy(new ProcessRecord(mAms, ai, TEST_PROCESS_NAME, ai.uid));
        doReturn(mock(IApplicationThread.class)).when(proc).getThread();

        final ProviderInfo info = new ProviderInfo();
        info.applicationInfo = ai;
        final ContentProviderRecord cpr = new ContentProviderRecord(mAms, info, ai,
                /* componentName= */ null, /* singleton= */ false);
        cpr.mProc = proc;

        final IContentProvider provider = mock(IContentProvider.class);
        final IBinder binder = mock(IBinder.class);
        doReturn(binder).when(provider).asBinder();
        // Return false to simulate the binder being dead
        doReturn(false).when(binder).pingBinder();
        cpr.mProvider = provider;

        final ContentProviderConnection conn = new ContentProviderConnection(cpr,
                mock(ProcessRecord.class), ai.packageName, UserHandle.getUserId(ai.uid));

        mHelper.unstableProviderDied(conn);

        verify(mAms).appDiedLocked(eq(proc), anyString(),
                eq(ApplicationExitInfo.REASON_OTHER),
                eq(ApplicationExitInfo.SUBREASON_PROVIDER_CLIENT_REPORTED_DEATH));
    }

    private class TestInjector extends ActivityManagerService.Injector {
        TestInjector(Context context) {
            super(context);
        }

        @Override
        public AppOpsService getAppOpsService(Handler handler) {
            return mock(AppOpsService.class);
        }

        @Override
        public Handler getUiHandler(ActivityManagerService service) {
            return new Handler(mHandlerThread.getLooper());
        }

        @Override
        public PlatformCompat getPlatformCompat() {
            return mPlatformCompat;
        }
    }

    // TODO: b/302724778 - Remove manual JNI load
    static {
        System.loadLibrary("mockingservicestestjni");
    }
}
