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

package com.android.printspooler.outofprocess.tests;

import static android.print.test.Utils.runOnMainThread;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.print.PrintAttributes;
import android.print.PrinterCapabilitiesInfo;
import android.print.PrinterId;
import android.print.PrinterInfo;
import android.print.test.services.FirstPrintService;
import android.print.test.services.PrinterDiscoverySessionCallbacks;
import android.print.test.services.StubbablePrinterDiscoverySession;
import android.util.Log;

import androidx.test.filters.LargeTest;
import androidx.test.runner.AndroidJUnit4;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import com.android.printspooler.flags.Flags;

import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

/** Tests for printer setup flow. */
@RunWith(AndroidJUnit4.class)
public class PrinterSetupTest extends PrintSpoolerBaseTest {
    private static final String LOG_TAG = PrinterSetupTest.class.getSimpleName();

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    private static final String PRINT_BUTTON_ID = "com.android.printspooler:id/print_button";
    private static final String PREVIEW_PAGE_ID = "com.android.printspooler:id/preview_page";
    private static final String SETUP_TEXT =
            "This printer can't be used until its setup is completed.";
    private static final String PAPER_FIELD_ID = "com.android.printspooler:id/paper_size_spinner";

    private void addPrinter(
            StubbablePrinterDiscoverySession session,
            String name,
            boolean hasCapabilities,
            PendingIntent setupIntent) {
        PrinterId printerId = session.getService().generatePrinterId(name);
        List<PrinterInfo> printers = new ArrayList<>(1);

        PrinterInfo.Builder builder =
                new PrinterInfo.Builder(printerId, name, PrinterInfo.STATUS_IDLE);

        if (setupIntent != null) {
            builder.setSetupIntent(setupIntent);
        }

        if (hasCapabilities) {
            PrinterCapabilitiesInfo.Builder capBuilder =
                    new PrinterCapabilitiesInfo.Builder(printerId)
                            .setMinMargins(new PrintAttributes.Margins(0, 0, 0, 0))
                            .setColorModes(
                                    PrintAttributes.COLOR_MODE_COLOR,
                                    PrintAttributes.COLOR_MODE_COLOR)
                            .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
                            .addResolution(
                                    new PrintAttributes.Resolution("300x300", "300x300", 300, 300),
                                    true);
            builder.setCapabilities(capBuilder.build());
        }

        printers.add(builder.build());
        session.addPrinters(printers);
    }

    private void setMockPrintServiceCallbacks(
            StubbablePrinterDiscoverySession[] sessionRef,
            List<String> trackedPrinters,
            String printerName,
            boolean hasCapabilities,
            PendingIntent setupIntent) {
        FirstPrintService.setCallbacks(
                createMockPrintServiceCallbacks(
                        inv ->
                                createMockPrinterDiscoverySessionCallbacks(
                                        inv2 -> {
                                            synchronized (sessionRef) {
                                                Log.d(LOG_TAG, "onStartPrinterDiscovery");
                                                sessionRef[0] =
                                                        ((PrinterDiscoverySessionCallbacks)
                                                                        inv2.getMock())
                                                                .getSession();
                                                addPrinter(
                                                        sessionRef[0],
                                                        printerName,
                                                        hasCapabilities,
                                                        setupIntent);
                                                sessionRef.notifyAll();
                                            }
                                            return null;
                                        },
                                        null,
                                        null,
                                        inv2 -> {
                                            Log.d(LOG_TAG, "onStartPrinterStateTracking");
                                            synchronized (trackedPrinters) {
                                                trackedPrinters.add(
                                                        ((PrinterId) inv2.getArguments()[0])
                                                                .getLocalId());
                                                trackedPrinters.notifyAll();
                                            }
                                            return null;
                                        },
                                        null,
                                        inv2 -> {
                                            Log.d(LOG_TAG, "onStopPrinterStateTracking");
                                            synchronized (trackedPrinters) {
                                                trackedPrinters.remove(
                                                        ((PrinterId) inv2.getArguments()[0])
                                                                .getLocalId());
                                                trackedPrinters.notifyAll();
                                            }
                                            return null;
                                        },
                                        inv2 -> {
                                            Log.d(LOG_TAG, "onDestroy");
                                            synchronized (sessionRef) {
                                                sessionRef[0] = null;
                                                sessionRef.notifyAll();
                                            }
                                            return null;
                                        }),
                        null,
                        null));
    }

