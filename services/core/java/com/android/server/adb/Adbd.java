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
package com.android.server.adb;

import android.debug.AdbTransportType;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.adb.AdbDebuggingManager.AdbDebuggingHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Optional;

/** Manages the lifecycle of the adbd daemon and the AdbDebuggingThread. */
class Adbd {
    private static final String TAG = "AdbDebuggingManager";

    /** Adb native daemon. */
    static final String ADBD = "adbd";

    // Blocking call that will return only when adbd has been detected to be running.
    static native void waitForAdbdRunning();

    /** Command to start native service. */
    private static final String CTL_START = "ctl.start";

    /** Command to stop native service. */
    private static final String CTL_STOP = "ctl.stop";

    void start() {
        SystemProperties.set(CTL_START, ADBD);
    }

    void stop() {
        SystemProperties.set(CTL_STOP, ADBD);
    }

    @VisibleForTesting
    static class AdbDebuggingThread extends Thread {
        private static final int BUFFER_SIZE = 65536;
        private static final String ADBD_SOCKET = "adbd";

        private LocalSocket mSocket;
        private OutputStream mOutputStream;
        private InputStream mInputStream;
        private Handler mHandler;

        private boolean mConnected = false;

        @VisibleForTesting
        AdbDebuggingThread() {
            super(TAG);
        }

        @VisibleForTesting
        void setHandler(Handler handler) {
            mHandler = handler;
        }

        @Override
        public void run() {
            Slog.d(TAG, "Entering AdbDebuggingThread");
            while (true) {
                try {
                    Slog.d(TAG, "Checking if adbd is running...");
                    waitForAdbdRunning();
                    Slog.d(TAG, "adbd is running. Proceeding to open socket.");

                    synchronized (this) {
                        mConnected = false;
                        openSocketLocked();
                        mConnected = true;
                    }

                    Slog.d(TAG, "Socket connected. Listening to socket.");
                    listenToSocket();
                    Slog.d(TAG, "listenToSocket() returned normally. adbd might have stopped.");
                } catch (Exception e) {
                    /* Don't loop too fast if adbd dies, before init restarts it */
                    SystemClock.sleep(1000);
                }
            }
        }

        synchronized boolean isConnected() {
            return mConnected;
        }

        private void openSocketLocked() throws IOException {
            try {
                LocalSocketAddress address =
                        new LocalSocketAddress(ADBD_SOCKET, LocalSocketAddress.Namespace.RESERVED);
                mInputStream = null;

                Slog.d(TAG, "Creating socket");
                mSocket = new LocalSocket(LocalSocket.SOCKET_SEQPACKET);
                mSocket.connect(address);

                mOutputStream = mSocket.getOutputStream();
                mInputStream = mSocket.getInputStream();
                mHandler.sendEmptyMessage(AdbDebuggingHandler.MSG_ADBD_SOCKET_CONNECTED);
            } catch (IOException ioe) {
                Slog.e(TAG, "adbd_auth domain socket unavailable: " + ioe);
                closeSocketLocked();
                throw ioe;
            }
        }

