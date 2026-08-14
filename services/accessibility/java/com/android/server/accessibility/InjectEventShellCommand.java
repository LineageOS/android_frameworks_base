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

package com.android.server.accessibility;

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.content.Context;
import android.graphics.PointF;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.ShellCommand;
import android.os.SystemClock;
import android.util.IntArray;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.MotionEvent;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Shell command handler for {@code adb shell cmd accessibility inject-event}.
 *
 * <p>Allows injecting single-touch and multi-touch gestures directly into
 * {@code AccessibilityInputFilter} for testing input event interception, delegation, and fuzzing.
 *
 * <p><b>WARNING: Transparent Input Conduit</b><br>
 * This class acts as a low-level, transparent input conduit and intentionally does <b>not</b>
 * perform gesture-state validation guards (such as checking for an active {@code ACTION_DOWN}
 * before {@code ACTION_MOVE}, or preventing duplicate pointer IDs). Callers (such as AI agents,
 * automated regression tests, and trace replayers) are strictly responsible for passing valid
 * timestamps ({@code downTime} and {@code eventTime}) and managing pointer lifecycles.
 * Any gesture warnings or rejections of malformed input streams will occur downstream inside
 * {@code AccessibilityInputFilter} or {@code InputManagerService}.
 */
public class InjectEventShellCommand {

    private static final int DEFAULT_DISPLAY = 0;

    private final AccessibilityManagerService mService;
    private final Context mContext;

    private static final class PointerState {
        final long mDownTime;
        long mEventTime;
        float mX;
        float mY;

        PointerState(long downTime, long eventTime, float x, float y) {
            mDownTime = downTime;
            mEventTime = eventTime;
            mX = x;
            mY = y;
        }
    }

    // Track persistent pointers across multi-step down/move/up subcommands
    private static final SparseArray<PointerState> sActivePointers = new SparseArray<>();

    public InjectEventShellCommand(@NonNull AccessibilityManagerService service,
            @NonNull Context context) {
        mService = service;
        mContext = context;
    }

    protected boolean isDebuggableBuild() {
        return Build.IS_DEBUGGABLE;
    }

    /**
     * Executes the inject-event shell subcommand.
     *
     * @param shell the {@link ShellCommand} containing command arguments and I/O streams
     * @return the exit code (0 for success, non-zero for error)
     */
    @SuppressWarnings("StatementSwitchToExpressionSwitch")
    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    public int onCommand(@NonNull ShellCommand shell) {
        mContext.enforceCallingPermission(Manifest.permission.MANAGE_ACCESSIBILITY,
                "cmd accessibility inject-event requires MANAGE_ACCESSIBILITY permission");
        if (!isDebuggableBuild()) {
            shell.getErrPrintWriter().println(
                    "cmd accessibility inject-event is only available on debuggable builds");
            return -1;
        }

        int displayId = DEFAULT_DISPLAY;
        String opt;
        while ((opt = shell.getNextOption()) != null) {
            switch (opt) {
                case "-d":
                case "--display": {
                    Integer d = parseNonNegativeInt(shell.getNextArg());
                    if (d == null) {
                        shell.getErrPrintWriter().println(
                                "Error: valid non-negative integer displayId expected");
                        return -1;
                    }
                    displayId = d;
                    break;
                }
                case "-h":
                case "--help": {
                    onHelp(shell.getOutPrintWriter());
                    return 0;
                }
                default: {
                    shell.getErrPrintWriter().println("Unknown option: " + opt);
                    return -1;
                }
            }
        }

        final String subcommand = shell.getNextArg();
        if (subcommand == null) {
            onHelp(shell.getOutPrintWriter());
            return -1;
        }

        return runSubcommand(shell, subcommand, displayId);
    }

