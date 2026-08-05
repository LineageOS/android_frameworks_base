/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.vibrator;

import static android.os.VibrationAttributes.USAGE_RINGTONE;
import static android.os.VibrationEffect.Composition.PRIMITIVE_CLICK;
import static android.os.VibrationEffect.Composition.PRIMITIVE_SPIN;
import static android.os.VibrationEffect.Composition.PRIMITIVE_TICK;
import static android.os.VibrationEffect.EFFECT_CLICK;
import static android.os.VibrationEffect.EFFECT_TICK;
import static android.os.VibrationEffect.Preset.PRESET_CLICK;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContextWrapper;
import android.content.pm.PackageManagerInternal;
import android.hardware.vibrator.IVibrator;
import android.hardware.vibrator.IVibratorManager;
import android.os.CombinedVibration;
import android.os.Handler;
import android.os.PersistableBundle;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.test.TestLooper;
import android.os.vibrator.Flags;
import android.os.vibrator.PrebakedSegment;
import android.os.vibrator.PrimitiveSegment;
import android.os.vibrator.PwlePoint;
import android.os.vibrator.StepSegment;
import android.os.vibrator.VibrationConfig;
import android.os.vibrator.VibrationEffectSegment;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.util.SparseArray;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.LargeTest;

import com.android.internal.util.test.FakeSettingsProvider;
import com.android.internal.util.test.FakeSettingsProviderRule;
import com.android.server.LocalServices;
import com.android.server.vibrator.VibrationSession.CallerInfo;
import com.android.server.vibrator.VibrationSession.Status;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

public class VibrationThreadTest {

    private static final int TEST_TIMEOUT_MILLIS = 900;
    private static final int TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS = 100;
    private static final int UID = Process.ROOT_UID;
    private static final int DEVICE_ID = 10;
    private static final int VIBRATOR_ID = 1;
    private static final String PACKAGE_NAME = "package";
    private static final VibrationAttributes ATTRS = new VibrationAttributes.Builder().build();

    @Rule
    public MockitoRule mMockitoRule = MockitoJUnit.rule();
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule
    public FakeSettingsProviderRule mSettingsProviderRule = FakeSettingsProvider.rule();

    @Mock private PackageManagerInternal mPackageManagerInternalMock;
    @Mock private VibrationThread.VibratorManagerHooks mManagerHooks;
    @Mock private HalVibrator.Callbacks mHalCallbacks;
    @Mock private VibratorFrameworkStatsLogger mStatsLoggerMock;

    private ContextWrapper mContextSpy;
    private final SparseArray<HalVibratorHelper> mVibratorHelpers = new SparseArray<>();
    private final SparseArray<VibrationEffect> mFallbackEffects = new SparseArray<>();
    private TestLooper mTestLooper;
    private TestLooperAutoDispatcher mCustomTestLooperDispatcher;
    private VibrationConfig.Builder mVibrationConfigBuilder;

    private VibrationSettings mVibrationSettings;
    private VibrationScaler mVibrationScaler;
    private VibrationThread mThread;

    // Setup every time a new vibration is dispatched to the VibrationThread.
    private SparseArray<HalVibrator> mVibrators;
    private VibrationStepConductor mVibrationConductor;
    private VibrationClock mClock;
    private ManualVibrationClock mManualClock;

    @Before
    public void setUp() throws Exception {
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .adoptShellPermissionIdentity();
        mTestLooper = new TestLooper();
        mClock = new VibrationClock.Default();

        when(mPackageManagerInternalMock.getSystemUiServiceComponent())
                .thenReturn(new ComponentName("", ""));
        doAnswer(answer -> {
            mVibrationConductor.notifyVibratorComplete(
                    answer.getArgument(0), answer.getArgument(2));
            return null;
        }).when(mHalCallbacks).onVibrationStepComplete(anyInt(), anyLong(), anyLong());

        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternalMock);

        mContextSpy = spy(new ContextWrapper(InstrumentationRegistry.getContext()));
        ContentResolver contentResolver = mSettingsProviderRule.mockContentResolver(mContextSpy);
        when(mContextSpy.getContentResolver()).thenReturn(contentResolver);

        mVibrationConfigBuilder = new VibrationConfig.Builder(null); // use defaults

        mockVibrators(VIBRATOR_ID);

