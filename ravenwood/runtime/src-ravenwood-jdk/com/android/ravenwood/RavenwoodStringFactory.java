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

import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Host-side replacement for {@link java.lang.StringFactory}.
 * Redirected by JdkPatchVisitor.
 */
public final class RavenwoodStringFactory {
    private RavenwoodStringFactory() {
    }

    public static String newEmptyString() {
        return "";
    }

    public static String newStringFromBytes(byte[] data) {
        return new String(data);
    }

    public static String newStringFromBytes(byte[] data, byte coder) {
        // In Android, CODER_LATIN1 is 0, CODER_UTF16 is 1.
        return new String(data, coder == 0 ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_16);
    }

    public static String newStringFromUtf16Bytes(byte[] data, int offset, int charCount) {
        return new String(data, offset * 2, charCount * 2, StandardCharsets.UTF_16);
    }

    public static String newStringFromBytes(byte[] data, int high) {
        return new String(data, high);
    }

    public static String newStringFromBytes(byte[] data, int offset, int byteCount) {
        return new String(data, offset, byteCount);
    }

    public static String newStringFromBytes(byte[] data, int high, int offset, int byteCount) {
        return new String(data, high, offset, byteCount);
    }

    public static String newStringFromBytes(byte[] data, int offset, int byteCount,
            String charsetName) throws UnsupportedEncodingException {
        return new String(data, offset, byteCount, charsetName);
    }

    public static String newStringFromBytes(byte[] data, String charsetName)
            throws UnsupportedEncodingException {
        return new String(data, charsetName);
    }

    public static String newStringFromBytes(byte[] data, int offset, int byteCount,
            Charset charset) {
        return new String(data, offset, byteCount, charset);
    }

    public static String newStringFromBytes(byte[] data, Charset charset) {
        return new String(data, charset);
    }

    public static String newStringFromChars(char[] data) {
        return new String(data);
    }

    public static String newStringFromChars(char[] data, int offset, int charCount) {
        return new String(data, offset, charCount);
    }

    public static String newStringFromString(String toCopy) {
        return new String(toCopy);
    }

    public static String newStringFromUtf8Bytes(byte[] data, int offset, int byteCount) {
        return new String(data, offset, byteCount, StandardCharsets.UTF_8);
    }

    public static String newStringFromStringBuffer(StringBuffer stringBuffer) {
        return new String(stringBuffer);
    }

    public static String newStringFromCodePoints(int[] codePoints, int offset, int count) {
        return new String(codePoints, offset, count);
    }

    public static String newStringFromStringBuilder(StringBuilder stringBuilder) {
        return stringBuilder.toString();
    }
}