    private PendingIntent makeSetupIntent(boolean success) {
        Intent intent = new Intent(getActivity(), PrinterSetupActivity.class);
        intent.putExtra(
                "INTENT_RESULT_CODE", success ? Activity.RESULT_OK : Activity.RESULT_CANCELED);
        return PendingIntent.getActivity(
                getActivity(),
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void verifyPaperSizeSpinner(boolean enabled) {
        openPrintOptions();
        UiObject2 paper = getUiDevice().findObject(By.res(PAPER_FIELD_ID));
        assertNotNull("Paper spinner not found", paper);
        if (enabled) {
            assertTrue("Paper should be enabled", paper.isEnabled());
        } else {
            assertFalse("Paper should be disabled", paper.isEnabled());
        }
        closePrintOptions();
    }

    private void verifySetupUiVisible() {
        assertTrue(
                "Preview should not be visible",
                getUiDevice().wait(Until.gone(By.res(PREVIEW_PAGE_ID)), OPERATION_TIMEOUT_MILLIS));
        if (Flags.setupUiFixes()) {
            assertNotNull(
                    "Setup message should be visible",
                    getUiDevice()
                            .wait(Until.findObject(By.text(SETUP_TEXT)), OPERATION_TIMEOUT_MILLIS));
        }
    }

    private void verifyPreviewUiVisible() {
        assertNotNull(
                "Preview should be visible",
                getUiDevice()
                        .wait(Until.findObject(By.res(PREVIEW_PAGE_ID)), OPERATION_TIMEOUT_MILLIS));
    }

    @Test
    @LargeTest
    @RequiresFlagsEnabled({
        android.print.flags.Flags.FLAG_ENABLE_SETUP_ACTIVITY,
        Flags.FLAG_UPDATED_BUTTON_LAYOUT
    })
    public void testSetupWithCapabilities() throws Exception {
        final StubbablePrinterDiscoverySession[] session = new StubbablePrinterDiscoverySession[1];
        final PrintAttributes[] printAttributes = new PrintAttributes[1];
        ArrayList<String> trackedPrinters = new ArrayList<>();
        String printerName = "Setup Printer With Caps";

        PendingIntent setupIntent = makeSetupIntent(false);
        setMockPrintServiceCallbacks(session, trackedPrinters, printerName, true, setupIntent);
        print(printAttributes);

        // PrintActivity is running once the discovery session starts.
        synchronized (session) {
            waitWithTimeout(() -> session[0] == null, session::wait);
        }

        // The printer has been selected once it is tracked.
        setPrinter(printerName);
        synchronized (trackedPrinters) {
            waitWithTimeout(() -> !trackedPrinters.contains(printerName), trackedPrinters::wait);
        }

        // Verify that the print button changes to set up.
        UiObject2 setupButton =
                getUiDevice()
                        .wait(
                                Until.findObject(By.res(PRINT_BUTTON_ID).text("Set up")),
                                OPERATION_TIMEOUT_MILLIS);
        assertNotNull("Set up button not found", setupButton);
        assertTrue("Set up button should be enabled", setupButton.isEnabled());

        if (!Flags.setupUiFixes()) {
            verifyPreviewUiVisible();
        } else {
            verifySetupUiVisible();
        }
        verifyPaperSizeSpinner(false);

        setupButton.click();

        // Setup did not succeed, so the properties should be the same.
        setupButton =
                getUiDevice()
                        .wait(
                                Until.findObject(By.res(PRINT_BUTTON_ID).text("Set up")),
                                OPERATION_TIMEOUT_MILLIS);
        assertNotNull("Set up button not found after setup", setupButton);
        assertTrue("Set up button should be enabled", setupButton.isEnabled());

        if (!Flags.setupUiFixes()) {
            verifyPreviewUiVisible();
        } else {
            verifySetupUiVisible();
        }
        verifyPaperSizeSpinner(false);

        // This time setup will succeed.
        try {
            runOnMainThread(() -> addPrinter(session[0], printerName, true, makeSetupIntent(true)));
        } catch (Throwable t) {
            Assert.fail("runOnMainThread failed: " + t);
        }

        PrinterSetupActivity.setCallback(
                () -> {
                    addPrinter(session[0], printerName, true, null);
                    PrinterSetupActivity.setCallback(null);
                    return null;
                });
        setupButton.click();

        // Setup did succeed.
        setupButton =
                getUiDevice()
                        .wait(
                                Until.findObject(By.res(PRINT_BUTTON_ID).text("Print")),
                                OPERATION_TIMEOUT_MILLIS);
        assertNotNull("Print button not found after setup", setupButton);
        assertTrue("Print button should be enabled afer setup", setupButton.isEnabled());

        verifyPreviewUiVisible();
        verifyPaperSizeSpinner(true);

        getUiDevice().pressBack();
    }

    @Test
    @LargeTest
    @RequiresFlagsEnabled({
        android.print.flags.Flags.FLAG_ENABLE_SETUP_ACTIVITY,
        Flags.FLAG_UPDATED_BUTTON_LAYOUT
    })
    public void testSetupNoCapabilities() throws Exception {
        final StubbablePrinterDiscoverySession[] session = new StubbablePrinterDiscoverySession[1];
        final PrintAttributes[] printAttributes = new PrintAttributes[1];
        ArrayList<String> trackedPrinters = new ArrayList<>();
        String printerName = "Setup Printer No Caps";

        PendingIntent setupIntent = makeSetupIntent(false);
        setMockPrintServiceCallbacks(session, trackedPrinters, printerName, false, setupIntent);
        print(printAttributes);

        // PrintActivity is running once the discovery session starts.
        synchronized (session) {
            waitWithTimeout(() -> session[0] == null, session::wait);
        }

        // The printer has been selected once it is tracked.
        setPrinter(printerName);
        synchronized (trackedPrinters) {
            waitWithTimeout(() -> !trackedPrinters.contains(printerName), trackedPrinters::wait);
        }

        // Verify that the print button changes to set up.
        UiObject2 setupButton =
                getUiDevice()
                        .wait(
                                Until.findObject(By.res(PRINT_BUTTON_ID).text("Set up")),
                                OPERATION_TIMEOUT_MILLIS);
        assertNotNull("Set up button not found", setupButton);
        assertTrue("Set up button should be enabled", setupButton.isEnabled());

        verifySetupUiVisible();
        verifyPaperSizeSpinner(false);

        setupButton.click();

        // Setup did not succeed, so the properties should be the same.
        setupButton =
                getUiDevice()
                        .wait(
                                Until.findObject(By.res(PRINT_BUTTON_ID).text("Set up")),
                                OPERATION_TIMEOUT_MILLIS);
        assertNotNull("Set up button not found after setup", setupButton);
        assertTrue("Set up button should be enabled", setupButton.isEnabled());

        verifySetupUiVisible();
        verifyPaperSizeSpinner(false);

        // This time setup will succeed.
        try {
            runOnMainThread(
                    () -> addPrinter(session[0], printerName, false, makeSetupIntent(true)));
        } catch (Throwable t) {
            Assert.fail("runOnMainThread failed: " + t);
        }

        PrinterSetupActivity.setCallback(
                () -> {
                    addPrinter(session[0], printerName, false, null);
                    PrinterSetupActivity.setCallback(null);
                    return null;
                });
        setupButton.click();

        // Setup did succeed.  The printer has no capabilities, so controls will still be disabled.
        setupButton =
                getUiDevice()
                        .wait(
                                Until.findObject(By.res(PRINT_BUTTON_ID).text("Print")),
                                OPERATION_TIMEOUT_MILLIS);
        assertNotNull("Print button not found after setup", setupButton);
        assertFalse("Print button should not be enabled", setupButton.isEnabled());

        verifySetupUiVisible();
        verifyPaperSizeSpinner(false);

        getUiDevice().pressBack();
    }
}