        createThreadAndSettings();
    }

    @After
    public void tearDown() {
        InstrumentationRegistry.getInstrumentation().getUiAutomation()
                .dropShellPermissionIdentity();
        if (mCustomTestLooperDispatcher != null) {
            mCustomTestLooperDispatcher.cancel();
        }
    }

    @Test
    public void vibrate_noVibrator_ignoresVibration() {
        mVibratorHelpers.clear();
        CombinedVibration effect = CombinedVibration.createParallel(
                VibrationEffect.get(EFFECT_CLICK));
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mHalCallbacks, never())
                .onVibrationStepComplete(anyInt(), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.IGNORED_UNSUPPORTED);
    }

    @Test
    @EnableFlags(Flags.FLAG_CONTEXT_AWARE_VIBRATION)
    public void vibrate_withContextAwareCapability_callsSetVibrationMetadata() throws Exception {
        when(mManagerHooks.hasManagerCapability(
                        eq((long) IVibratorManager.CAP_CONTEXT_AWARE_VIBRATION)))
                .thenReturn(true);

        when(mManagerHooks.setVibrationMetadata(any())).thenReturn(true);

        VibrationEffect effect = VibrationEffect.createOneShot(10, 100);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).setVibrationMetadata(any());
        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(10L));
        verifyCallbacksTriggered(vibration, Status.FINISHED);
    }

    @Test
    @EnableFlags(Flags.FLAG_CONTEXT_AWARE_VIBRATION)
    public void vibrate_multipleStereo_sendsMultipleMetadataEntries() throws Exception {
        when(mManagerHooks.hasManagerCapability(
                        eq((long) IVibratorManager.CAP_CONTEXT_AWARE_VIBRATION)))
                .thenReturn(true);

        org.mockito.ArgumentCaptor<android.hardware.vibrator.VibrationMetadata[]> captor =
                org.mockito.ArgumentCaptor.forClass(
                        android.hardware.vibrator.VibrationMetadata[].class);

        when(mManagerHooks.setVibrationMetadata(captor.capture())).thenReturn(true);

        // Create stereo effect targeting vibrator 1 and 2 with different amplitudes
        CombinedVibration effect =
                CombinedVibration.startParallel()
                        .addVibrator(1, VibrationEffect.createOneShot(10, 100))
                        .addVibrator(2, VibrationEffect.createOneShot(10, 200))
                        .combine();

        startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).setVibrationMetadata(any());

        android.hardware.vibrator.VibrationMetadata[] metadata = captor.getValue();
        assertThat(metadata).isNotNull();
        assertThat(metadata.length).isEqualTo(2);

        // Ordering in SparseArray is by key (vibratorId), so index 0 is vib 1, index 1 is vib 2
        assertThat(metadata[0].vibratorMask).isEqualTo(1 << 1);
        assertThat(metadata[1].vibratorMask).isEqualTo(1 << 2);
    }

    @Test
    public void vibrate_missingVibrators_ignoresVibration() {
        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(2, VibrationEffect.get(EFFECT_CLICK))
                .addVibrator(3, VibrationEffect.get(EFFECT_TICK))
                .combine();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mHalCallbacks, never())
                .onVibrationStepComplete(anyInt(), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.IGNORED_UNSUPPORTED);
    }

    @Test
    public void vibrate_singleVibratorOneShot_runsVibrationAndSetsAmplitude() {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createOneShot(10, 100);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(10L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(10)).inOrder();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(100)).inOrder();
    }

    @Test
    public void vibrate_singleVibratorOneShotFailed_doesNotSetAmplitudeAndReturnsFailure() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        vibratorHelper.setOnToFail();

        VibrationEffect effect = VibrationEffect.createOneShot(10, 100);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks, never()).noteVibratorOn(eq(UID), eq(10L));
        verify(mManagerHooks, never()).noteVibratorOff(eq(UID));
        verifyCallbacksTriggered(vibration, Status.IGNORED_ERROR_DISPATCHING);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(vibratorHelper.getEffectSegments()).isEmpty();
        assertThat(vibratorHelper.getAmplitudes()).isEmpty();
    }

    @Test
    public void vibrate_oneShotWithoutAmplitudeControl_runsVibrationWithDefaultAmplitude() {
        VibrationEffect effect = VibrationEffect.createOneShot(10, 100);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(10L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(10)).inOrder();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes()).isEmpty();
    }

    @Test
    public void vibrate_singleVibratorWaveform_runsVibrationAndChangesAmplitudes() {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{5, 5, 5}, new int[]{1, 2, 3}, -1);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(15L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(15)).inOrder();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(1, 2, 3)).inOrder();
    }

    @Test
    public void vibrate_singleVibratorWaveformFailed_stopsVibrationAfterFailure() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        vibratorHelper.setOnToFail();

        VibrationEffect effect = VibrationEffect.createWaveform(new long[]{5, 5, 5, 5}, -1);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(20L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verifyCallbacksTriggered(vibration, Status.IGNORED_ERROR_DISPATCHING);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        // Only first request is sent, waveform stops after failure.
        assertThat(vibratorHelper.getEffectSegments()).isEmpty();
        assertThat(vibratorHelper.getAmplitudes()).isEmpty();
    }

    @Test
    public void vibrate_singleWaveformWithAdaptiveHapticsScaling_scalesAmplitudesProperly() {
        // No user settings scale.
        setUserSetting(Settings.System.RING_VIBRATION_INTENSITY,
                Vibrator.VIBRATION_INTENSITY_MEDIUM);
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{5, 5, 5}, new int[]{1, 1, 1}, -1);
        mVibrationScaler.updateAdaptiveHapticsScale(USAGE_RINGTONE, 0.5f);
        CompletableFuture<Void> mRequestVibrationParamsFuture = CompletableFuture.completedFuture(
                null);
        startThreadAndDispatcher(effect, mRequestVibrationParamsFuture,
                USAGE_RINGTONE);
        waitForCompletion();

        verify(mStatsLoggerMock, never()).logVibrationParamRequestTimeout(UID);
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(15)).inOrder();
        List<Float> amplitudes = mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes();
        for (int i = 0; i < amplitudes.size(); i++) {
            assertWithMessage("For amplitude index %s", i)
                    .that(amplitudes.get(i)).isLessThan(1 / 255f);
        }
    }

    @Test
    public void vibrate_withVibrationParamsRequestStalling_timeoutRequestAndApplyNoScaling() {
        // No user settings scale.
        setUserSetting(Settings.System.RING_VIBRATION_INTENSITY,
                Vibrator.VIBRATION_INTENSITY_MEDIUM);
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{5, 5, 5}, new int[]{1, 1, 1}, -1);

        CompletableFuture<Void> neverCompletingFuture = new CompletableFuture<>();
        startThreadAndDispatcher(effect, neverCompletingFuture,
                USAGE_RINGTONE);
        waitForCompletion();

        verify(mStatsLoggerMock).logVibrationParamRequestTimeout(UID);
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(15)).inOrder();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(1, 1, 1)).inOrder();
    }

    @Test
    public void vibrate_singleVibratorRepeatingWaveform_runsVibrationUntilThreadCancelled()
            throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        int[] amplitudes = new int[]{1, 2, 3};
        VibrationEffect effect = VibrationEffect.createWaveform(new long[]{5, 5, 5}, amplitudes, 0);
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(
                waitUntil(() -> vibratorHelper.getAmplitudes().size() > 2 * amplitudes.length,
                        TEST_TIMEOUT_MILLIS)).isTrue();
        // Vibration still running after 2 cycles.
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isTrue();

        Vibration.EndInfo cancelVibrationInfo = new Vibration.EndInfo(Status.CANCELLED_SUPERSEDED,
                new CallerInfo(VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
                        /* uid= */ 1, /* deviceId= */ -1, /* opPkg= */ null, /* reason= */ null));
        mVibrationConductor.notifyCancelled(cancelVibrationInfo, /* immediate= */ false);
        waitForCompletion();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isFalse();

        verify(mManagerHooks).noteVibratorOn(eq(UID), anyLong());
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verifyCallbacksTriggered(vibration, Status.CANCELLED_SUPERSEDED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        List<Float> playedAmplitudes = vibratorHelper.getAmplitudes();
        assertThat(vibratorHelper.getEffectSegments()).isNotEmpty();
        assertThat(playedAmplitudes).isNotEmpty();

        for (int i = 0; i < playedAmplitudes.size(); i++) {
            assertWithMessage("For amplitude index %s", i)
                    .that(amplitudes[i % amplitudes.length] / 255f)
                    .isWithin(1e-5f).of(playedAmplitudes.get(i));
        }
    }

    @Test
    public void vibrate_singleVibratorRepeatingShortAlwaysOnWaveform_turnsVibratorOnForLonger()
            throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        int[] amplitudes = new int[]{1, 2, 3};
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{1, 10, 100}, amplitudes, 0);
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> !vibratorHelper.getAmplitudes().isEmpty(), TEST_TIMEOUT_MILLIS))
                .isTrue();
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_USER), /* immediate= */ false);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_USER);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectSegments())
                .containsExactly(expectedOneShot(5000)).inOrder();
    }

    @Test
    public void vibrate_singleVibratorPatternWithZeroDurationSteps_skipsZeroDurationSteps() {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{0, 100, 50, 100, 0, 0, 0, 50}, /* repeat= */ -1);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(300L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));

        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactlyElementsIn(expectedOneShots(100L, 150L)).inOrder();
    }

    @Test
    public void vibrate_singleVibratorPatternWithZeroDurationAndAmplitude_skipsZeroDurationSteps() {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        int[] amplitudes = new int[]{1, 2, 0, 3, 4, 5, 0, 6};
        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{0, 100, 0, 50, 50, 0, 100, 50}, amplitudes,
                /* repeat= */ -1);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(350L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));

        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactlyElementsIn(expectedOneShots(200L, 50L)).inOrder();
    }

    @LargeTest
    @Test
    public void vibrate_singleVibratorRepeatingPatternWithZeroDurationSteps_repeatsEffectCorrectly()
            throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{0, 200, 50, 100, 0, 50, 50, 100}, /* repeat= */ 0);
        HalVibration vibration = startThreadAndDispatcher(effect);
        // We are expect this test to repeat the vibration effect twice, which would result in 5
        // segments being played:
        // 200ms ON
        // 150ms ON (100ms + 50ms, skips 0ms)
        // 300ms ON (100ms + 200ms looping to the start and skipping first 0ms)
        // 150ms ON (100ms + 50ms, skips 0ms)
        // 300ms ON (100ms + 200ms looping to the start and skipping first 0ms)
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 5,
                5000L + TEST_TIMEOUT_MILLIS)).isTrue();
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_USER), /* immediate= */ false);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_USER);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(
                mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments().subList(0, 5))
                .containsExactlyElementsIn(expectedOneShots(200L, 150L, 300L, 150L, 300L))
                .inOrder();
    }

    @Test
    public void vibrate_singleVibratorPatternWithCallbackDelay_oldCallbacksIgnored() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCompletionCallbackLatency(100); // 100ms delay to notify service.
        vibratorHelper.setCapabilities(IVibrator.CAP_ON_CALLBACK, IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{0, 200, 50, 400}, /* repeat= */ -1);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion(800 + TEST_TIMEOUT_MILLIS); // 200 + 50 + 400 + 100ms delay

        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), eq(1L));
        // Step id = 2 skipped by the 50ms OFF step after the 200ms ON step.
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), eq(3L));

        // First callback ignored, did not cause the vibrator to turn back on during the 400ms step.
        assertThat(vibratorHelper.getEffectSegments())
                .containsExactlyElementsIn(expectedOneShots(200L, 400L)).inOrder();
    }

    @Test
    public void vibrate_singleVibratorRepeatingPrimitives_generatesLargestComposition()
            throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);
        vibratorHelper.setCompositionSizeMax(10);

        VibrationEffect effect = VibrationEffect.startComposition()
                // Very long delay so thread will be cancelled after first PWLE is triggered.
                .addPrimitive(PRIMITIVE_CLICK, 1f, 100)
                .compose();
        VibrationEffect repeatingEffect = VibrationEffect.createRepeatingEffect(effect);
        HalVibration vibration = startThreadAndDispatcher(repeatingEffect);

        assertThat(waitUntil(() -> !vibratorHelper.getEffectSegments().isEmpty(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_SCREEN_OFF), /* immediate= */ false);
        waitForCompletion();

        // Composition size max was used to generate a single vibrate call with 10 primitives.
        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_SCREEN_OFF);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(10);
    }

    @Test
    public void vibrate_singleVibratorRepeatingLongAlwaysOnWaveform_turnsVibratorOnForACycle()
            throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        int[] amplitudes = new int[]{1, 2, 3};
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{5000, 500, 50}, amplitudes, 0);
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> !vibratorHelper.getAmplitudes().isEmpty(), TEST_TIMEOUT_MILLIS))
                .isTrue();
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_USER), /* immediate= */ false);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_USER);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectSegments())
                .containsExactly(expectedOneShot(5550)).inOrder();
    }

    @LargeTest
    @Test
    public void vibrate_singleVibratorRepeatingAlwaysOnWaveform_turnsVibratorBackOn()
            throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        int expectedOnDuration = SetAmplitudeVibratorStep.REPEATING_EFFECT_ON_DURATION;

        VibrationEffect effect = VibrationEffect.createWaveform(
                /* timings= */ new long[]{expectedOnDuration - 100, 50},
                /* amplitudes= */ new int[]{1, 2}, /* repeat= */ 0);
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() > 1,
                expectedOnDuration + TEST_TIMEOUT_MILLIS)).isTrue();
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_USER), /* immediate= */ false);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_USER);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        // First time, turn vibrator ON for the expected fixed duration.
        assertThat(segments.get(0).getDuration()).isEqualTo(expectedOnDuration);
        // Vibrator turns off in the middle of the second execution of the first step. Expect it to
        // be turned back ON at least for the fixed duration + the remaining duration of the step.
        assertThat(segments.get(1).getDuration()).isAtLeast(expectedOnDuration);
        // Set amplitudes for a cycle {1, 2}, start second loop then turn it back on to same value.
        List<Float> amplitudes = mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes();
        assertThat(amplitudes.size()).isAtLeast(4);
        assertThat(amplitudes.subList(0, 4))
                .containsExactlyElementsIn(expectedAmplitudes(1, 2, 1, 1))
                .inOrder();
    }

    @Test
    public void vibrate_singleVibratorComposedCancel_cancelsVibrationImmediately()
            throws Exception {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(VIBRATOR_ID).setSupportedPrimitives(PRIMITIVE_CLICK);

        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK, 1f, 100)
                .addPrimitive(PRIMITIVE_CLICK, 1f, 100)
                .addPrimitive(PRIMITIVE_CLICK, 1f, 100)
                .compose();
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> mVibrators.get(VIBRATOR_ID).isVibrating(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        // Run cancel in a separate thread so if VibrationThread.cancel blocks then this test should
        // fail at waitForCompletion(vibrationThread) if the vibration not cancelled immediately.
        Thread cancellingThread =
                new Thread(() -> mVibrationConductor.notifyCancelled(
                        new Vibration.EndInfo(Status.CANCELLED_BY_SETTINGS_UPDATE),
                        /* immediate= */ false));
        cancellingThread.start();

        waitForCompletion(TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS);
        cancellingThread.join();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_SETTINGS_UPDATE);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_singleVibratorRepeatingComposedCancel_cancelsVibrationImmediately()
            throws Exception {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(VIBRATOR_ID).setSupportedPrimitives(PRIMITIVE_CLICK);

        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .setRepeatingEffect(100,
                        VibrationEffect.startComposition().addPrimitive(PRIMITIVE_CLICK).compose(),
                        100)
                .build();
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> mVibrators.get(VIBRATOR_ID).isVibrating(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        Thread cancellingThread =
                new Thread(() -> mVibrationConductor.notifyCancelled(
                        new Vibration.EndInfo(Status.CANCELLED_BY_SETTINGS_UPDATE),
                        /* immediate= */ false));
        cancellingThread.start();

        waitForCompletion(TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS);
        cancellingThread.join();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_SETTINGS_UPDATE);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
    }

    @Test
    public void vibrate_singleVibratorVendorEffectCancel_cancelsVibrationImmediately()
            throws Exception {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_PERFORM_VENDOR_EFFECTS);
        // Set long vendor effect duration to check it gets cancelled quickly.
        mVibratorHelpers.get(VIBRATOR_ID).setVendorEffectDuration(10 * TEST_TIMEOUT_MILLIS);

        VibrationEffect effect = VibrationEffect.createVendorEffect(createTestVendorData());
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> mVibrators.get(VIBRATOR_ID).isVibrating(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        // Run cancel in a separate thread so if VibrationThread.cancel blocks then this test should
        // fail at waitForCompletion(vibrationThread) if the vibration not cancelled immediately.
        Thread cancellingThread =
                new Thread(() -> mVibrationConductor.notifyCancelled(
                        new Vibration.EndInfo(Status.CANCELLED_BY_SETTINGS_UPDATE),
                        /* immediate= */ false));
        cancellingThread.start();

        waitForCompletion(TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS);
        cancellingThread.join();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_SETTINGS_UPDATE);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
    }

    @Test
    public void vibrate_singleVibratorWaveformCancel_cancelsVibrationImmediately()
            throws Exception {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);

        VibrationEffect effect = VibrationEffect.createWaveform(new long[]{100}, new int[]{100}, 0);
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> mVibrators.get(VIBRATOR_ID).isVibrating(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        // Run cancel in a separate thread so if VibrationThread.cancel blocks then this test should
        // fail at waitForCompletion(vibrationThread) if the vibration not cancelled immediately.
        Thread cancellingThread =
                new Thread(() -> mVibrationConductor.notifyCancelled(
                        new Vibration.EndInfo(Status.CANCELLED_BY_SCREEN_OFF),
                        /* immediate= */ false));
        cancellingThread.start();

        waitForCompletion(TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS);
        cancellingThread.join();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_SCREEN_OFF);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
    }

    @Test
    public void vibrate_singleVibratorPrebaked_runsVibration() {
        mVibratorHelpers.get(1).setSupportedEffects(VibrationEffect.EFFECT_THUD);

        VibrationEffect effect = VibrationEffect.get(VibrationEffect.EFFECT_THUD);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(20L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedPrebaked(VibrationEffect.EFFECT_THUD)).inOrder();
    }

    @Test
    public void vibrate_singleVibratorPrebakedAndUnsupportedEffectWithFallback_runsOnlyFallback() {
        mFallbackEffects.put(EFFECT_CLICK, VibrationEffect.createOneShot(10, 100));
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        HalVibration vibration = createVibration(CombinedVibration.createParallel(
                VibrationEffect.get(EFFECT_CLICK)));
        startThreadAndDispatcher(vibration);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(10L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(10)).inOrder();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(100)).inOrder();
    }

    @Test
    public void vibrate_singleVibratorPrebakedAndUnsupportedEffectWithoutFallback_isUnsupported() {
        mFallbackEffects.put(EFFECT_CLICK, VibrationEffect.createOneShot(10, 100));
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        HalVibration vibration = createVibration(CombinedVibration.createParallel(
                VibrationEffect.get(EFFECT_CLICK, /* fallback= */ false)));
        startThreadAndDispatcher(vibration);
        waitForCompletion();

        verify(mManagerHooks, never()).noteVibratorOn(eq(UID), anyLong());
        verify(mManagerHooks, never()).noteVibratorOff(eq(UID));
        verifyCallbacksTriggered(vibration, Status.IGNORED_UNSUPPORTED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments()).isEmpty();
    }

    @Test
    public void vibrate_singleVibratorPrebakedAndUnsupportedEffect_ignoresVibration() {
        VibrationEffect effect = VibrationEffect.get(EFFECT_CLICK);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks, never()).noteVibratorOn(eq(UID), anyLong());
        verify(mManagerHooks, never()).noteVibratorOff(eq(UID));
        verify(mHalCallbacks, never())
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.IGNORED_UNSUPPORTED);
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments()).isEmpty();
    }

    @Test
    public void vibrate_singleVibratorVendorEffect_runsVibration() {
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_PERFORM_VENDOR_EFFECTS);

        VibrationEffect effect = VibrationEffect.createVendorEffect(createTestVendorData());
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID),
                eq(PerformVendorEffectVibratorStep.VENDOR_EFFECT_MAX_DURATION_MS));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getVendorEffects())
                .containsExactly(effect).inOrder();
    }

    @Test
    public void vibrate_singleVibratorVendorEffectFailed_returnsFailure() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_PERFORM_VENDOR_EFFECTS);
        vibratorHelper.setVendorEffectsToFail();

        VibrationEffect effect = VibrationEffect.createVendorEffect(createTestVendorData());
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks, never()).noteVibratorOn(eq(UID),
                eq(PerformVendorEffectVibratorStep.VENDOR_EFFECT_MAX_DURATION_MS));
        verify(mManagerHooks, never()).noteVibratorOff(eq(UID));
        verifyCallbacksTriggered(vibration, Status.IGNORED_ERROR_DISPATCHING);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(vibratorHelper.getVendorEffects()).isEmpty();
    }

    @Test
    public void vibrate_singleVibratorComposed_runsVibration() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK, PRIMITIVE_TICK);

        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK, 1f)
                .addPrimitive(PRIMITIVE_TICK, 0.5f)
                .compose();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(40L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectSegments())
                .containsExactly(
                        expectedPrimitive(PRIMITIVE_CLICK, 1, 0),
                        expectedPrimitive(PRIMITIVE_TICK, 0.5f, 0))
                .inOrder();
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_singleVibratorPreset_runsVibrationAsPrimitive() throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .build();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion(5000);

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(12L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectSegments())
                .containsExactly(expectedPreset(PRESET_CLICK, 1, 0))
                .inOrder();
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_shiftsLateSegments() throws Exception {
        useManualClock();
        // Test that an anchored vibration effect with multiple segments shifts all of them
        // if the vibration starts late.
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Effect with two segments: one at 0ms and another at 200ms.
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(200,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));

        // Vibration starts 250ms late.
        // First segment (at 0ms) is 250ms late -> SHIFT to now.
        // Second segment (at 200ms) is 50ms late -> PLAY sequentially after the first.
        mManualClock.advanceTime(-250);
        vibration.stats.reportStarted();
        mManualClock.advanceTime(250);

        long startTime = mClock.uptimeMillis();
        startThreadAndDispatcher(vibration);
        waitForCompletion(5000);

        // Both segments should be played sequentially now.
        assertThat(vibratorHelper.getEffectSegments()).hasSize(2);
        assertThat(vibratorHelper.getEffectSegments().get(0))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        assertThat(vibratorHelper.getEffectSegments().get(1))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.5f, 0));

        // Time elapsed should only account for execution of the two primitives (~40ms),
        // not the original 200ms anchor delay.
        long duration = mClock.uptimeMillis() - startTime;
        assertThat(duration).isLessThan(100L);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_playsOnTimeSegments() throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Effect with two segments: one at 0ms and another at 100ms.
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(100,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));

        // Vibration starts 50ms late.
        // Start time = 1000. Current clock = 1050.
        vibration.stats.reportStarted();
        mManualClock.advanceTime(50);

        startThreadAndDispatcher(vibration);

        // Both segments should be sent to HAL immediately because they are compressed
        // and the vibration started late (lateness > 0), meaning the first primitive must play
        // immediately.
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000))
                .isTrue();

        waitForCompletion(5000);

        // Both segments should be sent together immediately, with B having 30ms delay
        // (100ms gap - 50ms lateness - 20ms A_duration = 30ms).
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));

        PrimitiveSegment primitive1 = (PrimitiveSegment) segments.get(1);
        assertThat(primitive1.getPrimitiveId()).isEqualTo(PRIMITIVE_CLICK);
        assertThat(primitive1.getScale()).isEqualTo(0.5f);
        assertThat(primitive1.getDelay()).isAtLeast(25);
        assertThat(primitive1.getDelay()).isAtMost(30);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_waveformFollowedByGap_turnsOffVibratorForGap() throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(
                IVibrator.CAP_AMPLITUDE_CONTROL | IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        VibrationEffect waveform =
                VibrationEffect.createWaveform(new long[] {100}, new int[] {128}, -1);
        VibrationEffect effect =
                new VibrationEffect.Builder()
                        .addEvents(0, waveform.getEvents())
                        .addPreset(
                                500,
                                VibrationEffect.Preset.create(
                                        VibrationEffect.Preset.PRESET_CLICK, 1f))
                        .build();

        startThreadAndDispatcher(effect);
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 1, 1000)).isTrue();

        mManualClock.advanceTime(150);
        assertThat(waitUntil(() -> !mVibrators.get(VIBRATOR_ID).isVibrating(), 1000)).isTrue();

        mManualClock.advanceTime(350);
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000)).isTrue();

        waitForCompletion(5000);

        assertThat(vibratorHelper.getEffectSegments()).hasSize(2);
        assertThat(vibratorHelper.getEffectSegments().get(0)).isEqualTo(expectedOneShot(100));
        assertThat(vibratorHelper.getEffectSegments().get(1))
                .isEqualTo(expectedPreset(VibrationEffect.Preset.PRESET_CLICK, 1f, 0));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_repeatingShiftsLateSegments() throws Exception {
        useManualClock();
        // Test that an anchored repeating vibration effect correctly shifts late iterations.
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK, PRIMITIVE_TICK);

        // Repeating effect starting at 100ms with a 100ms duration per iteration.
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_TICK, 1f))
                .setRepeatingEffect(100,
                        VibrationEffect.startComposition().addPrimitive(PRIMITIVE_CLICK).compose(),
                        100)
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));

        // Vibration starts 150ms late.
        // 1. Initial preset (at 0ms): 150ms late -> SHIFT to now.
        // 2. First iteration (at 100ms): 50ms late -> PLAY sequentially after the first.
        mManualClock.advanceTime(-150);
        vibration.stats.reportStarted();
        mManualClock.advanceTime(150);

        long startTime = mClock.uptimeMillis();
        startThreadAndDispatcher(vibration);

        // Wait for the background VibrationThread to reach the scheduled future timestamps
        // and complete at least one iteration of the repeating effect before we cancel it.
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 2, 5000)).isTrue();
        long duration = mClock.uptimeMillis() - startTime;
        mVibrationConductor.notifyCancelled(new Vibration.EndInfo(Status.CANCELLED_BY_USER), false);
        // Wait for the thread to clean up and become idle after cancellation.
        waitForCompletion(5000);

        // Should have shifted iteration 0 and 1.
        assertThat(vibratorHelper.getEffectSegments().size()).isAtLeast(2);
        assertThat(vibratorHelper.getEffectSegments().get(0))
                .isEqualTo(expectedPrimitive(PRIMITIVE_TICK, 1f, 0));
        assertThat(vibratorHelper.getEffectSegments().get(1))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));

        // Time elapsed should only account for execution of the two primitives (~40ms),
        // not the original 100ms repeating gap.
        assertThat(duration).isLessThan(100L);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_repeatingWithGap_waitsForGap() throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Segment 0 at 0ms (20ms duration).
        // Repeating CLICK at 1000ms.
        // A gap (StepSegment) will be added between 20ms and 1000ms (980ms duration).
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .setRepeatingEffect(1000,
                        VibrationEffect.startComposition().addPrimitive(PRIMITIVE_CLICK).compose(),
                        1000)
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        vibration.stats.reportStarted(); // T=1000

        startThreadAndDispatcher(vibration);

        // Wait for segment 0 to be played (at 1000ms).
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 1, 50)).isTrue();

        // The gap segment (seg 1) starts at 1020ms, but it's a silent gap and won't be recorded
        // as a segment by the HalVibratorHelper.

        // Repeating segment (seg 2) is scheduled at 2000ms (1000ms from start).
        // Current clock is ~1020.
        // Wait until 1500 (T+500 from start).
        long wait500 = 1500 - mClock.uptimeMillis();
        if (wait500 > 0) {
            // It should still have only 1 segment (the first CLICK).
            assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 2, wait500))
                    .isFalse();
        }

        // Use the suggested 460ms wait hint to reach ~1960.
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 2, 460)).isFalse();

        // Wait up to another 1000ms. It should play at 2000ms mark.
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000)).isTrue();

        mVibrationConductor.notifyCancelled(new Vibration.EndInfo(Status.CANCELLED_BY_USER), false);
        waitForCompletion(5000);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_shiftsLateSegments_onTimeFuture_playsFuture()
            throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Effect with three segments:
        // 0: at 0ms (late)
        // 1: at 100ms (on time)
        // 2: at 200ms (future)
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(100,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.7f))
                .addPreset(200,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));

        // Vibration starts 100ms late.
        // Start time = 1000. Current clock = 1100.
        vibration.stats.reportStarted();
        mManualClock.advanceTime(100);

        startThreadAndDispatcher(vibration);

        // All three segments should be sent to HAL immediately (within 50ms) because they are
        // compressed and the vibration started late (lateness > 0), meaning the first primitive
        // must play immediately.
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 3, 50)).isTrue();

        waitForCompletion(5000);

        verifyCallbacksTriggered(vibration, Status.FINISHED);

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        assertThat(segments.get(1)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.7f, 0));

        PrimitiveSegment primitive2 = (PrimitiveSegment) segments.get(2);
        assertThat(primitive2.getPrimitiveId()).isEqualTo(PRIMITIVE_CLICK);
        assertThat(primitive2.getScale()).isEqualTo(0.5f);
        assertThat(primitive2.getDelay()).isAtLeast(50);
        assertThat(primitive2.getDelay()).isAtMost(60);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_combinedAnchoredEffects_shiftsAllLateSegments() throws Exception {
        useManualClock();
        // Test that a combined vibration with different anchored effects on different vibrators
        // correctly applies the timeline anchoring logic across all of them.
        int[] vibratorIds = new int[]{1, 2, 3};
        mockVibrators(vibratorIds);

        for (int id : vibratorIds) {
            mVibratorHelpers.get(id).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
            mVibratorHelpers.get(id).setSupportedPrimitives(PRIMITIVE_CLICK);
        }

        // Combined vibration:
        // Vib 1: anchored at 0ms
        // Vib 2: anchored at 100ms
        // Vib 3: anchored at 200ms
        VibrationEffect effect1 = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .build();
        VibrationEffect effect2 = new VibrationEffect.Builder()
                .addPreset(100,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .build();
        VibrationEffect effect3 = new VibrationEffect.Builder()
                .addPreset(200,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.6f))
                .build();

        CombinedVibration combined = CombinedVibration.startParallel()
                .addVibrator(1, effect1)
                .addVibrator(2, effect2)
                .addVibrator(3, effect3)
                .combine();

        HalVibration vibration = createVibration(combined);

        // Vibration starts 150ms late.
        // Start time = 1000. Current clock = 1150.
        vibration.stats.reportStarted();
        mManualClock.advanceTime(150);
        long startTime = mClock.uptimeMillis();

        startThreadAndDispatcher(vibration);
        waitForCompletion(5000);

        // All should be shifted and played immediately.
        long duration = mClock.uptimeMillis() - startTime;
        assertThat(duration).isLessThan(100L);

        assertThat(mVibratorHelpers.get(1).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(1).getEffectSegments().get(0))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));

        assertThat(mVibratorHelpers.get(2).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(2).getEffectSegments().get(0))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.8f, 0));

        assertThat(mVibratorHelpers.get(3).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(3).getEffectSegments().get(0))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.6f, 0));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_combinedAnchoredEffects_shiftsLateAndPlaysFuture() throws Exception {
        useManualClock();
        int[] vibratorIds = new int[]{1, 2};
        mockVibrators(vibratorIds);

        for (int id : vibratorIds) {
            mVibratorHelpers.get(id).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
            mVibratorHelpers.get(id).setSupportedPrimitives(PRIMITIVE_CLICK);
        }

        // Effect 1: starts at 0ms
        // Effect 2: starts at 100ms
        VibrationEffect effect1 = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .build();
        VibrationEffect effect2 = new VibrationEffect.Builder()
                .addPreset(100,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .build();

        CombinedVibration combined = CombinedVibration.startParallel()
                .addVibrator(1, effect1)
                .addVibrator(2, effect2)
                .combine();

        HalVibration vibration = createVibration(combined);

        // Vibration starts 50ms late.
        // vib 1 (at 0ms): 50ms late -> SHIFT to now.
        // vib 2 (at 100ms): 50ms future -> PLAY.
        mManualClock.advanceTime(-50);
        vibration.stats.reportStarted();
        mManualClock.advanceTime(50);

        startThreadAndDispatcher(vibration);

        // Vib 1 is 50ms late, so it should play immediately.
        // Vib 2 is scheduled for 100ms (50ms in the future), so it should not play yet.
        assertThat(waitUntil(() -> !mVibratorHelpers.get(1).getEffectSegments().isEmpty(), 1000))
                .isTrue();
        assertThat(mVibratorHelpers.get(2).getEffectSegments()).isEmpty();

        // Wait another 20ms. Vib 2 still shouldn't play.
        assertThat(waitUntil(() -> !mVibratorHelpers.get(2).getEffectSegments().isEmpty(), 20))
                .isFalse();

        // Wait up to another 1000ms. Vib 2 should play on time.
        assertThat(waitUntil(() -> !mVibratorHelpers.get(2).getEffectSegments().isEmpty(), 1000))
                .isTrue();

        waitForCompletion(5000);

        // Vib 1: shifted to now
        assertThat(mVibratorHelpers.get(1).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(1).getEffectSegments().get(0))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        // Vib 2: 1 segment
        assertThat(mVibratorHelpers.get(2).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(2).getEffectSegments().get(0))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.8f, 0));
    }




    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_combinedAnchoredEffects_mixedFuture_playsAll() throws Exception {
        useManualClock();
        // Test that a combined vibration with segments at different future times plays all of them.
        int vibratorId1 = 1;
        int vibratorId2 = 2;
        mockVibrators(vibratorId1, vibratorId2);

        for (int id : new int[]{vibratorId1, vibratorId2}) {
            mVibratorHelpers.get(id).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
            mVibratorHelpers.get(id).setSupportedEffects(EFFECT_CLICK);
            mVibratorHelpers.get(id).setSupportedPrimitives(PRIMITIVE_CLICK);
        }

        // Combined vibration:
        // Vib 1: anchored at 500ms and 1000ms
        // Vib 2: anchored at 1000ms
        VibrationEffect effect1 = new VibrationEffect.Builder()
                .addPreset(500,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(1000,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .build();
        VibrationEffect effect2 = new VibrationEffect.Builder()
                .addPreset(1000,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.8f))
                .build();

        CombinedVibration combined = CombinedVibration.startParallel()
                .addVibrator(vibratorId1, effect1)
                .addVibrator(vibratorId2, effect2)
                .combine();

        HalVibration vibration = createVibration(combined);
        vibration.stats.reportStarted(); // T=1000

        startThreadAndDispatcher(vibration);

        // Wait until 1400 (T+400 from start). No segment should have played yet.
        long wait400 = 1400 - mClock.uptimeMillis();
        if (wait400 > 0) {
            assertThat(waitUntil(
                    () -> !mVibratorHelpers.get(vibratorId1).getEffectSegments().isEmpty(),
                    wait400)).isFalse();
        }
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).isEmpty();

        // Wait until 1600 (T+600 from start). Vib 1 should have played the first segment (at 1500).
        long wait200 = 1600 - mClock.uptimeMillis();
        assertThat(waitUntil(
                () -> mVibratorHelpers.get(vibratorId1).getEffectSegments().size() >= 1,
                wait200)).isTrue();
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).isEmpty();

        // Verify Vib 1 first segment: A (delay 0)
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments().get(0))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));

        // Wait until 1900 (T+900 from start). Vib 1 should still only have 1 segment, Vib 2 should
        // still be empty.
        long wait300 = 1900 - mClock.uptimeMillis();
        if (wait300 > 0) {
            assertThat(waitUntil(
                    () -> mVibratorHelpers.get(vibratorId1).getEffectSegments().size() >= 2
                            || !mVibratorHelpers.get(vibratorId2).getEffectSegments().isEmpty(),
                    wait300)).isFalse();
        }
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).isEmpty();

        // Wait until 2200 (T+1200 from start).
        // Vib 1 second segment (B at 2000) and Vib 2 segment (C at 2000) should play.
        long wait300_more = 2200 - mClock.uptimeMillis();
        assertThat(waitUntil(
                () -> mVibratorHelpers.get(vibratorId1).getEffectSegments().size() >= 2
                        && mVibratorHelpers.get(vibratorId2).getEffectSegments().size() >= 1,
                wait300_more)).isTrue();

        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments()).hasSize(2);
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).hasSize(1);

        // Verify Vib 1 second segment: B (delay 0, played separately)
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments().get(1))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.5f, 0));

        // Verify Vib 2 segment: C (delay 0)
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments().get(0))
                .isEqualTo(expectedPreset(VibrationEffect.Preset.PRESET_CLICK, 0.8f));

        waitForCompletion(5000);

        verifyCallbacksTriggered(vibration, Status.FINISHED);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_combinedAnchoredEffects_multipleEventsPerVibrator_playsAll()
            throws Exception {
        useManualClock();
        int vibratorId1 = 1;
        int vibratorId2 = 2;
        mockVibrators(vibratorId1, vibratorId2);

        for (int id : new int[] {vibratorId1, vibratorId2}) {
            mVibratorHelpers.get(id).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
            mVibratorHelpers.get(id).setSupportedEffects(EFFECT_CLICK, EFFECT_TICK);
            mVibratorHelpers.get(id).setSupportedPrimitives(PRIMITIVE_CLICK, PRIMITIVE_TICK);
        }

        // Combined vibration:
        // Vib 1: anchored at 100ms (CLICK) and 300ms (TICK)
        // Vib 2: anchored at 200ms (CLICK) and 400ms (TICK)
        VibrationEffect effect1 =
                new VibrationEffect.Builder()
                        .addPreset(
                                100,
                                VibrationEffect.Preset.create(
                                        VibrationEffect.Preset.PRESET_CLICK, 1f))
                        .addPreset(
                                300,
                                VibrationEffect.Preset.create(
                                        VibrationEffect.Preset.PRESET_TICK, 1f))
                        .build();
        VibrationEffect effect2 =
                new VibrationEffect.Builder()
                        .addPreset(
                                200,
                                VibrationEffect.Preset.create(
                                        VibrationEffect.Preset.PRESET_CLICK, 1f))
                        .addPreset(
                                400,
                                VibrationEffect.Preset.create(
                                        VibrationEffect.Preset.PRESET_TICK, 1f))
                        .build();

        CombinedVibration combined =
                CombinedVibration.startParallel()
                        .addVibrator(vibratorId1, effect1)
                        .addVibrator(vibratorId2, effect2)
                        .combine();

        HalVibration vibration = createVibration(combined);
        vibration.stats.reportStarted();

        startThreadAndDispatcher(vibration);

        // Verify that noteVibratorOn is called immediately with max duration (405ms).
        // 400ms (start time of last event) + 5ms (estimated duration of TICK) = 405ms.
        verify(mManagerHooks, timeout(5000)).noteVibratorOn(eq(UID), eq(405L));

        // 1. Verify nothing plays before 100ms (clock starts at 1000, so before 1100).
        // We wait 95ms (clock advances from 1000 to 1095). Both vibrators should remain empty.
        assertThat(waitUntil(() -> !mVibratorHelpers.get(vibratorId1).getEffectSegments().isEmpty()
                || !mVibratorHelpers.get(vibratorId2).getEffectSegments().isEmpty(), 95)).isFalse();
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments()).isEmpty();
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).isEmpty();

        // 2. Wait for Vib 1 to play first segment (A) at 100ms (clock = 1100).
        // We wait up to 10ms (clock advances from 1095 to 1105).
        assertThat(waitUntil(()
                -> mVibratorHelpers.get(vibratorId1).getEffectSegments().size() >= 1, 10))
                .isTrue();
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments().get(0))
                .isEqualTo(expectedPreset(PRESET_CLICK, 1f));
        // Vib 2 should still be empty.
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).isEmpty();

        // 3. Verify Vib 2 doesn't play before 200ms (clock = 1200).
        // We are currently at ~1100. We wait 95ms (clock advances to 1195).
        assertThat(waitUntil(()
                        -> !mVibratorHelpers.get(vibratorId2).getEffectSegments().isEmpty(), 95))
                .isFalse();
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).isEmpty();

        // 4. Wait for Vib 2 to play first segment (C) at 200ms (clock = 1200).
        // We wait up to 10ms (clock advances from 1195 to 1205).
        assertThat(waitUntil(()
                -> mVibratorHelpers.get(vibratorId2).getEffectSegments().size() >= 1, 10)).isTrue();
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).hasSize(1);
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments().get(0))
                .isEqualTo(expectedPreset(PRESET_CLICK, 1f));

        // 5. Verify Vib 1 doesn't play second segment (B) before 300ms (clock = 1300).
        // We are currently at ~1200. We wait 95ms (clock advances to 1295).
        assertThat(waitUntil(()
                        -> mVibratorHelpers.get(vibratorId1).getEffectSegments().size() >= 2, 95))
                .isFalse();
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments()).hasSize(1);

        // 6. Wait for Vib 1 to play second segment (B) at 300ms (clock = 1300).
        // We wait up to 10ms (clock advances from 1295 to 1305).
        assertThat(waitUntil(()
                        -> mVibratorHelpers.get(vibratorId1).getEffectSegments().size() >= 2, 10))
                .isTrue();
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments()).hasSize(2);
        assertThat(mVibratorHelpers.get(vibratorId1).getEffectSegments().get(1))
                .isEqualTo(expectedPreset(VibrationEffect.Preset.PRESET_TICK, 1f));

        // 7. Verify Vib 2 doesn't play second segment (D) before 400ms (clock = 1400).
        // We are currently at ~1300. We wait 95ms (clock advances to 1395).
        assertThat(waitUntil(()
                        -> mVibratorHelpers.get(vibratorId2).getEffectSegments().size() >= 2, 95))
                .isFalse();
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).hasSize(1);

        // 8. Wait for Vib 2 to play second segment (D) at 400ms (clock = 1400).
        // We wait up to 10ms (clock advances from 1395 to 1405).
        assertThat(waitUntil(()
                        -> mVibratorHelpers.get(vibratorId2).getEffectSegments().size() >= 2, 10))
                .isTrue();
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments()).hasSize(2);
        assertThat(mVibratorHelpers.get(vibratorId2).getEffectSegments().get(1))
                .isEqualTo(expectedPreset(VibrationEffect.Preset.PRESET_TICK, 1f));

        waitForCompletion(5000);
        verifyCallbacksTriggered(vibration, Status.FINISHED);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_doesNotInvokeSyncedVibrationHooks() throws Exception {
        useManualClock();
        // Verify that timeline anchored vibrations do not use synced manager hooks.
        int vibratorId1 = 1;
        int vibratorId2 = 2;
        mockVibrators(vibratorId1, vibratorId2);

        for (int id : new int[]{vibratorId1, vibratorId2}) {
            mVibratorHelpers.get(id).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
            mVibratorHelpers.get(id).setSupportedEffects(EFFECT_CLICK);
            mVibratorHelpers.get(id).setSupportedPrimitives(PRIMITIVE_CLICK);
        }

        VibrationEffect effect1 = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .build();
        VibrationEffect effect2 = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .build();

        CombinedVibration combined = CombinedVibration.startParallel()
                .addVibrator(vibratorId1, effect1)
                .addVibrator(vibratorId2, effect2)
                .combine();

        startThreadAndDispatcher(combined);
        waitForCompletion();

        verify(mManagerHooks, never()).prepareSyncedVibration(anyLong(), any());
        verify(mManagerHooks, never()).triggerSyncedVibration(anyLong());
        verify(mManagerHooks, never()).cancelSyncedVibration();
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_startInPast_shiftsAllSegments() throws Exception {
        useManualClock();
        // Verify that if a vibration is started with a start time in the past,
        // it shifts late segments.
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Segments at 0ms, 100ms, 200ms.
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(100,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .addPreset(200,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.2f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));

        // Vibration starts 150ms late.
        // Start time = 1000. Current clock = 1150.
        vibration.stats.reportStarted();
        mManualClock.advanceTime(150);

        startThreadAndDispatcher(vibration);

        // All three segments should be sent to HAL immediately because they are
        // compressed and the vibration started in the past (lateness > 0), meaning the first
        // primitive must play immediately.
        // Use waitForCondition to wait for the thread without advancing the manual clock.
        // This ensures the clock remains at exactly 1150 when play() runs.
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 3, 1000))
                .isTrue();

        waitForCompletion(5000);

        // All three segments should be sent together immediately.
        // A: starts at 1150 (late, delay 0)
        // B: intended 1100, earliest 1170 -> late, delay 0
        // C: intended 1200, earliest 1190 -> future, delay 10 (1200 - 1190)
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        assertThat(segments.get(1)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.5f, 0));

        PrimitiveSegment primitive2 = (PrimitiveSegment) segments.get(2);
        assertThat(primitive2.getPrimitiveId()).isEqualTo(PRIMITIVE_CLICK);
        assertThat(primitive2.getScale()).isEqualTo(0.2f);
        // Delay must be exactly 10ms because the clock didn't advance during startup!
        assertThat(primitive2.getDelay()).isEqualTo(10);
    }

    @Test
    public void vibrate_prebakedFollowedByWaveform_nextVibratorCallbackStepIdUpdated()
            throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        vibratorHelper.setSupportedEffects(EFFECT_CLICK);

        // Create a composition with a Prebaked effect followed by a Waveform.
        // This transition is where the original bug (b/494136806) occurred.
        VibrationEffect effect = VibrationEffect.startComposition()
                .addEffect(VibrationEffect.get(EFFECT_CLICK))
                .addEffect(VibrationEffect.createOneShot(100, 128))
                .compose();

        startThreadAndDispatcher(effect);

        // Wait until the HalVibratorHelper has recorded at least two segments being played.
        assertThat(waitUntil(() -> vibratorHelper.getEffectSegments().size() >= 2,
                TEST_TIMEOUT_MILLIS)).isTrue();

        // By checking that at least two segments are recorded, we are implicitly verifying
        // that the waveform part *did* trigger a new vibrator.on() call via
        // TurnOnWaveformVibratorStep, which means the stepId MUST have been updated. If the stepId
        // wasn't updated, a late callback from CLICK could have glitched the waveform, potentially
        // preventing the on() call or causing issues.
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        // The first segment is the EFFECT_CLICK.
        // The second segment should be the start of the waveform.
        assertThat(segments.size()).isAtLeast(2);
    }

    @Test
    public void vibrate_waveformWithSilentGaps_runsAllSteps() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        // Waveform timings: 50, 50, 50, 50, 50. Amplitudes: 100, 0, 0, 100, 0.
        // Pulses:
        // 1. [50ms, 100] -> Active
        // 2. [50ms, 0], [50ms, 0] -> Silent Gap (100ms total)
        // 3. [50ms, 100] -> Active
        // 4. [50ms, 0] -> Final silence
        VibrationEffect waveform = VibrationEffect.createWaveform(
                new long[]{50, 50, 50, 50, 50}, new int[]{100, 0, 0, 100, 0}, -1);

        long startTime = mClock.uptimeMillis();
        HalVibration vibration = startThreadAndDispatcher(waveform);
        waitForCompletion();
        long duration = mClock.uptimeMillis() - startTime;

        verifyCallbacksTriggered(vibration, Status.FINISHED);

        // Verify total duration (250ms). Allow some slack for thread scheduling.
        assertThat(duration).isAtLeast(250);
        assertThat(duration).isLessThan(250 + TEST_TIMEOUT_MILLIS);

        // Verification of HAL interactions:
        // 1. Turn ON for 50ms (Pulse 1)
        // 2. Turn OFF (Gap)
        // 3. Turn ON for 50ms (Pulse 2)
        // 4. Turn OFF (End)
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0))
                .isEqualTo(new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));
        assertThat(segments.get(1))
                .isEqualTo(new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));

        // Verification of amplitudes set:
        List<Float> amplitudes = vibratorHelper.getAmplitudes();
        assertThat(amplitudes).hasSize(2);
        assertThat(amplitudes.get(0)).isWithin(0.01f).of(100 / 255f);
        assertThat(amplitudes.get(1)).isWithin(0.01f).of(100 / 255f);

        // Verification of Turn OFF calls:
        // One for the gap at index 1/2, one for the final silence at index 4.
        // Note: The second OFF might be triggered by TurnOffWaveformVibratorStep at index 4
        // or CompleteEffectVibratorStep at the very end.
        assertThat(vibratorHelper.getOffCount()).isAtLeast(2);
    }

    @Test
    public void vibrate_singleVibratorComposedAndNoCapability_ignoresVibration() {
        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK, 1f)
                .compose();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks, never()).noteVibratorOn(eq(UID), anyLong());
        verify(mManagerHooks, never()).noteVibratorOff(eq(UID));
        verify(mHalCallbacks, never())
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.IGNORED_UNSUPPORTED);
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments()).isEmpty();
    }

    @Test
    public void vibrate_singleVibratorComposedFailed_returnsFailureAndStopsVibration() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK, PRIMITIVE_TICK);
        vibratorHelper.setCompositionSizeMax(1);
        vibratorHelper.setPrimitivesToFail();

        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK, 1f)
                .addPrimitive(PRIMITIVE_TICK, 0.5f)
                .compose();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks, never()).noteVibratorOn(eq(UID), eq(40L));
        verify(mManagerHooks, never()).noteVibratorOff(eq(UID));
        verifyCallbacksTriggered(vibration, Status.IGNORED_ERROR_DISPATCHING);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectSegments()).isEmpty();
    }

    @Test
    public void vibrate_singleVibratorLargeComposition_splitsVibratorComposeCalls() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK, PRIMITIVE_TICK, PRIMITIVE_SPIN);
        vibratorHelper.setCompositionSizeMax(2);

        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK, 1f)
                .addPrimitive(PRIMITIVE_TICK, 0.5f)
                .addPrimitive(PRIMITIVE_SPIN, 0.8f)
                .compose();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.FINISHED);
        // Vibrator compose called twice.
        verify(mHalCallbacks, times(2))
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        assertThat(vibratorHelper.getEffectSegments()).hasSize(3);
    }

    @Test
    public void vibrate_singleVibratorMixedWaveformAndPrimitives_runsAllSteps() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL,
                IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Waveform timings: 50, 50, 50, 50. Amplitudes: 100, 0, 100, 200.
        // Followed by a CLICK primitive.
        VibrationEffect effect = VibrationEffect.startComposition()
                .addEffect(VibrationEffect.createWaveform(new long[]{50, 50, 50, 50},
                        new int[]{100, 0, 100, 200}, -1))
                .addPrimitive(PRIMITIVE_CLICK)
                .compose();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.FINISHED);

        // Waveform:
        // 1. [50, 100] -> Turn ON for 50ms (the first active block)
        // 2. [50, 0]   -> Turn OFF (the silent gap)
        // 3. [50, 100], [50, 200] -> Turn ON for 100ms (the second active block)

        // Verify segments recorded by HalVibratorHelper
        // 1. StepSegment(1.0, 50) - from turnVibratorOn(50)
        // 2. StepSegment(1.0, 100) - from turnVibratorOn(100)
        // 3. PrimitiveSegment(CLICK, 1.0, 0)
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));
        assertThat(segments.get(1)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 100));
        assertThat(segments.get(2)).isEqualTo(
                new PrimitiveSegment(PRIMITIVE_CLICK, 1.0f, 0));

        // Verify amplitudes set (scaled 0-1)
        List<Float> amplitudes = vibratorHelper.getAmplitudes();
        // 100/255 approx 0.392
        // 200/255 approx 0.784
        assertThat(amplitudes).hasSize(3);
        assertThat(amplitudes.get(0)).isWithin(0.01f).of(100 / 255f);
        assertThat(amplitudes.get(1)).isWithin(0.01f).of(100 / 255f);
        assertThat(amplitudes.get(2)).isWithin(0.01f).of(200 / 255f);
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void vibrate_singleVibratorPwleFollowedByWaveform_runsBoth() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL,
                IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2, IVibrator.CAP_GET_RESONANT_FREQUENCY,
                IVibrator.CAP_FREQUENCY_CONTROL);
        vibratorHelper.setResonantFrequency(150);
        vibratorHelper.setFrequenciesHz(new float[]{150f});
        vibratorHelper.setOutputAccelerationsGs(new float[]{1.0f});
        vibratorHelper.setMaxEnvelopeEffectSize(10);
        vibratorHelper.setMinEnvelopeEffectControlPointDurationMillis(20);

        VibrationEffect pwleEffect = new VibrationEffect.WaveformEnvelopeBuilder()
                .addControlPoint(0.5f, 150f, 20)
                .addControlPoint(0.0f, 150f, 20)
                .build();
        VibrationEffect waveform = VibrationEffect.createWaveform(
                new long[]{50, 50, 50, 50}, new int[]{100, 0, 100, 200}, -1);

        VibrationEffect combined = VibrationEffect.startComposition()
                .addEffect(pwleEffect)
                .addEffect(waveform)
                .compose();

        HalVibration vibration = startThreadAndDispatcher(combined);
        waitForCompletion(TEST_TIMEOUT_MILLIS + VibrationStepConductor.CALLBACKS_EXTRA_TIMEOUT * 2);

        verifyCallbacksTriggered(vibration, Status.FINISHED);


        // Verification:
        // This test case is crucial for verifying the fix for b/494136806.
        // The transition from PWLE to Waveform forces the instantiation of
        // TurnOnWaveformVibratorStep for the first segment of the waveform.
        // This new step ensures conductor.nextVibratorCallbackStepId() is called,
        // preventing the Waveform step from incorrectly processing the HAL callback
        // from the completed PWLE effect. We assert that both effects run
        // completely by checking the HAL interactions for both.

        // PWLE points are recorded in mEffectPwlePoints.
        // Waveform 'on' calls are recorded in mActivatingSegments.
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        // Expect exactly 2 segments for the waveform (PWLE is not in this list).
        assertWithMessage("Expected exactly 2 effect segments for waveform. "
                + "Found: " + segments)
                .that(segments.size()).isEqualTo(2);
        assertThat(segments.get(0).getDuration()).isEqualTo(50);
        assertThat(segments.get(1).getDuration()).isEqualTo(100);

        // Amplitudes recorded only for non-zero steps.
        assertThat(vibratorHelper.getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(100, 100, 200))
                .inOrder();

        // PWLE points: (0,150,0) - initial, (0.5,150,20), (0,150,20)
        assertThat(vibratorHelper.getEffectPwlePoints())
                .containsExactly(
                        expectedPwle(0.0f, 150f, 0),
                        expectedPwle(0.5f, 150f, 20),
                        expectedPwle(0.0f, 150f, 20))
                .inOrder();
    }

    @Test
    public void vibrate_predefinedFollowedByWaveformStartingWithZeroDuration_runsBoth() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        vibratorHelper.setSupportedEffects(EFFECT_CLICK);

        // Predefined followed by waveform created using
        // VibrationEffect.createWaveform([0, 50, 50, 50, 50], [100, 0, 100, 0, 200])
        VibrationEffect waveformEffect = VibrationEffect.createWaveform(
                new long[]{0, 50, 50, 50, 50}, new int[]{100, 0, 100, 0, 200}, -1);

        VibrationEffect combined = VibrationEffect.startComposition()
                .addEffect(VibrationEffect.get(EFFECT_CLICK))
                .addEffect(waveformEffect)
                .compose();

        startThreadAndDispatcher(combined);
        waitForCompletion(TEST_TIMEOUT_MILLIS + VibrationStepConductor.CALLBACKS_EXTRA_TIMEOUT * 2);

        // 1. CLICK is played (PerformPrebakedVibratorStep).
        // 2. Waveform is played.
        // [0, 100] -> skip
        // [50, 0] -> OFF for 50ms
        // [50, 100] -> ON for 50ms
        // [50, 0] -> OFF for 50ms
        // [50, 200] -> ON for 50ms
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0)).isEqualTo(
                new PrebakedSegment(EFFECT_CLICK, false, VibrationEffect.EFFECT_STRENGTH_MEDIUM));
        assertThat(segments.get(1)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));
        assertThat(segments.get(2)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));

        List<Float> amplitudes = vibratorHelper.getAmplitudes();
        assertThat(amplitudes).hasSize(2);
        assertThat(amplitudes.get(0)).isWithin(0.01f).of(100 / 255f);
        assertThat(amplitudes.get(1)).isWithin(0.01f).of(200 / 255f);
    }

    @Test
    public void vibrate_singleVibratorPredefinedFollowedByWaveform_runsBoth() {
        // This test verifies the fix for b/494136806. The bug was caused by callback
        // misattribution when a waveform effect immediately followed another type of effect
        // like a Predefined effect. The previous effect's completion callback could be
        // wrongly processed by the waveform step because the stepId was not updated.
        //
        // The fix ensures that starting a new waveform sequence (with non-zero amplitude)
        // always uses TurnOnWaveformVibratorStep. This new step calls turnVibratorOn(),
        // which crucially calls conductor.nextVibratorCallbackStepId(), rotating the ID.
        // This creates a "callback fence," ensuring the late callback from EFFECT_CLICK
        // is ignored by the conductor, as it's now expecting a new stepId for the waveform.
        //
        // We assert that both the Prebaked effect and the Waveform segment are present
        // in the HAL interactions, confirming the waveform execution wasn't disrupted.

        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        vibratorHelper.setSupportedEffects(EFFECT_CLICK);

        VibrationEffect waveformEffect = VibrationEffect.createWaveform(
                new long[]{50}, new int[]{100}, -1);

        VibrationEffect combined = VibrationEffect.startComposition()
                .addEffect(VibrationEffect.get(EFFECT_CLICK))
                .addEffect(waveformEffect)
                .compose();

        startThreadAndDispatcher(combined);
        waitForCompletion();

        // 1. CLICK is played (PerformPrebakedVibratorStep).
        // 2. Waveform is played (TurnOnWaveformVibratorStep).
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(
                new PrebakedSegment(EFFECT_CLICK, false, VibrationEffect.EFFECT_STRENGTH_MEDIUM));
        assertThat(segments.get(1)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));
    }

    @Test
    public void vibrate_singleVibratorPredefinedFollowedByWaveform_waitsForCallback() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL, IVibrator.CAP_ON_CALLBACK);
        vibratorHelper.setSupportedEffects(EFFECT_CLICK);
        // 100ms latency for the completion callback.
        vibratorHelper.setCompletionCallbackLatency(100);

        VibrationEffect combined =
                VibrationEffect.startComposition()
                        .addEffect(VibrationEffect.get(EFFECT_CLICK))
                        .addEffect(
                                VibrationEffect.createWaveform(
                                        new long[] {50}, new int[] {100}, -1))
                        .compose();

        long startTime = mClock.uptimeMillis();
        startThreadAndDispatcher(combined);
        waitForCompletion();
        long duration = mClock.uptimeMillis() - startTime;

        // The duration should be at least:
        // click (20ms default) + callback latency (100ms) + waveform (50ms) = 170ms
        assertThat(duration).isAtLeast(170);

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0))
                .isEqualTo(
                        new PrebakedSegment(
                                EFFECT_CLICK, false, VibrationEffect.EFFECT_STRENGTH_MEDIUM));
        assertThat(segments.get(1))
                .isEqualTo(new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));
    }

    @Test
    public void vibrate_singleVibratorWaveformFollowedByWaveformWithGap_runsBoth() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect waveform1 = VibrationEffect.createWaveform(
                new long[]{50}, new int[]{100}, -1);
        VibrationEffect waveform2 = VibrationEffect.createWaveform(
                new long[]{50}, new int[]{200}, -1);

        VibrationEffect combined = VibrationEffect.startComposition()
                .addEffect(waveform1)
                .addEffect(VibrationEffect.createWaveform(new long[]{50}, new int[]{0}, -1)) // Gap
                .addEffect(waveform2)
                .compose();

        startThreadAndDispatcher(combined);
        waitForCompletion();

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        // 1. Waveform 1 (TurnOnWaveformVibratorStep) -> 50ms
        // 2. Gap (SetAmplitudeVibratorStep with 0) -> OFF
        // 3. Waveform 2 (SetAmplitudeVibratorStep re-activates) -> 50ms
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));
        assertThat(segments.get(1)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 50));
    }

    @Test
    public void vibrate_singleVibratorWaveformFollowedByWaveformWithoutGap_runsBoth() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect waveform1 = VibrationEffect.createWaveform(
                new long[]{50}, new int[]{100}, -1);
        VibrationEffect waveform2 = VibrationEffect.createWaveform(
                new long[]{50}, new int[]{200}, -1);

        VibrationEffect combined = VibrationEffect.startComposition()
                .addEffect(waveform1)
                .addEffect(waveform2)
                .compose();

        startThreadAndDispatcher(combined);
        waitForCompletion();

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        // 1. Waveform 1 (TurnOnWaveformVibratorStep) -> it will see both waveforms as one sequence
        // because they are back-to-back StepSegments.
        // getVibratorOnDurationForWaveform will see 50ms + 50ms = 100ms.
        assertThat(segments).hasSize(1);
        assertThat(segments.get(0)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 100));
    }

    @Test
    public void vibrate_singleVibratorRepeatingWaveform_turnsVibratorOnForMinimumDuration() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        // Repeating waveform: 5ms ON, 5ms ON (no gaps), repeats from index 0.
        // This should turn the vibrator ON for at least 5s since it never stops.
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{5, 5}, new int[]{100, 100}, 0);
        startThreadAndDispatcher(effect);

        // Wait a bit to let it start and then cancel it, since it's repeating.
        SystemClock.sleep(100);
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(VibrationSession.Status.CANCELLED_BY_USER),
                /* immediate= */ false);
        waitForCompletion();

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).isNotEmpty();
        // The first segment should have the minimum ON duration applied.
        assertThat(segments.get(0)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 5000));
    }

    @Test
    public void vibrate_singleVibratorRepeatingWaveformWithGaps_ignoresMinimumDuration() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        // Repeating waveform: 5ms ON, 5ms OFF, repeats from index 0.
        // This has a gap, so it should NOT trigger the 5s minimum duration logic.
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{5, 5}, new int[]{100, 0}, 0);
        startThreadAndDispatcher(effect);

        // Wait a bit to let it start and then cancel it.
        SystemClock.sleep(100);
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(VibrationSession.Status.CANCELLED_BY_USER),
                /* immediate= */ false);
        waitForCompletion();

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).isNotEmpty();
        // The first segment should ONLY be 5ms because of the gap at the next segment.
        assertThat(segments.get(0)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 5));
    }

    @Test
    public void vibrate_singleVibratorWaveformEndingInNonZeroAmplitude_addsRampDownDuration() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        // Set a known ramp down duration in config.
        int rampDownDuration = 123;
        mVibrationConfigBuilder.setRampDownDurationMs(rampDownDuration);
        createThreadAndSettings();

        // Waveform: 100ms at 0.5 amplitude, no repeat.
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{100}, new int[]{128}, -1);
        startThreadAndDispatcher(effect);
        waitForCompletion();

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(1);
        // The recorded segment should include the original duration plus the ramp-down.
        assertThat(segments.get(0)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 100 + rampDownDuration));
    }

    @Test
    public void vibrate_singleVibratorWaveformWithGapsAndRampDown_addsRampDownToEachBlock() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        int rampDownDuration = 50;
        mVibrationConfigBuilder.setRampDownDurationMs(rampDownDuration);
        createThreadAndSettings();

        // Waveform: [100ms ON] -> [50ms GAP] -> [100ms ON]
        // All non-zero amplitudes are 255 (scaled to 1.0)
        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{100, 50, 100}, new int[]{255, 0, 255}, -1);
        startThreadAndDispatcher(effect);
        waitForCompletion();

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        // Expected segments:
        // 1. First block: 100ms + 45ms ramp down = 145ms (last 5ms segment is amplitude 0),
        //    5ms is STEP_DURATION_IN_MILLIS.
        // 2. Second block: 100ms + 50ms ramp down = 150ms
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 100 + rampDownDuration - 5));
        assertThat(segments.get(1)).isEqualTo(
                new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, 100 + rampDownDuration));
    }

    @Test
    public void vibrate_singleVibratorComposedWithFallback_playsOnlyFallbacks() {
        mFallbackEffects.put(EFFECT_CLICK, VibrationEffect.createOneShot(10, 100));
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setSupportedEffects(EFFECT_TICK);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK, PRIMITIVE_TICK);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS,
                IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.startComposition()
                .addEffect(VibrationEffect.get(EFFECT_CLICK))
                .addPrimitive(PRIMITIVE_CLICK, 1f)
                .addEffect(VibrationEffect.get(EFFECT_TICK))
                .addPrimitive(PRIMITIVE_TICK, 0.5f)
                .compose();
        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        startThreadAndDispatcher(vibration);
        waitForCompletion();

        // Use first duration the vibrator is turned on since we cannot estimate the clicks.
        verify(mManagerHooks).noteVibratorOn(eq(UID), anyLong());
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks, times(4))
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertWithMessage("Wrong segments: %s", segments).that(segments).hasSize(4);
        assertThat(segments.get(0)).isInstanceOf(StepSegment.class);
        assertThat(segments.get(1)).isInstanceOf(PrimitiveSegment.class);
        assertThat(segments.get(2)).isInstanceOf(PrebakedSegment.class);
        assertThat(segments.get(3)).isInstanceOf(PrimitiveSegment.class);
        assertThat(vibratorHelper.getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(100)).inOrder();
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void vibrate_singleVibratorPwle_runsComposePwleV2() {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_GET_RESONANT_FREQUENCY,
                IVibrator.CAP_FREQUENCY_CONTROL, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);
        vibratorHelper.setResonantFrequency(150);
        vibratorHelper.setFrequenciesHz(new float[]{30f, 50f, 100f, 120f, 150f});
        vibratorHelper.setOutputAccelerationsGs(new float[]{0.3f, 0.5f, 1.0f, 0.8f, 0.6f});
        vibratorHelper.setMaxEnvelopeEffectSize(10);
        vibratorHelper.setMinEnvelopeEffectControlPointDurationMillis(20);

        VibrationEffect effect = new VibrationEffect.WaveformEnvelopeBuilder()
                .addControlPoint(/*amplitude=*/ 0.1f, /*frequencyHz=*/ 60f, /*durationMillis=*/ 20)
                .addControlPoint(/*amplitude=*/ 0.3f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.4f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 20)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 30)
                .build();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(100L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectPwlePoints())
                .containsExactly(
                        expectedPwle(0.0f, 60f, 0),
                        expectedPwle(0.1f, 60f, 20),
                        expectedPwle(0.3f, 100f, 30),
                        expectedPwle(0.4f, 120f, 20),
                        expectedPwle(0.0f, 120f, 30))
                .inOrder();

    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void vibrate_singleVibratorBasicPwle_runsComposePwleV2() {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_GET_RESONANT_FREQUENCY,
                IVibrator.CAP_FREQUENCY_CONTROL, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);
        vibratorHelper.setResonantFrequency(150);
        vibratorHelper.setFrequenciesHz(new float[]{50f, 100f, 120f, 150f});
        vibratorHelper.setOutputAccelerationsGs(new float[]{0.05f, 1.0f, 3.0f, 2.0f});
        vibratorHelper.setMaxEnvelopeEffectSize(10);
        vibratorHelper.setMinEnvelopeEffectControlPointDurationMillis(20);

        VibrationEffect effect = new VibrationEffect.BasicEnvelopeBuilder()
                .setInitialSharpness(/*initialSharpness=*/ 1.0f)
                .addControlPoint(/*intensity=*/ 1.0f, /*sharpness=*/ 1.0f, /*durationMillis=*/ 20)
                .addControlPoint(/*intensity=*/ 1.0f, /*sharpness=*/ 1.0f, /*durationMillis=*/ 100)
                .addControlPoint(/*intensity=*/ 0.0f, /*sharpness=*/ 1.0f, /*durationMillis=*/ 100)
                .build();

        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(220L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectPwlePoints())
                .containsExactly(
                        expectedPwle(0.0f, 150f, 0),
                        expectedPwle(1.0f, 150f, 20),
                        expectedPwle(1.0f, 150f, 100),
                        expectedPwle(0.0f, 150f, 100))
                .inOrder();

    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void vibrate_singleVibratorPwle_withInitialFrequency_runsComposePwleV2() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_GET_RESONANT_FREQUENCY,
                IVibrator.CAP_FREQUENCY_CONTROL, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);
        vibratorHelper.setResonantFrequency(150);
        vibratorHelper.setFrequenciesHz(new float[]{30f, 50f, 100f, 120f, 150f});
        vibratorHelper.setOutputAccelerationsGs(new float[]{0.3f, 0.5f, 1.0f, 0.8f, 0.6f});
        vibratorHelper.setMaxEnvelopeEffectSize(10);
        vibratorHelper.setMinEnvelopeEffectControlPointDurationMillis(20);

        VibrationEffect effect = new VibrationEffect.WaveformEnvelopeBuilder()
                .setInitialFrequencyHz(/*initialFrequencyHz=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.1f, /*frequencyHz=*/ 60f, /*durationMillis=*/ 20)
                .addControlPoint(/*amplitude=*/ 0.3f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.4f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 20)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 120f, /*durationMillis=*/ 30)
                .build();

        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(100L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectPwlePoints())
                .containsExactly(
                        expectedPwle(0.0f, 30f, 0),
                        expectedPwle(0.1f, 60f, 20),
                        expectedPwle(0.3f, 100f, 30),
                        expectedPwle(0.4f, 120f, 20),
                        expectedPwle(0.0f, 120f, 30))
                .inOrder();
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void vibrate_singleVibratorPwle_TooManyControlPoints_splitsAndRunsComposePwleV2() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_GET_RESONANT_FREQUENCY,
                IVibrator.CAP_FREQUENCY_CONTROL, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);
        vibratorHelper.setResonantFrequency(150);
        vibratorHelper.setFrequenciesHz(new float[]{30f, 50f, 100f, 120f, 150f});
        vibratorHelper.setOutputAccelerationsGs(new float[]{0.3f, 0.5f, 1.0f, 0.8f, 0.6f});
        vibratorHelper.setMaxEnvelopeEffectSize(3);
        vibratorHelper.setMinEnvelopeEffectControlPointDurationMillis(20);

        VibrationEffect effect = new VibrationEffect.WaveformEnvelopeBuilder()
                .addControlPoint(/*amplitude=*/ 0.8f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                // Waveform will be split here, after vibration goes to zero amplitude
                .addControlPoint(/*amplitude=*/ 0.9f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.4f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                // Waveform will be split here at lowest amplitude.
                .addControlPoint(/*amplitude=*/ 0.6f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.7f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .build();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.FINISHED);
        // Vibrator compose called 3 times with 2 segments instead of 2 times with 3 segments.
        // Using best split points instead of max-packing PWLEs.
        verify(mHalCallbacks, times(3))
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectPwlePoints())
                .containsExactly(
                        expectedPwle(0.0f, 100f, 0),
                        expectedPwle(0.8f, 100f, 30),
                        expectedPwle(0.0f, 100f, 30),
                        // Second batch
                        expectedPwle(0.0f, 100f, 0),
                        expectedPwle(0.9f, 100f, 30),
                        expectedPwle(0.4f, 100f, 30),
                        // Third batch
                        expectedPwle(0.4f, 100f, 0),
                        expectedPwle(0.6f, 100f, 30),
                        expectedPwle(0.7f, 100f, 30))
                .inOrder();
    }

    @Test
    @EnableFlags({Flags.FLAG_NORMALIZED_PWLE_EFFECTS, Flags.FLAG_COMPOSITION_API})
    public void
            vibrate_singleVibratorPwle_TooManyControlPoints_withCompositionApi_splitsAndRunsPwle() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_GET_RESONANT_FREQUENCY,
                IVibrator.CAP_FREQUENCY_CONTROL, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);
        vibratorHelper.setResonantFrequency(150);
        vibratorHelper.setFrequenciesHz(new float[]{30f, 50f, 100f, 120f, 150f});
        vibratorHelper.setOutputAccelerationsGs(new float[]{0.3f, 0.5f, 1.0f, 0.8f, 0.6f});
        vibratorHelper.setMaxEnvelopeEffectSize(3);
        vibratorHelper.setMinEnvelopeEffectControlPointDurationMillis(20);

        VibrationEffect effect = new VibrationEffect.WaveformEnvelopeBuilder()
                .addControlPoint(/*amplitude=*/ 0.8f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                // Waveform will be split here, after vibration goes to zero amplitude
                .addControlPoint(/*amplitude=*/ 0.9f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.4f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                // Waveform will be split here at lowest amplitude.
                .addControlPoint(/*amplitude=*/ 0.6f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.7f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .build();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.FINISHED);
        // Vibrator compose is called 3 times. With a max envelope size of 3, each call can contain
        // up to 2 segments. The effect has 6 segments, so it is split into three calls.
        // The splits are made using best split points (at zero or lowest amplitude).
        verify(mHalCallbacks, times(3))
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectPwlePoints())
                .containsExactly(
                        expectedPwle(0.0f, 100f, 0),
                        expectedPwle(0.8f, 100f, 30),
                        expectedPwle(0.0f, 100f, 30),
                        // Second batch
                        expectedPwle(0.0f, 100f, 0),
                        expectedPwle(0.9f, 100f, 30),
                        expectedPwle(0.4f, 100f, 30),
                        // Third batch
                        expectedPwle(0.4f, 100f, 0),
                        expectedPwle(0.6f, 100f, 30),
                        expectedPwle(0.7f, 100f, 30))
                .inOrder();
    }

    @Test
    @EnableFlags(Flags.FLAG_NORMALIZED_PWLE_EFFECTS)
    public void vibrate_singleVibratorPwleFailed_returnsFailureAndStopsVibration() {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_GET_RESONANT_FREQUENCY,
                IVibrator.CAP_FREQUENCY_CONTROL, IVibrator.CAP_COMPOSE_PWLE_EFFECTS_V2);
        vibratorHelper.setResonantFrequency(150);
        vibratorHelper.setFrequenciesHz(new float[]{30f, 50f, 100f, 120f, 150f});
        vibratorHelper.setOutputAccelerationsGs(new float[]{0.3f, 0.5f, 1.0f, 0.8f, 0.6f});
        vibratorHelper.setMaxEnvelopeEffectSize(1);
        vibratorHelper.setMinEnvelopeEffectControlPointDurationMillis(20);
        vibratorHelper.setPwleV2ToFail();

        VibrationEffect effect = new VibrationEffect.WaveformEnvelopeBuilder()
                .addControlPoint(/*amplitude=*/ 0.8f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .addControlPoint(/*amplitude=*/ 0.0f, /*frequencyHz=*/ 100f, /*durationMillis=*/ 30)
                .build();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.IGNORED_ERROR_DISPATCHING);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
        assertThat(vibratorHelper.getEffectPwlePoints()).isEmpty();
    }

    @Test
    public void vibrate_singleVibratorCancelled_vibratorStopped() throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createWaveform(new long[]{5}, new int[]{100}, 0);
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> vibratorHelper.getAmplitudes().size() > 2, TEST_TIMEOUT_MILLIS))
                .isTrue();
        // Vibration still running after 2 cycles.
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isTrue();

        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BINDER_DIED), /* immediate= */ false);
        waitForCompletion();
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BINDER_DIED);
    }

    @Test
    public void vibrate_singleVibrator_skipsSyncedCallbacks() {
        mVibratorHelpers.get(1).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        HalVibration vibration = startThreadAndDispatcher(VibrationEffect.createOneShot(10, 100));
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.FINISHED);
        verify(mManagerHooks, never()).prepareSyncedVibration(anyLong(), any());
        verify(mManagerHooks, never()).triggerSyncedVibration(anyLong());
        verify(mManagerHooks, never()).cancelSyncedVibration();
    }

    @Test
    public void vibrate_multipleExistingAndMissingVibrators_vibratesOnlyExistingOnes() {
        mVibratorHelpers.get(1).setSupportedEffects(EFFECT_TICK);

        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(VIBRATOR_ID, VibrationEffect.get(EFFECT_TICK))
                .addVibrator(2, VibrationEffect.get(EFFECT_TICK))
                .combine();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(20L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verify(mHalCallbacks, never()).onVibrationStepComplete(eq(2), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedPrebaked(EFFECT_TICK)).inOrder();
    }

    @Test
    public void vibrate_multipleMono_runsSameEffectInAllVibrators() {
        mockVibrators(1, 2, 3);
        mVibratorHelpers.get(1).setSupportedEffects(EFFECT_CLICK);
        mVibratorHelpers.get(2).setSupportedEffects(EFFECT_CLICK);
        mVibratorHelpers.get(3).setSupportedEffects(EFFECT_CLICK);

        CombinedVibration effect = CombinedVibration.createParallel(
                VibrationEffect.get(EFFECT_CLICK));
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(20L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(1), eq(vibration.id), anyLong());
        verify(mHalCallbacks).onVibrationStepComplete(eq(2), eq(vibration.id), anyLong());
        verify(mHalCallbacks).onVibrationStepComplete(eq(3), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(1).isVibrating()).isFalse();
        assertThat(mVibrators.get(2).isVibrating()).isFalse();
        assertThat(mVibrators.get(3).isVibrating()).isFalse();

        VibrationEffectSegment expected = expectedPrebaked(EFFECT_CLICK);
        assertThat(mVibratorHelpers.get(1).getEffectSegments())
                .containsExactly(expected).inOrder();
        assertThat(mVibratorHelpers.get(2).getEffectSegments())
                .containsExactly(expected).inOrder();
        assertThat(mVibratorHelpers.get(3).getEffectSegments())
                .containsExactly(expected).inOrder();
    }

    @Test
    public void vibrate_multipleStereo_runsVibrationOnRightVibrators() {
        mockVibrators(1, 2, 3, 4);
        mVibratorHelpers.get(1).setSupportedEffects(EFFECT_CLICK);
        mVibratorHelpers.get(2).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        mVibratorHelpers.get(3).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        mVibratorHelpers.get(4).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(4).setSupportedPrimitives(PRIMITIVE_CLICK);

        VibrationEffect composed = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK)
                .compose();
        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.get(EFFECT_CLICK))
                .addVibrator(2, VibrationEffect.createOneShot(10, 100))
                .addVibrator(3, VibrationEffect.createWaveform(
                        new long[]{10, 10}, new int[]{1, 2}, -1))
                .addVibrator(4, composed)
                .combine();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(20L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(1), eq(vibration.id), anyLong());
        verify(mHalCallbacks).onVibrationStepComplete(eq(2), eq(vibration.id), anyLong());
        verify(mHalCallbacks).onVibrationStepComplete(eq(3), eq(vibration.id), anyLong());
        verify(mHalCallbacks).onVibrationStepComplete(eq(4), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(1).isVibrating()).isFalse();
        assertThat(mVibrators.get(2).isVibrating()).isFalse();
        assertThat(mVibrators.get(3).isVibrating()).isFalse();
        assertThat(mVibrators.get(4).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(1).getEffectSegments())
                .containsExactly(expectedPrebaked(EFFECT_CLICK)).inOrder();
        assertThat(mVibratorHelpers.get(2).getEffectSegments())
                .containsExactly(expectedOneShot(10)).inOrder();
        assertThat(mVibratorHelpers.get(2).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(100)).inOrder();
        assertThat(mVibratorHelpers.get(3).getEffectSegments())
                .containsExactly(expectedOneShot(20)).inOrder();
        assertThat(mVibratorHelpers.get(3).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(1, 2)).inOrder();
        assertThat(mVibratorHelpers.get(4).getEffectSegments())
                .containsExactly(expectedPrimitive(PRIMITIVE_CLICK, 1, 0)).inOrder();
    }

    @Test
    public void vibrate_multipleSyncedCallbackTriggered_finishSteps() throws Exception {
        int[] vibratorIds = new int[]{1, 2};
        mockVibrators(vibratorIds);
        mVibratorHelpers.get(1).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(1).setSupportedPrimitives(PRIMITIVE_CLICK);
        mVibratorHelpers.get(2).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(2).setSupportedPrimitives(PRIMITIVE_CLICK);
        when(mManagerHooks.prepareSyncedVibration(anyLong(), eq(vibratorIds))).thenReturn(true);

        VibrationEffect composed = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK, 1, 100)
                .compose();
        CombinedVibration effect = CombinedVibration.createParallel(composed);
        // We create the HalVibration here to obtain the vibration id and use it to mock the
        // required response when calling triggerSyncedVibration.
        HalVibration vibration = createVibration(effect);
        when(mManagerHooks.triggerSyncedVibration(eq(vibration.id))).thenReturn(true);
        startThreadAndDispatcher(vibration);

        assertThat(waitUntil(
                () -> !mVibratorHelpers.get(1).getEffectSegments().isEmpty()
                        && !mVibratorHelpers.get(2).getEffectSegments().isEmpty(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        mVibrationConductor.notifySyncedVibrationComplete();
        waitForCompletion();

        long expectedCap = IVibratorManager.CAP_SYNC | IVibratorManager.CAP_PREPARE_COMPOSE;
        verify(mManagerHooks).prepareSyncedVibration(eq(expectedCap), eq(vibratorIds));
        verify(mManagerHooks).triggerSyncedVibration(eq(vibration.id));
        verify(mManagerHooks, never()).cancelSyncedVibration();
        verifyCallbacksTriggered(vibration, Status.FINISHED);

        VibrationEffectSegment expected = expectedPrimitive(PRIMITIVE_CLICK, 1, 100);
        assertThat(mVibratorHelpers.get(1).getEffectSegments())
                .containsExactly(expected).inOrder();
        assertThat(mVibratorHelpers.get(2).getEffectSegments())
                .containsExactly(expected).inOrder();
    }

    @Test
    public void vibrate_multipleSynced_callsPrepareAndTriggerCallbacks() {
        int[] vibratorIds = new int[]{1, 2, 3, 4};
        mockVibrators(vibratorIds);
        mVibratorHelpers.get(1).setSupportedEffects(EFFECT_CLICK);
        mVibratorHelpers.get(4).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(4).setSupportedPrimitives(PRIMITIVE_CLICK);
        when(mManagerHooks.prepareSyncedVibration(anyLong(), any())).thenReturn(true);

        VibrationEffect composed = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK)
                .compose();
        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.get(EFFECT_CLICK))
                .addVibrator(2, VibrationEffect.createOneShot(10, 100))
                .addVibrator(3, VibrationEffect.createWaveform(new long[]{10}, new int[]{100}, -1))
                .addVibrator(4, composed)
                .combine();
        // We create the HalVibration here to obtain the vibration id and use it to mock the
        // required response when calling triggerSyncedVibration.
        HalVibration vibration = createVibration(effect);
        when(mManagerHooks.triggerSyncedVibration(eq(vibration.id))).thenReturn(true);
        startThreadAndDispatcher(vibration);
        waitForCompletion();

        long expectedCap = IVibratorManager.CAP_SYNC
                | IVibratorManager.CAP_PREPARE_ON
                | IVibratorManager.CAP_PREPARE_PERFORM
                | IVibratorManager.CAP_PREPARE_COMPOSE
                | IVibratorManager.CAP_MIXED_TRIGGER_ON
                | IVibratorManager.CAP_MIXED_TRIGGER_PERFORM
                | IVibratorManager.CAP_MIXED_TRIGGER_COMPOSE;
        verify(mManagerHooks).prepareSyncedVibration(eq(expectedCap), eq(vibratorIds));
        verify(mManagerHooks).triggerSyncedVibration(eq(vibration.id));
        verify(mManagerHooks, never()).cancelSyncedVibration();
        verifyCallbacksTriggered(vibration, Status.FINISHED);
    }

    @Test
    public void vibrate_multipleSyncedPrepareFailed_skipTriggerStepAndVibrates() {
        int[] vibratorIds = new int[]{1, 2};
        mockVibrators(vibratorIds);
        mVibratorHelpers.get(1).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        mVibratorHelpers.get(2).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        when(mManagerHooks.prepareSyncedVibration(anyLong(), any())).thenReturn(false);

        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.createOneShot(10, 100))
                .addVibrator(2, VibrationEffect.createWaveform(new long[]{5}, new int[]{200}, -1))
                .combine();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        long expectedCap = IVibratorManager.CAP_SYNC | IVibratorManager.CAP_PREPARE_ON;
        verify(mManagerHooks).prepareSyncedVibration(eq(expectedCap), eq(vibratorIds));
        verify(mManagerHooks, never()).triggerSyncedVibration(eq(vibration.id));
        verify(mManagerHooks, never()).cancelSyncedVibration();

        assertThat(mVibratorHelpers.get(1).getEffectSegments())
                .containsExactly(expectedOneShot(10)).inOrder();
        assertThat(mVibratorHelpers.get(1).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(100)).inOrder();
        assertThat(mVibratorHelpers.get(2).getEffectSegments())
                .containsExactly(expectedOneShot(5)).inOrder();
        assertThat(mVibratorHelpers.get(2).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(200)).inOrder();
    }

    @Test
    public void vibrate_multipleSyncedTriggerFailed_cancelPreparedVibrationAndSkipSetAmplitude() {
        int[] vibratorIds = new int[]{1, 2};
        mockVibrators(vibratorIds);
        mVibratorHelpers.get(2).setSupportedEffects(EFFECT_CLICK);
        when(mManagerHooks.prepareSyncedVibration(anyLong(), any())).thenReturn(true);

        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.createOneShot(10, 100))
                .addVibrator(2, VibrationEffect.get(EFFECT_CLICK))
                .combine();
        // We create the HalVibration here to obtain the vibration id and use it to mock the
        // required response when calling triggerSyncedVibration.
        HalVibration vibration = createVibration(effect);
        when(mManagerHooks.triggerSyncedVibration(eq(vibration.id))).thenReturn(false);
        startThreadAndDispatcher(vibration);
        waitForCompletion();

        long expectedCap = IVibratorManager.CAP_SYNC
                | IVibratorManager.CAP_PREPARE_ON
                | IVibratorManager.CAP_PREPARE_PERFORM
                | IVibratorManager.CAP_MIXED_TRIGGER_ON
                | IVibratorManager.CAP_MIXED_TRIGGER_PERFORM;
        verify(mManagerHooks).prepareSyncedVibration(eq(expectedCap), eq(vibratorIds));
        verify(mManagerHooks).triggerSyncedVibration(eq(vibration.id));
        verify(mManagerHooks).cancelSyncedVibration();
        assertThat(mVibratorHelpers.get(1).getAmplitudes()).isEmpty();
    }

    @Test
    public void vibrate_multipleSyncedOneVibratorFails_returnsFailureAndStopsVibration() {
        int[] vibratorIds = new int[]{1, 2};
        mockVibrators(vibratorIds);
        mVibratorHelpers.get(1).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(1).setSupportedPrimitives(PRIMITIVE_CLICK);
        mVibratorHelpers.get(2).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(2).setSupportedPrimitives(PRIMITIVE_CLICK);
        when(mManagerHooks.prepareSyncedVibration(anyLong(), eq(vibratorIds))).thenReturn(true);
        mVibratorHelpers.get(2).setPrimitivesToFail();

        VibrationEffect composed = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK, 1, 100)
                .compose();
        CombinedVibration effect = CombinedVibration.createParallel(composed);
        // We create the HalVibration here to obtain the vibration id and use it to mock the
        // required response when calling triggerSyncedVibration.
        HalVibration vibration = createVibration(effect);
        when(mManagerHooks.triggerSyncedVibration(eq(vibration.id))).thenReturn(true);
        startThreadAndDispatcher(vibration);
        waitForCompletion();

        long expectedCap = IVibratorManager.CAP_SYNC | IVibratorManager.CAP_PREPARE_COMPOSE;
        verify(mManagerHooks).prepareSyncedVibration(eq(expectedCap), eq(vibratorIds));
        verify(mManagerHooks, never()).triggerSyncedVibration(eq(vibration.id));
        verify(mManagerHooks).cancelSyncedVibration();
        verifyCallbacksTriggered(vibration, Status.IGNORED_ERROR_DISPATCHING);

        VibrationEffectSegment expected = expectedPrimitive(PRIMITIVE_CLICK, 1, 100);
        assertThat(mVibratorHelpers.get(1).getEffectSegments())
                .containsExactly(expected).inOrder();
        assertThat(mVibratorHelpers.get(2).getEffectSegments()).isEmpty();
    }

    @Test
    public void vibrate_multipleWaveforms_playsWaveformsInParallel() throws Exception {
        mockVibrators(1, 2, 3);
        mVibratorHelpers.get(1).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        mVibratorHelpers.get(2).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        mVibratorHelpers.get(3).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.createWaveform(
                        new long[]{5, 10, 10}, new int[]{1, 2, 3}, -1))
                .addVibrator(2, VibrationEffect.createWaveform(
                        new long[]{20, 60}, new int[]{4, 5}, -1))
                .addVibrator(3, VibrationEffect.createWaveform(
                        new long[]{60}, new int[]{6}, -1))
                .combine();
        HalVibration vibration = startThreadAndDispatcher(effect);

        // All vibrators are turned on in parallel.
        assertThat(waitUntil(
                () -> mVibrators.get(1).isVibrating()
                        && mVibrators.get(2).isVibrating()
                        && mVibrators.get(3).isVibrating(),
                TEST_TIMEOUT_MILLIS)).isTrue();

        waitForCompletion();

        verify(mManagerHooks).noteVibratorOn(eq(UID), eq(80L));
        verify(mManagerHooks).noteVibratorOff(eq(UID));
        verify(mHalCallbacks).onVibrationStepComplete(eq(1), eq(vibration.id), anyLong());
        verify(mHalCallbacks).onVibrationStepComplete(eq(2), eq(vibration.id), anyLong());
        verify(mHalCallbacks).onVibrationStepComplete(eq(3), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);
        assertThat(mVibrators.get(1).isVibrating()).isFalse();
        assertThat(mVibrators.get(2).isVibrating()).isFalse();
        assertThat(mVibrators.get(3).isVibrating()).isFalse();

        assertThat(mVibratorHelpers.get(1).getEffectSegments())
                .containsExactly(expectedOneShot(25)).inOrder();
        assertThat(mVibratorHelpers.get(2).getEffectSegments())
                .containsExactly(expectedOneShot(80)).inOrder();
        assertThat(mVibratorHelpers.get(3).getEffectSegments())
                .containsExactly(expectedOneShot(60)).inOrder();
        assertThat(mVibratorHelpers.get(1).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(1, 2, 3)).inOrder();
        assertThat(mVibratorHelpers.get(2).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(4, 5)).inOrder();
        assertThat(mVibratorHelpers.get(3).getAmplitudes())
                .containsExactlyElementsIn(expectedAmplitudes(6)).inOrder();

    }

    @Test
    public void vibrate_withRampDown_vibrationFinishedAfterDurationAndBeforeRampDown()
            throws Exception {
        int expectedDuration = 100;
        int rampDownDuration = 200;

        mVibrationConfigBuilder.setRampDownDurationMs(rampDownDuration);
        createThreadAndSettings();
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        HalVibration vibration = createVibration(
                CombinedVibration.createParallel(
                        VibrationEffect.createOneShot(
                                expectedDuration, VibrationEffect.DEFAULT_AMPLITUDE)));

        long startTime = mClock.uptimeMillis();
        startThreadAndDispatcher(vibration);

        waitUntil(() -> vibration.getStatus() != Status.RUNNING, TEST_TIMEOUT_MILLIS);
        long vibrationEndTime = mClock.uptimeMillis();

        waitForCompletion(rampDownDuration + TEST_TIMEOUT_MILLIS);
        long completionTime = mClock.uptimeMillis();

        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        // Vibration ends before ramp down, thread completed after ramp down
        assertWithMessage("vibrationEndTime - startTime").that(vibrationEndTime - startTime)
                .isLessThan((long) expectedDuration + rampDownDuration);
        assertWithMessage("completionTime - startTime").that(completionTime - startTime)
                .isAtLeast((long) expectedDuration + rampDownDuration);
    }

    @Test
    public void vibrate_withVibratorCallbackDelayShorterThanTimeout_vibrationFinishedAfterDelay() {
        int expectedDuration = 10;
        long callbackDelay = VibrationStepConductor.CALLBACKS_EXTRA_TIMEOUT / 2;

        mVibratorHelpers.get(VIBRATOR_ID).setCompletionCallbackLatency(callbackDelay);
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_ON_CALLBACK,
                IVibrator.CAP_AMPLITUDE_CONTROL);

        HalVibration vibration = createVibration(
                CombinedVibration.createParallel(
                        VibrationEffect.createOneShot(
                                expectedDuration, VibrationEffect.DEFAULT_AMPLITUDE)));

        long startTime = mClock.uptimeMillis();
        startThreadAndDispatcher(vibration);

        waitForCompletion(TEST_TIMEOUT_MILLIS);
        long vibrationEndTime = mClock.uptimeMillis();

        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        assertThat(vibrationEndTime - startTime).isAtLeast(expectedDuration + callbackDelay);
    }

    @LargeTest
    @Test
    public void vibrate_withVibratorCallbackDelayLongerThanTimeout_vibrationFinishedAfterTimeout() {
        useManualClock();
        int expectedDuration = 10;
        long callbackTimeout = VibrationStepConductor.CALLBACKS_EXTRA_TIMEOUT;
        long callbackDelay = callbackTimeout * 5;

        mVibratorHelpers.get(VIBRATOR_ID).setCompletionCallbackLatency(callbackDelay);
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_ON_CALLBACK,
                IVibrator.CAP_AMPLITUDE_CONTROL);

        HalVibration vibration = createVibration(
                CombinedVibration.createParallel(
                        VibrationEffect.createOneShot(
                                expectedDuration, VibrationEffect.DEFAULT_AMPLITUDE)));

        long startTime = mClock.uptimeMillis();
        startThreadAndDispatcher(vibration);

        // Vibration will be completed after VibrationStepConductor timeout.
        waitForCompletion(expectedDuration + callbackTimeout + TEST_TIMEOUT_MILLIS);
        long vibrationEndTime = mClock.uptimeMillis();

        verify(mHalCallbacks, never())
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        // Vibration ends and thread completes after timeout, before the HAL callback
        assertThat(vibrationEndTime - startTime).isAtLeast(expectedDuration + callbackTimeout);
        assertThat(vibrationEndTime - startTime).isLessThan(expectedDuration + callbackDelay);
    }

    @LargeTest
    @Test
    public void vibrate_withWaveform_totalVibrationTimeRespected() {
        useManualClock();
        int totalDuration = 10_000; // 10s
        int stepDuration = 25; // 25ms

        // 25% of the first waveform step will be spent on the native on() call.
        // 25% of each waveform step will be spent on the native setAmplitude() call..
        mVibratorHelpers.get(VIBRATOR_ID).setOnLatency(stepDuration / 4);
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_ON_CALLBACK,
                IVibrator.CAP_AMPLITUDE_CONTROL);

        int stepCount = totalDuration / stepDuration;
        long[] timings = new long[stepCount];
        int[] amplitudes = new int[stepCount];
        Arrays.fill(timings, stepDuration);
        Arrays.fill(amplitudes, VibrationEffect.DEFAULT_AMPLITUDE);
        VibrationEffect effect = VibrationEffect.createWaveform(timings, amplitudes, -1);

        long startTime = mClock.uptimeMillis();
        startThreadAndDispatcher(effect);

        waitForCompletion(totalDuration + TEST_TIMEOUT_MILLIS);
        long delay = Math.abs(mClock.uptimeMillis() - startTime - totalDuration);

        // Allow some delay for thread scheduling and callback triggering.
        int maxDelay = (int) (0.05 * totalDuration); // < 5% of total duration
        assertThat(delay).isLessThan(maxDelay);
    }

    @LargeTest
    @Test
    public void vibrate_cancelSlowVibrator_cancelIsNotBlockedByVibrationThread() throws Exception {
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setSupportedEffects(EFFECT_CLICK);

        long latency = 5_000; // 5s
        vibratorHelper.setOnLatency(latency);

        VibrationEffect effect = VibrationEffect.get(EFFECT_CLICK);
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> !vibratorHelper.getEffectSegments().isEmpty(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        // Run cancel in a separate thread so if VibrationThread.cancel blocks then this test should
        // fail at waitForCompletion(cancellingThread).
        Thread cancellingThread = new Thread(
                () -> mVibrationConductor.notifyCancelled(
                        new Vibration.EndInfo(Status.CANCELLED_BY_USER), /* immediate= */ false));
        cancellingThread.start();

        // Cancelling the vibration should be fast and return right away, even if the thread is
        // stuck at the slow call to the vibrator.
        cancellingThread.join(TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS);

        // After the vibrator call ends the vibration is cancelled and the vibrator is turned off.
        waitForCompletion(/* timeout= */ latency + TEST_TIMEOUT_MILLIS);
        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_USER);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
    }

    @Test
    public void vibrate_multipleVibratorsCancel_cancelsVibrationImmediately() throws Exception {
        mockVibrators(1, 2);
        mVibratorHelpers.get(1).setSupportedEffects(EFFECT_CLICK);
        mVibratorHelpers.get(2).setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(2).setSupportedPrimitives(PRIMITIVE_CLICK);

        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.get(EFFECT_CLICK))
                .addVibrator(2, VibrationEffect.startComposition()
                        .addPrimitive(PRIMITIVE_CLICK, 1f, 100)
                        .addPrimitive(PRIMITIVE_CLICK, 1f, 100)
                        .addPrimitive(PRIMITIVE_CLICK, 1f, 100)
                        .compose())
                .combine();
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> mVibrators.get(2).isVibrating(), TEST_TIMEOUT_MILLIS))
                .isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        // Run cancel in a separate thread so if VibrationThread.cancel blocks then this test should
        // fail at waitForCompletion(vibrationThread) if the vibration not cancelled immediately.
        Thread cancellingThread = new Thread(
                () -> mVibrationConductor.notifyCancelled(
                        new Vibration.EndInfo(Status.CANCELLED_BY_SCREEN_OFF),
                        /* immediate= */ false));
        cancellingThread.start();

        waitForCompletion(TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS);
        cancellingThread.join();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_SCREEN_OFF);
        assertThat(mVibrators.get(1).isVibrating()).isFalse();
        assertThat(mVibrators.get(2).isVibrating()).isFalse();
    }

    @Test
    public void vibrate_multipleVendorEffectCancel_cancelsVibrationImmediately() throws Exception {
        mockVibrators(1, 2);
        mVibratorHelpers.get(1).setCapabilities(IVibrator.CAP_PERFORM_VENDOR_EFFECTS);
        mVibratorHelpers.get(1).setVendorEffectDuration(10 * TEST_TIMEOUT_MILLIS);
        mVibratorHelpers.get(2).setCapabilities(IVibrator.CAP_PERFORM_VENDOR_EFFECTS);
        mVibratorHelpers.get(2).setVendorEffectDuration(10 * TEST_TIMEOUT_MILLIS);

        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.createVendorEffect(createTestVendorData()))
                .addVibrator(2, VibrationEffect.createVendorEffect(createTestVendorData()))
                .combine();
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> mVibrators.get(2).isVibrating(), TEST_TIMEOUT_MILLIS))
                .isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        // Run cancel in a separate thread so if VibrationThread.cancel blocks then this test should
        // fail at waitForCompletion(vibrationThread) if the vibration not cancelled immediately.
        Thread cancellingThread = new Thread(
                () -> mVibrationConductor.notifyCancelled(
                        new Vibration.EndInfo(Status.CANCELLED_BY_SCREEN_OFF),
                        /* immediate= */ false));
        cancellingThread.start();

        waitForCompletion(TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS);
        cancellingThread.join();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_SCREEN_OFF);
        assertThat(mVibrators.get(1).isVibrating()).isFalse();
        assertThat(mVibrators.get(2).isVibrating()).isFalse();
    }

    @Test
    public void vibrate_multipleWaveformCancel_cancelsVibrationImmediately() throws Exception {
        mockVibrators(1, 2);
        mVibratorHelpers.get(1).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        mVibratorHelpers.get(2).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        CombinedVibration effect = CombinedVibration.startParallel()
                .addVibrator(1, VibrationEffect.createWaveform(
                        new long[]{100, 100}, new int[]{1, 2}, 0))
                .addVibrator(2, VibrationEffect.createOneShot(100, 100))
                .combine();
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> mVibrators.get(1).isVibrating()
                        && mVibrators.get(2).isVibrating(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        // Run cancel in a separate thread so if VibrationThread.cancel blocks then this test should
        // fail at waitForCompletion(vibrationThread) if the vibration not cancelled immediately.
        Thread cancellingThread = new Thread(
                () -> mVibrationConductor.notifyCancelled(
                        new Vibration.EndInfo(Status.CANCELLED_BY_SCREEN_OFF),
                        /* immediate= */ false));
        cancellingThread.start();

        waitForCompletion(TEST_IMMEDIATE_CANCEL_TIMEOUT_MILLIS);
        cancellingThread.join();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_SCREEN_OFF);
        assertThat(mVibrators.get(1).isVibrating()).isFalse();
        assertThat(mVibrators.get(2).isVibrating()).isFalse();
    }

    @Test
    public void vibrate_binderDied_cancelsVibration() throws Exception {
        VibrationEffect effect = VibrationEffect.createWaveform(new long[]{5}, new int[]{100}, 0);
        HalVibration vibration = startThreadAndDispatcher(effect);

        assertThat(waitUntil(() -> mVibrators.get(VIBRATOR_ID).isVibrating(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BINDER_DIED), /* immediate= */ false);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BINDER_DIED);
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments()).isNotEmpty();
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();
    }

    @Test
    public void vibrate_waveformWithRampDown_addsRampDownAfterVibrationCompleted() {
        mVibrationConfigBuilder.setRampDownDurationMs(15);
        createThreadAndSettings();
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createWaveform(
                new long[]{5, 5, 5}, new int[]{60, 120, 240}, -1);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);

        // Duration extended for 5 + 5 + 5 + 15.
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(30)).inOrder();
        List<Float> amplitudes = mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes();
        assertThat(amplitudes.size()).isGreaterThan(3);
        assertThat(amplitudes.subList(0, 3))
                .containsExactlyElementsIn(expectedAmplitudes(60, 120, 240))
                .inOrder();
        for (int i = 3; i < amplitudes.size(); i++) {
            assertWithMessage("For amplitude index %s", i)
                    .that(amplitudes.get(i)).isLessThan(amplitudes.get(i - 1));
        }
    }

    @Test
    public void vibrate_waveformWithRampDown_triggersCallbackWhenOriginalVibrationEnds()
            throws Exception {
        mVibrationConfigBuilder.setRampDownDurationMs(10_000);
        createThreadAndSettings();
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createOneShot(10, 200);
        HalVibration vibration = startThreadAndDispatcher(effect);

        // Vibration completed but vibrator not yet released.
        waitUntil(() -> vibration.getStatus() != Status.RUNNING, TEST_TIMEOUT_MILLIS);
        verify(mManagerHooks, never()).onVibrationThreadReleased(anyLong());

        // Thread still running ramp down.
        assertThat(mThread.isRunningVibrationId(vibration.id)).isTrue();

        // Duration extended for 10 + 10000.
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(10_010)).inOrder();

        // Will stop the ramp down right away.
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_SETTINGS_UPDATE), /* immediate= */ true);
        waitForCompletion();

        // Does not cancel already finished vibration, but releases vibrator.
        assertThat(vibration.getStatus()).isNotEqualTo(Status.CANCELLED_BY_SETTINGS_UPDATE);
        verify(mManagerHooks).onVibrationThreadReleased(vibration.id);
    }

    @Test
    public void vibrate_waveformCancelledWithRampDown_addsRampDownAfterVibrationCancelled()
            throws Exception {
        mVibrationConfigBuilder.setRampDownDurationMs(15);
        createThreadAndSettings();
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);

        VibrationEffect effect = VibrationEffect.createOneShot(10_000, 240);
        HalVibration vibration = startThreadAndDispatcher(effect);
        assertThat(waitUntil(() -> mVibrators.get(VIBRATOR_ID).isVibrating(),
                TEST_TIMEOUT_MILLIS)).isTrue();
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_USER), /* immediate= */ false);
        waitForCompletion();

        verifyCallbacksTriggered(vibration, Status.CANCELLED_BY_USER);

        // Duration extended for 10000 + 15.
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedOneShot(10_015)).inOrder();
        List<Float> amplitudes = mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes();
        assertThat(amplitudes.size()).isGreaterThan(1);
        for (int i = 1; i < amplitudes.size(); i++) {
            assertWithMessage("For amplitude index %s", i)
                    .that(amplitudes.get(i)).isLessThan(amplitudes.get(i - 1));
        }
    }

    @Test
    public void vibrate_prebakedWithRampDown_doesNotAddRampDown() {
        mVibrationConfigBuilder.setRampDownDurationMs(15);
        createThreadAndSettings();
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL);
        mVibratorHelpers.get(VIBRATOR_ID).setSupportedEffects(EFFECT_CLICK);

        VibrationEffect effect = VibrationEffect.get(EFFECT_CLICK);
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedPrebaked(EFFECT_CLICK)).inOrder();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes()).isEmpty();
    }

    @Test
    public void vibrate_vendorEffectWithRampDown_doesNotAddRampDown() {
        mVibrationConfigBuilder.setRampDownDurationMs(15);
        createThreadAndSettings();
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_PERFORM_VENDOR_EFFECTS);

        VibrationEffect effect = VibrationEffect.createVendorEffect(createTestVendorData());
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getVendorEffects())
                .containsExactly(effect).inOrder();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes()).isEmpty();
    }

    @Test
    public void vibrate_composedWithRampDown_doesNotAddRampDown() {
        mVibrationConfigBuilder.setRampDownDurationMs(15);
        createThreadAndSettings();
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL,
                IVibrator.CAP_COMPOSE_EFFECTS);
        mVibratorHelpers.get(VIBRATOR_ID).setSupportedPrimitives(PRIMITIVE_CLICK);

        VibrationEffect effect = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK)
                .compose();
        HalVibration vibration = startThreadAndDispatcher(effect);
        waitForCompletion();

        verify(mHalCallbacks).onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration.id), anyLong());
        verifyCallbacksTriggered(vibration, Status.FINISHED);

        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getEffectSegments())
                .containsExactly(expectedPrimitive(PRIMITIVE_CLICK, 1, 0)).inOrder();
        assertThat(mVibratorHelpers.get(VIBRATOR_ID).getAmplitudes()).isEmpty();
    }

    @Test
    public void vibrate_multipleVibrations_withCancel() throws Exception {
        mVibratorHelpers.get(VIBRATOR_ID).setSupportedEffects(EFFECT_CLICK, EFFECT_TICK);
        mVibratorHelpers.get(VIBRATOR_ID).setSupportedPrimitives(PRIMITIVE_CLICK);
        mVibratorHelpers.get(VIBRATOR_ID).setCapabilities(IVibrator.CAP_AMPLITUDE_CONTROL,
                IVibrator.CAP_COMPOSE_EFFECTS);

        // A simple effect, followed by a repeating effect that gets cancelled, followed by another
        // simple effect.
        VibrationEffect effect1 = VibrationEffect.get(EFFECT_CLICK);
        VibrationEffect effect2 =
                VibrationEffect.createRepeatingEffect(VibrationEffect.get(EFFECT_TICK));
        VibrationEffect effect3 = VibrationEffect.startComposition()
                .addPrimitive(PRIMITIVE_CLICK)
                .compose();
        VibrationEffect effect4 = VibrationEffect.createOneShot(8000, 100);
        VibrationEffect effect5 = VibrationEffect.get(EFFECT_CLICK);

        HalVibration vibration1 = startThreadAndDispatcher(effect1);
        waitForCompletion();

        HalVibration vibration2 = startThreadAndDispatcher(effect2);
        // Effect2 won't complete on its own. Cancel it after a couple of repeats.
        SystemClock.sleep(150);  // More than two TICKs.
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_USER), /* immediate= */ false);
        waitForCompletion();

        HalVibration vibration3 = startThreadAndDispatcher(effect3);
        waitForCompletion();

        // Effect4 is a long oneshot, but it gets cancelled as fast as possible.
        long start4 = mClock.uptimeMillis();
        HalVibration vibration4 = startThreadAndDispatcher(effect4);
        mVibrationConductor.notifyCancelled(
                new Vibration.EndInfo(Status.CANCELLED_BY_SCREEN_OFF), /* immediate= */ true);
        waitForCompletion();
        long duration4 = mClock.uptimeMillis() - start4;

        // Effect5 is to show that things keep going after the immediate cancel.
        startThreadAndDispatcher(effect5);
        waitForCompletion();

        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        assertThat(mVibrators.get(VIBRATOR_ID).isVibrating()).isFalse();

        int nextSegment = 0;
        List<VibrationEffectSegment> actualSegments = vibratorHelper.getEffectSegments();

        // Effect1
        verify(mHalCallbacks)
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration1.id), anyLong());
        verifyCallbacksTriggered(vibration1, Status.FINISHED);
        assertThat(actualSegments.get(nextSegment++)).isEqualTo(expectedPrebaked(EFFECT_CLICK));

        // Effect2: repeating, cancelled.
        verify(mHalCallbacks, atLeast(2))
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration2.id), anyLong());
        verifyCallbacksTriggered(vibration2, Status.CANCELLED_BY_USER);
        // The exact count of segments might vary, so just check that there's more than 2 and
        // all elements are tick segments.
        int tickSegmentCount = 0;
        while (nextSegment < actualSegments.size()
                && actualSegments.get(nextSegment).equals(expectedPrebaked(EFFECT_TICK))) {
            tickSegmentCount++;
            nextSegment++;
        }
        assertThat(tickSegmentCount).isAtLeast(2);

        // Effect3
        verify(mHalCallbacks)
                .onVibrationStepComplete(eq(VIBRATOR_ID), eq(vibration3.id), anyLong());
        verifyCallbacksTriggered(vibration3, Status.FINISHED);
        assertThat(actualSegments.get(nextSegment++))
                .isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1, 0));

        // Effect4: cancelled quickly.
        verifyCallbacksTriggered(vibration4, Status.CANCELLED_BY_SCREEN_OFF);
        assertThat(duration4).isLessThan(2000);
        // Cancellation might have happened before effect was requested.
        if (nextSegment < actualSegments.size()
                && actualSegments.get(nextSegment) instanceof StepSegment) {
            assertThat(actualSegments.get(nextSegment++)).isEqualTo(expectedOneShot(8000));
        }

        // Effect5: played normally after effect4, which may or may not have played.
        assertThat(actualSegments.get(nextSegment++)).isEqualTo(expectedPrebaked(EFFECT_CLICK));

        // No more segments.
        assertThat(nextSegment).isEqualTo(actualSegments.size());
    }

    private void mockVibrators(int... vibratorIds) {
        for (int vibratorId : vibratorIds) {
            mVibratorHelpers.put(vibratorId, new HalVibratorHelper(mTestLooper.getLooper()));
        }
    }

    private void setUserSetting(String settingName, int value) {
        Settings.System.putIntForUser(
                mContextSpy.getContentResolver(), settingName, value, UserHandle.USER_CURRENT);
        // FakeSettingsProvider doesn't support testing triggering ContentObserver yet.
        mVibrationSettings.mSettingObserver.onChange(false);
    }

    private void createThreadAndSettings() {
        mVibrationSettings = new VibrationSettings(mContextSpy,
                new Handler(mTestLooper.getLooper()), mVibrationConfigBuilder.build(),
                mFallbackEffects, new SparseArray<>());
        mVibrationScaler = new VibrationScaler(mVibrationConfigBuilder.build(), mVibrationSettings);
        PowerManager.WakeLock wakeLock = mContextSpy.getSystemService(
                PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "*vibrator*");
        mThread = new VibrationThread(wakeLock, mManagerHooks);
        mThread.start();
    }

    private HalVibration startThreadAndDispatcher(VibrationEffect effect) {
        return startThreadAndDispatcher(CombinedVibration.createParallel(effect));
    }

    private HalVibration startThreadAndDispatcher(CombinedVibration effect) {
        return startThreadAndDispatcher(createVibration(effect));
    }

    private HalVibration startThreadAndDispatcher(HalVibration vibration) {
        return startThreadAndDispatcher(vibration, /* isInSession= */ false,
                /* requestVibrationParamsFuture= */ null);
    }

    private HalVibration startThreadAndDispatcher(VibrationEffect effect,
            CompletableFuture<Void> requestVibrationParamsFuture, int usage) {
        VibrationAttributes attrs = new VibrationAttributes.Builder()
                .setUsage(usage)
                .build();
        HalVibration vib = new HalVibration(
                new CallerInfo(attrs, UID, DEVICE_ID, PACKAGE_NAME, "reason"),
                CombinedVibration.createParallel(effect));
        return startThreadAndDispatcher(vib, /* isInSession= */ false,
                requestVibrationParamsFuture);
    }

    private HalVibration startThreadAndDispatcher(HalVibration vibration, boolean isInSession,
            CompletableFuture<Void> requestVibrationParamsFuture) {
        mVibrators = createVibrators();
        DeviceAdapter deviceAdapter = new DeviceAdapter(mVibrationSettings, mVibrators);
        mVibrationConductor = new VibrationStepConductor(vibration, isInSession, mVibrationSettings,
                deviceAdapter, mVibrationScaler, mStatsLoggerMock, requestVibrationParamsFuture,
                mManagerHooks, mClock);
        assertThat(mThread.runVibrationOnVibrationThread(mVibrationConductor)).isTrue();
        return vibration;
    }

    private HalVibration createVibration(CombinedVibration effect) {
        return new HalVibration(new CallerInfo(ATTRS, UID, DEVICE_ID, PACKAGE_NAME, "reason"),
                effect, mClock);
    }

    private SparseArray<HalVibrator> createVibrators() {
        SparseArray<HalVibrator> array = new SparseArray<>();
        for (int i = 0; i < mVibratorHelpers.size(); i++) {
            int id = mVibratorHelpers.keyAt(i);
            HalVibrator vibrator = mVibratorHelpers.valueAt(i)
                    .newInitializedHalVibrator(id, mHalCallbacks);
            array.put(id, vibrator);
        }
        // Start a looper for the vibrators, if it's not already running.
        // TestLooper.AutoDispatchThread has a fixed 1s duration. Use a custom auto-dispatcher.
        if (mCustomTestLooperDispatcher == null) {
            mCustomTestLooperDispatcher = new TestLooperAutoDispatcher(mTestLooper);
            mCustomTestLooperDispatcher.start();
        }
        return array;
    }

    private static PersistableBundle createTestVendorData() {
        PersistableBundle vendorData = new PersistableBundle();
        vendorData.putInt("id", 1);
        vendorData.putDouble("scale", 0.5);
        vendorData.putBoolean("loop", false);
        vendorData.putLongArray("amplitudes", new long[] { 0, 255, 128 });
        vendorData.putString("label", "vibration");
        return vendorData;
    }

    private VibrationEffectSegment expectedOneShot(long millis) {
        return new StepSegment(VibrationEffect.DEFAULT_AMPLITUDE, (int) millis);
    }

    private List<VibrationEffectSegment> expectedOneShots(long... millis) {
        return Arrays.stream(millis)
                .mapToObj(this::expectedOneShot)
                .collect(Collectors.toList());
    }

    private VibrationEffectSegment expectedPrebaked(int effectId) {
        return new PrebakedSegment(effectId, false, VibrationEffect.EFFECT_STRENGTH_MEDIUM);
    }

    private VibrationEffectSegment expectedPreset(int presetId, float scale, int delay) {
        return new PrimitiveSegment(presetId, scale, delay);
    }

    private VibrationEffectSegment expectedPreset(int presetId, float scale) {
        return expectedPreset(presetId, scale, 0);
    }

    private VibrationEffectSegment expectedPrimitive(int primitiveId, float scale, int delay) {
        return new PrimitiveSegment(primitiveId, scale, delay);
    }

    private PwlePoint expectedPwle(float amplitude, float frequencyHz, int timeMillis) {
        return new PwlePoint(amplitude, frequencyHz, timeMillis);
    }

    private List<Float> expectedAmplitudes(int... amplitudes) {
        return Arrays.stream(amplitudes)
                .mapToObj(amplitude -> amplitude / 255f)
                .collect(Collectors.toList());
    }

    private void verifyCallbacksTriggered(HalVibration vibration, Status expectedStatus) {
        assertThat(vibration.getStatus()).isEqualTo(expectedStatus);
        verify(mManagerHooks, timeout(5000)).onVibrationThreadReleased(eq(vibration.id));
    }

    private void useManualClock() {
        mManualClock = new ManualVibrationClock(1000);
        mClock = mManualClock;
    }

    private boolean waitUntil(BooleanSupplier predicate, long timeout) {
        long timeoutTimestamp = mClock.uptimeMillis() + timeout;
        while (mClock.uptimeMillis() < timeoutTimestamp) {
            if (predicate.getAsBoolean()) {
                return true;
            }
            if (mClock instanceof ManualVibrationClock) {
                if (mVibrationConductor != null) {
                    synchronized (mVibrationConductor.getLock()) {
                        mVibrationConductor.getLock().notifyAll();
                    }
                }
                ((ManualVibrationClock) mClock).advanceTime(1);
            }
            mTestLooper.dispatchAll();
            SystemClock.sleep(1);
        }
        return predicate.getAsBoolean();
    }

    private boolean waitForCondition(BooleanSupplier predicate, long timeout) {
        long limit = SystemClock.uptimeMillis() + timeout;
        while (!predicate.getAsBoolean() && SystemClock.uptimeMillis() < limit) {
            if (mVibrationConductor != null) {
                synchronized (mVibrationConductor.getLock()) {
                    mVibrationConductor.getLock().notifyAll();
                }
            }
            mTestLooper.dispatchAll();
            SystemClock.sleep(1);
        }
        return predicate.getAsBoolean();
    }

    private void waitForCompletion() {
        waitForCompletion(TEST_TIMEOUT_MILLIS);
    }

    private void waitForCompletion(long timeout) {
        if (mClock instanceof ManualVibrationClock) {
            assertThat(waitUntil(() -> mThread.isIdle(), timeout)).isTrue();
        } else {
            assertWithMessage("Timed out waiting for VibrationThread to become idle")
                    .that(mThread.waitForThreadIdle(timeout)).isTrue();
        }
        mTestLooper.dispatchAll();  // Flush callbacks
    }

    private static final class TestLooperAutoDispatcher extends Thread {
        private final TestLooper mTestLooper;
        private boolean mCancelled;

        TestLooperAutoDispatcher(TestLooper testLooper) {
            mTestLooper = testLooper;
        }

        @Override
        public void run() {
            while (!mCancelled) {
                mTestLooper.dispatchAll();
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }

        public void cancel() {
            mCancelled = true;
        }
    }

    /**
     * A {@link VibrationClock} implementation that allows manual advancement of time for testing.
     *
     * <p>This is used to make tests deterministic by removing dependency on the system clock and
     * real-time thread scheduling. It allows tests to simulate long-running vibrations (like
     * repeating patterns) in milliseconds of real time, avoiding flakiness and ensuring that
     * assertions about the state of the vibration at specific time offsets are always precise.
     */
    private static final class ManualVibrationClock implements VibrationClock {
        private volatile long mUptimeMillis;

        ManualVibrationClock(long uptimeMillis) {
            mUptimeMillis = uptimeMillis;
        }

        @Override
        public long uptimeMillis() {
            return mUptimeMillis;
        }

        @Override
        public long currentTimeMillis() {
            return mUptimeMillis;
        }

        void advanceTime(long millis) {
            mUptimeMillis += millis;
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_withOverlappingSegments_playsBackToBack()
            throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Effect with three presets:
        // A (0ms, dur 20)
        // B (10ms, overlaps with A -> gap = 10 - 0 - 20 = -10ms)
        // C (200ms)
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(10,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .addPreset(200,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.2f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        vibration.stats.reportStarted();

        startThreadAndDispatcher(vibration);

        // A and B are compressed (gap < 0) and should play immediately.
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000))
                .isTrue();

        // C is scheduled at 200ms. It is NOT compressed (gap 170ms > 150ms).
        // It should not play before 200ms. We advance the clock to T+195 (1195) and verify.
        mManualClock.advanceTime(195);
        SystemClock.sleep(50);
        mTestLooper.dispatchAll();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(2);

        // Now advance to T+200 (1200) and verify it plays.
        mManualClock.advanceTime(5);
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 3, 1000))
                .isTrue();

        waitForCompletion(5000);

        verifyCallbacksTriggered(vibration, Status.FINISHED);

        // A and B should play back-to-back (delay 0).
        // C will be played as a separate step, so it will have delay 0 when sent to HAL.
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        assertThat(segments.get(1)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.5f, 0));
        assertThat(segments.get(2)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.2f, 0));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_withNegativeStartTimes_skipsInvalidSegments()
            throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Effect with three presets:
        // A (0ms)
        // B (-10ms, invalid, should break compression and be skipped)
        // C (100ms)
        // Since B is negative, it breaks the compression of A.
        // A is played immediately.
        // B is skipped in the next step.
        // C is played as a separate step at 100ms.
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(-10,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .addPreset(100,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.2f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        vibration.stats.reportStarted();

        startThreadAndDispatcher(vibration);

        // A should be sent immediately.
        // C should NOT be sent yet because compression was broken.
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 1, 1000))
                .isTrue();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(1);

        // C is scheduled at 100ms. It should not play before 100ms.
        // We advance the clock to T+95 (1095) and verify it hasn't played.
        mManualClock.advanceTime(95);
        SystemClock.sleep(50);
        mTestLooper.dispatchAll();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(1);

        // Now advance to T+100 (1100) and verify it plays.
        mManualClock.advanceTime(5);
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000))
                .isTrue();

        waitForCompletion(5000);

        verifyCallbacksTriggered(vibration, Status.FINISHED);

        // Only A and C should be played. B is skipped.
        // Both are played as separate steps, so both have delay 0 when sent to HAL.
        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        assertThat(segments.get(1)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.2f, 0));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_respectsHardwareCompositionSizeLimit()
            throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);
        vibratorHelper.setCompositionSizeMax(2);

        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(10,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .addPreset(20,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.2f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        vibration.stats.reportStarted();

        startThreadAndDispatcher(vibration);

        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000))
                .isTrue();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(2);

        SystemClock.sleep(50);
        mTestLooper.dispatchAll();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(2);

        mManualClock.advanceTime(20);
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 3, 1000))
                .isTrue();

        waitForCompletion(5000);
        verifyCallbacksTriggered(vibration, Status.FINISHED);

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(3);
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        assertThat(segments.get(1)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.5f, 0));
        assertThat(segments.get(2)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.2f, 0));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_respectsHardwareCompositionDelayLimit_smaller()
            throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);
        vibratorHelper.setCompositionDelayMax(100);

        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(140,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        vibration.stats.reportStarted();

        startThreadAndDispatcher(vibration);

        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 1, 1000))
                .isTrue();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(1);

        mManualClock.advanceTime(135);
        SystemClock.sleep(50);
        mTestLooper.dispatchAll();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(1);

        mManualClock.advanceTime(5);
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000))
                .isTrue();

        waitForCompletion(5000);
        verifyCallbacksTriggered(vibration, Status.FINISHED);
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_respectsHardwareCompositionDelayLimit_larger()
            throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);
        vibratorHelper.setCompositionDelayMax(300);

        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(220,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        vibration.stats.reportStarted();

        startThreadAndDispatcher(vibration);

        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000))
                .isTrue();

        waitForCompletion(5000);
        verifyCallbacksTriggered(vibration, Status.FINISHED);

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(2);
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        assertThat(segments.get(1)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.5f, 200));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_latenessShrinksDelay_allowsCompression()
            throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Effect: A (40ms), B (220ms).
        // Normal gap = 220 - 40 - 20 = 160ms (> 150ms limit), so normally not compressed.
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(40,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(220,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        vibration.stats.reportStarted();

        // Simulate 20ms lateness for A.
        // A is intended at 1040. We advance clock to 1060 before starting.
        mManualClock.advanceTime(60); // 1000 -> 1060

        startThreadAndDispatcher(vibration);

        // Because of the 20ms lateness, the actual delay to B becomes 140ms (1220 - 1080),
        // which is <= 150ms limit. So B should be compressed and played immediately with A!
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 2, 1000))
                .isTrue();

        waitForCompletion(5000);
        verifyCallbacksTriggered(vibration, Status.FINISHED);

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(2);
        // A plays immediately (delay 0)
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
        // B is compressed with 140ms delay (compensating for A's 20ms lateness)
        assertThat(segments.get(1)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 0.5f, 140));
    }

    @Test
    @EnableFlags(Flags.FLAG_COMPOSITION_API)
    public void vibrate_anchoredEffect_delayOverflow_breaksCompression()
            throws Exception {
        useManualClock();
        HalVibratorHelper vibratorHelper = mVibratorHelpers.get(VIBRATOR_ID);
        vibratorHelper.setCapabilities(IVibrator.CAP_COMPOSE_EFFECTS);
        vibratorHelper.setSupportedPrimitives(PRIMITIVE_CLICK);

        // Effect: A (0ms), B (3,000,000,000ms = ~34 days).
        // The extremely large delay to B would overflow a 32-bit int to a negative number,
        // which would bypass the safety check under the old logic.
        // Under the new safe logic, it is correctly detected as exceeding the limit,
        // breaking the compression so B is not played immediately.
        VibrationEffect effect = new VibrationEffect.Builder()
                .addPreset(0,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 1f))
                .addPreset(3000000000L,
                        VibrationEffect.Preset.create(VibrationEffect.Preset.PRESET_CLICK, 0.5f))
                .build();

        HalVibration vibration = createVibration(CombinedVibration.createParallel(effect));
        vibration.stats.reportStarted();

        startThreadAndDispatcher(vibration);

        // Only A should play immediately. B should NOT be compressed.
        assertThat(waitForCondition(() -> vibratorHelper.getEffectSegments().size() >= 1, 1000))
                .isTrue();

        // Wait a bit to ensure B is not played (since it's scheduled 34 days in the future).
        SystemClock.sleep(50);
        mTestLooper.dispatchAll();
        assertThat(vibratorHelper.getEffectSegments()).hasSize(1);

        List<VibrationEffectSegment> segments = vibratorHelper.getEffectSegments();
        assertThat(segments).hasSize(1);
        assertThat(segments.get(0)).isEqualTo(expectedPrimitive(PRIMITIVE_CLICK, 1f, 0));
    }
}
