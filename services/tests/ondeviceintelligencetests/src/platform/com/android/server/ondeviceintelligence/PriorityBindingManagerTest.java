/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.ondeviceintelligence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class PriorityBindingManagerTest {

  private static final int TEST_UID_1 = 10001;
  private static final int TEST_UID_2 = 10002;
  private static final int TEST_UID_UNTRACKED = 99999;

  private Context mContext;
  private ActivityManager mMockActivityManager;
  private PriorityBindingManager<ServiceConnector<?>> mManager;
  private ServiceConnector<?> mTopAppConnector;
  private ServiceConnector<?> mFgsConnector;
  private int mTopAppConnectionCreations;
  private int mFgsConnectionCreations;

  @Before
  public void setUp() {
    mContext = mock(Context.class);
    mMockActivityManager = mock(ActivityManager.class);
    when(mContext.getSystemService(ActivityManager.class)).thenReturn(mMockActivityManager);

    mTopAppConnector = mock(ServiceConnector.class);
    mFgsConnector = mock(ServiceConnector.class);
    mTopAppConnectionCreations = 0;
    mFgsConnectionCreations = 0;

    mManager =
        new PriorityBindingManager<>(
            mContext,
            flags -> {
              if (flags == Context.BIND_SCHEDULE_LIKE_TOP_APP) {
                mTopAppConnectionCreations++;
                return mTopAppConnector;
              } else if (flags == Context.BIND_FOREGROUND_SERVICE) {
                mFgsConnectionCreations++;
                return mFgsConnector;
              }
              return mock(ServiceConnector.class);
            });
  }

  @Test
  public void testTrackJob_foregroundUid_createsTopAppBinding() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

    mManager.trackJobElevated(TEST_UID_1);

    assertEquals(1, mTopAppConnectionCreations);
    assertEquals(0, mFgsConnectionCreations);
    assertSame(mTopAppConnector, mManager.getTopAppConnection());
    assertTrue(mManager.getTopAppUids().contains(TEST_UID_1));
    assertNull(mManager.getFgsPriorityConnection());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
    verify(mTopAppConnector).connect();
  }

  @Test
  public void testTrackJob_fgsUid_createsFgsBinding() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);

    mManager.trackJobElevated(TEST_UID_1);

    assertEquals(0, mTopAppConnectionCreations);
    assertEquals(1, mFgsConnectionCreations);
    assertNull(mManager.getTopAppConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertSame(mFgsConnector, mManager.getFgsPriorityConnection());
    assertTrue(mManager.getFgsPriorityUids().contains(TEST_UID_1));
    verify(mFgsConnector).connect();
  }

  @Test
  public void testTrackJob_cachedUid_doesNotCreateBinding() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

    mManager.trackJobElevated(TEST_UID_1);

    assertEquals(0, mTopAppConnectionCreations);
    assertEquals(0, mFgsConnectionCreations);
    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
    assertEquals(1, mManager.getJobCountsByUid().get(TEST_UID_1));
  }

  @Test
  public void testImportanceTransition_fgsToTopApp_switchesBinding() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);
    mManager.trackJobElevated(TEST_UID_1);
    assertSame(mFgsConnector, mManager.getFgsPriorityConnection());
    assertNull(mManager.getTopAppConnection());

    // App elevates to foreground / top app
    mManager.onUidImportance(
        TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

    verify(mFgsConnector).unbind();
    assertNull(mManager.getFgsPriorityConnection());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
    assertSame(mTopAppConnector, mManager.getTopAppConnection());
    assertTrue(mManager.getTopAppUids().contains(TEST_UID_1));
    verify(mTopAppConnector).connect();
  }

  @Test
  public void testImportanceTransition_topAppToFgs_switchesBinding() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
    mManager.trackJobElevated(TEST_UID_1);
    assertSame(mTopAppConnector, mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());

    // App drops to foreground service
    mManager.onUidImportance(
        TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);

    verify(mTopAppConnector).unbind();
    assertNull(mManager.getTopAppConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertSame(mFgsConnector, mManager.getFgsPriorityConnection());
    assertTrue(mManager.getFgsPriorityUids().contains(TEST_UID_1));
    verify(mFgsConnector).connect();
  }

  @Test
  public void testImportanceTransition_topAppToCached_removesBindings() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
    mManager.trackJobElevated(TEST_UID_1);
    assertSame(mTopAppConnector, mManager.getTopAppConnection());

    // App drops to cached background
    mManager.onUidImportance(
        TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

    verify(mTopAppConnector).unbind();
    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
    assertEquals(1, mManager.getJobCountsByUid().get(TEST_UID_1));
  }

  @Test
  public void testImportanceTransition_fgsToCached_removesBindings() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);
    mManager.trackJobElevated(TEST_UID_1);
    assertSame(mFgsConnector, mManager.getFgsPriorityConnection());

    // App drops to background
    mManager.onUidImportance(
        TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_BACKGROUND);

    verify(mFgsConnector).unbind();
    assertNull(mManager.getFgsPriorityConnection());
    assertNull(mManager.getTopAppConnection());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
    assertTrue(mManager.getTopAppUids().isEmpty());
  }

  @Test
  public void testImportanceTransition_cachedToTopApp_createsBinding() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);
    mManager.trackJobElevated(TEST_UID_1);
    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());

    // App comes to foreground
    mManager.onUidImportance(
        TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

    assertSame(mTopAppConnector, mManager.getTopAppConnection());
    assertTrue(mManager.getTopAppUids().contains(TEST_UID_1));
    verify(mTopAppConnector).connect();
  }

  @Test
  public void testImportanceTransition_cachedToFgs_createsBinding() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);
    mManager.trackJobElevated(TEST_UID_1);
    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());

    // App starts foreground service
    mManager.onUidImportance(
        TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);

    assertSame(mFgsConnector, mManager.getFgsPriorityConnection());
    assertTrue(mManager.getFgsPriorityUids().contains(TEST_UID_1));
    verify(mFgsConnector).connect();
  }

  @Test
  public void testMultipleUids_differentPriorities_maintainsBothBindings() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
    when(mMockActivityManager.getUidImportance(TEST_UID_2))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);

    mManager.trackJobElevated(TEST_UID_1);
    mManager.trackJobElevated(TEST_UID_2);

    assertSame(mTopAppConnector, mManager.getTopAppConnection());
    assertTrue(mManager.getTopAppUids().contains(TEST_UID_1));
    assertSame(mFgsConnector, mManager.getFgsPriorityConnection());
    assertTrue(mManager.getFgsPriorityUids().contains(TEST_UID_2));

    // UID 1 goes to CACHED
    mManager.onUidImportance(
        TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

    verify(mTopAppConnector).unbind();
    assertNull(mManager.getTopAppConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertSame(mFgsConnector, mManager.getFgsPriorityConnection());
    assertTrue(mManager.getFgsPriorityUids().contains(TEST_UID_2));

    // UID 2 goes to CACHED
    mManager.onUidImportance(
        TEST_UID_2, ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

    verify(mFgsConnector).unbind();
    assertNull(mManager.getFgsPriorityConnection());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
  }

  @Test
  public void testMultipleUids_samePriority_sharedBinding() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
    when(mMockActivityManager.getUidImportance(TEST_UID_2))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

    mManager.trackJobElevated(TEST_UID_1);
    mManager.trackJobElevated(TEST_UID_2);

    assertEquals(1, mTopAppConnectionCreations);
    assertTrue(mManager.getTopAppUids().contains(TEST_UID_1));
    assertTrue(mManager.getTopAppUids().contains(TEST_UID_2));

    mManager.untrackJobElevated(TEST_UID_1);
    assertSame(mTopAppConnector, mManager.getTopAppConnection());
    assertFalse(mManager.getTopAppUids().contains(TEST_UID_1));
    assertTrue(mManager.getTopAppUids().contains(TEST_UID_2));
    verify(mTopAppConnector, never()).unbind();

    mManager.untrackJobElevated(TEST_UID_2);
    verify(mTopAppConnector).unbind();
    assertNull(mManager.getTopAppConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
  }

  @Test
  public void testMultipleJobsSameUid_trackingCounts() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

    mManager.trackJobElevated(TEST_UID_1);
    mManager.trackJobElevated(TEST_UID_1);
    assertEquals(1, mTopAppConnectionCreations);
    assertEquals(2, mManager.getJobCountsByUid().get(TEST_UID_1));

    mManager.untrackJobElevated(TEST_UID_1);
    assertSame(mTopAppConnector, mManager.getTopAppConnection());
    assertEquals(1, mManager.getJobCountsByUid().get(TEST_UID_1));

    mManager.untrackJobElevated(TEST_UID_1);
    verify(mTopAppConnector).unbind();
    assertNull(mManager.getTopAppConnection());
    assertEquals(-1, mManager.getJobCountsByUid().indexOfKey(TEST_UID_1));
  }

  @Test
  public void testUntrackJobElevated_untrackedUid() {
    mManager.untrackJobElevated(TEST_UID_UNTRACKED);
    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());
    assertEquals(-1, mManager.getJobCountsByUid().indexOfKey(TEST_UID_UNTRACKED));
  }

  @Test
  public void testUpdateUidPriority_notTrackedUid_ignored() {
    mManager.onUidImportance(
        TEST_UID_UNTRACKED, ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
  }

  @Test
  public void testShutdown_cleansUpAllBindings() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
    when(mMockActivityManager.getUidImportance(TEST_UID_2))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);

    mManager.trackJobElevated(TEST_UID_1);
    mManager.trackJobElevated(TEST_UID_2);
    assertNotNull(mManager.getTopAppConnection());
    assertNotNull(mManager.getFgsPriorityConnection());

    mManager.shutdown();

    verify(mTopAppConnector).unbind();
    verify(mFgsConnector).unbind();
    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());
    assertEquals(0, mManager.getJobCountsByUid().size());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
  }

  @Test
  public void testConnectionValidator_invalidConnection_rebinds() {
    ServiceConnector<?> connector1 = mock(ServiceConnector.class);
    ServiceConnector<?> connector2 = mock(ServiceConnector.class);
    boolean[] isValid = new boolean[] {true};
    int[] creationCount = new int[] {0};

    PriorityBindingManager<ServiceConnector<?>> manager =
        new PriorityBindingManager<>(
            mContext,
            flags -> {
              creationCount[0]++;
              return creationCount[0] == 1 ? connector1 : connector2;
            },
            conn -> isValid[0]);

    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

    manager.trackJobElevated(TEST_UID_1);
    assertSame(connector1, manager.getTopAppConnection());
    assertEquals(1, creationCount[0]);

    // Invalidate the validator
    isValid[0] = false;

    // Trigger tracking again -> should rebind
    manager.trackJobElevated(TEST_UID_1);
    verify(connector1).unbind();
    assertSame(connector2, manager.getTopAppConnection());
    assertEquals(2, creationCount[0]);
  }

  @Test
  public void testInvalidateConnections_unbindsAndClearsState() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
    when(mMockActivityManager.getUidImportance(TEST_UID_2))
        .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE);

    mManager.trackJobElevated(TEST_UID_1);
    mManager.trackJobElevated(TEST_UID_2);
    assertSame(mTopAppConnector, mManager.getTopAppConnection());
    assertSame(mFgsConnector, mManager.getFgsPriorityConnection());
    assertTrue(mManager.getTopAppUids().contains(TEST_UID_1));
    assertTrue(mManager.getFgsPriorityUids().contains(TEST_UID_2));

    mManager.invalidateConnections();

    verify(mTopAppConnector).unbind();
    verify(mFgsConnector).unbind();
    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());

    // Subsequent tracking rebinds lazily
    mManager.trackJobElevated(TEST_UID_1);
    assertEquals(2, mTopAppConnectionCreations);
    assertSame(mTopAppConnector, mManager.getTopAppConnection());
  }

  @Test
  public void testTrackJob_securityException_defaultsToCached() {
    when(mMockActivityManager.getUidImportance(TEST_UID_1)).thenThrow(new SecurityException());

    mManager.trackJobElevated(TEST_UID_1);

    assertEquals(1, mManager.getJobCountsByUid().get(TEST_UID_1));
    assertNull(mManager.getTopAppConnection());
    assertNull(mManager.getFgsPriorityConnection());
    assertTrue(mManager.getTopAppUids().isEmpty());
    assertTrue(mManager.getFgsPriorityUids().isEmpty());
  }
}
