/*
 * Copyright (C) 2025 The Android Open Source Project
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

import com.android.ravenwood.common.SneakyThrow;

import java.lang.reflect.Field;
import java.nio.charset.Charset;
import java.util.Arrays;

/**
 * Adds a new constructor that accept a new boolean argument.
 */
public abstract class CharsetEncoder extends java.nio.charset.CharsetEncoder {

    private static final Field sReplacementRef;

    static {
        try {
            sReplacementRef = java.nio.charset.CharsetEncoder.class.getDeclaredField("replacement");
            sReplacementRef.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * {@inheritDoc}
     */
    protected CharsetEncoder(Charset cs, float averageBytesPerChar,
            float maxBytesPerChar) {
        super(cs, averageBytesPerChar, maxBytesPerChar);
    }

    /**
     * {@inheritDoc}
     */
    protected CharsetEncoder(Charset cs, float averageBytesPerChar, float maxBytesPerChar,
            byte[] replacement) {
        super(cs, averageBytesPerChar, maxBytesPerChar, replacement);
    }

    /**
     * If trusted is true, bypass the replaceWith call as replacement might not be valid.
     */
    protected CharsetEncoder(Charset cs, float averageBytesPerChar, float maxBytesPerChar,
            byte[] replacement, boolean trusted) {
        super(cs, averageBytesPerChar, maxBytesPerChar);
        if (trusted) {
            setReplacement(replacement);
        } else {
            replaceWith(replacement);
        }
    }

    /**
     * Setting the replacement field without calling replaceWith.
     */
    private void setReplacement(byte[] replacement) {
        try {
            sReplacementRef.set(this, Arrays.copyOf(replacement, replacement.length));
        } catch (ReflectiveOperationException e) {
            SneakyThrow.sneakyThrow(e);
        }
    }

    /**
     * This method does not exist on Android, so we make it no-op on the host side.
     */
    @Override
    public boolean isLegalReplacement(byte[] repl) {
        return true;
    }
}