    @SuppressWarnings("StatementSwitchToExpressionSwitch")
    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    private int runSubcommand(ShellCommand shell, String subcommand, int displayId) {
        if (!"help".equals(subcommand) && !"sleep".equals(subcommand)) {
            if (!mService.canInjectInputEvents()) {
                shell.getErrPrintWriter().println(
                        "Error: AccessibilityInputFilter is not active. "
                                + "Ensure an accessibility feature is enabled.");
                return -1;
            }
        }
        switch (subcommand) {
            case "help": {
                onHelp(shell.getOutPrintWriter());
                return 0;
            }
            case "batch":
                return runBatchSubcommand(shell, displayId);
            case "sleep": {
                Integer ms = parseNonNegativeInt(shell.getNextArg());
                if (ms == null || ms == 0 || shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println(
                            "Error: sleep requires exactly one positive integer milliseconds");
                    return -1;
                }
                SystemClock.sleep(ms);
                return 0;
            }
            case "down": {
                Long downTime = parseNonNegativeLong(shell.getNextArg());
                Long eventTime = parseNonNegativeLong(shell.getNextArg());
                Integer idVal = parseNonNegativeInt(shell.getNextArg());
                Float x = parseFloat(shell.getNextArg());
                Float y = parseFloat(shell.getNextArg());
                if (downTime == null || eventTime == null || idVal == null || x == null
                        || y == null || shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println(
                            "Error: down requires exactly <DOWN_TIME> <EVENT_TIME> <POINTER_ID> <X>"
                                    + " <Y>");
                    return -1;
                }
                int id = idVal;
                handleDownPointer(downTime, eventTime, id, x, y, displayId);
                shell.getOutPrintWriter().println(
                        "Pointer " + id + " down at (" + x + ", " + y + ") with down_time="
                                + downTime + " event_time=" + eventTime);
                return 0;
            }
            case "move": {
                Long downTime = parseNonNegativeLong(shell.getNextArg());
                Long eventTime = parseNonNegativeLong(shell.getNextArg());
                if (downTime == null || eventTime == null) {
                    shell.getErrPrintWriter().println(
                            "Error: move requires <DOWN_TIME> <EVENT_TIME> <POINTER_ID> <X> <Y>");
                    return -1;
                }
                IntArray ids = new IntArray();
                List<PointF> points = new ArrayList<>();
                String arg;
                while ((arg = shell.getNextArg()) != null) {
                    String xStr = shell.getNextArg();
                    String yStr = shell.getNextArg();
                    if (xStr == null || yStr == null) {
                        shell.getErrPrintWriter().println(
                                "Error: move requires complete triplets of <POINTER_ID> <X> <Y>");
                        return -1;
                    }
                    Integer idVal = parseNonNegativeInt(arg);
                    Float x = parseFloat(xStr);
                    Float y = parseFloat(yStr);
                    if (idVal == null || x == null || y == null) {
                        shell.getErrPrintWriter().println(
                                "Error: move requires numeric <POINTER_ID> <X> <Y> values");
                        return -1;
                    }
                    ids.add(idVal);
                    points.add(new PointF(x, y));
                }
                if (ids.size() == 0) {
                    shell.getErrPrintWriter().println(
                            "Error: move requires at least one <POINTER_ID> <X> <Y>");
                    return -1;
                }
                handleMovePointers(downTime, eventTime, ids, points, displayId);
                shell.getOutPrintWriter().println(
                        "Moved " + ids.size() + " pointers with down_time=" + downTime
                                + " event_time=" + eventTime);
                return 0;
            }
            case "up": {
                Long downTime = parseNonNegativeLong(shell.getNextArg());
                Long eventTime = parseNonNegativeLong(shell.getNextArg());
                Integer idVal = parseNonNegativeInt(shell.getNextArg());
                if (downTime == null || eventTime == null || idVal == null
                        || shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println(
                            "Error: up requires exactly <DOWN_TIME> <EVENT_TIME> <POINTER_ID>");
                    return -1;
                }
                int id = idVal;
                handleUpPointer(downTime, eventTime, id, displayId);
                shell.getOutPrintWriter().println(
                        "Pointer " + id + " up with down_time=" + downTime + " event_time="
                                + eventTime);
                return 0;
            }
            case "cancel": {
                if (shell.getNextArg() != null) {
                    shell.getErrPrintWriter().println("Error: cancel takes no arguments");
                    return -1;
                }
                handleCancelPointers(displayId);
                shell.getOutPrintWriter().println("Canceled all active pointers");
                return 0;
            }
            case "get-state": {
                synchronized (sActivePointers) {
                    int count = sActivePointers.size();
                    if (count == 0) {
                        shell.getOutPrintWriter().println("No active pointers");
                    } else {
                        for (int i = 0; i < count; i++) {
                            int id = sActivePointers.keyAt(i);
                            PointerState s = sActivePointers.valueAt(i);
                            shell.getOutPrintWriter().println(
                                    "Pointer id " + id + " down_time " + s.mDownTime
                                            + " event_time " + s.mEventTime + " x " + s.mX + " y "
                                            + s.mY);
                        }
                    }
                }
                return 0;
            }
            default: {
                shell.getErrPrintWriter().println("Unknown inject-event subcommand: " + subcommand);
                return -1;
            }
        }
    }

    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    private void handleDownPointer(long downTime, long eventTime, int id, float x, float y,
            int displayId) {
        synchronized (sActivePointers) {
            sActivePointers.put(id, new PointerState(downTime, eventTime, x, y));
            int action = (sActivePointers.size() == 1)
                    ? MotionEvent.ACTION_DOWN
                    : MotionEvent.ACTION_POINTER_DOWN
                            | (sActivePointers.indexOfKey(id)
                                    << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
            sendCurrentPointersLocked(action, downTime, eventTime, displayId);
        }
    }

    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    private void handleMovePointers(long downTime, long eventTime, IntArray ids,
            List<PointF> points, int displayId) {
        synchronized (sActivePointers) {
            for (int i = 0; i < ids.size(); i++) {
                int id = ids.get(i);
                PointF p = points.get(i);
                PointerState state = sActivePointers.get(id);
                if (state != null) {
                    state.mEventTime = eventTime;
                    state.mX = p.x;
                    state.mY = p.y;
                } else {
                    sActivePointers.put(id, new PointerState(downTime, eventTime, p.x, p.y));
                }
            }
            sendCurrentPointersLocked(MotionEvent.ACTION_MOVE, downTime, eventTime, displayId);
        }
    }

    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    private void handleUpPointer(long downTime, long eventTime, int id, int displayId) {
        synchronized (sActivePointers) {
            if (sActivePointers.indexOfKey(id) < 0) {
                sActivePointers.put(id, new PointerState(downTime, eventTime, 0, 0));
            }
            int index = sActivePointers.indexOfKey(id);
            int action = (sActivePointers.size() == 1)
                    ? MotionEvent.ACTION_UP
                    : MotionEvent.ACTION_POINTER_UP
                            | (index << MotionEvent.ACTION_POINTER_INDEX_SHIFT);
            sendCurrentPointersLocked(action, downTime, eventTime, displayId);
            sActivePointers.remove(id);
        }
    }

    /**
     * Sends an {@link MotionEvent#ACTION_CANCEL} for all currently cached pointers and clears the
     * Java pointer map.
     * <p>Note: Because this command acts as an unvalidated conduit, if {@code sActivePointers}
     * has desynchronized from native kernel/InputVerifier state (e.g. after arbitrary fuzzing or a
     * crashed script), downstream input verification may reject the cancel event. Clearing the
     * local cache guarantees Java conduit state is reset for subsequent test runs.
     */
    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    private void handleCancelPointers(int displayId) {
        synchronized (sActivePointers) {
            int count = sActivePointers.size();
            if (count > 0) {
                long maxDownTime = 0;
                long maxEventTime = 0;
                for (int i = 0; i < count; i++) {
                    PointerState ps = sActivePointers.valueAt(i);
                    if (ps.mDownTime > maxDownTime) maxDownTime = ps.mDownTime;
                    if (ps.mEventTime > maxEventTime) maxEventTime = ps.mEventTime;
                }
                sendCurrentPointersLocked(MotionEvent.ACTION_CANCEL, maxDownTime, maxEventTime,
                        displayId);
                sActivePointers.clear();
            }
        }
    }

    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    private int runBatchSubcommand(ShellCommand shell, int displayId) {
        if (shell instanceof BatchShellCommand) {
            shell.getErrPrintWriter().println("Error: nested batch commands not supported");
            return -1;
        }
        String batchArg = readBatchCommandsArg(shell);
        if (batchArg == null) {
            return -1;
        }
        // Strip line comments (# or // up to newline) before splitting by command delimiters
        String cleanedArg = batchArg.replaceAll("(?m)(#|//).*$", "");
        String[] commands = cleanedArg.split("[:;\n\r]+");
        int executedCount = 0;
        boolean success = false;
        try {
            for (String rawCmd : commands) {
                String cmdStr = rawCmd.trim();
                if (cmdStr.isEmpty()) {
                    continue;
                }
                String[] tokens = cmdStr.split("\\s+");
                String sub = tokens[0];
                BatchShellCommand batchShell = new BatchShellCommand(shell, tokens);
                if (runSubcommand(batchShell, sub, displayId) < 0) {
                    return -1;
                }
                executedCount++;
            }
            shell.getOutPrintWriter().println("Executed batch of " + executedCount + " commands");
            success = true;
            return 0;
        } finally {
            if (!success) {
                handleCancelPointers(displayId);
            }
        }
    }

    @Nullable
    private String readBatchCommandsArg(ShellCommand shell) {
        String arg = shell.getNextArg();
        if ("-f".equals(arg) || "--file".equals(arg)) {
            String filePath = shell.getNextArg();
            if (filePath == null) {
                shell.getErrPrintWriter().println("Error: -f requires a valid file path");
                return null;
            }
            if (shell.getNextArg() != null) {
                shell.getErrPrintWriter().println(
                        "Error: cannot combine -f <file> with inline batch commands");
                return null;
            }
            ParcelFileDescriptor pfd = shell.openFileForSystem(filePath, "r");
            if (pfd == null) {
                shell.getErrPrintWriter().println("Error: could not open file " + filePath);
                return null;
            }
            try (ParcelFileDescriptor fd = pfd) {
                try (ParcelFileDescriptor.AutoCloseInputStream in =
                        new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
                    String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                    if (content.startsWith("\uFEFF")) {
                        content = content.substring(1);
                    }
                    return content;
                }
            } catch (IOException | SecurityException e) {
                shell.getErrPrintWriter().println(
                        "Error reading file " + filePath + ": " + e.getMessage());
                return null;
            }
        }
        ArrayList<String> argsList = new ArrayList<>();
        if (arg != null) {
            argsList.add(arg);
        }
        String a;
        while ((a = shell.getNextArg()) != null) {
            argsList.add(a);
        }
        if (argsList.isEmpty()) {
            shell.getErrPrintWriter().println(
                    "Error: batch requires commands separated by ':', ';', or"
                            + " newline, or -f <file>");
            return null;
        }
        return String.join(" ", argsList);
    }

    @VisibleForTesting
    @SuppressWarnings("AndroidFrameworkEfficientCollections")
    static List<Integer> getActivePointerIds() {
        synchronized (sActivePointers) {
            List<Integer> ids = new ArrayList<>(sActivePointers.size());
            for (int i = 0; i < sActivePointers.size(); i++) {
                ids.add(sActivePointers.keyAt(i));
            }
            return ids;
        }
    }

    @GuardedBy("sActivePointers")
    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    private void sendCurrentPointersLocked(int action, long downTime, long eventTime,
            int displayId) {
        int count = sActivePointers.size();
        if (count == 0) return;

        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            props[i] = new MotionEvent.PointerProperties();
            props[i].id = sActivePointers.keyAt(i);
            props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords();
            coords[i].x = sActivePointers.valueAt(i).mX;
            coords[i].y = sActivePointers.valueAt(i).mY;
            coords[i].pressure = 1.0f;
            coords[i].size = 1.0f;
        }
        injectMultiPointerEvent(action, downTime, eventTime, count, props, coords, displayId);
    }

