/*
 * Copyright (c) 2014, The Linux Foundation. All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are
 * met:
 *     * Redistributions of source code must retain the above copyright
 *      notice, this list of conditions and the following disclaimer.
 *     * Redistributions in binary form must reproduce the above
 *       copyright notice, this list of conditions and the following
 *       disclaimer in the documentation and/or other materials provided
 *      with the distribution.
 *     * Neither the name of The Linux Foundation nor the names of its
 *      contributors may be used to endorse or promote products derived
 *       from this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED "AS IS" AND ANY EXPRESS OR IMPLIED
 * WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NON-INFRINGEMENT
 * ARE DISCLAIMED.  IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS
 * BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR
 * BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 * WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE
 * OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN
 * IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package com.android.server.display;

import android.content.Context;
import android.media.RemoteDisplay;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pWfdInfo;
import android.os.Handler;
import android.util.Slog;
import dalvik.system.PathClassLoader;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

class ExtendedRemoteDisplayHelper {
    private static final String TAG = "ExtendedRemoteDisplayHelper";
    private static final boolean DEBUG = false;

    private static final String WFD_COMMON_JAR = "/system_ext/framework/WfdCommon.jar";
    private static final String EXTDISP_WFD_CLASS = "com.qualcomm.wfd.ExtendedRemoteDisplay";

    // ExtendedRemoteDisplay class
    // ExtendedRemoteDisplay is an enhanced RemoteDisplay.
    // It has similar interface as RemoteDisplay class.
    private static Class sExtRemoteDisplayClass;

    // Method object for the API ExtendedRemoteDisplay.Listen
    // ExtendedRemoteDisplay.Listen has the same API signature as RemoteDisplay.Listen
    // except for an additional argument to pass the Context.
    private static Method sExtRemoteDisplayListen;

    // Method object for the API ExtendedRemoteDisplay.Listen taking the sink's WFD device info
    // and name, which tells whether the sink supports WFD R2.
    private static Method sExtRemoteDisplayListenWithDeviceInfo;

    // Set in the device info passed to ExtendedRemoteDisplay.Listen if the sink supports WFD R2.
    private static final int DEVICE_INFO_R2_SUPPORTED = 1 << 14;

    // Method Object for the API ExtendedRemoteDisplay.Dispose
    // ExtendedRemoteDisplay.Dispose follows the same API signature as RemoteDisplay.Dispose.
    private static Method sExtRemoteDisplayDispose;

    static {
        // Check availability of ExtendedRemoteDisplay runtime
        try {
            sExtRemoteDisplayClass = Class.forName(EXTDISP_WFD_CLASS);
        } catch (Throwable t) {
            if (DEBUG) {
                Slog.i(TAG, "ExtendedRemoteDisplay: failed to find on the boot classpath, " +
                    "checking for [" + WFD_COMMON_JAR + "]");
            }

            try {
                final PathClassLoader wfdCommonJarClassLoader = new PathClassLoader(
                        WFD_COMMON_JAR, ClassLoader.getSystemClassLoader());
                sExtRemoteDisplayClass = wfdCommonJarClassLoader.loadClass(EXTDISP_WFD_CLASS);
            } catch (Throwable anotherT) {
                Slog.i(TAG, "ExtendedRemoteDisplay: not available");
            }
        }

        if (sExtRemoteDisplayClass != null) {
            // If ExtendedRemoteDisplay is available find the methods
            Slog.i(TAG, "ExtendedRemoteDisplay: is available, finding methods");

            final Class listenArgs[] = { String.class, RemoteDisplay.Listener.class,
                    Handler.class, Context.class };
            try {
                sExtRemoteDisplayListen =
                        sExtRemoteDisplayClass.getDeclaredMethod("listen", listenArgs);
            } catch (Throwable t) {
                try {
                    sExtRemoteDisplayListen =
                            sExtRemoteDisplayClass.getMethod("listen", listenArgs);
                } catch (Throwable anotherT) {
                    Slog.i(TAG, "ExtendedRemoteDisplay.listen: not available");
                }
            }

            final Class listenWithDeviceInfoArgs[] = { String.class,
                    RemoteDisplay.Listener.class, Handler.class, Context.class, int.class,
                    String.class };
            try {
                sExtRemoteDisplayListenWithDeviceInfo =
                        sExtRemoteDisplayClass.getMethod("listen", listenWithDeviceInfoArgs);
            } catch (Throwable t) {
                Slog.i(TAG, "ExtendedRemoteDisplay.listen with device info: not available");
            }

            final Class disposeArgs[] = {};
            try {
                sExtRemoteDisplayDispose =
                        sExtRemoteDisplayClass.getDeclaredMethod("dispose", disposeArgs);
            } catch (Throwable t) {
                try {
                    sExtRemoteDisplayDispose =
                            sExtRemoteDisplayClass.getMethod("dispose", disposeArgs);
                } catch (Throwable anotherT) {
                    Slog.i(TAG, "ExtendedRemoteDisplay.dispose: not available");
                }
            }
        }
    }

    /**
     * Starts listening for displays to be connected on the specified interface.
     *
     * @param iface The interface address and port in the form "x.x.x.x:y".
     * @param listener The listener to invoke when displays are connected or disconnected.
     * @param handler The handler on which to invoke the listener.
     * @param context The current service context.
     *  */
    public static Object listen(String iface, RemoteDisplay.Listener listener,
            Handler handler, Context context) {
        return listen(iface, listener, handler, context, null);
    }

    /**
     * Starts listening for displays to be connected on the specified interface.
     *
     * @param iface The interface address and port in the form "x.x.x.x:y".
     * @param listener The listener to invoke when displays are connected or disconnected.
     * @param handler The handler on which to invoke the listener.
     * @param context The current service context.
     * @param device The sink to be connected, used to negotiate WFD R2 if it supports it.
     *  */
    public static Object listen(String iface, RemoteDisplay.Listener listener,
            Handler handler, Context context, WifiP2pDevice device) {
        Object extRemoteDisplay = null;
        if (DEBUG) Slog.i(TAG, "ExtendedRemoteDisplay.listen");

        if (sExtRemoteDisplayListen != null && sExtRemoteDisplayDispose != null) {
            try {
                final WifiP2pWfdInfo wfdInfo = device != null ? device.getWfdInfo() : null;
                if (sExtRemoteDisplayListenWithDeviceInfo != null && wfdInfo != null) {
                    int deviceInfo = wfdInfo.getDeviceInfo();
                    if (wfdInfo.isR2Supported()) {
                        deviceInfo |= DEVICE_INFO_R2_SUPPORTED;
                    }
                    extRemoteDisplay = sExtRemoteDisplayListenWithDeviceInfo.invoke(null,
                            iface, listener, handler, context, deviceInfo, device.deviceName);
                } else {
                    extRemoteDisplay = sExtRemoteDisplayListen.invoke(null,
                            iface, listener, handler, context);
                }
            } catch (InvocationTargetException e) {
                Slog.e(TAG, "ExtendedRemoteDisplay.listen: InvocationTargetException");
                Throwable cause = e.getCause();
                if (cause instanceof RuntimeException) {
                    throw (RuntimeException) cause;
                } else if (cause instanceof Error) {
                    throw (Error) cause;
                } else {
                    throw new RuntimeException(e);
                }
            } catch (IllegalAccessException e) {
                Slog.e(TAG, "ExtendedRemoteDisplay.listen: IllegalAccessException", e);
            }
        }
        return extRemoteDisplay;
    }

    /**
     * Disconnects the remote display and stops listening for new connections.
     */
    public static void dispose(Object extRemoteDisplay) {
        if (DEBUG) Slog.i(TAG, "ExtendedRemoteDisplay.dispose");
        try {
            sExtRemoteDisplayDispose.invoke(extRemoteDisplay);
        } catch (InvocationTargetException e) {
            Slog.e(TAG, "ExtendedRemoteDisplay.dispose: InvocationTargetException");
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            } else if (cause instanceof Error) {
                throw (Error) cause;
            } else {
                throw new RuntimeException(e);
            }
        } catch (IllegalAccessException e) {
            Slog.e(TAG, "ExtendedRemoteDisplay.dispose: IllegalAccessException", e);
        }
    }

    /**
     * Checks if ExtendedRemoteDisplay is available
     */
    public static boolean isAvailable() {
        return (sExtRemoteDisplayClass != null && sExtRemoteDisplayDispose != null &&
                sExtRemoteDisplayListen != null);
    }
}
