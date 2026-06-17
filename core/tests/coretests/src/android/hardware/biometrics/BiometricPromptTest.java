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
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.test.TestLooper;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;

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
                null /* errString */);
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

    private String generateRandomString(int charNum) {
        final Random random = new Random();
        final StringBuilder longString = new StringBuilder(charNum);
        for (int j = 0; j < charNum; j++) {
            longString.append(random.nextInt(10));
        }
        return longString.toString();
    }
}
