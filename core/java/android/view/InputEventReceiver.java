/*
 * Copyright (C) 2011 The Android Open Source Project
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

package android.view;

import android.annotation.Hide;
import android.compat.annotation.UnsupportedAppUsage;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.MessageQueue;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.Log;
import android.util.SparseIntArray;

import com.android.input.flags.Flags;

import dalvik.system.CloseGuard;

import java.io.PrintWriter;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;

/**
 * Provides a low-level mechanism for an application to receive input events.
 */
@Hide
@RavenwoodKeepWholeClass
public abstract class InputEventReceiver {
    private static final String TAG = "InputEventReceiver";

    private final CloseGuard mCloseGuard = CloseGuard.get();

    private Throwable mAllocationSite;

    private long mReceiverPtr;

    // We keep a reference to the looper object here so that it is not GC'd while the native peer
    // of the receiver is using it.
    private Looper mLooper;

    // Map from InputEvent sequence numbers to dispatcher sequence numbers.
    private final SparseIntArray mSeqMap = new SparseIntArray();

    private static native long nativeInit(WeakReference<InputEventReceiver> receiver,
            InputChannel inputChannel, MessageQueue messageQueue);
    private static native void nativeDispose(long receiverPtr, boolean finalized);
    private static native void nativeFinishInputEvent(long receiverPtr, int seq, boolean handled);
    private static native boolean nativeProbablyHasInput(long receiverPtr);
    private static native boolean nativeConsumeBatchedInputEvents(long receiverPtr,
            long frameTimeNanos);
    private static native IBinder nativeGetToken(long receiverPtr);
    private static native long nativeGetFrameMetricsObserver(long receiverPtr);
    private static native String nativeDump(long receiverPtr, String prefix);


