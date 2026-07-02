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
package com.android.ravenwood;

import com.android.ravenwood.common.SneakyThrow;

import org.objenesis.ObjenesisStd;
import org.objenesis.instantiator.ObjectInstantiator;

import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;

public class RavenwoodInetSocketAddress extends InetSocketAddress {

    private static final Field sHolderRef;
    private static final ObjectInstantiator<?> sHolderBuilder;

    static {
        try {
            sHolderRef = InetSocketAddress.class.getDeclaredField("holder");
            sHolderRef.setAccessible(true);

            var clz = Class.forName("java.net.InetSocketAddress$InetSocketAddressHolder");
            var objenesis = new ObjenesisStd();
            sHolderBuilder = objenesis.getInstantiatorOf(clz);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    public RavenwoodInetSocketAddress() {
        this(0);
        // To be more accurate to the libcore implementation, replace the holder field
        try {
            sHolderRef.set(this, sHolderBuilder.newInstance());
        } catch (IllegalAccessException e) {
            SneakyThrow.sneakyThrow(e);
        }
    }

    public RavenwoodInetSocketAddress(int port) {
        super(port);
    }

    public RavenwoodInetSocketAddress(InetAddress addr, int port) {
        super(addr, port);
    }

    public RavenwoodInetSocketAddress(String hostname, int port) {
        super(hostname, port);
    }
}
