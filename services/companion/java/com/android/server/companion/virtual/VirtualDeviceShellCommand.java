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

package com.android.server.companion.virtual;

import static android.companion.virtual.VirtualDevice.DEVICE_PROFILE_SHELL;

import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.companion.virtual.VirtualDeviceParams;
import android.content.AttributionSource;
import android.hardware.display.DisplayManager;
import android.hardware.display.IVirtualDisplayCallback;
import android.hardware.display.VirtualDisplayConfig;
import android.media.ImageReader;
import android.os.Binder;
import android.os.Process;
import android.os.ShellCommand;
import android.view.Display;

import com.android.server.LocalServices;

import java.io.PrintWriter;
import java.util.List;

class VirtualDeviceShellCommand extends ShellCommand {

    private static final int DISPLAY_WIDTH = 960;
    private static final int DISPLAY_HEIGHT = 640;
    private static final int DISPLAY_DPI = 240;
    private static final int DISPLAY_FLAGS_DEFAULT =
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_TRUSTED
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY;

    private final VirtualDeviceManagerService mService;

    VirtualDeviceShellCommand(VirtualDeviceManagerService service) {
        mService = service;
    }

    @Override
    public int onCommand(String cmd) {
        return switch (cmd) {
            case null -> handleDefaultCommands(null);
            case "create-device" -> createDevice();
            case "create-display" -> createDisplay();
            case "close-device" -> closeDevice();
            case "list-interactors" ->
                    android.companion.virtualdevice.flags.Flags.computerControlAccess()
                            ? runListInteractors()
                            : handleDefaultCommands(cmd);
            case "list-targets-for-interactor" ->
                    android.companion.virtualdevice.flags.Flags.computerControlAccess()
                            ? runListTargetsForInteractor()
                            : handleDefaultCommands(cmd);
            case "list-interactors-for-target" ->
                    android.companion.virtualdevice.flags.Flags.computerControlAccess()
                            ? runListInteractorsForTarget()
                            : handleDefaultCommands(cmd);
            default -> handleDefaultCommands(cmd);
        };
    }

    @Override
    public void onHelp() {
        PrintWriter pw = getOutPrintWriter();
        pw.println("Virtual Device Manager (virtualdevice) commands:");
        pw.println("  help");
        pw.println("      Print this help text.");
        pw.println("  create-device NAME [--owner-uid UID] [--owner-package PACKAGE] "
                + "[--custom-camera]");
        pw.println("      Creates a new virtual device and outputs its ID. Requires the device to");
        pw.println("      have insecure keyguard.");
        pw.println("      --custom-camera: Sets the camera policy to custom.");
        pw.println("  create-display [--always-unlocked] DEVICE_ID");
        pw.println("      Creates a new trusted virtual display for the virtual device with the");
        pw.println("      given DEVICE_ID and outputs the ID of the new display. The device must");
        pw.println("      have been created with the create-device command and requires the");
        pw.println("      device to have insecure keyguard.");
        pw.println("      --always-unlocked: Creates an always unlocked display.");
        pw.println("  close-device DEVICE_ID");
        pw.println("      Closes an existing virtual device with the given DEVICE_ID. The device");
        pw.println("      must have been created with the create-device command.");

        if (android.companion.virtualdevice.flags.Flags.computerControlAccess()) {
            pw.println("  list-interactors [--user <USER_ID>]");
            pw.println("      Lists all approved interactors.");
            pw.println("      --user <USER_ID> (optional): Defaults to current user.");
            pw.println(
                    "  list-targets-for-interactor --interactor <PACKAGE_NAME> [--user <USER_ID>]");
            pw.println("      Lists all targets for an interactor.");
            pw.println("      --interactor <PACKAGE_NAME>: The package name of the interactor.");
            pw.println("      --user <USER_ID> (optional): Defaults to current user.");
            pw.println("  list-interactors-for-target --target <PACKAGE_NAME> [--user <USER_ID>]");
            pw.println("      Lists all interactors for a target.");
            pw.println("      --target <PACKAGE_NAME>: The package name of the target.");
            pw.println("      --user <USER_ID> (optional): Defaults to current user.");
        }
    }

