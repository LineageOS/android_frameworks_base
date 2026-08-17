/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.display;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.mockito.Mockito.doReturn;

import android.content.Context;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.TestableContext;
import android.util.SparseArray;
import android.view.Display;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.display.feature.flags.Flags;
import com.android.server.wm.DesktopModeHelper;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

public class DisplayGroupAllocatorTest {

    @Rule
    public final TestableContext mTestableContext = new TestableContext(
            InstrumentationRegistry.getInstrumentation().getContext());

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private DisplayGroupAllocator mDga;

    @Mock
    LogicalDisplay mLogicalDisplayMock;

    @Mock
    DisplayDevice mDisplayDeviceMock;

    DisplayGroupAllocator.Injector mInjector;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
    }

    private DisplayGroupAllocator.Injector createInjector(
            boolean simulateExtendedMode, boolean activated) {
        return new DisplayGroupAllocator.Injector() {
            @Override
            boolean canDisplayHostTasksLocked(LogicalDisplay display) {
                return true;
            }

            @Override
            boolean isDesktopModeSupportedOnInternalDisplay(Context context) {
                return simulateExtendedMode;
            }

        };
    }

    @Test
    public void testCalculateGroupId_ProjectedMode() {
        assumeTrue(DesktopModeHelper.canEnterDesktopMode(mTestableContext));

        mInjector = createInjector(/* simulateExtendedMode= */ false, /* activated= */ true);
        mDga = new DisplayGroupAllocator(mTestableContext, mInjector);
        mDga.initLater(mTestableContext);

        doReturn(false).when(mLogicalDisplayMock).canHostTasksLocked();
        assertEquals(DisplayGroupAllocator.GROUP_TYPE_SECONDARY,
                mDga.decideRequiredGroupTypeLocked(mLogicalDisplayMock, Display.TYPE_EXTERNAL));

    }
    @Test
    public void testCalculateGroupId_ExtendedMode() {
        assumeTrue(DesktopModeHelper.canEnterDesktopMode(mTestableContext));

        mInjector = createInjector(/* simulateExtendedMode= */ true, /* activated= */ true);
        mDga = new DisplayGroupAllocator(mTestableContext, mInjector);
        mDga.initLater(mTestableContext);

        doReturn(true).when(mLogicalDisplayMock).canHostTasksLocked();

        assertEquals(DisplayGroupAllocator.GROUP_TYPE_PRIMARY,
                mDga.decideRequiredGroupTypeLocked(mLogicalDisplayMock, Display.TYPE_INTERNAL));

    }

    @Test
    public void testCalculateGroupId_DefaultDisplay() {
        assumeTrue(DesktopModeHelper.canEnterDesktopMode(mTestableContext));

        mInjector = createInjector(/* simulateExtendedMode= */ true, /* activated= */ true);
        mDga = new DisplayGroupAllocator(mTestableContext, mInjector);
        mDga.initLater(mTestableContext);

        doReturn(true).when(mLogicalDisplayMock).canHostTasksLocked();
        assertEquals(DisplayGroupAllocator.GROUP_TYPE_PRIMARY,
                mDga.decideRequiredGroupTypeLocked(mLogicalDisplayMock, Display.TYPE_INTERNAL));

    }

    @Test
    public void testCalculateGroupId_NameChoiceObeyed() {
        assumeTrue(DesktopModeHelper.canEnterDesktopMode(mTestableContext));

        mInjector = createInjector(/* simulateExtendedMode= */ true, /* activated= */ true);
        mDga = new DisplayGroupAllocator(mTestableContext, mInjector);
        mDga.initLater(mTestableContext);

        doReturn("name_from_ddc").when(mLogicalDisplayMock).getLayoutGroupNameLocked();
        assertEquals(DisplayGroupAllocator.GROUP_TYPE_PRIMARY,
                mDga.decideRequiredGroupTypeLocked(mLogicalDisplayMock, Display.TYPE_INTERNAL));

    }

    @Test
    public void testCalculateGroupId_OverlayDisplay() {
        assumeTrue(DesktopModeHelper.canEnterDesktopMode(mTestableContext));

        mInjector = createInjector(/* simulateExtendedMode= */ true, /* activated= */ true);
        mDga = new DisplayGroupAllocator(mTestableContext, mInjector);
        mDga.initLater(mTestableContext);

        doReturn(true).when(mLogicalDisplayMock).canHostTasksLocked();
        assertEquals(DisplayGroupAllocator.GROUP_TYPE_PRIMARY,
                mDga.decideRequiredGroupTypeLocked(mLogicalDisplayMock, Display.TYPE_OVERLAY));
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE)
    public void testIsDesktopModeSupportedOnDisplayLocked_VirtualDisplay() {
        assumeTrue(DesktopModeHelper.canEnterDesktopMode(mTestableContext));

        mInjector = createInjector(/* simulateExtendedMode= */ true, /* activated= */ true);
        mDga = new DisplayGroupAllocator(mTestableContext, mInjector);
        mDga.initLater(mTestableContext);

        setupMockVirtualDisplay(DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayDeviceInfo.FLAG_TRUSTED);
        doReturn(true).when(mLogicalDisplayMock).canHostTasksLocked();
        assertTrue(mDga.isDesktopModeSupportedOnDisplayLocked(
                mLogicalDisplayMock, Display.TYPE_VIRTUAL));
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE)
    public void testCalculateGroupId_VirtualDisplay_ProjectedMode() {
        assumeTrue(DesktopModeHelper.canEnterDesktopMode(mTestableContext));

        mInjector = createInjector(/* simulateExtendedMode= */ false, /* activated= */ true);
        mDga = new DisplayGroupAllocator(mTestableContext, mInjector);
        mDga.initLater(mTestableContext);

        setupMockVirtualDisplay(DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayDeviceInfo.FLAG_TRUSTED);
        doReturn(true).when(mLogicalDisplayMock).canHostTasksLocked();
        assertEquals(DisplayGroupAllocator.GROUP_TYPE_SECONDARY,
                mDga.decideRequiredGroupTypeLocked(mLogicalDisplayMock, Display.TYPE_VIRTUAL));
    }

    @Test
    @EnableFlags(Flags.FLAG_VIRTUAL_DISPLAYS_SUPPORT_DESKTOP_MODE)
    public void testCalculateGroupId_VirtualDisplay_ExtendedMode() {
        assumeTrue(DesktopModeHelper.canEnterDesktopMode(mTestableContext));

        mInjector = createInjector(/* simulateExtendedMode= */ true, /* activated= */ true);
        mDga = new DisplayGroupAllocator(mTestableContext, mInjector);
        mDga.initLater(mTestableContext);

        setupMockVirtualDisplay(DisplayDeviceInfo.FLAG_ALLOWS_CONTENT_MODE_SWITCH
                | DisplayDeviceInfo.FLAG_TRUSTED);
        doReturn(true).when(mLogicalDisplayMock).canHostTasksLocked();
        assertEquals(DisplayGroupAllocator.GROUP_TYPE_PRIMARY,
                mDga.decideRequiredGroupTypeLocked(mLogicalDisplayMock, Display.TYPE_VIRTUAL));
    }

    private void setupMockVirtualDisplay(int flags) {
        doReturn(mDisplayDeviceMock).when(mLogicalDisplayMock).getPrimaryDisplayDeviceLocked();
        DisplayDeviceInfo info = new DisplayDeviceInfo();
        info.flags = flags;
        doReturn(info).when(mDisplayDeviceMock).getDisplayDeviceInfoLocked();
    }

    @Test
    public void testCalculateGroupId_NullGroupName_DoesNotThrowNpe() {
        SparseArray<DisplayGroup> displayGroups = new SparseArray<>();
        DisplayGroup nullNamedGroup = new DisplayGroup(0);
        nullNamedGroup.setGroupName(null);
        displayGroups.append(0, nullNamedGroup);

        DisplayGroup secondaryGroup = new DisplayGroup(1);
        secondaryGroup.setGroupName(DisplayGroupAllocator.GROUP_TYPE_SECONDARY);
        displayGroups.append(1, secondaryGroup);

        assertEquals(1, DisplayGroupAllocator.calculateGroupId(
                DisplayGroupAllocator.GROUP_TYPE_SECONDARY, displayGroups));
        assertEquals(Display.INVALID_DISPLAY_GROUP, DisplayGroupAllocator.calculateGroupId(
                DisplayGroupAllocator.GROUP_TYPE_PRIMARY, displayGroups));
    }

    @Test
    public void testCalculateGroupId_NullDisplayGroup_DoesNotThrowNpe() {
        SparseArray<DisplayGroup> displayGroups = new SparseArray<>();
        displayGroups.append(0, null);

        DisplayGroup secondaryGroup = new DisplayGroup(1);
        secondaryGroup.setGroupName(DisplayGroupAllocator.GROUP_TYPE_SECONDARY);
        displayGroups.append(1, secondaryGroup);

        assertEquals(1, DisplayGroupAllocator.calculateGroupId(
                DisplayGroupAllocator.GROUP_TYPE_SECONDARY, displayGroups));
    }

    @Test
    public void testCalculateGroupId_MatchingGroupFound() {
        SparseArray<DisplayGroup> displayGroups = new SparseArray<>();
        DisplayGroup primaryGroup = new DisplayGroup(0);
        primaryGroup.setGroupName(DisplayGroupAllocator.GROUP_TYPE_PRIMARY);
        displayGroups.append(0, primaryGroup);

        DisplayGroup secondaryGroup = new DisplayGroup(1);
        secondaryGroup.setGroupName(DisplayGroupAllocator.GROUP_TYPE_SECONDARY);
        displayGroups.append(1, secondaryGroup);

        assertEquals(0, DisplayGroupAllocator.calculateGroupId(
                DisplayGroupAllocator.GROUP_TYPE_PRIMARY, displayGroups));
        assertEquals(1, DisplayGroupAllocator.calculateGroupId(
                DisplayGroupAllocator.GROUP_TYPE_SECONDARY, displayGroups));
    }

    @Test
    public void testCalculateGroupId_NoMatchingGroupFound() {
        SparseArray<DisplayGroup> displayGroups = new SparseArray<>();
        DisplayGroup group = new DisplayGroup(0);
        group.setGroupName("some_other_group");
        displayGroups.append(0, group);

        assertEquals(Display.INVALID_DISPLAY_GROUP, DisplayGroupAllocator.calculateGroupId(
                DisplayGroupAllocator.GROUP_TYPE_PRIMARY, displayGroups));
    }

    @Test
    public void testCalculateGroupId_EmptyDisplayGroups() {
        SparseArray<DisplayGroup> displayGroups = new SparseArray<>();
        assertEquals(Display.INVALID_DISPLAY_GROUP, DisplayGroupAllocator.calculateGroupId(
                DisplayGroupAllocator.GROUP_TYPE_PRIMARY, displayGroups));
    }
}
