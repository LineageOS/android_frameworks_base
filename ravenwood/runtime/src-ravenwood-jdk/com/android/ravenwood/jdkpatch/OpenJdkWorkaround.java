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
package com.android.ravenwood.jdkpatch;

import java.io.FileDescriptor;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

import jdk.internal.access.JavaIOFileDescriptorAccess;
import jdk.internal.access.SharedSecrets;
import sun.misc.Signal;

public class OpenJdkWorkaround {

    // @GuardedBy("sAddressMap")
    private static final Map<Object, Long> sAddressMap = new WeakHashMap<>();
    // @GuardedBy("sAddressMap")
    private static long sCurrentAddress = 1;

    private static final JavaIOFileDescriptorAccess sAccess =
            SharedSecrets.getJavaIOFileDescriptorAccess();

    public static void setFdInt(FileDescriptor fd, int fdInt) {
        sAccess.set(fd, fdInt);
    }

    public static int getFdInt(FileDescriptor fd) {
        return sAccess.get(fd);
    }

    public static void closeFd(FileDescriptor fd) throws IOException {
        sAccess.close(fd);
    }

    public static long addressOf(Object o) {
        synchronized (sAddressMap) {
            Long address = sAddressMap.get(o);
            if (address == null) {
                address = sCurrentAddress++;
                sAddressMap.put(o, address);
            }
            return address;
        }
    }

    public static <T> T fromAddress(long address) {
        synchronized (sAddressMap) {
            for (var e : sAddressMap.entrySet()) {
                if (e.getValue() == address) {
                    return (T) e.getKey();
                }
            }
        }
        return null;
    }

    public static void registerSignalHandler(String signal, Runnable handler) {
        Signal.handle(new Signal(signal), sig -> handler.run());
    }

    /**
     * @param socket either a {@link java.net.Socket}, {@link java.net.DatagramSocket},
     *               or {@link java.net.ServerSocket}
     * @return the underlying {@link FileDescriptor}
     */
    public static FileDescriptor getSocketFileDescriptor(Object socket) {
        // 1. Try getChannel()
        try {
            Method getChannel = socket.getClass().getMethod("getChannel");
            Object channel = getChannel.invoke(socket);
            if (channel != null) {
                Method getFD = channel.getClass().getDeclaredMethod("getFD");
                getFD.setAccessible(true);
                FileDescriptor fd = (FileDescriptor) getFD.invoke(channel);
                if (fd != null) {
                    return fd;
                }
            }
        } catch (ReflectiveOperationException e) {
            // Ignore
        }

        // 2. Try legacy getImpl().fd (with hierarchy search and delegate support)
        return getFileDescriptorLegacy(socket);
    }

    private static FileDescriptor getFileDescriptorLegacy(Object socket) {
        try {
            Field implField = findField(socket.getClass(), "impl");
            if (implField != null) {
                implField.setAccessible(true);
                Object impl = implField.get(socket);
                if (impl != null) {
                    return getFileDescriptorFromImpl(impl);
                }
            }
        } catch (Exception e) {
            // Ignore
        }

        try {
            Field delegateField = findField(socket.getClass(), "delegate");
            if (delegateField != null) {
                delegateField.setAccessible(true);
                Object delegate = delegateField.get(socket);
                if (delegate != null) {
                    return getSocketFileDescriptor(delegate);
                }
            }
        } catch (Exception e) {
            // Ignore
        }
        return null;
    }

    public static FileDescriptor getFileDescriptorFromImpl(Object impl) {
        if (impl == null) return null;

        // If it is a delegating impl, get the delegate
        try {
            Field delegateField = findField(impl.getClass(), "delegate");
            if (delegateField != null) {
                delegateField.setAccessible(true);
                Object delegate = delegateField.get(impl);
                if (delegate != null) {
                    return getFileDescriptorFromImpl(delegate); // Recursive
                }
            }
        } catch (Exception e) {
            // Ignore
        }

        // Get fd from the impl itself
        try {
            Field f = findField(impl.getClass(), "fd");
            if (f != null) {
                f.setAccessible(true);
                return (FileDescriptor) f.get(impl);
            }
        } catch (Exception e) {
            // Ignore
        }
        return null;
    }

