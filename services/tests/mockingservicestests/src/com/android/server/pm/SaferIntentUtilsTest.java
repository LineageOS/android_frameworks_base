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

package com.android.server.pm;

import static android.security.Flags.FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM;
import static android.security.Flags.FLAG_ENABLE_INTENT_MATCHING_FLAGS;
import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import com.android.internal.pm.pkg.component.ParsedActivity;
import com.android.internal.pm.pkg.component.ParsedIntentInfo;
import com.android.internal.pm.pkg.component.ParsedMainComponentImpl;
import com.android.server.am.BroadcastFilter;
import com.android.server.compat.PlatformCompat;
import com.android.server.pm.resolution.ComponentResolverApi;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(JUnit4.class)
public class SaferIntentUtilsTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private PlatformCompat mPlatformCompat;
    @Mock private Computer mComputer;
    @Mock private ComponentResolverApi mComponentResolver;

    private AutoCloseable mOpenMocks;

    @Before
    public void setUp() {
        mOpenMocks = MockitoAnnotations.openMocks(this);
        when(mComputer.getComponentResolver()).thenReturn(mComponentResolver);
        // Default platform compat behavior: allow changes (opt-in by default for apps)
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(anyLong(), anyInt()))
                .thenReturn(true);
    }

    @After
    public void tearDown() throws Exception {
        if (mOpenMocks != null) {
            mOpenMocks.close();
        }
    }

    private SaferIntentUtils.IntentArgs createArgs(Intent intent, int callingUid) {
        return createArgs(intent, callingUid, false);
    }

    private SaferIntentUtils.IntentArgs createArgs(
            Intent intent, int callingUid, boolean isReceiver) {
        SaferIntentUtils.IntentArgs args =
                new SaferIntentUtils.IntentArgs(
                        intent, null, isReceiver, false, callingUid, Process.INVALID_PID);
        args.platformCompat = mPlatformCompat;
        args.snapshot = mComputer;
        return args;
    }

    // --- Helper to create ResolveInfo and mock ComponentResolver ---
    private ResolveInfo createResolveInfo(int uid, boolean isReceiver) {
        return createResolveInfo(uid, isReceiver, 0);
    }

    private ResolveInfo createResolveInfo(int uid, boolean isReceiver, int intentMatchingFlags) {
        ResolveInfo ri = new ResolveInfo();
        ri.activityInfo = new ActivityInfo();
        ri.activityInfo.packageName = "com.example";
        ri.activityInfo.name = "TestComponent";
        ri.activityInfo.applicationInfo = new ApplicationInfo();
        ri.activityInfo.applicationInfo.uid = uid;

        ComponentName componentName =
                new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);

        ParsedActivity comp = mock(ParsedActivity.class);
        List<ParsedIntentInfo> intents = new ArrayList<>();
        ParsedIntentInfo intentInfo = mock(ParsedIntentInfo.class);
        IntentFilter filter = new IntentFilter();
        when(intentInfo.getIntentFilter()).thenReturn(filter);
        intents.add(intentInfo);
        doReturn(intents).when(comp).getIntents();
        doReturn(componentName).when(comp).getComponentName();
        doReturn(intentMatchingFlags).when(comp).getIntentMatchingFlags();

        if (isReceiver) {
            when(mComponentResolver.getReceiver(eq(componentName))).thenReturn(comp);
        } else {
            when(mComponentResolver.getActivity(eq(componentName))).thenReturn(comp);
        }
        return ri;
    }

    private BroadcastFilter createBroadcastFilter(int owningUid) {
        BroadcastFilter filter = mock(BroadcastFilter.class);
        doReturn(owningUid).when(filter).getOwningUid();
        return filter;
    }

    // ==================================================================================
    // Tests for blockNullAction
    // ==================================================================================

    // --- ResolveInfo (Activities/Services) ---

    @Test
    @EnableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    public void blockNullAction_resolveInfo_systemUid_blocked_whenFlagEnabled() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat change to isolate system flag
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, false));

        SaferIntentUtils.blockNullAction(args, list);

        assertThat(list).isEmpty();
    }

    @Test
    @DisableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    public void blockNullAction_resolveInfo_systemUid_notBlocked_whenFlagDisabled() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat change
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, false));

        SaferIntentUtils.blockNullAction(args, list);

        assertThat(list).hasSize(1);
    }

    @Test
    @EnableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    public void blockNullAction_resolveInfo_nonSystemUid_notBlocked_bySystemFlag() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat change
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.FIRST_APPLICATION_UID + 1, false));

        SaferIntentUtils.blockNullAction(args, list);

        assertThat(list).hasSize(1);
    }

    // --- BroadcastFilter (Runtime Receivers) ---

    @Test
    @EnableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    public void blockNullAction_broadcastFilter_systemUid_blocked_whenFlagEnabled() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat change
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);

        List<Object> list = new ArrayList<>();
        list.add(createBroadcastFilter(Process.SYSTEM_UID));

        SaferIntentUtils.blockNullAction(args, list);

        assertThat(list).isEmpty();
    }

    @Test
    @DisableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    public void blockNullAction_broadcastFilter_systemUid_notBlocked_whenFlagDisabled() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat change
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);

        List<Object> list = new ArrayList<>();
        list.add(createBroadcastFilter(Process.SYSTEM_UID));

        SaferIntentUtils.blockNullAction(args, list);

        assertThat(list).hasSize(1);
    }

    @Test
    @EnableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    public void blockNullAction_broadcastFilter_nonSystemUid_notBlocked_bySystemFlag() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat change
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);

        List<Object> list = new ArrayList<>();
        list.add(createBroadcastFilter(Process.FIRST_APPLICATION_UID + 1));

        SaferIntentUtils.blockNullAction(args, list);

        assertThat(list).hasSize(1);
    }

    // ==================================================================================
    // Tests for enforceIntentFilterMatching
    // ==================================================================================

    // --- With IntentMatchingFlags (Android B behavior) ---

    @Test
    @EnableFlags({FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM, FLAG_ENABLE_INTENT_MATCHING_FLAGS})
    public void enforceIntentFilterMatching_flagsEnabled_systemUid_blocked_onNullAction() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, false));

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).isEmpty();
    }

    @Test
    @DisableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    @EnableFlags(FLAG_ENABLE_INTENT_MATCHING_FLAGS)
    public void enforceIntentFilterMatching_flagsEnabled_systemUid_notBlocked_whenFlagDisabled() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, false));

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).hasSize(1);
    }

    // --- With AppCompat (Legacy behavior) ---

    @Test
    @EnableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    @DisableFlags(FLAG_ENABLE_INTENT_MATCHING_FLAGS)
    public void enforceIntentFilterMatching_appCompat_systemUid_blocked_onNullAction() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.SYSTEM_UID);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, false));

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).isEmpty();
    }

    @Test
    @DisableFlags({FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM, FLAG_ENABLE_INTENT_MATCHING_FLAGS})
    public void enforceIntentFilterMatching_appCompat_systemUid_notBlocked_whenFlagDisabled() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, false));

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).hasSize(1);
    }

    @Test
    @EnableFlags({FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM, FLAG_ENABLE_INTENT_MATCHING_FLAGS})
    public void enforceIntentFilterMatching_flagsEnabled_systemUid_allowNullAction_notBlocked() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.FIRST_APPLICATION_UID + 11);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        ResolveInfo ri =
                createResolveInfo(
                        Process.SYSTEM_UID,
                        false,
                        ParsedMainComponentImpl.INTENT_MATCHING_FLAGS_ALLOW_NULL_ACTION);
        list.add(ri);

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).hasSize(1);
    }

    // --- Receiver-specific enforceIntentFilterMatching tests ---

    @Test
    @EnableFlags({FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM, FLAG_ENABLE_INTENT_MATCHING_FLAGS})
    public void enforceIntentFilterMatching_receiver_flagsEnabled_systemUid_blocked_onNullAction() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args =
                createArgs(intent, Process.FIRST_APPLICATION_UID + 11, true);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, true));

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).isEmpty();
    }

    @Test
    @DisableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    @EnableFlags(FLAG_ENABLE_INTENT_MATCHING_FLAGS)
    public void
            enforceIntentFilterMatching_receiver_flagsEnabled_systemUid_notBlocked_whenFlagDisabled(
            ) {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args =
                createArgs(intent, Process.FIRST_APPLICATION_UID + 11, true);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, true));

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).hasSize(1);
    }

    @Test
    @EnableFlags({FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM, FLAG_ENABLE_INTENT_MATCHING_FLAGS})
    public void
            enforceIntentFilterMatching_receiver_flagsEnabled_systemUid_allowNullAction_notBlocked()
            {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args =
                createArgs(intent, Process.FIRST_APPLICATION_UID + 11, true);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        ResolveInfo ri =
                createResolveInfo(
                        Process.SYSTEM_UID,
                        true,
                        ParsedMainComponentImpl.INTENT_MATCHING_FLAGS_ALLOW_NULL_ACTION);
        list.add(ri);

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).hasSize(1);
    }

    @Test
    @EnableFlags(FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM)
    @DisableFlags(FLAG_ENABLE_INTENT_MATCHING_FLAGS)
    public void enforceIntentFilterMatching_receiver_appCompat_systemUid_blocked_onNullAction() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(intent, Process.SYSTEM_UID, true);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, true));

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).isEmpty();
    }

    @Test
    @DisableFlags({FLAG_BLOCK_NULL_ACTION_INTENTS_FOR_SYSTEM, FLAG_ENABLE_INTENT_MATCHING_FLAGS})
    public void
            enforceIntentFilterMatching_receiver_appCompat_systemUid_notBlocked_whenFlagDisabled() {
        Intent intent = new Intent(); // Null action
        SaferIntentUtils.IntentArgs args = createArgs(
                intent, Process.FIRST_APPLICATION_UID + 11, true);

        // Disable global compat changes
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(IntentFilter.BLOCK_NULL_ACTION_INTENTS), anyInt()))
                .thenReturn(false);
        when(mPlatformCompat.isChangeEnabledByUidInternalNoLogging(
                        eq(SaferIntentUtils.ENFORCE_INTENTS_TO_MATCH_INTENT_FILTERS), anyInt()))
                .thenReturn(false);

        List<ResolveInfo> list = new ArrayList<>();
        list.add(createResolveInfo(Process.SYSTEM_UID, true));

        SaferIntentUtils.enforceIntentFilterMatching(args, list);

        assertThat(list).hasSize(1);
    }
}
