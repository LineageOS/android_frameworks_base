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

import android.content.ContentCaptureOptions;
import android.provider.DeviceConfig;
import android.util.ArrayMap;
import android.util.SparseArray;
import android.view.contentcapture.ContentCaptureSession;
import android.view.contentcapture.FakeContentCaptureSession;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.MediumTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.ActivityTestRule;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

@RunWith(AndroidJUnit4.class)
@MediumTest
public class ViewContentCaptureTest {

    @Rule
    public ActivityTestRule<ViewContentCaptureTestActivity> mActivityRule = new ActivityTestRule<>(
            ViewContentCaptureTestActivity.class, false, false);

    private ViewContentCaptureTestActivity mActivity;

    @After
    public void tearDown() throws Exception {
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
}