    private int createDevice() {
        if (isKeyguardSecure()) {
            getErrPrintWriter().println("Keyguard must be insecure to create a virtual device");
            return 1;
        }
        String deviceName = getNextArgRequired();
        int uid = Process.INVALID_UID;
        String packageName = null;
        boolean customCamera = false;
        String opt;
        while ((opt = getNextOption()) != null) {
            switch (opt) {
                case "--owner-uid" -> uid = Integer.parseInt(getNextArgRequired());
                case "--owner-package" -> packageName = getNextArgRequired();
                case "--custom-camera" -> customCamera = true;
            }
        }
        if ((uid == Process.INVALID_UID) != (packageName == null)) {
            getErrPrintWriter().println("--owner-uid and --owner-package must be set together");
            return 1;
        }
        final AttributionSource attributionSource;
        if (uid != Process.INVALID_UID && packageName != null) {
            attributionSource = new AttributionSource(uid, packageName, "virtualdevice");
        } else {
            attributionSource = mService.getContext().getAttributionSource();
        }
        VirtualDeviceParams.Builder paramsBuilder = new VirtualDeviceParams.Builder()
                .setName(deviceName);
        if (customCamera) {
            paramsBuilder.setDevicePolicy(VirtualDeviceParams.POLICY_TYPE_CAMERA,
                    VirtualDeviceParams.DEVICE_POLICY_CUSTOM);
        }
        VirtualDeviceImpl virtualDevice = Binder.withCleanCallingIdentity(() ->
                (VirtualDeviceImpl) mService.createShellVirtualDevice(
                        new Binder("VirtualDeviceShellCommand"), attributionSource,
                        paramsBuilder.build()));
        if (virtualDevice == null) {
            getErrPrintWriter().println("Failed to create virtual device");
            return 1;
        }
        getOutPrintWriter().println(virtualDevice.getDeviceId());
        return 0;
    }

    private int createDisplay() {
        if (isKeyguardSecure()) {
            getErrPrintWriter().println("Keyguard must be insecure to create a virtual display");
            return 1;
        }

        boolean alwaysUnlocked = false;
        String opt;
        while ((opt = getNextOption()) != null) {
            switch (opt) {
                case "--always-unlocked" -> alwaysUnlocked = true;
            }
        }

        VirtualDeviceImpl virtualDevice = getShellVirtualDevice();
        if (virtualDevice == null) {
            return 1;
        }

        final int displayFlags = alwaysUnlocked
                ? DISPLAY_FLAGS_DEFAULT | DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED
                : DISPLAY_FLAGS_DEFAULT;

        final var imageReader = new ImageReader.Builder(DISPLAY_WIDTH, DISPLAY_HEIGHT).build();
        String displayName = virtualDevice.getDisplayName() + "-display";
        int displayId = Binder.withCleanCallingIdentity(() ->
                virtualDevice.createVirtualDisplay(
                        new VirtualDisplayConfig.Builder(
                                displayName, DISPLAY_WIDTH, DISPLAY_HEIGHT, DISPLAY_DPI)
                                .setFlags(displayFlags)
                                .setSurface(imageReader.getSurface())
                                .build(),
                        new IVirtualDisplayCallback.Stub() {
                            @RequiresNoPermission
                            @Override
                            public void onPaused() {
                            }

                            @RequiresNoPermission
                            @Override
                            public void onResumed() {
                            }

                            @RequiresNoPermission
                            @Override
                            public void onStopped() {
                                imageReader.close();
                            }
                        }));
        if (displayId == Display.INVALID_DISPLAY) {
            getErrPrintWriter().println("Failed to create virtual display");
            imageReader.close();
            return 1;
        }
        getOutPrintWriter().println(displayId);
        return 0;
    }

    private int closeDevice() {
        VirtualDeviceImpl virtualDevice = getShellVirtualDevice();
        if (virtualDevice == null) {
            return 1;
        }
        Binder.withCleanCallingIdentity(() -> virtualDevice.close());
        return 0;
    }

    @Nullable
    private VirtualDeviceImpl getShellVirtualDevice() {
        int deviceId = Integer.parseInt(getNextArgRequired());
        VirtualDeviceImpl virtualDevice = mService.getVirtualDeviceForId(deviceId);
        if (virtualDevice == null) {
            getErrPrintWriter().println("Error: deviceId " + deviceId + " does not exist");
            return null;
        }
        if (virtualDevice.getDeviceProfile() != DEVICE_PROFILE_SHELL) {
            getErrPrintWriter().println("Error: device " + deviceId + " was not created by shell");
            return null;
        }
        return virtualDevice;
    }

