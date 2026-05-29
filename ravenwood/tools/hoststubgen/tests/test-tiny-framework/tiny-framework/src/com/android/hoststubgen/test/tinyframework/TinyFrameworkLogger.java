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
package com.android.hoststubgen.test.tinyframework;

import java.util.List;

public class TinyFrameworkLogger {
    public static class LogEvent {
        public final String type; // "enter" or "exit"
        public final Class<?> clazz;
        public final Object obj;
        public final String method;
        public final String methodDesc;
        public final Object[] args;
        public final Object ret;
        public final Throwable th;

        public LogEvent(String type, Class<?> clazz, Object obj, String method, String methodDesc,
                Object[] args) {
            this.type = type;
            this.clazz = clazz;
            this.obj = obj;
            this.method = method;
            this.methodDesc = methodDesc;
            this.args = args;
            this.ret = null;
            this.th = null;
        }

        public LogEvent(String type, Class<?> clazz, Object obj, String method, String methodDesc,
                Object ret, Throwable th) {
            this.type = type;
            this.clazz = clazz;
            this.obj = obj;
            this.method = method;
            this.methodDesc = methodDesc;
            this.args = null;
            this.ret = ret;
            this.th = th;
        }
    }

    public static List<LogEvent> sEvents = null;
    private static long sToken = 12345;

    public static long enter(Class<?> clazz, Object obj, String method, String methodDesc,
            Object[] args) {
        if (sEvents != null) {
            sEvents.add(new LogEvent("enter", clazz, obj, method, methodDesc, args));
        }
        return sToken++;
    }

    public static void exit(long token, Class<?> clazz, Object obj, String method,
            String methodDesc, Object ret) {
        if (sEvents != null) {
            sEvents.add(new LogEvent("exit", clazz, obj, method, methodDesc, ret, null));
        }
    }

    public static void exit(long token, Class<?> clazz, Object obj, String method,
            String methodDesc, Object ret, Throwable th) {
        if (sEvents != null) {
            sEvents.add(new LogEvent("exit", clazz, obj, method, methodDesc, ret, th));
        }
    }
}
