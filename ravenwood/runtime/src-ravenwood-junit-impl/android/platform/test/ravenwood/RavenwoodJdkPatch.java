/*
 * Copyright (C) 2024 The Android Open Source Project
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
package android.platform.test.ravenwood;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import android.util.Log;

import com.android.icu.util.ExtendedTimeZone;
import com.android.ravenwood.jdkpatch.OpenJdkWorkaround;

import org.apache.harmony.xml.parsers.DocumentBuilderFactoryImpl;

import java.io.FileDescriptor;
import java.lang.reflect.Method;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketImpl;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * Class to host APIs that exist in libcore, but not in standard JRE.
 */
public class RavenwoodJdkPatch {
    public static final InetAddress Inet6Address_ANY;
    public static final InetAddress Inet4Address_ANY;
    public static final InetAddress Inet6Address_LOOPBACK;
    public static final InetAddress Inet4Address_LOOPBACK;
    public static final InetAddress Inet4Address_ALL;
    private static final String SYSTEM_TAG = "System";

    /**
     * Implements DateFormat#is24Hour
     */
    public static Boolean DateFormat_is24Hour;

    static {
        try {
            Inet6Address_ANY = InetAddress.getByAddress("::", new byte[16]);
            Inet4Address_ANY = InetAddress.getByAddress("0.0.0.0", new byte[4]);
            Inet6Address_LOOPBACK = InetAddress.getByAddress("ip6-localhost",
                    new byte[] { 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1 });
            Inet4Address_LOOPBACK = InetAddress.getByAddress("localhost",
                    new byte[] { 127, 0, 0, 1 });
            Inet4Address_ALL = InetAddress.getByAddress("255.255.255.255",
                    new byte[] { (byte) 255, (byte) 255, (byte) 255, (byte) 255 });
        } catch (java.net.UnknownHostException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Implements FileDescriptor.getInt$()
     */
    public static int getInt$(FileDescriptor fd) {
        return OpenJdkWorkaround.getFdInt(fd);
    }

    /**
     * Implements FileDescriptor.setInt$(int)
     */
    public static void setInt$(FileDescriptor fd, int rawFd) {
        OpenJdkWorkaround.setFdInt(fd, rawFd);
    }

    /**
     * Implements FileDescriptor.release$()
     */
    public static FileDescriptor release$(FileDescriptor fd) {
        synchronized (fd) {
            int rawFd = OpenJdkWorkaround.getFdInt(fd);
            OpenJdkWorkaround.setFdInt(fd, -1);
            var newFd = new FileDescriptor();
            OpenJdkWorkaround.setFdInt(newFd, rawFd);
            return newFd;
        }
    }

    /**
     * Implements FileDescriptor.isSocket$()
     */
    public static boolean isSocket$(FileDescriptor fd) {
        try {
            StructStat st = Os.fstat(fd);
            return OsConstants.S_ISSOCK(st.st_mode);
        } catch (ErrnoException e) {
            return false;
        }
    }

    /**
     * Implements Socket.getFileDescriptor$()
     */
    public static FileDescriptor getFileDescriptor$(Socket socket) {
        return OpenJdkWorkaround.getSocketFileDescriptor(socket);
    }

    /**
     * Implements DatagramSocket.getFileDescriptor$()
     */
    public static FileDescriptor getFileDescriptor$(DatagramSocket socket) {
        return OpenJdkWorkaround.getSocketFileDescriptor(socket);
    }

    /**
     * Implements ServerSocket.getFileDescriptor$()
     */
    public static FileDescriptor getFileDescriptor$(ServerSocket socket) {
        return OpenJdkWorkaround.getSocketFileDescriptor(socket);
    }

    /**
     * Implements ServerSocket.getImpl()
     */
    public static SocketImpl getImpl(ServerSocket socket) {
        try {
            Method m = ServerSocket.class.getDeclaredMethod("getImpl");
            m.setAccessible(true);
            return (SocketImpl) m.invoke(socket);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Implements SocketImpl.getFD$()
     */
    public static FileDescriptor getFD$(SocketImpl impl) {
        return OpenJdkWorkaround.getFileDescriptorFromImpl(impl);
    }

    /**
     * Implements LinkedHashMap.eldest()
     */
    public static <K, V> Map.Entry<K, V> eldest(LinkedHashMap<K, V> map) {
        final var it = map.entrySet().iterator();
        return it.hasNext() ? it.next() : null;
    }

    /**
     * Implements Pattern.compile(String)
     *
     * ART always assumes UNICODE_CHARACTER_CLASS is set.
     */
    public static Pattern compilePattern(String regex) {
        return Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS);
    }

    /**
     * Implements Pattern.compile(String, int)
     *
     * ART always assumes UNICODE_CHARACTER_CLASS is set.
     */
    public static Pattern compilePattern(String regex, int flag) {
        return Pattern.compile(regex, flag | Pattern.UNICODE_CHARACTER_CLASS);
    }

    /**
     * Implements DocumentBuilderFactory.newInstance()
     */
    public static DocumentBuilderFactory newInstance() {
        return new DocumentBuilderFactoryImpl();
    }

    /**
     * Implements DocumentBuilderFactory.newInstance(String, ClassLoader)
     */
    public static DocumentBuilderFactory newInstance(String factoryClassName,
            ClassLoader classLoader) {
        return DocumentBuilderFactory.newInstance(factoryClassName, classLoader);
    }

    /**
     * Implements System.logE(String)
     */
    public static void logE(String message) {
        Log.e(SYSTEM_TAG, message);
    }

    /**
     * Implements System.logE(String, Throwable)
     */
    public static void logE(String message, Throwable th) {
        Log.e(SYSTEM_TAG, message, th);
    }

    /**
     * Implements System.logI(String)
     */
    public static void logI(String message) {
        Log.i(SYSTEM_TAG, message);
    }

    /**
     * Implements System.logI(String, Throwable)
     */
    public static void logI(String message, Throwable th) {
        Log.e(SYSTEM_TAG, message, th);
    }

    /**
     * Implements System.logW(String)
     */
    public static void logW(String message) {
        Log.w(SYSTEM_TAG, message);
    }

    /**
     * Implements System.logW(String, Throwable)
     */
    public static void logW(String message, Throwable th) {
        Log.e(SYSTEM_TAG, message, th);
    }

    /**
     * Implements InetAddress.getHostAddress()
     */
    public static String getHostAddress(InetAddress addr) {
        if (addr instanceof Inet6Address) {
            return OpenJdkWorkaround.formatIPv6Address(addr.getAddress());
        }
        return addr.getHostAddress();
    }

    /**
     * Implements Inet6Address.getHostAddress()
     */
    public static String getHostAddress(Inet6Address addr) {
        return getHostAddress((InetAddress) addr);
    }

    /**
     * Implements Inet4Address.getHostAddress()
     */
    public static String getHostAddress(Inet4Address addr) {
        return getHostAddress((InetAddress) addr);
    }

    /**
     * Implements java.text.DateFormat.set24HourTimePref(Boolean)
     */
    public static void set24HourTimePref(Boolean is24Hour) {
        DateFormat_is24Hour = is24Hour;
    }

    /**
     * Implements java.util.TimeZone.setDefault(TimeZone)
     */
    public static void setDefaultTimeZone(TimeZone zone) {
        TimeZone.setDefault(zone);
        ExtendedTimeZone.clearDefaultTimeZone();
    }
}