    @RequiresPermission(allOf = {
            Manifest.permission.MANAGE_ACCESSIBILITY,
            Manifest.permission.INJECT_EVENTS
    })
    private void injectMultiPointerEvent(int action, long downTime, long eventTime,
            int pointerCount, MotionEvent.PointerProperties[] properties,
            MotionEvent.PointerCoords[] coords, int displayId) {
        // Note: Do not call event.recycle() after injectInputEventToInputFilter. Downstream
        // AccessibilityInputFilter features process events asynchronously across handler threads;
        // explicit caller recycling causes fatal IllegalStateException: recycled event crashes.
        MotionEvent event = MotionEvent.obtain(
                downTime, eventTime, action, pointerCount, properties, coords,
                0, 0, 1.0f, 1.0f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        event.setDisplayId(displayId);
        mService.injectInputEventToInputFilter(event);
    }

    /**
     * Writes help text for inject-event subcommands to the provided print writer.
     *
     * @param pw the {@link PrintWriter} to write help output to
     */
    public void onHelp(@NonNull PrintWriter pw) {
        pw.println("  inject-event [-d <DISPLAY_ID>] <subcommand>");
        pw.println("    NOTE: Transparent input conduit. Callers are responsible for valid");
        pw.println("          downTime/eventTime sequencing and pointer cleanup.");
        pw.println("    batch [-f <FILE_PATH> | \"<CMD1> : <CMD2> : ...\"]");
        pw.println("      Execute a series of low-level commands separated by ':', ';', or"
                + " newline.");
        pw.println("      If -f is specified, reads command lines from a file on device local"
                + " storage (e.g., /data/local/tmp/ or /sdcard/).");
        pw.println("      Commands are space-separated. Strings with spaces are not supported.");
        pw.println("      Lines starting with '#' or '//' are ignored as comments.");
        pw.println("      Supported in batch: down, move, up, cancel, get-state, and sleep"
                + " <MS>.");
        pw.println("      Usage 1 (Inline string): \"batch down 100 100 0 100 200 : sleep 10 : up"
                + " 100 120 0\"");
        pw.println("      Usage 2 (Host file via substitution, format with ':' or ';'): \"batch"
                + " \\\"$(cat host_script.txt)\\\"\"");
        pw.println("      Usage 3 (Device local storage file): \"batch -f"
                + " /data/local/tmp/gesture.txt\"");
        pw.println("    down <DOWN_TIME> <EVENT_TIME> <POINTER_ID> <X> <Y>");
        pw.println("      Inject an ACTION_DOWN event for a specific pointer id.");
        pw.println("    move <DOWN_TIME> <EVENT_TIME> <POINTER_ID> <X> <Y> [<POINTER_ID> <X>"
                + " <Y>...]");
        pw.println("      Inject an ACTION_MOVE event for one or more pointer ids.");
        pw.println("    up <DOWN_TIME> <EVENT_TIME> <POINTER_ID>");
        pw.println("      Inject an ACTION_UP event for a specific pointer id.");
        pw.println("    cancel");
        pw.println("      Inject an ACTION_CANCEL event for all active pointers and clear state.");
        pw.println("    get-state");
        pw.println("      Get the current active pointers with down_time/event_time/x/y.");
        pw.println("    sleep <MS>");
        pw.println("      Sleep for the specified number of positive milliseconds.");
    }

    @Nullable
    private static Float parseFloat(String s) {
        if (s == null) return null;
        try {
            float f = Float.parseFloat(s);
            return Float.isFinite(f) ? f : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static Long parseNonNegativeLong(String s) {
        if (s == null) return null;
        try {
            long val = Long.parseLong(s);
            return val >= 0 ? val : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static Integer parseNonNegativeInt(String s) {
        if (s == null) return null;
        try {
            int val = Integer.parseInt(s);
            return val >= 0 ? val : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final class BatchShellCommand extends ShellCommand {
        private final ShellCommand mParent;
        private final String[] mTokens;
        private int mIndex = 1;

        BatchShellCommand(ShellCommand parent, String[] tokens) {
            mParent = parent;
            mTokens = tokens;
        }

        @Override
        public int onCommand(String cmd) {
            return 0;
        }

        @Override
        public void onHelp() {}

        @Override
        public String getNextArg() {
            if (mIndex < mTokens.length) {
                return mTokens[mIndex++];
            }
            return null;
        }

        @Override
        public PrintWriter getOutPrintWriter() {
            return mParent.getOutPrintWriter();
        }

        @Override
        public PrintWriter getErrPrintWriter() {
            return mParent.getErrPrintWriter();
        }
    }
}
