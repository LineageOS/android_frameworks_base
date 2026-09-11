/*
 * Copyright (C) 2023 The Android Open Source Project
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

package android.hardware.biometrics;

import static android.hardware.biometrics.EmbeddedBiometricPrompt.START_MODE_IMMEDIATE;
import static android.hardware.biometrics.Flags.FLAG_EMBEDDED_BP_API;
import static android.hardware.biometrics.PromptVerticalListContentView.MAX_ITEM_NUMBER;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcelable;
import android.os.RemoteException;
import android.os.test.TestLooper;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.DisplayMetrics;
import android.util.SparseArray;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControlViewHost;
import android.view.View;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoJUnitRunner;
import org.mockito.junit.MockitoRule;

import java.util.Random;
import java.util.concurrent.Executor;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(MockitoJUnitRunner.class)
public class BiometricPromptTest {
    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Mock
    private Context mContext;
    @Mock
    private IAuthService mService;
    private BiometricPrompt mBiometricPrompt;

    private CancellationSignal mCancellationSignal;

    private final TestLooper mLooper = new TestLooper();
    private final Handler mHandler = new Handler(mLooper.getLooper());
    private final Executor mExecutor = mHandler::post;

    @Before
    public void setUp() throws RemoteException {
        Resources mockResources = mock(Resources.class);
        when(mContext.getResources()).thenReturn(mockResources);
        when(mockResources.getString(com.android.internal.R.string.biometric_error_canceled))
                .thenReturn("Canceled");
        when(mockResources.getString(com.android.internal.R.string.biometric_error_user_canceled))
                .thenReturn("Canceled");
        when(mContext.getString(com.android.internal.R.string.biometric_error_canceled))
                .thenReturn("Canceled");
        when(mContext.getString(com.android.internal.R.string.biometric_error_user_canceled))
                .thenReturn("Canceled");

        DisplayMetrics metrics = new DisplayMetrics();
        metrics.density = 1.0f;
        metrics.densityDpi = DisplayMetrics.DENSITY_DEFAULT;
        when(mockResources.getDisplayMetrics()).thenReturn(metrics);

        Configuration mockConfig = new Configuration();
        when(mockResources.getConfiguration()).thenReturn(mockConfig);

        ApplicationInfo appInfo = new ApplicationInfo();
        appInfo.targetSdkVersion = Build.VERSION_CODES.CUR_DEVELOPMENT;
        when(mContext.getApplicationInfo()).thenReturn(appInfo);

        PackageManager mockPm = mock(PackageManager.class);
        when(mContext.getPackageManager()).thenReturn(mockPm);

        when(mContext.getMainExecutor()).thenReturn(mExecutor);
        when(mContext.getMainLooper()).thenReturn(mLooper.getLooper());
        DisplayManager dm = new DisplayManager(mContext);
        when(mContext.getSystemServiceName(DisplayManager.class)).thenReturn(
                Context.DISPLAY_SERVICE);
        when(mContext.getSystemService(Context.DISPLAY_SERVICE)).thenReturn(dm);
        when(mContext.getSystemService(DisplayManager.class)).thenReturn(dm);
        when(mContext.createDisplayContext(any())).thenReturn(mContext);
        when(mContext.createWindowContext(anyInt(), any())).thenReturn(mContext);

        mBiometricPrompt = new BiometricPrompt.Builder(mContext)
                .setUseDefaultSubtitle()
                .setUseDefaultTitle()
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .setService(mService)
                .build();

        mCancellationSignal = new CancellationSignal();
        when(mService.authenticate(any(), anyLong(), anyInt(), any(), anyString(), any()))
                .thenReturn(0L);
        when(mContext.getPackageName()).thenReturn("BiometricPromptTest");
    }

    @Test
    public void testCancellationAfterAuthenticationFailed() throws RemoteException {
        ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        BiometricPrompt.AuthenticationCallback callback =
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationError(int errorCode, CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                    }
                };
        mBiometricPrompt.authenticate(mCancellationSignal, mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onAuthenticationFailed();
        mLooper.dispatchAll();
        mCancellationSignal.cancel();

        verify(mService).cancelAuthentication(any(), anyString(), anyLong());
    }

    @Test
    public void testLogoDescription_null() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new BiometricPrompt.Builder(mContext).setLogoDescription(null)
        );

        assertThat(e).hasMessageThat().isEqualTo("Logo description passed in can not be null");
    }

    @Test
    public void testMoreOptionsButton_ExecutorNull() {
        PromptContentViewWithMoreOptionsButton.Builder builder =
                new PromptContentViewWithMoreOptionsButton.Builder().setMoreOptionsButtonListener(
                        null, null);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                builder::build
        );

        assertThat(e).hasMessageThat().contains(
                "The executor for the listener of more options button on prompt content must be "
                        + "set");
    }

    @Test
    public void testMoreOptionsButton_ListenerNull() {
        PromptContentViewWithMoreOptionsButton.Builder builder =
                new PromptContentViewWithMoreOptionsButton.Builder().setMoreOptionsButtonListener(
                        mExecutor, null);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                builder::build
        );

        assertThat(e).hasMessageThat().contains(
                "The listener of more options button on prompt content must be set");
    }

    @Test
    public void testVerticalList_itemNumLimit() {
        PromptVerticalListContentView.Builder builder = new PromptVerticalListContentView.Builder();

        for (int i = 0; i < MAX_ITEM_NUMBER; i++) {
            builder.addListItem(new PromptContentItemBulletedText(generateRandomString(10)));
        }

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> builder.addListItem(
                        new PromptContentItemBulletedText(generateRandomString(10)))
        );

        assertThat(e).hasMessageThat().contains(
                "The number of list items exceeds ");
    }

    @Test
    public void testOnDialogDismissed_dialogDismissedNegative() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final BiometricPrompt.AuthenticationCallback callback =
                mock(BiometricPrompt.AuthenticationCallback.class);
        mBiometricPrompt.authenticate(mCancellationSignal, mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onDialogDismissed(
                BiometricPrompt.DISMISSED_REASON_NEGATIVE);
        mLooper.dispatchAll();

        verify(callback).onAuthenticationError(BiometricConstants.BIOMETRIC_ERROR_USER_CANCELED,
                "Canceled" /* errString */);
    }

    @Test
    public void testIsPromptShowing_resetAfterDismissal() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final BiometricPrompt.AuthenticationCallback callback =
                mock(BiometricPrompt.AuthenticationCallback.class);
        when(mContext.getString(com.android.internal.R.string.biometric_error_canceled))
                .thenReturn("Canceled");

        // First authentication session
        mBiometricPrompt.authenticate(mCancellationSignal, mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        // Attempting a second concurrent authentication while showing should fail
        BiometricPrompt.AuthenticationCallback callback2 =
                mock(BiometricPrompt.AuthenticationCallback.class);
        mBiometricPrompt.authenticate(new CancellationSignal(), mExecutor, callback2);
        mLooper.dispatchAll();

        verify(callback2).onAuthenticationError(
                BiometricConstants.BIOMETRIC_ERROR_CANCELED,
                "Canceled");

        // Dismiss the dialog
        biometricServiceReceiverCaptor.getValue().onDialogDismissed(
                BiometricPrompt.DISMISSED_REASON_NEGATIVE);
        mLooper.dispatchAll();

        // Subsequent authentication after dismissal should succeed and not return -1
        BiometricPrompt.AuthenticationCallback callback3 =
                mock(BiometricPrompt.AuthenticationCallback.class);
        mBiometricPrompt.authenticate(new CancellationSignal(), mExecutor, callback3);
        mLooper.dispatchAll();

        verify(callback3, never()).onAuthenticationError(
                BiometricConstants.BIOMETRIC_ERROR_CANCELED,
                "Canceled");
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_Builder() {
        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        EmbeddedBiometricPrompt.AuthenticationCallback callback = mock(
                EmbeddedBiometricPrompt.AuthenticationCallback.class);
        DialogInterface.OnClickListener negativeButtonListener = mock(
                DialogInterface.OnClickListener.class);
        Drawable mockDrawable = mock(Drawable.class);
        when(mContext.getDrawable(123)).thenReturn(mockDrawable);

        EmbeddedBiometricPrompt prompt =
                new EmbeddedBiometricPrompt.Builder(mContext)
                        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                        .setConfirmationRequired(true)
                        .setEmbeddedContentFactory(factory)
                        .setExistingAuthSessionId(42L)
                        .setAuthenticationPurpose(BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT)
                        .setAuthenticationCallback(mExecutor, callback)
                        .setNegativeButton("Cancel", mExecutor, negativeButtonListener)
                        .setLogoRes(123)
                        .setLogoDescription("Logo description")
                        .setTitle("Title")
                        .setSubtitle("Subtitle")
                        .setDescription("Description")
                        .setService(mService)
                        .build();

        assertThat(prompt.getExistingAuthSessionId()).isEqualTo(42L);
        assertThat(prompt.getEmbeddedContentFactory()).isEqualTo(factory);
        assertThat(prompt.getAuthenticationCallback()).isEqualTo(callback);
        assertThat(prompt.isConfirmationRequired()).isTrue();
        assertThat(prompt.getAllowedAuthenticators()).isEqualTo(
                BiometricManager.Authenticators.BIOMETRIC_STRONG);
        assertThat(prompt.getNegativeButtonText().toString()).isEqualTo("Cancel");
        assertThat(prompt.getNegativeButton()).isEqualTo(negativeButtonListener);
        assertThat(prompt.getNegativeButtonExecutor()).isEqualTo(mExecutor);
        assertThat(prompt.getLogoRes()).isEqualTo(123);
        assertThat(prompt.getLogoDescription()).isEqualTo("Logo description");
        assertThat(prompt.getTitle().toString()).isEqualTo("Title");
        assertThat(prompt.getSubtitle().toString()).isEqualTo("Subtitle");
        assertThat(prompt.getDescription().toString()).isEqualTo("Description");
        assertThat(prompt.getAuthenticationPurpose())
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT);
    }

    @Test
    public void testAuthenticationPurpose_default() {
        BiometricPrompt prompt =
                new BiometricPrompt.Builder(mContext)
                        .setUseDefaultSubtitle()
                        .setUseDefaultTitle()
                        .setService(mService)
                        .build();
        assertThat(prompt.getAuthenticationPurpose())
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_UNKNOWN);
    }

    @Test
    public void testAuthenticationPurpose_custom() {
        BiometricPrompt prompt =
                new BiometricPrompt.Builder(mContext)
                        .setUseDefaultSubtitle()
                        .setUseDefaultTitle()
                        .setAuthenticationPurpose(BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT)
                        .setService(mService)
                        .build();
        assertThat(prompt.getAuthenticationPurpose())
                .isEqualTo(BiometricManager.AUTHENTICATION_PURPOSE_PAYMENT);
    }

    @Test
    public void testAuthenticationPurpose_invalid() {
        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new BiometricPrompt.Builder(mContext).setAuthenticationPurpose(-1));
        assertThat(e).hasMessageThat().isEqualTo("Invalid authentication purpose");
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_DelayedAuth() throws RemoteException {
        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        EmbeddedBiometricPrompt.AuthenticationCallback callback = mock(
                EmbeddedBiometricPrompt.AuthenticationCallback.class);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(factory)
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();

        prompt.resumeAuthentication();
        verify(mService).resumeAuthentication(42L);
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnHostTokenAvailable_propagatesToDelegate() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);
        final BiometricPrompt.EmbeddedPromptDelegate delegate =
                mock(BiometricPrompt.EmbeddedPromptDelegate.class);

        mBiometricPrompt.setEmbeddedPromptDelegate(delegate);
        mBiometricPrompt.startAuthenticationSessionInternal(mCancellationSignal, mExecutor,
                callback, START_MODE_IMMEDIATE);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        IBinder hostToken = mock(IBinder.class);
        biometricServiceReceiverCaptor.getValue().onHostTokenAvailable(Display.DEFAULT_DISPLAY,
                hostToken, 500, 1000);
        mLooper.dispatchAll();

        verify(delegate).onHostTokenAvailable(Display.DEFAULT_DISPLAY, hostToken, 500, 1000);
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnAuthenticationFinished_propagatesToDelegateOnError() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);
        final BiometricPrompt.EmbeddedPromptDelegate delegate =
                mock(BiometricPrompt.EmbeddedPromptDelegate.class);

        mBiometricPrompt.setEmbeddedPromptDelegate(delegate);
        mBiometricPrompt.startAuthenticationSessionInternal(mCancellationSignal, mExecutor,
                callback, START_MODE_IMMEDIATE);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onError(
                BiometricAuthenticator.TYPE_FINGERPRINT,
                BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                0 /* vendorCode */);
        mLooper.dispatchAll();

        verify(delegate).onAuthenticationFinished();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnAuthenticationFinished_propagatesToDelegateOnDialogDismissed()
            throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);
        final BiometricPrompt.EmbeddedPromptDelegate delegate =
                mock(BiometricPrompt.EmbeddedPromptDelegate.class);

        mBiometricPrompt.setEmbeddedPromptDelegate(delegate);
        mBiometricPrompt.startAuthenticationSessionInternal(mCancellationSignal, mExecutor,
                callback, START_MODE_IMMEDIATE);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onDialogDismissed(
                BiometricPrompt.DISMISSED_REASON_NEGATIVE);
        mLooper.dispatchAll();

        verify(delegate).onAuthenticationFinished();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testBiometricPrompt_restoresActiveSessionState() throws RemoteException {
        when(mService.getCurrentAuthenticationRequestId()).thenReturn(42L);
        when(mContext.getString(com.android.internal.R.string.biometric_error_canceled))
                .thenReturn("Canceled");

        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        EmbeddedBiometricPrompt restoredPrompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(factory)
                .setExistingAuthSessionId(42L)
                .setService(mService)
                .build();

        verify(mService).updateClientReceiver(any(), any(), eq(42L));

        // Attempting a second authenticate session should be blocked because mIsPromptShowing is
        // restored to true
        EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);
        restoredPrompt.startAuthenticationSession(mCancellationSignal,
                EmbeddedBiometricPrompt.START_MODE_IMMEDIATE, mExecutor, callback);
        mLooper.dispatchAll();

        verify(callback).onAuthenticationError(eq(BiometricPrompt.BIOMETRIC_ERROR_CANCELED),
                anyString());
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_restoresContentState() throws RemoteException {
        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        View spyView = spy(new View(mContext));
        when(factory.createView(any())).thenReturn(spyView);

        Bundle mockBundle = new Bundle();
        SparseArray<Parcelable> container = new SparseArray<>();
        mockBundle.putSparseParcelableArray("embedded_content_view_state", container);

        when(mService.getCurrentAuthenticationRequestId()).thenReturn(42L);
        when(mService.getEmbeddedContentState(42L)).thenReturn(mockBundle);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(factory)
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor,
                        mock(EmbeddedBiometricPrompt.AuthenticationCallback.class))
                .setService(mService)
                .build();

        IBinder hostToken = mock(IBinder.class);
        SurfaceControlViewHost mockHost = mock(SurfaceControlViewHost.class);
        prompt.setSurfaceControlViewHost(mockHost, hostToken);

        prompt.onHostTokenAvailable(Display.DEFAULT_DISPLAY, hostToken, 500, 1000);
        mLooper.dispatchAll();

        verify(mService, times(2)).getEmbeddedContentState(42L);
        verify(spyView).restoreHierarchyState(container);
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_ReportsSurfacePackageOnHostTokenAvailable()
            throws RemoteException {
        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        View view = new View(mContext);
        when(factory.createView(any())).thenReturn(view);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(factory)
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor,
                        mock(EmbeddedBiometricPrompt.AuthenticationCallback.class))
                .setService(mService)
                .build();

        IBinder hostToken = mock(IBinder.class);
        SurfaceControlViewHost mockHost = mock(SurfaceControlViewHost.class);
        prompt.setSurfaceControlViewHost(mockHost, hostToken);

        prompt.onHostTokenAvailable(Display.DEFAULT_DISPLAY, hostToken, 500, 1000);
        mLooper.dispatchAll();

        verify(mService).onSurfacePackageAvailable(any(), eq(42L), any(), anyInt(), anyInt());
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_Landscape_measuresMaxHeightAndClampsWidth()
            throws RemoteException {
        mContext.getResources().getConfiguration().windowConfiguration
                .setDisplayRotation(Surface.ROTATION_90);

        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        View view = new View(mContext) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(300, 400);
            }
        };
        when(factory.createView(any())).thenReturn(view);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(factory)
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor,
                        mock(EmbeddedBiometricPrompt.AuthenticationCallback.class))
                .setService(mService)
                .build();

        IBinder hostToken = mock(IBinder.class);
        SurfaceControlViewHost mockHost = mock(SurfaceControlViewHost.class);
        prompt.setSurfaceControlViewHost(mockHost, hostToken);

        prompt.onHostTokenAvailable(Display.DEFAULT_DISPLAY, hostToken, 800, 600);
        mLooper.dispatchAll();

        verify(mService).onSurfacePackageAvailable(any(), eq(42L), any(), eq(300), eq(600));
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_Landscape_clampsWidthToMaxWidth()
            throws RemoteException {
        mContext.getResources().getConfiguration().windowConfiguration
                .setDisplayRotation(Surface.ROTATION_90);

        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        View view = new View(mContext) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(1000, 400);
            }
        };
        when(factory.createView(any())).thenReturn(view);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(factory)
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor,
                        mock(EmbeddedBiometricPrompt.AuthenticationCallback.class))
                .setService(mService)
                .build();

        IBinder hostToken = mock(IBinder.class);
        SurfaceControlViewHost mockHost = mock(SurfaceControlViewHost.class);
        prompt.setSurfaceControlViewHost(mockHost, hostToken);

        prompt.onHostTokenAvailable(Display.DEFAULT_DISPLAY, hostToken, 800, 600);
        mLooper.dispatchAll();

        verify(mService).onSurfacePackageAvailable(any(), eq(42L), any(), eq(800), eq(600));
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_Portrait_clampsHeightToMaxHeight()
            throws RemoteException {
        mContext.getResources().getConfiguration().windowConfiguration
                .setDisplayRotation(Surface.ROTATION_0);

        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        View view = new View(mContext) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(400, 1200);
            }
        };
        when(factory.createView(any())).thenReturn(view);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(factory)
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor,
                        mock(EmbeddedBiometricPrompt.AuthenticationCallback.class))
                .setService(mService)
                .build();

        IBinder hostToken = mock(IBinder.class);
        SurfaceControlViewHost mockHost = mock(SurfaceControlViewHost.class);
        prompt.setSurfaceControlViewHost(mockHost, hostToken);

        prompt.onHostTokenAvailable(Display.DEFAULT_DISPLAY, hostToken, 500, 1000);
        mLooper.dispatchAll();

        verify(mService).onSurfacePackageAvailable(any(), eq(42L), any(), eq(500), eq(1000));
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_RestoresExistingSession() throws RemoteException {
        final long sessionId = 42L;
        when(mService.getCurrentAuthenticationRequestId()).thenReturn(sessionId);

        // Verifies that when the existing session ID matches the active session ID,
        // the client receiver is updated to restore the session.
        buildEmbeddedBiometricPromptWithSessionId(sessionId);

        verify(mService).updateClientReceiver(any(), any(), eq(sessionId));
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testBiometricPromptStyleSpec_properties() {
        BiometricPromptStyleSpec spec = new BiometricPromptStyleSpec(
                0xFF00FF00, 100, 200, 24);
        assertThat(spec.getBackgroundColor()).isEqualTo(0xFF00FF00);
        assertThat(spec.getWidth()).isEqualTo(100);
        assertThat(spec.getHeight()).isEqualTo(200);
        assertThat(spec.getCornerRadius()).isEqualTo(24);
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_DoesNotRestoreSession_WhenIdMismatch()
            throws RemoteException {
        final long activeSessionId = 43L;
        final long existingSessionId = 42L;
        when(mService.getCurrentAuthenticationRequestId()).thenReturn(activeSessionId);

        // Verifies that if the provided session ID does not match the active session ID,
        // the session is not restored.
        buildEmbeddedBiometricPromptWithSessionId(existingSessionId);

        verify(mService, never()).updateClientReceiver(any(), any(), anyLong());
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testEmbeddedBiometricPrompt_HandlesRemoteExceptionDuringRestore()
            throws RemoteException {
        when(mService.getCurrentAuthenticationRequestId()).thenThrow(new RemoteException());

        // Verifies that a RemoteException while fetching the active session ID is caught
        // and does not crash the application.
        buildEmbeddedBiometricPromptWithSessionId(42L);

        verify(mService, never()).updateClientReceiver(any(), any(), anyLong());
    }

    private EmbeddedBiometricPrompt buildEmbeddedBiometricPromptWithSessionId(long sessionId) {
        EmbeddedBiometricPrompt.EmbeddedContentFactory factory = mock(
                EmbeddedBiometricPrompt.EmbeddedContentFactory.class);
        EmbeddedBiometricPrompt.AuthenticationCallback callback = mock(
                EmbeddedBiometricPrompt.AuthenticationCallback.class);

        return new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(factory)
                .setExistingAuthSessionId(sessionId)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testPauseAuthentication_afterSuccessfulAuth_throwsIllegalStateException()
            throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(mock(EmbeddedBiometricPrompt.EmbeddedContentFactory.class))
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();

        prompt.startAuthenticationSession(mCancellationSignal, START_MODE_IMMEDIATE,
                mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onAuthenticationSucceeded(
                BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC);
        mLooper.dispatchAll();

        verify(callback).onAuthenticationSucceeded(any());
        assertThrows(IllegalStateException.class, prompt::pauseAuthentication);
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testStartAuthenticationSession_resetsAuthenticatedState() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(
                        mock(EmbeddedBiometricPrompt.EmbeddedContentFactory.class))
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();

        prompt.startAuthenticationSession(mCancellationSignal, START_MODE_IMMEDIATE,
                mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onAuthenticationSucceeded(
                BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC);
        mLooper.dispatchAll();

        assertThrows(IllegalStateException.class, prompt::pauseAuthentication);

        prompt.startAuthenticationSession(mCancellationSignal, START_MODE_IMMEDIATE,
                mExecutor, callback);
        mLooper.dispatchAll();

        prompt.pauseAuthentication();
        verify(mService, times(1)).pauseAuthentication(0L);
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testBiometricPromptStyleSpec_parcelable() {
        BiometricPromptStyleSpec spec = new BiometricPromptStyleSpec(
                0xFF00FF00, 100, 200, 24);

        android.os.Parcel parcel = android.os.Parcel.obtain();
        spec.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        BiometricPromptStyleSpec fromParcel = BiometricPromptStyleSpec.CREATOR.createFromParcel(parcel);

        assertThat(fromParcel.getBackgroundColor()).isEqualTo(0xFF00FF00);
        assertThat(fromParcel.getWidth()).isEqualTo(100);
        assertThat(fromParcel.getHeight()).isEqualTo(200);
        assertThat(fromParcel.getCornerRadius()).isEqualTo(24);

        parcel.recycle();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnStyleUpdated_propagatesToDelegate() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);
        final BiometricPrompt.EmbeddedPromptDelegate delegate =
                mock(BiometricPrompt.EmbeddedPromptDelegate.class);

        mBiometricPrompt.setEmbeddedPromptDelegate(delegate);
        mBiometricPrompt.startAuthenticationSessionInternal(mCancellationSignal, mExecutor,
                callback, START_MODE_IMMEDIATE);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        BiometricPromptStyleSpec spec = new BiometricPromptStyleSpec(
                0xFF00FF00, 100, 200, 24);
        biometricServiceReceiverCaptor.getValue().onStyleUpdated(spec);
        mLooper.dispatchAll();

        verify(delegate).onStyleUpdated(spec);
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnSystemEvent_tapout_propagatesToCallback() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(
                        mock(EmbeddedBiometricPrompt.EmbeddedContentFactory.class))
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();

        prompt.startAuthenticationSession(mCancellationSignal, START_MODE_IMMEDIATE,
                mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onSystemEvent(
                BiometricConstants.BIOMETRIC_SYSTEM_EVENT_TAPOUT);
        mLooper.dispatchAll();

        verify(callback).onTappedOutside();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnSystemEvent_backPressed_propagatesToCallback() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(
                        mock(EmbeddedBiometricPrompt.EmbeddedContentFactory.class))
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();

        prompt.startAuthenticationSession(mCancellationSignal, START_MODE_IMMEDIATE,
                mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onSystemEvent(
                BiometricConstants.BIOMETRIC_SYSTEM_EVENT_BACK_PRESSED);
        mLooper.dispatchAll();

        verify(callback).onBackPressed();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnSystemEvent_authenticationPaused_propagatesToCallback()
            throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(
                        mock(EmbeddedBiometricPrompt.EmbeddedContentFactory.class))
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();

        prompt.startAuthenticationSession(mCancellationSignal, START_MODE_IMMEDIATE,
                mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onSystemEvent(
                BiometricConstants.BIOMETRIC_SYSTEM_EVENT_AUTHENTICATION_PAUSED);
        mLooper.dispatchAll();

        verify(callback).onAuthenticationPaused();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnSystemEvent_authenticationResumed_propagatesToCallback()
            throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(
                        mock(EmbeddedBiometricPrompt.EmbeddedContentFactory.class))
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();

        prompt.startAuthenticationSession(mCancellationSignal, START_MODE_IMMEDIATE,
                mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onSystemEvent(
                BiometricConstants.BIOMETRIC_SYSTEM_EVENT_AUTHENTICATION_RESUMED);
        mLooper.dispatchAll();

        verify(callback).onAuthenticationResumed();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnSystemEvent_authenticationPaused_propagatesToDelegate()
            throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);
        final BiometricPrompt.EmbeddedPromptDelegate delegate =
                mock(BiometricPrompt.EmbeddedPromptDelegate.class);

        mBiometricPrompt.setEmbeddedPromptDelegate(delegate);
        mBiometricPrompt.startAuthenticationSessionInternal(mCancellationSignal, mExecutor,
                callback, START_MODE_IMMEDIATE);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onSystemEvent(
                BiometricConstants.BIOMETRIC_SYSTEM_EVENT_AUTHENTICATION_PAUSED);
        mLooper.dispatchAll();

        verify(delegate).onAuthenticationPaused();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnSystemEvent_authenticationResumed_propagatesToDelegate()
            throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);
        final BiometricPrompt.EmbeddedPromptDelegate delegate =
                mock(BiometricPrompt.EmbeddedPromptDelegate.class);

        mBiometricPrompt.setEmbeddedPromptDelegate(delegate);
        mBiometricPrompt.startAuthenticationSessionInternal(mCancellationSignal, mExecutor,
                callback, START_MODE_IMMEDIATE);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onSystemEvent(
                BiometricConstants.BIOMETRIC_SYSTEM_EVENT_AUTHENTICATION_RESUMED);
        mLooper.dispatchAll();

        verify(delegate).onAuthenticationResumed();
    }

    @EnableFlags(FLAG_EMBEDDED_BP_API)
    @Test
    public void testOnSystemEvent_tapOut_propagatesToCallback() throws RemoteException {
        final ArgumentCaptor<IBiometricServiceReceiver> biometricServiceReceiverCaptor =
                ArgumentCaptor.forClass(IBiometricServiceReceiver.class);
        final EmbeddedBiometricPrompt.AuthenticationCallback callback =
                mock(EmbeddedBiometricPrompt.AuthenticationCallback.class);

        EmbeddedBiometricPrompt prompt = new EmbeddedBiometricPrompt.Builder(mContext)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setEmbeddedContentFactory(
                        mock(EmbeddedBiometricPrompt.EmbeddedContentFactory.class))
                .setExistingAuthSessionId(42L)
                .setAuthenticationCallback(mExecutor, callback)
                .setService(mService)
                .build();

        prompt.startAuthenticationSession(mCancellationSignal, START_MODE_IMMEDIATE,
                mExecutor, callback);
        mLooper.dispatchAll();

        verify(mService).authenticate(any(), anyLong(), anyInt(),
                biometricServiceReceiverCaptor.capture(), anyString(), any());

        biometricServiceReceiverCaptor.getValue().onSystemEvent(
                BiometricConstants.BIOMETRIC_SYSTEM_EVENT_TAPOUT);
        mLooper.dispatchAll();

        verify(callback).onTappedOutside();
    }

    private String generateRandomString(int charNum) {
        final Random random = new Random();
        final StringBuilder longString = new StringBuilder(charNum);
        for (int j = 0; j < charNum; j++) {
            longString.append(random.nextInt(10));
        }
        return longString.toString();
    }
}
