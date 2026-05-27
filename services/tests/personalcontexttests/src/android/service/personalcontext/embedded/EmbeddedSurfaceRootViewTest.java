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

package android.service.personalcontext.embedded;

import static android.service.personalcontext.embedded.InsightSurfaceSessionException.ERROR_FAILED_TO_CREATE_SESSION;
import static android.view.View.MeasureSpec.makeMeasureSpec;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.view.SurfaceControlViewHost;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class EmbeddedSurfaceRootViewTest {
    @Mock private InsightSurfaceClientInfo mClientInfo;
    @Mock private SurfaceControlViewHost mSurfaceControlViewHost;

    private Context mContext;

    @Before
    public void setup() {
        MockitoAnnotations.openMocks(this);
        mContext = ApplicationProvider.getApplicationContext();
        when(mClientInfo.getId()).thenReturn(UUID.randomUUID());
    }

    @Test
    public void testSetContentView_addsView() {
        EmbeddedSurfaceRootView rootView =
                new EmbeddedSurfaceRootView(mContext, mClientInfo, mSurfaceControlViewHost);
        View child = new View(mContext);

        rootView.setContentView(child);

        assertThat(rootView.getChildCount()).isEqualTo(1);
        assertThat(rootView.getChildAt(0)).isEqualTo(child);
    }

    @Test
    public void testSetContentView_replacesView() {
        EmbeddedSurfaceRootView rootView =
                new EmbeddedSurfaceRootView(mContext, mClientInfo, mSurfaceControlViewHost);
        View child1 = new View(mContext);
        View child2 = new View(mContext);

        rootView.setContentView(child1);
        rootView.setContentView(child2);

        assertThat(rootView.getChildCount()).isEqualTo(1);
        assertThat(rootView.getChildAt(0)).isEqualTo(child2);
    }

    @Test
    public void testRemeasure_sizeChanged_callsRelayoutAndSizeChanged() {
        EmbeddedSurfaceRootView rootView =
                new EmbeddedSurfaceRootView(mContext, mClientInfo, mSurfaceControlViewHost);
        View child = new View(mContext);
        rootView.setContentView(child);

        when(mClientInfo.getMeasureSpecWidth()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        when(mClientInfo.getMeasureSpecHeight()).thenReturn(
                makeMeasureSpec(150, View.MeasureSpec.EXACTLY));

        rootView.executeOnRequestLayoutAction();

        ArgumentCaptor<SurfaceControlViewHost.LayoutParams> lpCaptor =
                ArgumentCaptor.forClass(SurfaceControlViewHost.LayoutParams.class);
        verify(mSurfaceControlViewHost).relayout(lpCaptor.capture());
        assertThat(lpCaptor.getValue().getWidth()).isEqualTo(100);
        assertThat(lpCaptor.getValue().getHeight()).isEqualTo(150);
        verify(mClientInfo).onSizeChanged(100, 150);
    }

    @Test
    public void testRemeasure_sizeUnchanged_doesNotCallRelayoutOrSizeChanged() {
        EmbeddedSurfaceRootView rootView =
                new EmbeddedSurfaceRootView(mContext, mClientInfo, mSurfaceControlViewHost);
        View child = new View(mContext);
        rootView.setContentView(child);

        when(mClientInfo.getMeasureSpecWidth()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        when(mClientInfo.getMeasureSpecHeight()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));

        // First measure (0 -> 100) - will trigger
        rootView.executeOnRequestLayoutAction();
        verify(mSurfaceControlViewHost).relayout(any(SurfaceControlViewHost.LayoutParams.class));
        verify(mClientInfo).onSizeChanged(100, 100);

        // Reset mocks to clear interaction history
        org.mockito.Mockito.reset(mSurfaceControlViewHost, mClientInfo);
        when(mClientInfo.getMeasureSpecWidth()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        when(mClientInfo.getMeasureSpecHeight()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));

        // Second measure (100 -> 100) - should NOT trigger
        rootView.executeOnRequestLayoutAction();
        verify(mSurfaceControlViewHost, never()).relayout(
                any(SurfaceControlViewHost.LayoutParams.class));
        verify(mClientInfo, never()).onSizeChanged(anyInt(), anyInt());
    }

    @Test
    public void testUpdateClientInfo_triggersRemeasureWithNewSpecs() {
        EmbeddedSurfaceRootView rootView =
                new EmbeddedSurfaceRootView(mContext, mClientInfo, mSurfaceControlViewHost);
        View child = new View(mContext);
        rootView.setContentView(child);

        // Measure with first client info
        when(mClientInfo.getMeasureSpecWidth()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        when(mClientInfo.getMeasureSpecHeight()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        rootView.executeOnRequestLayoutAction();
        verify(mClientInfo).onSizeChanged(100, 100);

        // Update client info
        InsightSurfaceClientInfo newClientInfo = mock(InsightSurfaceClientInfo.class);
        when(newClientInfo.getMeasureSpecWidth()).thenReturn(
                makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        when(newClientInfo.getMeasureSpecHeight()).thenReturn(
                makeMeasureSpec(200, View.MeasureSpec.EXACTLY));

        rootView.updateClientInfo(newClientInfo);
        rootView.executeOnRequestLayoutAction();

        verify(newClientInfo).onSizeChanged(200, 200);
    }

    @Test
    public void testOnDestroy_clearsAction() {
        EmbeddedSurfaceRootView rootView =
                new EmbeddedSurfaceRootView(mContext, mClientInfo, mSurfaceControlViewHost);
        View child = new View(mContext);
        rootView.setContentView(child);

        rootView.onDestroy();

        rootView.executeOnRequestLayoutAction();
        verify(mClientInfo, never()).getMeasureSpecWidth();
    }

    @Test
    public void testRemeasure_throwsException_reportsCreateSessionError() {
        EmbeddedSurfaceRootView rootView =
                new EmbeddedSurfaceRootView(mContext, mClientInfo, mSurfaceControlViewHost);
        View child = new View(mContext) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                throw new RuntimeException("Test exception");
            }
        };
        rootView.setContentView(child);

        when(mClientInfo.getMeasureSpecWidth()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));
        when(mClientInfo.getMeasureSpecHeight()).thenReturn(
                makeMeasureSpec(100, View.MeasureSpec.EXACTLY));

        assertThrows(RuntimeException.class, () -> rootView.executeOnRequestLayoutAction());

        verify(mClientInfo).onVisualizationError(ERROR_FAILED_TO_CREATE_SESSION);
    }
}
