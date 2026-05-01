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

package android.app;

import android.content.Context;

/**
 * Class used to call methods from Context that calls
 * {@code ContextImpl.warnIfCallingFromSystemProcess}.
 *
 * <p><b>NOTE: </b>the line of {@code mContext} calls in this class must match the line in the enum.
 */
final class WarnsIfCallingFromSystemProcessCaller {

    private final Context mContext;

    WarnsIfCallingFromSystemProcessCaller(Context context) {
        mContext = context;
    }

    /**
     * Method that calls a concrete method on Context that calls another method on Context (which in
     * turn calls a method on ContextImpl that triggers {@code getNonContextCaller}).
     */
    void contextMethod() {
        try {
            mContext.sendBroadcastWithMultiplePermissions(null, null);
        } catch (Exception e) {
            // ignored
        }
    }

    /**
     * Method that calls an abstract method on Context that calls a method on ContextImpl that
     * triggers {@code getNonContextCaller}.
     */
    void contextImplMethod() {
        try {
            mContext.startActivity(null, null);
        } catch (Exception e) {
            // ignored
        }
    }

    /** Used to make sure that method doesn't warn twice - it used to... */
    void startActivityWithIntent() {
        try {
            mContext.startActivity(null);
        } catch (Exception e) {
            // ignored
        }
    }

    enum StackTraceWith {
        CONTEXT_METHOD("contextMethod", 41),
        CONTEXT_IMPL_METHOD("contextImplMethod", 53),
        START_ACTIVITY_WITH_INTENT("startActivityWithIntent", 62);

        private static final String CLASS_NAME =
                WarnsIfCallingFromSystemProcessCaller.class.getName();

        private final String mMethodName;
        private final int mLineNumber;

        StackTraceWith(String methodName, int lineNumber) {
            mMethodName = methodName;
            mLineNumber = lineNumber;
        }

        @Override
        public String toString() {
            return String.format("%s.%s:%d", CLASS_NAME, mMethodName, mLineNumber);
        }
    }
}
