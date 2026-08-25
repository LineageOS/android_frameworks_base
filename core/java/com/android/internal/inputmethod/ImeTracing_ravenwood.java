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
package com.android.internal.inputmethod;

import android.util.proto.ProtoOutputStream;
import android.view.inputmethod.InputMethodManager;

import java.io.PrintWriter;

public class ImeTracing_ravenwood {
    static ImeTracing getInstanceInner() {
        return new NoopImeTracing();
    }

    private static class NoopImeTracing extends ImeTracing {
        @Override
        public void addToBuffer(ProtoOutputStream proto, int source) {
        }

        @Override
        public void triggerClientDump(String where, InputMethodManager immInstance,
                byte[] icProto) {
        }

        @Override
        public void triggerServiceDump(String where, ServiceDumper dumper, byte[] icProto) {
        }

        @Override
        public void triggerManagerServiceDump(String where, ServiceDumper dumper) {
        }

        @Override
        public void startTrace(PrintWriter pw) {
        }

        @Override
        public void stopTrace(PrintWriter pw) {
        }
    }
}
