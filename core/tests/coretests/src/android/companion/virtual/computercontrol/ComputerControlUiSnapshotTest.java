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

package android.companion.virtual.computercontrol;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.graphics.Rect;
import android.graphics.Region;
import android.os.Bundle;
import android.os.RemoteException;
import android.view.accessibility.AccessibilityInteractionClient;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityServiceConnectionImpl;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.accessibility.IAccessibilityInteractionConnectionCallback;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class ComputerControlUiSnapshotTest {

    private static final int MOCK_CONNECTION_ID = 0xabcd;
    private MockA11yConnection mMockA11yConnection;
    private int mWindowIdCounter = 1;

    /**
     * Simulates the framework accessibility IPC connection. This is required because
     * AccessibilityWindowInfo is final and cannot be mocked. When window.getRoot() is
     * called on a real window instance, it queries this connection over IPC.
     */
    private static class MockA11yConnection extends AccessibilityServiceConnectionImpl {
        private final Map<Integer, AccessibilityNodeInfo> mRootNodeMap = new HashMap<>();

        public void setRootNode(int windowId, AccessibilityNodeInfo rootNode) {
            mRootNodeMap.put(windowId, rootNode);
        }

        @Override
        public String[] findAccessibilityNodeInfoByAccessibilityId(int accessibilityWindowId,
                long accessibilityNodeId, int interactionId,
                IAccessibilityInteractionConnectionCallback callback, int flags, long threadId,
                Bundle arguments) {
            try {
                callback.setFindAccessibilityNodeInfoResult(
                        mRootNodeMap.get(accessibilityWindowId), interactionId);
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }
            return new String[] { "com.example.app" };
        }
    }

    private AccessibilityWindowInfo createWindow(String title, Rect bounds,
            AccessibilityNodeInfo root) {
        AccessibilityWindowInfo window = new AccessibilityWindowInfo();
        int windowId = mWindowIdCounter++;
        window.setId(windowId);
        window.setConnectionId(MOCK_CONNECTION_ID);
        window.setTitle(title);
        if (bounds != null) {
            window.setRegionInScreen(new Region(bounds));
        }
        mMockA11yConnection.setRootNode(windowId, root);
        return window;
    }

    @Before
    public void setUp() {
        mMockA11yConnection = new MockA11yConnection();
        AccessibilityInteractionClient.addConnection(
                MOCK_CONNECTION_ID, mMockA11yConnection, /*initializeCache=*/false);
    }

    @After
    public void tearDown() {
        AccessibilityInteractionClient.removeConnection(MOCK_CONNECTION_ID);
    }

    @Test
    public void snapshot_convertsAccessibilityWindowsAndNodesCorrectly() {
        // Mock child node
        AccessibilityNodeInfo child = mock(AccessibilityNodeInfo.class);
        when(child.getText()).thenReturn("Child Text");
        when(child.isVisibleToUser()).thenReturn(true);
        doAnswer(inv -> {
            Rect r = inv.getArgument(0);
            r.set(30, 40, 100, 100);
            return null;
        }).when(child).getBoundsInScreen(any(Rect.class));
        when(child.isClickable()).thenReturn(false);
        when(child.getChildCount()).thenReturn(0);

        // Mock root node
        AccessibilityNodeInfo root = mock(AccessibilityNodeInfo.class);
        when(root.getText()).thenReturn("Root Text");
        when(root.isVisibleToUser()).thenReturn(true);
        when(root.getContentDescription()).thenReturn("Root Desc");
        when(root.getHintText()).thenReturn("Root Hint");
        when(root.getClassName()).thenReturn("android.widget.FrameLayout");
        when(root.getPackageName()).thenReturn("com.example.app");
        when(root.getViewIdResourceName()).thenReturn("com.example.app:id/root");
        when(root.isClickable()).thenReturn(true);
        when(root.isLongClickable()).thenReturn(true);
        when(root.isCheckable()).thenReturn(true);
        when(root.isChecked()).thenReturn(true);
        when(root.isFocusable()).thenReturn(true);
        when(root.isFocused()).thenReturn(true);
        when(root.isEditable()).thenReturn(true);
        when(root.isScrollable()).thenReturn(true);
        when(root.isEnabled()).thenReturn(true);
        when(root.isPassword()).thenReturn(true);
        when(root.isSelected()).thenReturn(true);
        doAnswer(inv -> {
            Rect r = inv.getArgument(0);
            r.set(10, 20, 200, 400);
            return null;
        }).when(root).getBoundsInScreen(any(Rect.class));
        when(root.getChildCount()).thenReturn(1);
        when(root.getChild(0)).thenReturn(child);

        // Create window
        AccessibilityWindowInfo window = createWindow(
                "Test Window", new Rect(10, 20, 200, 400), root);

        ComputerControlUiSnapshot snapshot =
                ComputerControlUiSnapshot.fromAccessibilityWindowInfos(List.of(window));

        assertThat(snapshot.getWindows()).hasSize(1);
        ComputerControlUiSnapshot.WindowNode snapWindow = snapshot.getWindows().get(0);
        assertThat(snapWindow.getBounds()).isEqualTo(new Rect(10, 20, 200, 400));
        assertThat(snapWindow.getTitle()).isEqualTo("Test Window");
        assertThat(snapWindow.getRoot()).isNotNull();

        ComputerControlUiSnapshot.UiNode rootNode = snapWindow.getRoot();
        assertThat(rootNode.getBounds()).isEqualTo(new Rect(10, 20, 200, 400));
        assertThat(rootNode.getText()).isEqualTo("Root Text");
        assertThat(rootNode.getContentDescription()).isEqualTo("Root Desc");
        assertThat(rootNode.getHintText()).isEqualTo("Root Hint");
        assertThat(rootNode.getClassName()).isEqualTo("android.widget.FrameLayout");
        assertThat(rootNode.getPackageName()).isEqualTo("com.example.app");
        assertThat(rootNode.getEntryId()).isEqualTo("com.example.app:id/root");
        assertThat(rootNode.isClickable()).isTrue();
        assertThat(rootNode.isLongClickable()).isTrue();
        assertThat(rootNode.isCheckable()).isTrue();
        assertThat(rootNode.isChecked()).isTrue();
        assertThat(rootNode.isFocusable()).isTrue();
        assertThat(rootNode.isFocused()).isTrue();
        assertThat(rootNode.isEditable()).isTrue();
        assertThat(rootNode.isScrollable()).isTrue();
        assertThat(rootNode.isEnabled()).isTrue();
        assertThat(rootNode.isPassword()).isTrue();
        assertThat(rootNode.isSelected()).isTrue();
        assertThat(rootNode.getChildren()).hasSize(1);

        ComputerControlUiSnapshot.UiNode childNode = rootNode.getChildren().get(0);
        assertThat(childNode.getBounds()).isEqualTo(new Rect(30, 40, 100, 100));
        assertThat(childNode.getText()).isEqualTo("Child Text");
        assertThat(childNode.isClickable()).isFalse();
        assertThat(childNode.getChildren()).isEmpty();
    }

    @Test
    public void snapshot_filtersOutNonVisibleWindows() {
        AccessibilityNodeInfo rootVisible = mock(AccessibilityNodeInfo.class);
        when(rootVisible.getText()).thenReturn("Visible Root");
        when(rootVisible.isVisibleToUser()).thenReturn(true);

        AccessibilityWindowInfo windowVisible =
                createWindow("Visible Window", null, rootVisible);

        AccessibilityNodeInfo rootInvisible = mock(AccessibilityNodeInfo.class);
        when(rootInvisible.getText()).thenReturn("Invisible Root");
        when(rootInvisible.isVisibleToUser()).thenReturn(false);

        AccessibilityWindowInfo windowInvisible =
                createWindow("Invisible Window", null, rootInvisible);

        AccessibilityWindowInfo windowNoRoot = createWindow("No Root Window", null, null);

        ComputerControlUiSnapshot snapshot =
                ComputerControlUiSnapshot.fromAccessibilityWindowInfos(
                        List.of(windowVisible, windowInvisible, windowNoRoot));

        assertThat(snapshot.getWindows()).hasSize(1);
        assertThat(snapshot.getWindows().get(0).getTitle()).isEqualTo("Visible Window");
    }

    @Test
    public void snapshot_filtersOutNonVisibleSubtree() {
        AccessibilityNodeInfo invisibleChildsChild = mock(AccessibilityNodeInfo.class);
        when(invisibleChildsChild.getText()).thenReturn("Invisible Child's Child");
        when(invisibleChildsChild.isVisibleToUser()).thenReturn(true);

        AccessibilityNodeInfo invisibleChild = mock(AccessibilityNodeInfo.class);
        when(invisibleChild.getText()).thenReturn("Invisible Child");
        when(invisibleChild.isVisibleToUser()).thenReturn(false);
        when(invisibleChild.getChildCount()).thenReturn(1);
        when(invisibleChild.getChild(0)).thenReturn(invisibleChildsChild);

        AccessibilityNodeInfo visibleChild = mock(AccessibilityNodeInfo.class);
        when(visibleChild.getText()).thenReturn("Visible Child");
        when(visibleChild.isVisibleToUser()).thenReturn(true);

        AccessibilityNodeInfo hierarchyRoot = mock(AccessibilityNodeInfo.class);
        when(hierarchyRoot.getText()).thenReturn("Hierarchy Root");
        when(hierarchyRoot.isVisibleToUser()).thenReturn(true);
        when(hierarchyRoot.getChildCount()).thenReturn(2);
        when(hierarchyRoot.getChild(0)).thenReturn(visibleChild);
        when(hierarchyRoot.getChild(1)).thenReturn(invisibleChild);

        AccessibilityWindowInfo window = createWindow("Test Window", null, hierarchyRoot);

        ComputerControlUiSnapshot snapshot =
                ComputerControlUiSnapshot.fromAccessibilityWindowInfos(List.of(window));

        assertThat(snapshot.getWindows()).hasSize(1);
        ComputerControlUiSnapshot.UiNode rootNode = snapshot.getWindows().get(0).getRoot();
        assertThat(rootNode).isNotNull();
        assertThat(rootNode.getChildren()).hasSize(1);
        assertThat(rootNode.getChildren().get(0).getText()).isEqualTo("Visible Child");
    }

    @Test
    public void snapshot_detectsAndBreaksCycles() {
        AccessibilityNodeInfo root = mock(AccessibilityNodeInfo.class);
        when(root.getText()).thenReturn("Root Node");
        when(root.isVisibleToUser()).thenReturn(true);
        when(root.getSourceNodeId()).thenReturn(100L);
        when(root.getChildCount()).thenReturn(1);

        AccessibilityNodeInfo child = mock(AccessibilityNodeInfo.class);
        when(child.getText()).thenReturn("Child Node");
        when(child.isVisibleToUser()).thenReturn(true);
        when(child.getSourceNodeId()).thenReturn(200L);
        when(child.getChildCount()).thenReturn(1);

        // Set up the cycle: root -> child -> root
        when(root.getChild(0)).thenReturn(child);
        when(child.getChild(0)).thenReturn(root);

        AccessibilityWindowInfo window = createWindow("Test Window", null, root);

        ComputerControlUiSnapshot snapshot =
                ComputerControlUiSnapshot.fromAccessibilityWindowInfos(List.of(window));

        assertThat(snapshot.getWindows()).hasSize(1);
        ComputerControlUiSnapshot.UiNode rootNode = snapshot.getWindows().get(0).getRoot();
        assertThat(rootNode).isNotNull();
        assertThat(rootNode.getText()).isEqualTo("Root Node");
        assertThat(rootNode.getChildren()).hasSize(1);

        ComputerControlUiSnapshot.UiNode childNode = rootNode.getChildren().get(0);
        assertThat(childNode.getText()).isEqualTo("Child Node");
        // The cyclic path child -> root should have been detected and cut off
        assertThat(childNode.getChildren()).isEmpty();
    }

    @Test
    public void snapshot_enforcesMaxDepthLimit() {
        // Create a chain of nodes: Node0 -> Node1 -> ... -> Node55
        final int chainLength = 60;
        AccessibilityNodeInfo[] nodes = new AccessibilityNodeInfo[chainLength];
        for (int i = 0; i < chainLength; i++) {
            nodes[i] = mock(AccessibilityNodeInfo.class);
            when(nodes[i].getText()).thenReturn("Node" + i);
            when(nodes[i].isVisibleToUser()).thenReturn(true);
            when(nodes[i].getSourceNodeId()).thenReturn((long) (i + 1));
            when(nodes[i].getChildCount()).thenReturn(1);
        }

        for (int i = 0; i < chainLength - 1; i++) {
            when(nodes[i].getChild(0)).thenReturn(nodes[i + 1]);
        }
        when(nodes[chainLength - 1].getChildCount()).thenReturn(0);

        AccessibilityWindowInfo window = createWindow("Test Window", null, nodes[0]);

        ComputerControlUiSnapshot snapshot =
                ComputerControlUiSnapshot.fromAccessibilityWindowInfos(List.of(window));

        assertThat(snapshot.getWindows()).hasSize(1);
        ComputerControlUiSnapshot.UiNode current = snapshot.getWindows().get(0).getRoot();
        int depth = 0;
        while (!current.getChildren().isEmpty()) {
            current = current.getChildren().get(0);
            depth++;
        }

        // Max depth limit is 50, so the depth of child nodes should be capped at 50
        assertThat(depth).isEqualTo(50);
    }

    @Test
    public void snapshot_parcelableImplementation_marshalsAndUnmarshalsCorrectly() {
        // Mock child node
        AccessibilityNodeInfo child = mock(AccessibilityNodeInfo.class);
        when(child.getText()).thenReturn("Child Text");
        when(child.isVisibleToUser()).thenReturn(true);
        doAnswer(inv -> {
            Rect r = inv.getArgument(0);
            r.set(30, 40, 100, 100);
            return null;
        }).when(child).getBoundsInScreen(any(Rect.class));
        when(child.isClickable()).thenReturn(false);
        when(child.getChildCount()).thenReturn(0);

        // Mock root node
        AccessibilityNodeInfo root = mock(AccessibilityNodeInfo.class);
        when(root.getText()).thenReturn("Root Text");
        when(root.isVisibleToUser()).thenReturn(true);
        when(root.getContentDescription()).thenReturn("Root Desc");
        when(root.getHintText()).thenReturn("Root Hint");
        when(root.getClassName()).thenReturn("android.widget.FrameLayout");
        when(root.getPackageName()).thenReturn("com.example.app");
        when(root.getViewIdResourceName()).thenReturn("com.example.app:id/root");
        when(root.isClickable()).thenReturn(true);
        when(root.isLongClickable()).thenReturn(true);
        when(root.isCheckable()).thenReturn(true);
        when(root.isChecked()).thenReturn(true);
        when(root.isFocusable()).thenReturn(true);
        when(root.isFocused()).thenReturn(true);
        when(root.isEditable()).thenReturn(true);
        when(root.isScrollable()).thenReturn(true);
        when(root.isEnabled()).thenReturn(true);
        when(root.isPassword()).thenReturn(true);
        when(root.isSelected()).thenReturn(true);
        doAnswer(inv -> {
            Rect r = inv.getArgument(0);
            r.set(10, 20, 200, 400);
            return null;
        }).when(root).getBoundsInScreen(any(Rect.class));
        when(root.getChildCount()).thenReturn(1);
        when(root.getChild(0)).thenReturn(child);

        // Create window
        AccessibilityWindowInfo window = createWindow(
                "Test Window", new Rect(10, 20, 200, 400), root);

        ComputerControlUiSnapshot originalSnapshot =
                ComputerControlUiSnapshot.fromAccessibilityWindowInfos(List.of(window));

        // Marshal to Parcel
        android.os.Parcel parcel = android.os.Parcel.obtain();
        originalSnapshot.writeToParcel(parcel, 0);

        // Reset parcel for reading
        parcel.setDataPosition(0);

        // Unmarshal from Parcel
        ComputerControlUiSnapshot parceledSnapshot =
                ComputerControlUiSnapshot.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        // Verify matches original
        assertThat(parceledSnapshot.getWindows()).hasSize(1);
        ComputerControlUiSnapshot.WindowNode snapWindow = parceledSnapshot.getWindows().get(0);
        assertThat(snapWindow.getBounds()).isEqualTo(new Rect(10, 20, 200, 400));
        assertThat(snapWindow.getTitle()).isEqualTo("Test Window");
        assertThat(snapWindow.getRoot()).isNotNull();

        ComputerControlUiSnapshot.UiNode rootNode = snapWindow.getRoot();
        assertThat(rootNode.getBounds()).isEqualTo(new Rect(10, 20, 200, 400));
        assertThat(rootNode.getText()).isEqualTo("Root Text");
        assertThat(rootNode.getContentDescription()).isEqualTo("Root Desc");
        assertThat(rootNode.getHintText()).isEqualTo("Root Hint");
        assertThat(rootNode.getClassName()).isEqualTo("android.widget.FrameLayout");
        assertThat(rootNode.getPackageName()).isEqualTo("com.example.app");
        assertThat(rootNode.getEntryId()).isEqualTo("com.example.app:id/root");
        assertThat(rootNode.isClickable()).isTrue();
        assertThat(rootNode.isLongClickable()).isTrue();
        assertThat(rootNode.isCheckable()).isTrue();
        assertThat(rootNode.isChecked()).isTrue();
        assertThat(rootNode.isFocusable()).isTrue();
        assertThat(rootNode.isFocused()).isTrue();
        assertThat(rootNode.isEditable()).isTrue();
        assertThat(rootNode.isScrollable()).isTrue();
        assertThat(rootNode.isEnabled()).isTrue();
        assertThat(rootNode.isPassword()).isTrue();
        assertThat(rootNode.isSelected()).isTrue();
        assertThat(rootNode.getChildren()).hasSize(1);

        ComputerControlUiSnapshot.UiNode childNode = rootNode.getChildren().get(0);
        assertThat(childNode.getBounds()).isEqualTo(new Rect(30, 40, 100, 100));
        assertThat(childNode.getText()).isEqualTo("Child Text");
        assertThat(childNode.isClickable()).isFalse();
        assertThat(childNode.getChildren()).isEmpty();
    }

    @Test
    public void snapshot_parcelableImplementation_maxDepthMarshalsAndUnmarshalsCorrectly() {
        // Create a chain of nodes: Node0 -> Node1 -> ... -> Node50 (length 51)
        // Depth of Node50 will be 50.
        final int chainLength = 51;
        AccessibilityNodeInfo[] nodes = new AccessibilityNodeInfo[chainLength];
        for (int i = 0; i < chainLength; i++) {
            nodes[i] = mock(AccessibilityNodeInfo.class);
            when(nodes[i].getText()).thenReturn("Node" + i);
            when(nodes[i].isVisibleToUser()).thenReturn(true);
            when(nodes[i].getSourceNodeId()).thenReturn((long) (i + 1));
            when(nodes[i].getChildCount()).thenReturn(1);
        }

        for (int i = 0; i < chainLength - 1; i++) {
            when(nodes[i].getChild(0)).thenReturn(nodes[i + 1]);
        }
        when(nodes[chainLength - 1].getChildCount()).thenReturn(0);

        AccessibilityWindowInfo window = createWindow("Test Window", null, nodes[0]);

        ComputerControlUiSnapshot originalSnapshot =
                ComputerControlUiSnapshot.fromAccessibilityWindowInfos(List.of(window));

        // Verify original snapshot depth is 50
        ComputerControlUiSnapshot.UiNode current = originalSnapshot.getWindows().get(0).getRoot();
        int depth = 0;
        while (!current.getChildren().isEmpty()) {
            current = current.getChildren().get(0);
            depth++;
        }
        assertThat(depth).isEqualTo(50);

        // Marshal to Parcel
        android.os.Parcel parcel = android.os.Parcel.obtain();
        originalSnapshot.writeToParcel(parcel, 0);

        // Reset parcel for reading
        parcel.setDataPosition(0);

        // Unmarshal from Parcel
        ComputerControlUiSnapshot parceledSnapshot =
                ComputerControlUiSnapshot.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        // Verify we can read it back and it has the same depth
        ComputerControlUiSnapshot.UiNode parceledCurrent =
                parceledSnapshot.getWindows().get(0).getRoot();
        int parceledDepth = 0;
        while (!parceledCurrent.getChildren().isEmpty()) {
            parceledCurrent = parceledCurrent.getChildren().get(0);
            parceledDepth++;
        }
        assertThat(parceledDepth).isEqualTo(50);
    }
}
