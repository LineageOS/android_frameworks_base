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

package android.hardware.display;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.app.ActivityOptions;
import android.companion.virtualdevice.flags.Flags;
import android.graphics.SurfaceTexture;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.companion.virtualdevice.flags.Flags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.util.DisplayMetrics;
import android.view.Surface;
import android.view.View;
import android.view.WindowId;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Set;

/**
 * Tests for non-public APIs in {@link VirtualDisplayConfig}.
 * See also related CTS tests.
 *
 * Run with:
 * atest FrameworksCoreTests:VirtualDisplayConfigTest
 */
@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class VirtualDisplayConfigTest {

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private static final String NAME = "VirtualDisplayConfigTest";
    private static final int WIDTH = 720;
    private static final int HEIGHT = 480;
    private static final int DENSITY = DisplayMetrics.DENSITY_MEDIUM;
    private static final float REQUESTED_REFRESH_RATE = 30.0f;
    private static final int FLAGS = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
            | DisplayManager.VIRTUAL_DISPLAY_FLAG_SECURE;

    // Values for hidden APIs.
    private static final String UNIQUE_ID = "uniqueId";
    private static final int DISPLAY_ID_TO_MIRROR = 10;

    private final Surface mSurface = new Surface(new SurfaceTexture(/*texName=*/1));

    @Test
    public void testParcelAndUnparcel_matches() {
        final VirtualDisplayConfig originalConfig = buildGenericVirtualDisplay(NAME);

        validateConstantFields(originalConfig);
        assertThat(originalConfig.getName()).isEqualTo(NAME);
        assertThat(originalConfig.getUniqueId()).isEqualTo(UNIQUE_ID);


        final Parcel parcel = Parcel.obtain();
        originalConfig.writeToParcel(parcel, /* flags= */ 0);
        parcel.setDataPosition(0);
        final VirtualDisplayConfig recreatedConfig =
                VirtualDisplayConfig.CREATOR.createFromParcel(parcel);

        validateConstantFields(recreatedConfig);
        assertThat(recreatedConfig.getName()).isEqualTo(NAME);
        assertThat(recreatedConfig.getUniqueId()).isEqualTo(UNIQUE_ID);
    }

    @Test
    public void testEquals_matches() {
        assertThat(buildGenericVirtualDisplay(NAME)).isEqualTo(buildGenericVirtualDisplay(NAME));
    }

    @Test
    public void testEquals_different() {
        assertThat(buildGenericVirtualDisplay(NAME + "2")).isNotEqualTo(
                buildGenericVirtualDisplay(NAME));
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testBuilder_setMirroringDisplayConfig_withTask_succeeds() {
        ActivityOptions.LaunchCookie launchCookie = new ActivityOptions.LaunchCookie();
        VirtualDisplayConfig.MirroringDisplayConfig mirroringConfig =
                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setTaskToMirror(launchCookie)
                        .setSensitiveContentProtectionEnabled(true)
                        .build();

        VirtualDisplayConfig config = new VirtualDisplayConfig.Builder(NAME, WIDTH, HEIGHT, DENSITY)
                .setFlags(FLAGS)
                .setMirroringDisplayConfig(mirroringConfig)
                .build();

        assertThat(config.getMirroringDisplayConfig()).isNotNull();
        assertThat(config.getMirroringDisplayConfig().getTaskToMirror()).isEqualTo(launchCookie);
        assertThat(config.getMirroringDisplayConfig().isSensitiveContentProtectionEnabled())
                .isTrue();
        assertThat(config.isWindowManagerMirroringEnabled()).isTrue();
    }

    private VirtualDisplayConfig buildGenericVirtualDisplay(String name) {
        return new VirtualDisplayConfig.Builder(name, WIDTH, HEIGHT, DENSITY)
                .setFlags(FLAGS)
                .setSurface(mSurface)
                .setDisplayCategories(Set.of("C1", "C2"))
                .addDisplayCategory("C3")
                .setRequestedRefreshRate(REQUESTED_REFRESH_RATE)
                .setUniqueId(UNIQUE_ID)
                .build();
    }

    private void validateConstantFields(VirtualDisplayConfig config) {
        assertThat(config.getWidth()).isEqualTo(WIDTH);
        assertThat(config.getHeight()).isEqualTo(HEIGHT);
        assertThat(config.getDensityDpi()).isEqualTo(DENSITY);
        assertThat(config.getFlags()).isEqualTo(FLAGS);
        assertThat(config.getSurface()).isNotNull();
        assertThat(config.getDisplayCategories()).containsExactly("C1", "C2", "C3");
        assertThat(config.getRequestedRefreshRate()).isEqualTo(REQUESTED_REFRESH_RATE);
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testParcelAndUnparcel_withMirroringDisplayConfig() {
        IBinder binder = new Binder();
        WindowId windowId = new WindowId(binder);
        VirtualDisplayConfig.MirroringDisplayConfig mirroringConfig =
                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setDisplayIdToMirror(DISPLAY_ID_TO_MIRROR)
                        .setWindowManagerMirroringEnabled(true)
                        .setSensitiveContentProtectionEnabled(true)
                        .setCaptureLayersBelow(windowId)
                        .build();
        VirtualDisplayConfig originalConfig =
                new VirtualDisplayConfig.Builder(NAME, WIDTH, HEIGHT, DENSITY)
                .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                        | DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                .setMirroringDisplayConfig(mirroringConfig)
                .build();

        Parcel parcel = Parcel.obtain();
        originalConfig.writeToParcel(parcel, /* flags= */ 0);
        parcel.setDataPosition(0);
        VirtualDisplayConfig recreatedConfig =
                VirtualDisplayConfig.CREATOR.createFromParcel(parcel);

        assertThat(recreatedConfig.getMirroringDisplayConfig()).isNotNull();
        assertThat(recreatedConfig.getMirroringDisplayConfig().getDisplayIdToMirror())
                .isEqualTo(DISPLAY_ID_TO_MIRROR);
        assertThat(
                recreatedConfig.getMirroringDisplayConfig()
                        .isSensitiveContentProtectionEnabled()).isTrue();
        assertThat(recreatedConfig.isWindowManagerMirroringEnabled()).isTrue();
        assertThat(recreatedConfig.getMirroringDisplayConfig().getCaptureLayersBelow())
                .isEqualTo(windowId);
    }

    @Test
    @EnableFlags(Flags.FLAG_SUPPORT_SINGLE_APP_MIRRORING)
    public void testEquals_withMirroringDisplayConfig() {
        IBinder binder = new Binder();
        WindowId windowId = new WindowId(binder);
        VirtualDisplayConfig.MirroringDisplayConfig mirroringConfig1 =
                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setDisplayIdToMirror(DISPLAY_ID_TO_MIRROR)
                        .setSensitiveContentProtectionEnabled(true)
                        .setCaptureLayersBelow(windowId)
                        .build();
        VirtualDisplayConfig config1 =
                new VirtualDisplayConfig.Builder(NAME, WIDTH, HEIGHT, DENSITY)
                .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                        | DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                .setMirroringDisplayConfig(mirroringConfig1)
                .build();

        VirtualDisplayConfig.MirroringDisplayConfig mirroringConfig2 =
                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setDisplayIdToMirror(DISPLAY_ID_TO_MIRROR)
                        .setSensitiveContentProtectionEnabled(true)
                        .setCaptureLayersBelow(windowId)
                        .build();
        VirtualDisplayConfig config2 =
                new VirtualDisplayConfig.Builder(NAME, WIDTH, HEIGHT, DENSITY)
                .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                        | DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                .setMirroringDisplayConfig(mirroringConfig2)
                .build();

        VirtualDisplayConfig.MirroringDisplayConfig mirroringConfig3 =
                new VirtualDisplayConfig.MirroringDisplayConfig.Builder()
                        .setDisplayIdToMirror(DISPLAY_ID_TO_MIRROR)
                        .setSensitiveContentProtectionEnabled(false)
                        .build();
        VirtualDisplayConfig config3 =
                new VirtualDisplayConfig.Builder(NAME, WIDTH, HEIGHT, DENSITY)
                .setFlags(DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                        | DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
                .setMirroringDisplayConfig(mirroringConfig3)
                .build();

        assertThat(config1).isEqualTo(config2);
        assertThat(config1).isNotEqualTo(config3);
    }
}
