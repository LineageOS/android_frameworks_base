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

package com.android.server.theming;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.pm.UserInfo;
import android.content.theming.ThemeInfo;
import android.content.theming.ThemeSettings;
import android.content.theming.ThemeStyle;
import android.graphics.Color;
import android.os.UserHandle;
import android.os.UserManager;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class ThemeShellCommandTests {

    @Mock
    private ThemeManagerInternal mService;
    @Mock
    private Context mContext;
    @Mock
    private UserManager mUserManager;

    private ThemeShellCommand mUnderTest;
    private ByteArrayOutputStream mOutputStream;
    private PrintWriter mOut;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        when(mContext.getSystemServiceName(UserManager.class)).thenReturn(Context.USER_SERVICE);
        when(mContext.getSystemService(Context.USER_SERVICE)).thenReturn(mUserManager);
        when(mService.getCurrentUserId()).thenReturn(UserHandle.USER_SYSTEM);

        mOutputStream = new ByteArrayOutputStream();
        mOut = new PrintWriter(mOutputStream);

        mUnderTest = new ThemeShellCommand(mContext, mService) {
            @Override
            public PrintWriter getOutPrintWriter() {
                return mOut;
            }

            @Override
            public PrintWriter getErrPrintWriter() {
                return mOut;
            }
        };
    }

    @Test
    public void testGetInfo_allUsers() {
        UserInfo user1 = new UserInfo(0, "Owner", 0);
        UserInfo user2 = new UserInfo(10, "Secondary", 0);
        when(mUserManager.getUsers()).thenReturn(List.of(user1, user2));

        ThemeInfo info = new ThemeInfo(List.of(Color.valueOf(Color.BLUE)), ThemeStyle.VIBRANT, 0.5f,
                "v1", "platform");
        when(mService.getUserThemeInfo(anyInt())).thenReturn(info);

        runCommand("get-info");

        String output = mOutputStream.toString();
        assertThat(output).contains("Theme Info for all users:");
        assertThat(output).contains("User 0 (Owner):");
        assertThat(output).contains("User 10 (Secondary):");
        assertThat(output).contains("Style:");
        assertThat(output).contains("VIBRANT");
        assertThat(output).contains("Contrast:");
        assertThat(output).contains("0.5");
        assertThat(output).contains("#0000FF");
        assertThat(output).doesNotContain("\u001b[");
        assertThat(output).contains("Platform:");
        assertThat(output).contains("platform");
        assertThat(output).contains("Spec:");
        assertThat(output).contains("v1");
    }

    @Test
    public void testGetInfo_withColor() {
        ThemeInfo info = new ThemeInfo(List.of(Color.valueOf(Color.BLUE)), ThemeStyle.VIBRANT, 0.5f,
                "v1", "platform");
        when(mService.getUserThemeInfo(eq(10))).thenReturn(info);

        runCommand("get-info --user 10 --color");

        String output = mOutputStream.toString();
        assertThat(output).contains("Theme Info for User 10:");
        // Check for ANSI escape codes (\u001b[48;2;0;0;255m for BLUE background)
        assertThat(output).contains("\u001b[48;2;0;0;255m");
        assertThat(output).contains("#0000FF");
    }

    @Test
    public void testGetInfo_specificUser() {
        ThemeInfo info = new ThemeInfo(List.of(Color.valueOf(Color.BLUE)), ThemeStyle.VIBRANT, 0.5f,
                "v1", "platform");
        when(mService.getUserThemeInfo(eq(10))).thenReturn(info);

        runCommand("get-info --user 10");

        String output = mOutputStream.toString();
        assertThat(output).contains("Theme Info for User 10:");
        assertThat(output).contains("Style:");
        assertThat(output).contains("VIBRANT");
        assertThat(output).contains("#0000FF");
        assertThat(output).doesNotContain("\u001b[");
        assertThat(output).contains("Platform:");
        assertThat(output).contains("platform");
        assertThat(output).contains("Spec:");
        assertThat(output).contains("v1");
        verify(mService).getUserThemeInfo(10);
    }

    @Test
    public void testGetSettings_allUsers() {
        UserInfo user1 = new UserInfo(0, "Owner", 0);
        when(mUserManager.getUsers()).thenReturn(List.of(user1));

        ThemeSettings settings = ThemeSettings.builder()
                .vibrant()
                .buildPreset(Color.valueOf(Color.RED));
        when(mService.getThemeSettings(anyInt())).thenReturn(settings);

        runCommand("get-settings");

        String output = mOutputStream.toString();
        assertThat(output).contains("Theme Settings for all users:");
        assertThat(output).contains("User 0 (Owner):");
        assertThat(output).contains("Style:");
        assertThat(output).contains("VIBRANT");
        assertThat(output).contains("Source:");
        assertThat(output).contains("Preset");
        assertThat(output).contains("#FF0000");
        assertThat(output).doesNotContain("\u001b[");
    }

    @Test
    public void testGetSettings_specificUser() {
        ThemeSettings settings = ThemeSettings.builder()
                .vibrant()
                .buildPreset(Color.valueOf(Color.RED));
        when(mService.getThemeSettings(eq(10))).thenReturn(settings);

        runCommand("get-settings --user 10");

        String output = mOutputStream.toString();
        assertThat(output).contains("Theme Settings for User 10:");
        assertThat(output).contains("Style:");
        assertThat(output).contains("VIBRANT");
        assertThat(output).contains("#FF0000");
        assertThat(output).doesNotContain("\u001b[");
        verify(mService).getThemeSettings(10);
    }

    @Test
    public void testListStyles() {
        runCommand("list-styles");

        String output = mOutputStream.toString();
        for (int style : ThemeStyle.values()) {
            assertThat(output).contains(ThemeStyle.name(style));
        }
    }

    @Test
    public void testUpdateSettings_preset_currentUser() {
        when(mService.getCurrentUserId()).thenReturn(10);
        when(mService.updateThemeSettings(anyInt(), any())).thenReturn(true);

        runCommand("update-settings --style VIBRANT --source preset --seeds FF0000");

        assertThat(mOutputStream.toString()).contains("Successfully updated");
        verify(mService).updateThemeSettings(eq(10), any());
    }

    @Test
    public void testUpdateSettings_wallpaper_currentUser() {
        when(mService.getCurrentUserId()).thenReturn(10);
        when(mService.updateThemeSettings(anyInt(), any())).thenReturn(true);

        runCommand("update-settings --style TONAL_SPOT --source wallpaper");

        assertThat(mOutputStream.toString()).contains("Successfully updated");
        verify(mService).updateThemeSettings(eq(10), any());
    }

    @Test
    public void testResetSettings_currentUser() {
        when(mService.getCurrentUserId()).thenReturn(10);

        runCommand("reset-settings");

        assertThat(mOutputStream.toString()).contains("Reset triggered");
        verify(mService).resetThemeSettings(10);
    }

    @Test
    public void testResetSettings_specificUser() {
        runCommand("reset-settings --user 10");

        assertThat(mOutputStream.toString()).contains("Reset triggered");
        verify(mService).resetThemeSettings(10);
    }

    @Test
    public void testUpdateSettings_specificUser() {
        when(mService.updateThemeSettings(anyInt(), any())).thenReturn(true);

        runCommand("update-settings --user 10 --style EXPRESSIVE --source wallpaper");

        verify(mService).updateThemeSettings(eq(10), any());
    }

    @Test
    public void testHelp() {
        runCommand("help");
        assertThat(mOutputStream.toString()).contains("Theme Manager (theme) commands:");
    }

    private void runCommand(String command) {
        mOutputStream.reset();
        String[] args = command.split("\\s+");
        mUnderTest.exec(null, null, null, null, args, null, null);
        mOut.flush();
    }
}