    /**
     * Creates an input event receiver bound to the specified input channel.
     *
     * @param inputChannel The input channel. This channel will be consumed, so if you want to reuse
     *                     it, make a copy before passing it to this constructor.
     * @param looper The looper to use when invoking callbacks.
     */
    public InputEventReceiver(InputChannel inputChannel, Looper looper) {
        if (inputChannel == null) {
            throw new IllegalArgumentException("inputChannel must not be null");
        }
        if (looper == null) {
            throw new IllegalArgumentException("looper must not be null");
        }

        mLooper = looper;
        mReceiverPtr = nativeInit(new WeakReference<InputEventReceiver>(this),
                inputChannel, mLooper.getQueue());

        mCloseGuard.open("InputEventReceiver.dispose");
        if (Build.IS_DEBUGGABLE && Flags.migrateToNewInputConsumer()) {
            mAllocationSite = new Throwable("InputEventReceiver allocated here");
        }
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            dispose(true);
        } finally {
            super.finalize();
        }
    }

    /**
     * Checks the receiver for input availability.
     * May return false negatives.
     */
    public boolean probablyHasInput() {
        if (mReceiverPtr == 0) {
            return false;
        }
        return nativeProbablyHasInput(mReceiverPtr);
    }

    /**
     * Disposes the receiver.
     * Must be called on the same Looper thread to which the receiver is attached.
     */
    public void dispose() {
        if (mLooper == null) {
            // dispose() should only be called once on each PointerEventDispatcher. For example,
            // perhaps some code is expecting that the receiver is still alive, so it expects the
            // events to continue to come in. And another piece of code disposes it. That would
            // indicate a design problem in the system.
            throw new IllegalStateException("dispose() called on an already-disposed receiver");
        }
        if (Thread.currentThread() != mLooper.getThread()) {
            throw new IllegalStateException("Must call dispose() on the Looper thread");
        }
        dispose(false);
    }

    private void dispose(boolean finalized) {
        if (mCloseGuard != null) {
            if (finalized) {
                mCloseGuard.warnIfOpen();
            }
            mCloseGuard.close();
        }

        if (mReceiverPtr != 0) {
            if (finalized && Flags.migrateToNewInputConsumer()) {
                final Throwable allocationSite = mAllocationSite;
                // Post to the Looper to prevent the finalizer from catching the exception.
                Runnable crashRunnable = () -> {
                    final String fixMessage = "InputEventReceiver was not disposed! To fix this, "
                            + "you must explicitly call dispose() on this InputEventReceiver "
                            + "object when you are done with it. You must call dispose() from "
                            + "the exact same Looper thread to which the receiver is attached.";

                    if (allocationSite != null) {
                        throw new IllegalStateException(fixMessage + " See the cause of this "
                                + "exception for the allocation stack trace.", allocationSite);
                    } else {
                        throw new IllegalStateException(fixMessage);
                    }
                };

                boolean posted = new Handler(mLooper).post(crashRunnable);
                if (!posted) {
                    // If the background looper is already dead/quitting, post() returns false.
                    // Fallback to the main looper to guarantee the crash still gets reported.
                    Looper mainLooper = Looper.getMainLooper();
                    if (mLooper != mainLooper && mainLooper != null) {
                        posted = new Handler(mainLooper).post(crashRunnable);
                    }
                }
            }

            nativeDispose(mReceiverPtr, finalized);
            mReceiverPtr = 0;
        }

        mLooper = null;
        Reference.reachabilityFence(this);
    }

    /**
     * Called when an input event is received.
     * The recipient should process the input event and then call {@link #finishInputEvent}
     * to indicate whether the event was handled.  No new input events will be received
     * until {@link #finishInputEvent} is called.
     *
     * @param event The input event that was received.
     */
    @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
    public void onInputEvent(InputEvent event) {
        finishInputEvent(event, false);
    }

    /**
     * Called when the window focus has changed.
     *
     * @param hasFocus if true, the window associated with this input channel has just received
     *                 focus
     *                 if false, the window associated with this input channel has just lost focus
     * @param direction The direction of focus change, if applicable.
     */
    public void onFocusEvent(boolean hasFocus, @View.FocusDirection int direction) {
    }

    /**
     * Called when a Pointer Capture event is received.
     *
     * @param pointerCaptureEnabled if true, the window associated with this input channel has just
     *                              received Pointer Capture
     *                              if false, the window associated with this input channel has just
     *                              lost Pointer Capture
     * @see View#requestPointerCapture()
     * @see View#releasePointerCapture()
     */
    public void onPointerCaptureEvent(boolean pointerCaptureEnabled) {
    }

    /**
     * Called when a drag event is received, from native code.
     *
     * @param isExiting if false, the window associated with this input channel has just received
     *                 drag
     *                 if true, the window associated with this input channel has just lost drag
     */
    public void onDragEvent(boolean isExiting, float x, float y, int displayId, int inputSource,
            int metaState) {
    }

    /**
     * Called when the display for the window associated with the input channel has entered or
     * exited touch mode.
     *
     * @param inTouchMode {@code true} if the display showing the window associated with the
     *                    input channel entered touch mode or {@code false} if left touch mode
     */
    public void onTouchModeChanged(boolean inTouchMode) {
    }

    /**
     * Called when a batched input event is pending.
     *
     * The batched input event will continue to accumulate additional movement
     * samples until the recipient calls {@link #consumeBatchedInputEvents} or
     * an event is received that ends the batch and causes it to be consumed
     * immediately (such as a pointer up event).
     * @param source The source of the batched event.
     */
    public void onBatchedInputEventPending(int source) {
        consumeBatchedInputEvents(-1);
    }

    /**
     * Finishes an input event and indicates whether it was handled.
     * Must be called on the same Looper thread to which the receiver is attached.
     *
     * @param event The input event that was finished.
     * @param handled True if the event was handled.
     */
    public final void finishInputEvent(InputEvent event, boolean handled) {
        if (event == null) {
            throw new IllegalArgumentException("event must not be null");
        }
        if (mReceiverPtr == 0) {
            Log.w(TAG, "Attempted to finish an input event but the input event "
                    + "receiver has already been disposed.");
        } else {
            int index = mSeqMap.indexOfKey(event.getSequenceNumber());
            if (index < 0) {
                Log.w(TAG, "Attempted to finish an input event that is not in progress.");
            } else {
                int seq = mSeqMap.valueAt(index);
                mSeqMap.removeAt(index);
                nativeFinishInputEvent(mReceiverPtr, seq, handled);
            }
        }
        event.recycleIfNeededAfterDispatch();
    }

    /**
     * Consumes all pending batched input events.
     * Must be called on the same Looper thread to which the receiver is attached.
     *
     * This method forces all batched input events to be delivered immediately.
     * Should be called just before animating or drawing a new frame in the UI.
     *
     * @param frameTimeNanos The time in the {@link System#nanoTime()} time base
     * when the current display frame started rendering, or -1 if unknown.
     *
     * @return Whether a batch was consumed
     */
    public final boolean consumeBatchedInputEvents(long frameTimeNanos) {
        if (mReceiverPtr == 0) {
            Log.w(TAG, "Attempted to consume batched input events but the input event "
                    + "receiver has already been disposed.");
        } else {
            return nativeConsumeBatchedInputEvents(mReceiverPtr, frameTimeNanos);
        }
        return false;
    }

    protected final long getNativeFrameMetricsObserver() {
        return nativeGetFrameMetricsObserver(mReceiverPtr);
    }

    /**
     * @return Returns a token to identify the input channel.
     */
    public IBinder getToken() {
        if (mReceiverPtr == 0) {
            return null;
        }
        return nativeGetToken(mReceiverPtr);
    }

    // Called from native code.
    private static boolean dispatchFocusEvent(
            WeakReference<InputEventReceiver> weakReceiver, int seq, boolean hasFocus,
            int direction) {
        final InputEventReceiver receiver = weakReceiver.get();
        if (receiver == null || receiver.mReceiverPtr == 0) {
            return false;
        }
        receiver.onFocusEvent(hasFocus, direction);
        nativeFinishInputEvent(receiver.mReceiverPtr, seq, true);
        return true;
    }

    // Called from native code.
    private static boolean dispatchPointerCaptureEvent(
            WeakReference<InputEventReceiver> weakReceiver,
            int seq, boolean pointerCaptureEnabled) {
        final InputEventReceiver receiver = weakReceiver.get();
        if (receiver == null || receiver.mReceiverPtr == 0) {
            return false;
        }
        receiver.onPointerCaptureEvent(pointerCaptureEnabled);
        nativeFinishInputEvent(receiver.mReceiverPtr, seq, true);
        return true;
    }

    // Called from native code.
    private static boolean dispatchDragEvent(
            WeakReference<InputEventReceiver> weakReceiver,
            int seq, boolean isExiting, float x, float y, int displayId,
            int inputSource, int metaState) {
        final InputEventReceiver receiver = weakReceiver.get();
        if (receiver == null || receiver.mReceiverPtr == 0) {
            return false;
        }
        receiver.onDragEvent(isExiting, x, y, displayId, inputSource, metaState);
        nativeFinishInputEvent(receiver.mReceiverPtr, seq, true);
        return true;
    }

    // Called from native code.
    private static boolean dispatchTouchModeChanged(
            WeakReference<InputEventReceiver> weakReceiver, int seq, boolean inTouchMode) {
        final InputEventReceiver receiver = weakReceiver.get();
        if (receiver == null || receiver.mReceiverPtr == 0) {
            return false;
        }
        receiver.onTouchModeChanged(inTouchMode);
        nativeFinishInputEvent(receiver.mReceiverPtr, seq, true);
        return true;
    }

    // Called from native code.
    private static boolean dispatchBatchedInputEventPending(
            WeakReference<InputEventReceiver> weakReceiver, int source) {
        final InputEventReceiver receiver = weakReceiver.get();
        if (receiver == null || receiver.mReceiverPtr == 0) {
            return false;
        }
        receiver.onBatchedInputEventPending(source);
        return true;
    }

    // Called from native code.
    @SuppressWarnings("unused")
    private static boolean dispatchInputEvent(
            WeakReference<InputEventReceiver> weakReceiver, int seq, InputEvent event) {
        final InputEventReceiver receiver = weakReceiver.get();
        if (receiver == null || receiver.mReceiverPtr == 0) {
            return false;
        }
        receiver.mSeqMap.put(event.getSequenceNumber(), seq);
        receiver.onInputEvent(event);
        return true;
    }

    /**
     * Dump the state of this InputEventReceiver to the writer.
     * @param prefix the prefix (typically whitespace padding) to append in front of each line
     * @param writer the writer where the dump should be written
     */
    public void dump(String prefix, PrintWriter writer) {
        writer.println(prefix + getClass().getName());
        writer.println(prefix + " mSeqMap: " + mSeqMap);
        writer.println(prefix + " mReceiverPtr:\n" + nativeDump(mReceiverPtr, prefix + "  "));
    }
}
