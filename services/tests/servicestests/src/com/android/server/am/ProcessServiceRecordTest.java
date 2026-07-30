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

import static android.testing.DexmakerShareClassLoaderRule.runWithDexmakerShareClassLoader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import android.content.pm.ServiceInfo;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.am.psc.OomAdjuster;
import com.android.server.am.psc.ProcessStateController;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Unit tests for {@link ProcessServiceRecord}.
 *
 * Build/Install/Run:
 * atest FrameworksServicesTests:ProcessServiceRecordTest
 */
@RunWith(AndroidJUnit4.class)
@Presubmit
public class ProcessServiceRecordTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private ProcessServiceRecord mPsr;
    private ProcessStateController mPsc;

    @Before
    public void setUp() {
        runWithDexmakerShareClassLoader(() -> {
            ActivityManagerService ams = mock(ActivityManagerService.class);
            mPsc = mock(ProcessStateController.class);
            doCallRealMethod().when(mPsc).setHasForegroundServices(
                    any(), anyBoolean(), anyInt(), anyBoolean());
            doReturn(new OomAdjuster.Constants()).when(mPsc).getOomConstants();
            ams.mProcessStateController = mPsc;

            ProcessRecord app = mock(ProcessRecord.class);
            setFieldValue(ProcessRecord.class, app, "mService", ams);

            mPsr = new ProcessServiceRecord(app);
        });
    }

    @Test
    @EnableFlags(Flags.FLAG_EXACT_FGS_TYPE_MATCHING)
    public void testAreForegroundServiceTypesSame_flagEnabled_exactMatchRequired() {
        mPsc.setHasForegroundServices(mPsr, true, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, false);

        assertTrue(mPsr.areForegroundServiceTypesSame(ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                        | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                false));

        assertFalse(mPsr.areForegroundServiceTypesSame(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                false));

        // When types scale down to 0, it should not match
        assertFalse(mPsr.areForegroundServiceTypesSame(0, false));
    }

    @Test
    @DisableFlags(Flags.FLAG_EXACT_FGS_TYPE_MATCHING)
    public void testAreForegroundServiceTypesSame_flagDisabled_subsetAllowed() {
        mPsc.setHasForegroundServices(mPsr, true, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, false);

        assertTrue(mPsr.areForegroundServiceTypesSame(ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                        | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                false));

        // Legacy behavior: subset matches return true
        assertTrue(mPsr.areForegroundServiceTypesSame(
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                false));
    }

    private static <T> void setFieldValue(Class<?> clazz, Object obj, String fieldName, T val) {
        try {
            Field field = clazz.getDeclaredField(fieldName);
            field.setAccessible(true);
            Field mfield = Field.class.getDeclaredField("accessFlags");
            mfield.setAccessible(true);
            mfield.setInt(field, mfield.getInt(field) & ~(Modifier.FINAL | Modifier.PRIVATE));
            field.set(obj, val);
        } catch (NoSuchFieldException | IllegalAccessException e) {
            throw new RuntimeException("Failed to set field " + fieldName, e);
        }
    }
}