    private boolean isKeyguardSecure() {
        final var keyguardManager = mService.getContext().getSystemService(KeyguardManager.class);
        return keyguardManager != null && keyguardManager.isKeyguardSecure();
    }

    private int runListInteractors() {
        final PrintWriter pw = getOutPrintWriter();
        int userId = ActivityManager.getCurrentUser();
        String opt;
        while ((opt = getNextOption()) != null) {
            switch (opt) {
                case "--user" -> {
                    try {
                        userId = Integer.parseInt(getNextArgRequired());
                    } catch (NumberFormatException e) {
                        getErrPrintWriter().println("Error: --user requires a numeric user ID");
                        return -1;
                    }
                }
                default -> {
                    getErrPrintWriter().println("Unknown option: " + opt);
                    return -1;
                }
            }
        }

        VirtualDeviceManagerInternal internalService =
                LocalServices.getService(VirtualDeviceManagerInternal.class);
        if (internalService == null) {
            getErrPrintWriter().println("Error: VirtualDeviceManagerInternal not found.");
            return -1;
        }

        List<String> interactors = internalService.getComputerControlPackageManager()
                .getInteractorPackageNames(userId);
        if (interactors == null) {
            pw.println("null");
        } else {
            for (String pkg : interactors) {
                pw.println(pkg);
            }
        }
        return 0;
    }

    private int runListTargetsForInteractor() {
        final PrintWriter pw = getOutPrintWriter();
        int userId = ActivityManager.getCurrentUser();
        String interactorPackage = null;
        String opt;
        while ((opt = getNextOption()) != null) {
            switch (opt) {
                case "--user" -> {
                    try {
                        userId = Integer.parseInt(getNextArgRequired());
                    } catch (NumberFormatException e) {
                        getErrPrintWriter().println("Error: --user requires a numeric user ID");
                        return -1;
                    }
                }
                case "--interactor" -> interactorPackage = getNextArgRequired();
                default -> {
                    getErrPrintWriter().println("Unknown option: " + opt);
                    return -1;
                }
            }
        }

        if (interactorPackage == null) {
            getErrPrintWriter().println("Error: --interactor must be specified.");
            return -1;
        }

        VirtualDeviceManagerInternal internalService =
                LocalServices.getService(VirtualDeviceManagerInternal.class);
        if (internalService == null) {
            getErrPrintWriter().println("Error: VirtualDeviceManagerInternal not found.");
            return -1;
        }

        List<String> targets = internalService.getComputerControlPackageManager()
                .getTargetPackageNamesForInteractor(interactorPackage, userId);
        if (targets == null) {
            pw.println("null");
        } else {
            for (String pkg : targets) {
                pw.println(pkg);
            }
        }
        return 0;
    }

    private int runListInteractorsForTarget() {
        final PrintWriter pw = getOutPrintWriter();
        int userId = ActivityManager.getCurrentUser();
        String targetPackage = null;
        String opt;
        while ((opt = getNextOption()) != null) {
            switch (opt) {
                case "--user" -> {
                    try {
                        userId = Integer.parseInt(getNextArgRequired());
                    } catch (NumberFormatException e) {
                        getErrPrintWriter().println("Error: --user requires a numeric user ID");
                        return -1;
                    }
                }
                case "--target" -> targetPackage = getNextArgRequired();
                default -> {
                    getErrPrintWriter().println("Unknown option: " + opt);
                    return -1;
                }
            }
        }

        if (targetPackage == null) {
            getErrPrintWriter().println("Error: --target must be specified.");
            return -1;
        }

        VirtualDeviceManagerInternal internalService =
                LocalServices.getService(VirtualDeviceManagerInternal.class);
        if (internalService == null) {
            getErrPrintWriter().println("Error: VirtualDeviceManagerInternal not found.");
            return -1;
        }

        List<String> interactors = internalService.getComputerControlPackageManager()
                .getInteractorPackageNamesForTarget(targetPackage, userId);
        if (interactors == null) {
            pw.println("null");
        } else {
            for (String pkg : interactors) {
                pw.println(pkg);
            }
        }
        return 0;
    }


}
