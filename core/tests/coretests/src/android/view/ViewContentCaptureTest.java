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

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ContentCaptureOptions;
import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.provider.DeviceConfig;
import android.util.ArrayMap;
import android.util.SparseArray;
import android.view.autofill.AutofillId;
import android.view.contentcapture.ContentCaptureFrame;
import android.view.contentcapture.ContentCaptureFrameCharSequence;
import android.view.contentcapture.ContentCaptureManager;
import android.view.contentcapture.ContentCaptureSession;
import android.view.contentcapture.FakeContentCaptureSession;
import android.view.contentcapture.IContentCaptureDirectManager;
import android.view.contentcapture.IContentCaptureManager;
import android.view.contentcapture.MainContentCaptureSession;
import android.view.contentcapture.SharedContentCaptureFrame;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import com.android.internal.os.IResultReceiver;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@MediumTest
public class ViewContentCaptureTest {

    @Rule
    public ActivityTestRule<ViewContentCaptureTestActivity> mActivityRule = new ActivityTestRule<>(
            ViewContentCaptureTestActivity.class, false, false);

    private ViewContentCaptureTestActivity mActivity;
    private static volatile CountDownLatch sCommitLatch;

    private void waitForCommit() {
        if (sCommitLatch == null) return;
        try {
            if (!sCommitLatch.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Timed out waiting for content capture commit");
            }
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    @After
    public void tearDown() throws Exception {
        ViewContentCaptureTestActivity.sThrowOnContentCaptureManagerLookup = false;
        ViewContentCaptureTestActivity.sCustomContentCaptureManager = null;
        ViewContentCaptureTestActivity.sContentCaptureOptions = null;
        DeviceConfig.setProperties(
                new DeviceConfig.Properties.Builder(DeviceConfig.NAMESPACE_CONTENT_CAPTURE)
                        .build());
    }

    @Test
    public void testContentCapture_version1Disabled_doesNotNotifyAppeared() {
        mActivity = mActivityRule.launchActivity(null);
        mActivity.contentCaptureOptions = new ContentCaptureOptions(
                1, 0, 0, 0, 0, false, ContentCaptureSession.VERSION_2,
                new ContentCaptureOptions.ContentProtectionOptions(), null, new ArrayMap<>());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            View view = new View(mActivity);
            view.layout(0, 0, 100, 100);
            view.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);

            FakeContentCaptureSession fakeSession = new FakeContentCaptureSession(11);
            fakeSession.mVersion = ContentCaptureSession.VERSION_2;
            view.setContentCaptureSession(fakeSession);

            mActivity.setContentView(view);

            // At this point, the view is attached to the window, so it should have triggered the
            // appeared logic.
            assertThat(fakeSession.mInternalNotifyViewAppearedCount).isEqualTo(0);
        });
    }

    @Test
    public void testContentCapture_version1Disabled_doesNotDispatchInteractionEvent() {
        mActivity = mActivityRule.launchActivity(null);
        mActivity.contentCaptureOptions = new ContentCaptureOptions(
                1, 0, 0, 0, 0, false, ContentCaptureSession.VERSION_2,
                new ContentCaptureOptions.ContentProtectionOptions(), null, new ArrayMap<>());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            View view = new View(mActivity);
            view.layout(0, 0, 100, 100);
            view.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);

            FakeContentCaptureSession fakeSession = new FakeContentCaptureSession(11);
            fakeSession.mVersion = ContentCaptureSession.VERSION_1;
            view.setContentCaptureSession(fakeSession);

            mActivity.setContentView(view);

            // Simulate the version 1 getting disabled after the view is attached
            fakeSession.mVersion = ContentCaptureSession.VERSION_2;

            view.performContextClick();

            assertThat(fakeSession.mInternalNotifyContentInteractionEventCount).isEqualTo(0);
        });
    }



    @Test
    public void testContentCapture_version1Enabled_notifiesAppeared() {
        mActivity = mActivityRule.launchActivity(null);
        mActivity.contentCaptureOptions = new ContentCaptureOptions(
                1, 0, 0, 0, 0, false, ContentCaptureSession.VERSION_1,
                new ContentCaptureOptions.ContentProtectionOptions(), null, new ArrayMap<>());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            View view = new View(mActivity);
            view.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);

            FakeContentCaptureSession fakeSession = new FakeContentCaptureSession(11);
            fakeSession.mVersion = ContentCaptureSession.VERSION_1;
            view.setContentCaptureSession(fakeSession);

            mActivity.setContentView(view);

            // Manually trigger dispatch to bypass delay and flush via reflection
            try {
                Method method =
                        View.class.getDeclaredMethod("dispatchProvideContentCaptureStructure");
                method.setAccessible(true);
                method.invoke(view);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            assertThat(fakeSession.mInternalNotifyViewAppearedCount).isEqualTo(1);
        });
    }

    @Test
    public void testContentCapture_version1Enabled_dispatchesInteractionEvent() {
        mActivity = mActivityRule.launchActivity(null);
        mActivity.contentCaptureOptions = new ContentCaptureOptions(
                1, 0, 0, 0, 0, false, ContentCaptureSession.VERSION_1,
                new ContentCaptureOptions.ContentProtectionOptions(), null, new ArrayMap<>());

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            View view = new View(mActivity);
            view.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);

            FakeContentCaptureSession fakeSession = new FakeContentCaptureSession(11);
            fakeSession.mVersion = ContentCaptureSession.VERSION_1;
            view.setContentCaptureSession(fakeSession);

            mActivity.setContentView(view);

            // Manually trigger dispatch to set appeared flag via reflection
            try {
                Method method =
                        View.class.getDeclaredMethod("dispatchProvideContentCaptureStructure");
                method.setAccessible(true);
                method.invoke(view);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

            view.performContextClick();

            // Check if event was added to the delay list via reflection
            try {
                Field attachInfoField = View.class.getDeclaredField("mAttachInfo");
                attachInfoField.setAccessible(true);
                Object attachInfo = attachInfoField.get(view);

                Field eventsField =
                        attachInfo.getClass().getDeclaredField("mContentCaptureInteractionEvents");
                eventsField.setAccessible(true);
                SparseArray<ArrayList<Object>> interactionEvents =
                        (SparseArray<ArrayList<Object>>) eventsField.get(attachInfo);

                ArrayList<Object> events = interactionEvents.get(fakeSession.getId());
                assertThat(events).hasSize(1);
                assertThat(events.get(0)).isEqualTo(view.getAutofillId());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private MainContentCaptureSession setupSessionV2() {
        final MainContentCaptureSession[] sessionRef = new MainContentCaptureSession[1];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ContentCaptureOptions options = new ContentCaptureOptions(
                    1, 0, 0, 0, 0, false, ContentCaptureSession.VERSION_2,
                    new ContentCaptureOptions.ContentProtectionOptions(), null, new ArrayMap<>());
            ViewContentCaptureTestActivity.sContentCaptureOptions = options;

            IContentCaptureManager mockService = mock(IContentCaptureManager.class);
            IContentCaptureDirectManager mockDirectManager =
                    mock(IContentCaptureDirectManager.class);
            IBinder mockBinder = mock(IBinder.class);
            when(mockDirectManager.asBinder()).thenReturn(mockBinder);
            when(mockBinder.queryLocalInterface(any())).thenReturn(mockDirectManager);

            try {
                doAnswer(invocation -> {
                    IResultReceiver receiver = invocation.getArgument(5);
                    Bundle data = new Bundle();
                    data.putBinder("binder", mockBinder);
                    receiver.send(0, data);
                    return null;
                }).when(mockService).startSession(
                        any(),
                        any(),
                        any(),
                        anyInt(),
                        anyInt(),
                        any()
                );
                doAnswer(invocation -> {
                    if (sCommitLatch != null) {
                        sCommitLatch.countDown();
                    }
                    return null;
                }).when(mockDirectManager).onContentCaptureFrameCommit(anyInt());
            } catch (RemoteException e) {
                throw new RuntimeException(e);
            }

            Context targetContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
            ContentCaptureManager manager =
                     new ContentCaptureManager(targetContext, mockService, options);
            ViewContentCaptureTestActivity.sCustomContentCaptureManager = manager;

            sessionRef[0] = (MainContentCaptureSession) manager.getMainContentCaptureSession();
        });
        return sessionRef[0];
    }

    private int findNodeOffset(SharedContentCaptureFrame reader, AutofillId targetId) {
        for (int i = 0; i < reader.getRootNodeListSize(); i++) {
            int rootOffset = reader.getRootNodeListItemOffset(i);
            int offset = findNodeOffsetInSubtree(reader, rootOffset, targetId);
            if (offset != 0) {
                return offset;
            }
        }
        return 0;
    }

    private int findNodeOffsetInSubtree(
            SharedContentCaptureFrame reader, int nodeOffset, AutofillId targetId) {
        ContentCaptureFrame.Cursor cursor = reader.createCursor(nodeOffset);
        if (cursor.getAutofillId().equals(targetId)) {
            if ((cursor.getFlags() & ContentCaptureFrame.Cursor.CHANGE_REMOVED) != 0) {
                return 0;
            }
            return nodeOffset;
        }
        if (cursor.moveToFirstChild()) {
            do {
                int childOffset = cursor.getOffset();
                int offset = findNodeOffsetInSubtree(reader, childOffset, targetId);
                if (offset != 0) {
                    return offset;
                }
            } while (cursor.moveToNextSibling());
        }
        return 0;
    }

    @Test
    public void testContentCaptureV2_initialAppearance() {
        MainContentCaptureSession session = setupSessionV2();
        sCommitLatch = new CountDownLatch(1);
        mActivity = mActivityRule.launchActivity(null);

        final LinearLayout[] rootRef = new LinearLayout[1];
        final View[] viewRef = new View[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout r = new LinearLayout(mActivity);
            r.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            r.layout(0, 0, 1000, 1000);
            mActivity.setContentView(r);
            rootRef[0] = r;

            View v = new View(mActivity);
            v.layout(0, 0, 100, 100);
            v.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            r.addView(v);
            viewRef[0] = v;
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();

            int rootOffset = findNodeOffset(reader, rootRef[0].getAutofillId());
            assertThat(rootOffset).isNotEqualTo(0);

            int viewOffset = findNodeOffset(reader, viewRef[0].getAutofillId());
            assertThat(viewOffset).isNotEqualTo(0);

            ContentCaptureFrame.Cursor cursor = reader.createCursor(viewOffset);
            assertThat(cursor.moveToParent()).isTrue();
            assertThat(cursor.getAutofillId()).isEqualTo(rootRef[0].getAutofillId());
        }
    }

    @Test
    public void testContentCaptureV2_viewImportanceFilter() {
        MainContentCaptureSession session = setupSessionV2();
        sCommitLatch = new CountDownLatch(1);
        mActivity = mActivityRule.launchActivity(null);

        final LinearLayout[] rootRef = new LinearLayout[1];
        final View[] viewRef = new View[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = new LinearLayout(mActivity);
            root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.layout(0, 0, 1000, 1000);
            mActivity.setContentView(root);
            rootRef[0] = root;

            View view = new View(mActivity);
            view.layout(0, 0, 100, 100);
            view.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);

            root.addView(view);
            viewRef[0] = view;
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();

            int rootOffset = findNodeOffset(reader, rootRef[0].getAutofillId());
            assertThat(rootOffset).isNotEqualTo(0);

            int viewOffset = findNodeOffset(reader, viewRef[0].getAutofillId());
            assertThat(viewOffset).isEqualTo(0);
        }
    }

    @Test
    public void testContentCaptureV2_dynamicImportanceChange() {
        MainContentCaptureSession session = setupSessionV2();
        sCommitLatch = new CountDownLatch(1);
        mActivity = mActivityRule.launchActivity(null);

        final View[] viewRef = new View[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = new LinearLayout(mActivity);
            root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.layout(0, 0, 1000, 1000);
            mActivity.setContentView(root);

            View v = new View(mActivity);
            v.layout(0, 0, 100, 100);
            v.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
            root.addView(v);
            viewRef[0] = v;
        });

        waitForCommit();

        // 1. Change importance to YES
        sCommitLatch = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            viewRef[0].setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            viewRef[0].requestLayout();
            viewRef[0].invalidate();
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();
            int viewOffset = findNodeOffset(reader, viewRef[0].getAutofillId());
            assertThat(viewOffset).isNotEqualTo(0);
        }

        // 2. Change importance back to NO
        sCommitLatch = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            viewRef[0].setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
            viewRef[0].requestLayout();
            viewRef[0].invalidate();
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();
            int viewOffset = findNodeOffset(reader, viewRef[0].getAutofillId());
            assertThat(viewOffset).isEqualTo(0);
        }
    }

    @Test
    public void testContentCaptureV2_viewRemoval() {
        MainContentCaptureSession session = setupSessionV2();
        sCommitLatch = new CountDownLatch(1);
        mActivity = mActivityRule.launchActivity(null);

        final LinearLayout[] rootRef = new LinearLayout[1];
        final View[] viewRef = new View[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout r = new LinearLayout(mActivity);
            r.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            r.layout(0, 0, 1000, 1000);
            mActivity.setContentView(r);
            rootRef[0] = r;

            View v = new View(mActivity);
            v.layout(0, 0, 100, 100);
            v.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            r.addView(v);
            viewRef[0] = v;
        });

        waitForCommit();

        // Remove view
        sCommitLatch = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            rootRef[0].removeView(viewRef[0]);
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();
            int viewOffset = findNodeOffset(reader, viewRef[0].getAutofillId());
            assertThat(viewOffset).isEqualTo(0);
        }
    }

    @Test
    public void testContentCaptureV2_layoutPositionShift() {
        MainContentCaptureSession session = setupSessionV2();
        sCommitLatch = new CountDownLatch(1);
        mActivity = mActivityRule.launchActivity(null);

        final View[] viewRef = new View[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = new LinearLayout(mActivity);
            root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.layout(0, 0, 1000, 1000);
            mActivity.setContentView(root);

            View v = new View(mActivity);
            v.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            v.layout(0, 0, 100, 100);
            v.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.addView(v);
            viewRef[0] = v;
        });

        waitForCommit();

        // Shift position
        sCommitLatch = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            viewRef[0].offsetLeftAndRight(50);
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();
            int viewOffset = findNodeOffset(reader, viewRef[0].getAutofillId());
            assertThat(viewOffset).isNotEqualTo(0);

            ContentCaptureFrame.Cursor cursor = reader.createCursor(viewOffset);
            Rect rect = new Rect();
            cursor.getBounds(rect);
            assertThat(rect.left).isEqualTo(50);
            assertThat(rect.right).isEqualTo(150);
        }
    }

    @Test
    public void testContentCaptureV2_parentClippingAndRelativeBounds() {
        MainContentCaptureSession session = setupSessionV2();
        sCommitLatch = new CountDownLatch(1);
        mActivity = mActivityRule.launchActivity(null);

        final LinearLayout[] rootRef = new LinearLayout[1];
        final View[] leafRef = new View[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = new LinearLayout(mActivity);
            root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.layout(0, 0, 1000, 1000);
            mActivity.setContentView(root);
            rootRef[0] = root;

            LinearLayout intermediate = new LinearLayout(mActivity);
            intermediate.layout(0, 0, 500, 500);
            intermediate.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
            intermediate.setPadding(50, 50, 0, 0);
            root.addView(intermediate);

            View l = new View(mActivity);
            l.layout(10, 10, 110, 110);
            l.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            intermediate.addView(l);
            leafRef[0] = l;
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();

            int leafOffset = findNodeOffset(reader, leafRef[0].getAutofillId());
            assertThat(leafOffset).isNotEqualTo(0);

            ContentCaptureFrame.Cursor cursor = reader.createCursor(leafOffset);
            assertThat(cursor.moveToParent()).isTrue();
            assertThat(cursor.getAutofillId()).isEqualTo(rootRef[0].getAutofillId());

            cursor.moveToOffset(leafOffset);
            Rect rect = new Rect();
            cursor.getBounds(rect);
            assertThat(rect.left).isEqualTo(50);
            assertThat(rect.top).isEqualTo(50);
        }
    }

    @Test
    public void testContentCaptureV2_customSelfReportingViews() {
        MainContentCaptureSession session = setupSessionV2();
        sCommitLatch = new CountDownLatch(1);
        mActivity = mActivityRule.launchActivity(null);

        final View[] customViewRef = new View[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = new LinearLayout(mActivity);
            root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.layout(0, 0, 1000, 1000);
            mActivity.setContentView(root);

            View v = new View(mActivity) {
                @Override
                public boolean isContentCaptureSelfReportingEnabled() {
                    return false;
                }
            };
            v.layout(0, 0, 100, 100);
            v.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.addView(v);
            customViewRef[0] = v;
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();
            int viewOffset = findNodeOffset(reader, customViewRef[0].getAutofillId());
            assertThat(viewOffset).isEqualTo(0);
        }
    }

    @Test
    public void testContentCaptureV2_editTextTypingUpdates() {
        MainContentCaptureSession session = setupSessionV2();
        mActivity = mActivityRule.launchActivity(null);

        final EditText[] editTextRef = new EditText[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = new LinearLayout(mActivity);
            root.layout(0, 0, 1000, 1000);
            mActivity.setContentView(root);

            EditText et = new EditText(mActivity);
            et.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.addView(et);
            et.requestFocus();
            editTextRef[0] = et;
        });

        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        sCommitLatch = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().sendStringSync("A");
        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();
            int viewOffset = findNodeOffset(reader, editTextRef[0].getAutofillId());
            assertThat(viewOffset).isNotEqualTo(0);

            ContentCaptureFrame.Cursor cursor = reader.createCursor(viewOffset);
            ContentCaptureFrameCharSequence text = new ContentCaptureFrameCharSequence();
            cursor.readText(text);
            assertThat(text.toString()).isEqualTo("A");
        }
    }

    @Test
    public void testContentCaptureV2_passwordEditTextInitialAppearanceDoesNotReportText() {
        MainContentCaptureSession session = setupSessionV2();
        sCommitLatch = new CountDownLatch(1);
        mActivity = mActivityRule.launchActivity(null);

        final EditText[] editTextRef = new EditText[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = new LinearLayout(mActivity);
            root.layout(0, 0, 1000, 1000);
            mActivity.setContentView(root);

            EditText et = new EditText(mActivity);
            et.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            et.setText("hunter2");
            et.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.addView(et);
            editTextRef[0] = et;
        });

        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();
            int viewOffset = findNodeOffset(reader, editTextRef[0].getAutofillId());
            assertThat(viewOffset).isNotEqualTo(0);

            ContentCaptureFrame.Cursor cursor = reader.createCursor(viewOffset);
            ContentCaptureFrameCharSequence text = new ContentCaptureFrameCharSequence();
            cursor.readText(text);
            assertThat(text.length()).isEqualTo(0);
        }
    }

    @Test
    public void testContentCaptureV2_passwordEditTextTypingDoesNotReportText() {
        MainContentCaptureSession session = setupSessionV2();
        mActivity = mActivityRule.launchActivity(null);

        final EditText[] editTextRef = new EditText[1];

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            LinearLayout root = new LinearLayout(mActivity);
            root.layout(0, 0, 1000, 1000);
            mActivity.setContentView(root);

            EditText et = new EditText(mActivity);
            et.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            et.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);
            root.addView(et);
            et.requestFocus();
            editTextRef[0] = et;
        });

        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        sCommitLatch = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().sendStringSync("A");
        waitForCommit();

        try (SharedContentCaptureFrame reader =
                     session.mContentCaptureFrameDoubleBuffer.beginRead()) {
            assertThat(reader).isNotNull();
            int viewOffset = findNodeOffset(reader, editTextRef[0].getAutofillId());
            assertThat(viewOffset).isNotEqualTo(0);

            ContentCaptureFrame.Cursor cursor = reader.createCursor(viewOffset);
            ContentCaptureFrameCharSequence text = new ContentCaptureFrameCharSequence();
            cursor.readText(text);
            assertThat(text.length()).isEqualTo(0);
        }
    }

    @Test
    public void testContentCaptureV2_nullOptions_doesNotQuerySystemService() {
        mActivity = mActivityRule.launchActivity(null);

        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            ViewContentCaptureTestActivity.sThrowOnContentCaptureManagerLookup = true;
            LinearLayout root = new LinearLayout(mActivity);
            root.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_YES);

            FakeContentCaptureSession fakeSession = new FakeContentCaptureSession(1);
            fakeSession.mVersion = ContentCaptureSession.VERSION_2;
            root.setContentCaptureSession(fakeSession);

            mActivity.setContentView(root);
        });
    }
}