        private void listenToSocket() throws IOException {
            try {
                byte[] buffer = new byte[BUFFER_SIZE];
                while (true) {
                    int count = mInputStream.read(buffer);
                    // if less than 2 bytes are read the if statements below will throw an
                    // IndexOutOfBoundsException.
                    if (count < 2) {
                        Slog.w(TAG, "Read failed with count " + count);
                        break;
                    }

                    // These messages are send from AdbdAuthContext::SendPacket
                    // in frameworks/native/libs/adbd_auth/adbd_auth.cpp
                    AdbdMessage msgParser = new AdbdMessage(buffer);
                    Optional<String> messageType = msgParser.readType();
                    if (messageType.isEmpty()) {
                        continue;
                    }

                    Slog.d(TAG, "Recv packet: " + messageType.get());

                    // TODO, convert all these tests to check with messageType.
                    if (buffer[0] == 'P' && buffer[1] == 'K') {
                        // PK adbauth.AdbdAuthPacketRequestAuthorization
                        String key = new String(Arrays.copyOfRange(buffer, 2, count));
                        Slog.d(TAG, "Received public key: " + key);
                        Message msg =
                                mHandler.obtainMessage(AdbDebuggingHandler.MESSAGE_ADB_CONFIRM);
                        msg.obj = key;
                        mHandler.sendMessage(msg);
                    } else if (buffer[0] == 'D' && buffer[1] == 'C') {
                        // DC adbauth.AdbdAuthPacketDisconnected
                        String key = new String(Arrays.copyOfRange(buffer, 2, count));
                        Slog.d(TAG, "Received disconnected message: " + key);
                        Message msg =
                                mHandler.obtainMessage(AdbDebuggingHandler.MESSAGE_ADB_DISCONNECT);
                        msg.obj = key;
                        mHandler.sendMessage(msg);
                    } else if (buffer[0] == 'C' && buffer[1] == 'K') {
                        // CK adbauth.AdbdAuthPacketAuthenticated
                        String key = new String(Arrays.copyOfRange(buffer, 2, count));
                        Slog.d(TAG, "Received connected key message: " + key);
                        Message msg =
                                mHandler.obtainMessage(
                                        AdbDebuggingHandler.MESSAGE_ADB_CONNECTED_KEY);
                        msg.obj = key;
                        mHandler.sendMessage(msg);
                    } else if (buffer[0] == 'W' && buffer[1] == 'E') {
                        // WE adbauth.AdbdPacketTlsDeviceConnected
                        byte transportType = buffer[2];
                        String key = new String(Arrays.copyOfRange(buffer, 3, count));
                        switch (transportType) {
                            case AdbTransportType.USB -> {
                                Slog.d(TAG, "Received USB TLS connected key message: " + key);
                                Message msg =
                                        mHandler.obtainMessage(
                                                AdbDebuggingHandler.MESSAGE_ADB_CONNECTED_KEY);
                                msg.obj = key;
                                mHandler.sendMessage(msg);
                            }
                            case AdbTransportType.WIFI -> {
                                Slog.d(TAG, "Received WIFI TLS connected key message: " + key);
                                Message msg =
                                        mHandler.obtainMessage(
                                                AdbDebuggingHandler.MSG_WIFI_DEVICE_CONNECTED);
                                msg.obj = key;
                                mHandler.sendMessage(msg);
                            }
                            case AdbTransportType.VSOCK ->
                                    Slog.e(TAG, "AdbTransportType.VSOCK is not yet supported here");
                            default ->
                                    Slog.e(
                                            TAG,
                                            "Got unknown transport type from adbd ("
                                                    + transportType
                                                    + ")");
                        }
                    } else if (buffer[0] == 'W' && buffer[1] == 'F') {
                        // WF adbauth.AdbdPacketTlsDeviceDisconnected
                        byte transportType = buffer[2];
                        String key = new String(Arrays.copyOfRange(buffer, 3, count));
                        switch (transportType) {
                            case AdbTransportType.USB -> {
                                Slog.d(TAG, "Received USB TLS disconnect message: " + key);
                                Message msg =
                                        mHandler.obtainMessage(
                                                AdbDebuggingHandler.MESSAGE_ADB_DISCONNECT);
                                msg.obj = key;
                                mHandler.sendMessage(msg);
                            }
                            case AdbTransportType.WIFI -> {
                                Slog.d(TAG, "Received WIFI TLS disconnect key message: " + key);
                                Message msg =
                                        mHandler.obtainMessage(
                                                AdbDebuggingHandler.MSG_WIFI_DEVICE_DISCONNECTED);
                                msg.obj = key;
                                mHandler.sendMessage(msg);
                            }
                            case AdbTransportType.VSOCK ->
                                    Slog.e(TAG, "AdbTransportType.VSOCK is not yet supported here");
                            default ->
                                    Slog.e(
                                            TAG,
                                            "Got unknown transport type from adbd ("
                                                    + transportType
                                                    + ")");
                        }
                    } else if (buffer[0] == 'T' && buffer[1] == 'P') {
                        // TP adbauth.AdbdPacketTlsServerPort
                        if (count < 4) {
                            Slog.e(TAG, "Bad TP message length " + count);
                            break;
                        }
                        ByteBuffer bytes = ByteBuffer.wrap(buffer, 2, 2);
                        bytes.order(ByteOrder.LITTLE_ENDIAN);

                        int port = bytes.getShort() & 0xFFFF;
                        Slog.d(TAG, "Received tls port=" + port);
                        Message msg =
                                mHandler.obtainMessage(
                                        port > 0
                                                ? AdbDebuggingHandler.MSG_SERVER_CONNECTED
                                                : AdbDebuggingHandler.MSG_SERVER_DISCONNECTED);
                        msg.obj = port;
                        mHandler.sendMessage(msg);
                    } else if (messageType.get().equals(AdbdMessage.REGISTER_SERVICE)) {
                        Optional<String> instanceName = msgParser.readU8String();
                        if (instanceName.isEmpty()) {
                            continue;
                        }

                        Optional<String> serviceType = msgParser.readU8String();
                        if (serviceType.isEmpty()) {
                            continue;
                        }

                        Optional<Integer> port = msgParser.readU16();
                        if (port.isEmpty()) {
                            continue;
                        }

                        Bundle bundle = new Bundle();
                        bundle.putString("instanceName", instanceName.get());
                        bundle.putString("serviceType", serviceType.get());
                        bundle.putInt("port", port.get());

                        mHandler.sendMessage(
                                Message.obtain(
                                        mHandler,
                                        AdbDebuggingHandler.MSG_REGISTER_SERVICE,
                                        bundle));
                    } else if (messageType.get().equals(AdbdMessage.UNREGISTER_SERVICE)) {
                        Optional<String> instanceName = msgParser.readU8String();
                        if (instanceName.isEmpty()) {
                            continue;
                        }

                        Optional<String> serviceType = msgParser.readU8String();
                        if (serviceType.isEmpty()) {
                            continue;
                        }

                        Bundle bundle = new Bundle();
                        bundle.putString("instanceName", instanceName.get());
                        bundle.putString("serviceType", serviceType.get());
                        mHandler.sendMessage(
                                Message.obtain(
                                        mHandler,
                                        AdbDebuggingHandler.MSG_UNREGISTER_SERVICE,
                                        bundle));
                    } else {
                        Slog.e(TAG, "Skipping unknown message type: " + messageType.get());
                    }
                }
            } finally {
                synchronized (this) {
                    closeSocketLocked();
                }
            }
        }

        private void closeSocketLocked() {
            Slog.d(TAG, "Closing socket");
            try {
                if (mOutputStream != null) {
                    mOutputStream.close();
                    mOutputStream = null;
                }
            } catch (IOException e) {
                Slog.e(TAG, "Failed closing output stream: " + e);
            }

            try {
                if (mSocket != null) {
                    mSocket.close();
                    mSocket = null;
                }
            } catch (IOException ex) {
                Slog.e(TAG, "Failed closing socket: " + ex);
            }
            mHandler.sendEmptyMessage(AdbDebuggingHandler.MSG_ADBD_SOCKET_DISCONNECTED);
        }

        // TODO: Change the name of this method. This is not always a response. It should be called
        // sendMessage.
        void sendResponse(String msg) {
            synchronized (this) {
                Slog.d(TAG, "Send packet " + msg);
                if (mOutputStream != null) {
                    try {
                        mOutputStream.write(msg.getBytes());
                    } catch (IOException ex) {
                        Slog.e(TAG, "Failed to write response:", ex);
                    }
                }
            }
        }
    }
}
