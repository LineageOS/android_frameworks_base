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

package android.service.personalcontext.embedded;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.RemoteException;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.PublishedContextHint;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.InsightCollection;
import android.view.SurfaceControlViewHost.SurfacePackage;
import android.view.View;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.security.GeneralSecurityException;
import java.util.Random;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class InsightSurfaceClientInfoTest {
    @Mock private IInsightSurfaceClient mClient;
    @Mock private IInsightSurfaceSession mSession;
    @Mock private SurfacePackage mSurfacePackage;

    @Before
    public void setup() {
        MockitoAnnotations.openMocks(this);
    }

    @Test
    public void testInsightSurfaceClientInfoCreation() {
        final UUID clientId = UUID.randomUUID();
        final int widthMeasureSpec = 1;
        final int heightMeasureSpec = 2;
        final int displayId = 3;
        final Color backgroundColor = Color.valueOf(Color.RED);
        final int nestedScrollingAxes = View.SCROLL_AXIS_HORIZONTAL | View.SCROLL_AXIS_VERTICAL;
        final boolean nestedScrollAxisLocked = true;
        final boolean shouldBlur = true;
        final int themeResourceId = 7;
        final String packageName = "package.name";
        final Configuration configuration = new Configuration();

        final InsightSurfaceClientInfo clientInfo =
                new InsightSurfaceClientInfo(
                        clientId,
                        displayId,
                        widthMeasureSpec,
                        heightMeasureSpec,
                        backgroundColor,
                        nestedScrollingAxes,
                        nestedScrollAxisLocked,
                        shouldBlur,
                        themeResourceId,
                        packageName,
                        configuration,
                        Bundle.EMPTY,
                        mClient);

        assertThat(clientInfo.getId()).isEqualTo(clientId);
        assertThat(clientInfo.getMeasureSpecWidth()).isEqualTo(widthMeasureSpec);
        assertThat(clientInfo.getMeasureSpecHeight()).isEqualTo(heightMeasureSpec);
        assertThat(clientInfo.getExtras()).isEqualTo(Bundle.EMPTY);
        assertThat(clientInfo.getDisplayId()).isEqualTo(displayId);
        assertThat(clientInfo.getConfiguration()).isEqualTo(configuration);
        assertThat(clientInfo.getBackgroundColor()).isEqualTo(backgroundColor);
        assertThat(clientInfo.getNestedScrollAxes()).isEqualTo(nestedScrollingAxes);
        assertThat(clientInfo.shouldBlur()).isEqualTo(shouldBlur);
        assertThat(clientInfo.getThemeResourceId()).isEqualTo(themeResourceId);
        assertThat(clientInfo.getPackageName()).isEqualTo(packageName);
        assertThat(clientInfo.getNestedScrollAxisLocked()).isEqualTo(nestedScrollAxisLocked);
    }

    @Test
    public void testOnSurfaceCreated() throws RemoteException {
        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);
        clientInfo.onSurfaceCreated(mSurfacePackage, mSession);
        verify(mClient).onSurfaceCreated(mSurfacePackage, mSession);
    }

    @Test
    public void testOnReceiveInsight() throws RemoteException, GeneralSecurityException {
        final String key = "key";
        final String value = "value";
        final String hintKey = "hintKey";
        final String hintValue = "hintValue";

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        final Bundle insightData = new Bundle();
        insightData.putString(key, value);
        final Bundle hintData = new Bundle();
        hintData.putString(hintKey, hintValue);

        final BundleHint hint = new BundleHint.Builder().setDataBundle(hintData).build();
        final PublishedContextHint signedHint =
                new PublishedContextHint.Builder(hint, generateSignedHintKey()).build();

        final BundleInsight originalInsight = new BundleInsight.Builder()
                .setDataBundle(insightData).addOriginHint(signedHint).build();
        clientInfo.onReceiveInsight(originalInsight);

        final ArgumentCaptor<ContextInsightWrapper> insightArgumentCaptor =
                ArgumentCaptor.forClass(ContextInsightWrapper.class);
        verify(mClient).onReceiveInsight(insightArgumentCaptor.capture());

        final ContextInsight receivedInsight = insightArgumentCaptor.getValue().getContextInsight();

        final BundleInsight asBundleInsight = (BundleInsight) receivedInsight;
        assertThat(asBundleInsight.getDataBundle().getString(key)).isEqualTo(value);

        // Make sure the origin hints have been stripped.
        assertThat(receivedInsight.getOriginHints()).isEmpty();
    }

    @Test
    public void testOnReceiveCollectionInsight() throws RemoteException, GeneralSecurityException {
        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        final BundleHint hint1 = new BundleHint.Builder().build();
        final BundleHint hint2 = new BundleHint.Builder().build();

        final PublishedContextHint signedHint1 =
                new PublishedContextHint.Builder(hint1, generateSignedHintKey()).build();
        final PublishedContextHint signedHint2 =
                new PublishedContextHint.Builder(hint2, generateSignedHintKey()).build();

        final BundleInsight insight1 =
                new BundleInsight.Builder().addOriginHint(signedHint1).build();
        final BundleInsight insight2 =
                new BundleInsight.Builder().addOriginHint(signedHint2).build();

        final InsightCollection insightCollection = new InsightCollection.Builder()
                .addInsight(insight1).addInsight(insight2).build();

        clientInfo.onReceiveInsight(insightCollection);

        final ArgumentCaptor<ContextInsightWrapper> insightArgumentCaptor =
                ArgumentCaptor.forClass(ContextInsightWrapper.class);
        verify(mClient).onReceiveInsight(insightArgumentCaptor.capture());

        final ContextInsight receivedInsight = insightArgumentCaptor.getValue().getContextInsight();

        // Make sure the origin hints have been stripped from the received insight.
        assertThat(receivedInsight.getOriginHints()).isEmpty();

        // Make sure the origin hints have been stripped from the insights in the collection.
        final InsightCollection asInsightCollection = (InsightCollection) receivedInsight;
        assertThat(asInsightCollection.getInsights().get(0).getOriginHints()).isEmpty();
        assertThat(asInsightCollection.getInsights().get(1).getOriginHints()).isEmpty();
    }

    @Test
    public void testShouldBlurUpdate() {
        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);
        assertThat(clientInfo.shouldBlur()).isFalse();
        final InsightSurfaceClientUpdate update = new InsightSurfaceClientUpdate.Builder()
                .setShouldBlur(true)
                .build();
        final InsightSurfaceClientInfo updatedInfo = clientInfo.createInfoFromUpdate(update);
        assertThat(updatedInfo.shouldBlur()).isTrue();
    }

    @Test
    public void testExtrasUpdate() {
        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);
        assertThat(clientInfo.getExtras()).isEqualTo(Bundle.EMPTY);
        final Bundle newExtras = new Bundle();
        newExtras.putString("foo", "bar");
        final InsightSurfaceClientUpdate update = new InsightSurfaceClientUpdate.Builder()
                .setExtras(newExtras)
                .build();
        final InsightSurfaceClientInfo updatedInfo = clientInfo.createInfoFromUpdate(update);
        assertThat(updatedInfo.getExtras()).isEqualTo(newExtras);
    }

    @Test
    public void testOnVisualizationError_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception")).when(mClient).onVisualizationError(anyInt());

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onVisualizationError(1);

        verify(mClient).onVisualizationError(1);
    }

    @Test
    public void testOnRegistered_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception")).when(mClient).onRegistered();

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onRegistered();

        verify(mClient).onRegistered();
    }

    @Test
    public void testOnSurfaceCreated_deadObjectException_doesNotThrow() throws RemoteException {
        doThrow(new DeadObjectException())
                .when(mClient).onSurfaceCreated(mSurfacePackage, mSession);

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onSurfaceCreated(mSurfacePackage, mSession);

        verify(mClient).onSurfaceCreated(mSurfacePackage, mSession);
    }

    @Test
    public void testOnSurfaceCreated_remoteException_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception"))
                .when(mClient).onSurfaceCreated(mSurfacePackage, mSession);

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onSurfaceCreated(mSurfacePackage, mSession);

        verify(mClient).onSurfaceCreated(mSurfacePackage, mSession);
    }

    @Test
    public void testOnSurfaceUpdated_deadObjectException_doesNotThrow() throws RemoteException {
        doThrow(new DeadObjectException()).when(mClient).onSurfaceUpdated(mSurfacePackage);

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onSurfaceUpdated(mSurfacePackage);

        verify(mClient).onSurfaceUpdated(mSurfacePackage);
    }

    @Test
    public void testOnSurfaceUpdated_remoteException_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception"))
                .when(mClient).onSurfaceUpdated(mSurfacePackage);

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onSurfaceUpdated(mSurfacePackage);

        verify(mClient).onSurfaceUpdated(mSurfacePackage);
    }

    @Test
    public void testOnSurfaceReleased_deadObjectException_doesNotThrow() throws RemoteException {
        doThrow(new DeadObjectException()).when(mClient).onSurfaceReleased(mSurfacePackage);

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onSurfaceReleased(mSurfacePackage);

        verify(mClient).onSurfaceReleased(mSurfacePackage);
    }

    @Test
    public void testOnSurfaceReleased_remoteException_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception"))
                .when(mClient).onSurfaceReleased(mSurfacePackage);

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onSurfaceReleased(mSurfacePackage);

        verify(mClient).onSurfaceReleased(mSurfacePackage);
    }

    @Test
    public void testOnReceiveInsight_deadObjectException_doesNotThrow() throws RemoteException {
        doThrow(new DeadObjectException()).when(mClient).onReceiveInsight(any());

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        final ContextInsight insight = new BundleInsight.Builder().build();
        clientInfo.onReceiveInsight(insight);

        verify(mClient).onReceiveInsight(any());
    }

    @Test
    public void testOnReceiveInsight_remoteException_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception")).when(mClient).onReceiveInsight(any());

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        final ContextInsight insight = new BundleInsight.Builder().build();
        clientInfo.onReceiveInsight(insight);

        verify(mClient).onReceiveInsight(any());
    }

    @Test
    public void testOnSizeChanged_deadObjectException_doesNotThrow() throws RemoteException {
        doThrow(new DeadObjectException()).when(mClient).onSizeChanged(anyInt(), anyInt());

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onSizeChanged(100, 200);

        verify(mClient).onSizeChanged(100, 200);
    }

    @Test
    public void testOnSizeChanged_remoteException_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception"))
                .when(mClient).onSizeChanged(anyInt(), anyInt());

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onSizeChanged(100, 200);

        verify(mClient).onSizeChanged(100, 200);
    }

    @Test
    public void testOnScrollStart_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception")).when(mClient).onScrollStart(anyInt());

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onScrollStart(View.SCROLL_AXIS_VERTICAL);

        verify(mClient).onScrollStart(View.SCROLL_AXIS_VERTICAL);
    }

    @Test
    public void testOnScrollDelta_doesNotThrow() throws RemoteException {
        doThrow(new RemoteException("Test Exception")).when(mClient).onScrollDelta(10.0f, 20.0f);

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onScrollDelta(10.0f, 20.0f);

        verify(mClient).onScrollDelta(10.0f, 20.0f);
    }

    @Test
    public void testOnScrollStop_doesNotThrow() throws RemoteException {
        int axes = View.SCROLL_AXIS_VERTICAL | View.SCROLL_AXIS_HORIZONTAL;
        doThrow(new RemoteException("Test Exception"))
                .when(mClient)
                .onScrollStop(axes, 50.0f, 100.0f);

        final InsightSurfaceClientInfo clientInfo = createClientInfo(mClient);

        clientInfo.onScrollStop(axes, 50.0f, 100.0f);

        verify(mClient).onScrollStop(axes, 50.0f, 100.0f);
    }

    private static InsightSurfaceClientInfo createClientInfo(IInsightSurfaceClient client) {
        return new InsightSurfaceClientInfo(
                UUID.randomUUID(),
                0,
                0,
                0,
                Color.valueOf(Color.BLACK),
                View.SCROLL_AXIS_NONE,
                false,
                false,
                Resources.ID_NULL,
                "package.name",
                new Configuration(),
                Bundle.EMPTY,
                client);
    }

    /** Generates a key to use when signing hints. */
    private static SecretKeySpec generateSignedHintKey() {
        byte[] key = new byte[64];
        new Random().nextBytes(key);
        return new SecretKeySpec(key, PublishedContextHint.HMAC_ALGORITHM);
    }
}