    private static Field findField(Class<?> clazz, String name) {
        while (clazz != null) {
            try {
                return clazz.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                clazz = clazz.getSuperclass();
            }
        }
        return null;
    }

    /**
     * Formats an IPv6 address into its textual representation, applying Android-specific
     * rules for IPv4-compatible and IPv4-mapped addresses, and RFC 5952 zero-compression
     * for standard IPv6 addresses.
     * <p>
     * This implementation is required to pass InetAddressUtilsTest.
     * Verify with `atest CtsLibcoreTestCasesRavenwood:libcore.libcore.net.InetAddressUtilsTest`.
     *
     * @param address the 16-byte IPv6 address
     * @return the formatted string representation of the address
     */
    public static String formatIPv6Address(byte[] address) {
        if (isIPv4CompatibleIPv6Address(address)) {
            return "::" + (address[12] & 0xFF) + "." + (address[13] & 0xFF) + "."
                    + (address[14] & 0xFF) + "." + (address[15] & 0xFF);
        }
        if (isIPv4MappedIPv6Address(address)) {
            return "::ffff:" + (address[12] & 0xFF) + "." + (address[13] & 0xFF) + "."
                    + (address[14] & 0xFF) + "." + (address[15] & 0xFF);
        }
        return formatStandardIPv6Address(address);
    }

    /**
     * Formats a standard IPv6 address into its textual representation, applying RFC 5952
     * zero-compression to shorten the longest run of zero hextets.
     *
     * @param address the 16-byte IPv6 address
     * @return the formatted string representation of the standard IPv6 address
     */
    private static String formatStandardIPv6Address(byte[] address) {
        int longestRunStart = -1;
        int longestRunLen = 0;
        int currentRunStart = -1;
        int currentRunLen = 0;

        int[] hextets = new int[8];
        for (int i = 0; i < 8; i++) {
            hextets[i] = ((address[i * 2] & 0xFF) << 8) | (address[i * 2 + 1] & 0xFF);
        }

        for (int i = 0; i < 8; i++) {
            if (hextets[i] == 0) {
                if (currentRunStart == -1) {
                    currentRunStart = i;
                    currentRunLen = 1;
                } else {
                    currentRunLen++;
                }
                if (currentRunLen > longestRunLen) {
                    longestRunLen = currentRunLen;
                    longestRunStart = currentRunStart;
                }
            } else {
                currentRunStart = -1;
                currentRunLen = 0;
            }
        }

        if (longestRunLen <= 1) {
            longestRunStart = -1;
            longestRunLen = 0;
        }

        StringBuilder sb = new StringBuilder(39);
        int i = 0;
        while (i < 8) {
            if (i == longestRunStart) {
                sb.append("::");
                i += longestRunLen;
                continue;
            }
            sb.append(Integer.toHexString(hextets[i]));
            i++;
            if (i < 8 && i != longestRunStart) {
                sb.append(":");
            }
        }
        return sb.toString();
    }

    /**
     * Checks if the given 16-byte IPv6 address is an IPv4-compatible IPv6 address
     * (where the first 96 bits are zero, excluding the loopback and unspecified addresses).
     *
     * @param address the 16-byte IPv6 address
     * @return true if the address is IPv4-compatible, false otherwise
     */
    private static boolean isIPv4CompatibleIPv6Address(byte[] address) {
        for (int i = 0; i < 12; i++) {
            if (address[i] != 0) {
                return false;
            }
        }
        if (address[12] == 0 && address[13] == 0 && address[14] == 0) {
            if (address[15] == 0 || address[15] == 1) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks if the given 16-byte IPv6 address is an IPv4-mapped IPv6 address
     * (where the first 80 bits are zero, followed by 16 bits of 1s (0xffff)).
     *
     * @param address the 16-byte IPv6 address
     * @return true if the address is IPv4-mapped, false otherwise
     */
    private static boolean isIPv4MappedIPv6Address(byte[] address) {
        for (int i = 0; i < 10; i++) {
            if (address[i] != 0) {
                return false;
            }
        }
        return address[10] == (byte) 0xFF && address[11] == (byte) 0xFF;
    }
}
