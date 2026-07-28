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

package com.android.platform.test.ravenwood.ravenrunner;

import org.junit.internal.builders.IgnoredClassRunner;
import org.junit.runner.Description;
import org.junit.runner.JUnitCore;
import org.junit.runner.Result;
import org.junit.runner.Runner;
import org.junit.runner.notification.Failure;
import org.junit.runner.notification.RunListener;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.annotation.Annotation;
import java.util.HashMap;
import java.util.Map;

public class SubprocessRunner {

    /**
     * Main entry point for the subprocess runner.
     */
    public static void main(String[] args) {
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            System.err.println("Uncaught exception in thread " + thread.getName() + ":");
            throwable.printStackTrace();
            System.exit(10);
        });
        if (args.length < 4 || !"-c".equals(args[2])) {
            System.err.println("Usage: SubprocessRunner <module-name> "
                    + "<class-name>[#method-name]|--process-reuse -c <pipe-file>");
            System.exit(1);
        }

        String moduleName = args[0];
        String classOrMode = args[1];
        String pipeFile = args[3];
        boolean isProcessReuse = "--process-reuse".equals(classOrMode);

        if (isProcessReuse) {
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(pipeFile));
                    BufferedReader reader = new BufferedReader(new InputStreamReader(System.in))) {
                sendEvent(writer, String.format(
                        "{\"event\":\"process-start\", \"module\":\"%s\"}", moduleName));
                String line;
                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.isEmpty()) {
                        continue;
                    }
                    String command = getJsonKeyValue(line, "command");
                    if ("exit".equals(command)) {
                        break;
                    } else if ("run".equals(command)) {
                        String className = getJsonKeyValue(line, "class");
                        String methodName = getJsonKeyValue(line, "method");
                        runSingleTest(moduleName, className, methodName, writer, true);
                    } else {
                        System.err.println("Unknown stdin command: " + line);
                    }
                }
                sendEvent(writer, String.format(
                        "{\"event\":\"process-finish\", \"module\":\"%s\"}", moduleName));
                System.exit(0);
            } catch (IOException e) {
                System.err.println("IO Error in process reuse mode: " + e.getMessage());
                System.exit(1);
            }
        } else {
            String className = classOrMode;
            String methodName = null;
            if (classOrMode.contains("#")) {
                String[] parts = classOrMode.split("#");
                className = parts[0];
                methodName = parts[1];
            }
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(pipeFile))) {
                runSingleTest(moduleName, className, methodName, writer, false);
                System.exit(0);
            } catch (IOException e) {
                System.err.println("IO Error writing to pipe: " + e.getMessage());
                System.exit(1);
            }
        }
    }

    static boolean shouldSkipClass(Runner runner) {
        if (runner instanceof IgnoredClassRunner) {
            // Class is ignored.
            return true;
        }

        // If the test class description has any annotation whose class name starts with
        // "ClassIgnored", we also skip this test.
        // This is to handle @DisabledOnRavenwood cleanly. Without this logic, we'd still execute
        // the test class and have its method throws AssumptionFailedException,
        // which would show up as "skipped" in the test result, which is noisy.
        // We treat it as if the class is ignored, in which case it won't show up in the result.
        //
        // See more on b/462198969.
        Description desc = runner.getDescription();
        if (desc != null && desc.getAnnotations() != null) {
            for (Annotation annot : desc.getAnnotations()) {
                if (annot != null
                        && annot.annotationType().getSimpleName().startsWith("ClassIgnored")) {
                    return true;
                }
            }
        }

        return false;
    }

    private static void runSingleTest(String moduleName, String className, String methodName,
            BufferedWriter writer, boolean suppressProcessEvents) {
        try {
            Class<?> testClass = Class.forName(className, false,
                    SubprocessRunner.class.getClassLoader());
            JUnitCore core = new JUnitCore();
            core.addListener(new SubprocessRunListener(moduleName, className, writer,
                    suppressProcessEvents));

            org.junit.runner.Request request;
            if (methodName != null && !methodName.isEmpty() && !"null".equals(methodName)) {
                request = org.junit.runner.Request.method(testClass, methodName);
            } else {
                request = org.junit.runner.Request.aClass(testClass);
            }

            Runner runner = request.getRunner();
            if (shouldSkipClass(runner)) {
                if (!suppressProcessEvents) {
                    sendEvent(writer, String.format(
                            "{\"event\":\"process-start\", \"module\":\"%s\"}", moduleName));
                }
                sendEvent(writer, String.format(
                        "{\"event\":\"class-start\", \"module\":\"%s\", \"class\":\"%s\"}",
                        moduleName, className));
                sendEvent(writer, String.format(
                        "{\"event\":\"class-finish\", \"module\":\"%s\", \"class\":\"%s\"}",
                        moduleName, className));
                if (!suppressProcessEvents) {
                    sendEvent(writer, String.format(
                            "{\"event\":\"process-finish\", \"module\":\"%s\"}", moduleName));
                }
                return;
            }

            core.run(runner);
        } catch (ClassNotFoundException e) {
            System.err.println("Class not found: " + className);
            if (suppressProcessEvents) {
                sendEvent(writer, String.format(
                        "{\"event\":\"class-start\", \"module\":\"%s\", \"class\":\"%s\"}",
                        moduleName, className));
                sendEvent(writer, String.format(
                        "{\"event\":\"test-start\", \"module\":\"%s\", \"class\":\"%s\", "
                        + "\"method\":\"initializationError\"}",
                        moduleName, className));
                sendEvent(writer, String.format(
                        "{\"event\":\"test-finish\", \"module\":\"%s\", \"class\":\"%s\", "
                        + "\"method\":\"initializationError\", \"result\":\"failure\", "
                        + "\"stack\":\"Class not found: %s\"}",
                        moduleName, className, SubprocessRunListener.escapeJson(className)));
                sendEvent(writer, String.format(
                        "{\"event\":\"class-finish\", \"module\":\"%s\", \"class\":\"%s\"}",
                        moduleName, className));
            } else {
                System.exit(1);
            }
        }
    }

    private static void sendEvent(BufferedWriter writer, String eventJson) {
        try {
            writer.write(eventJson);
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            System.err.println("Failed to write event: " + e.getMessage());
        }
    }

    private static String getJsonKeyValue(String json, String key) {
        String searchKey = "\"" + key + "\":\"";
        int start = json.indexOf(searchKey);
        if (start == -1) {
            return null;
        }
        start += searchKey.length();
        int end = start;
        while (end < json.length()) {
            end = json.indexOf("\"", end);
            if (end == -1) {
                break;
            }
            int backslashes = 0;
            for (int i = end - 1; i >= start; i--) {
                if (json.charAt(i) == '\\') {
                    backslashes++;
                } else {
                    break;
                }
            }
            if (backslashes % 2 == 0) {
                break; // Not escaped
            }
            end++; // Skip the escaped quote
        }
        if (end == -1) {
            return null;
        }
        return json.substring(start, end);
    }

    private static class SubprocessRunListener extends RunListener {
        private final String mModuleName;
        private final String mClassName;
        private final BufferedWriter mWriter;
        private final boolean mSuppressProcessEvents;
        private final Map<Description, Failure> mFailures = new HashMap<>();
        private final Map<Description, Failure> mAssumptionFailures = new HashMap<>();

        SubprocessRunListener(String moduleName, String className, BufferedWriter writer,
                boolean suppressProcessEvents) {
            mModuleName = moduleName;
            mClassName = className;
            mWriter = writer;
            mSuppressProcessEvents = suppressProcessEvents;
        }

        private void sendEvent(String eventJson) {
            SubprocessRunner.sendEvent(mWriter, eventJson);
        }

        @Override
        public void testRunStarted(Description description) {
            if (!mSuppressProcessEvents) {
                sendEvent(String.format(
                        "{\"event\":\"process-start\", \"module\":\"%s\"}", mModuleName));
            }
            sendEvent(String.format(
                    "{\"event\":\"class-start\", \"module\":\"%s\", \"class\":\"%s\"}",
                    mModuleName, mClassName));
        }

        @Override
        public void testRunFinished(Result result) {
            sendEvent(String.format(
                    "{\"event\":\"class-finish\", \"module\":\"%s\", \"class\":\"%s\"}",
                    mModuleName, mClassName));
            if (!mSuppressProcessEvents) {
                sendEvent(String.format(
                        "{\"event\":\"process-finish\", \"module\":\"%s\"}", mModuleName));
            }
        }

        @Override
        public void testStarted(Description description) {
            sendEvent(String.format(
                    "{\"event\":\"test-start\", \"module\":\"%s\", \"class\":\"%s\", "
                    + "\"method\":\"%s\"}",
                    mModuleName, mClassName, description.getMethodName()));
        }

        @Override
        public void testFinished(Description description) {
            if (mFailures.containsKey(description)) {
                Failure failure = mFailures.get(description);
                String stack = getStackTrace(failure.getException());
                sendEvent(String.format(
                        "{\"event\":\"test-finish\", \"module\":\"%s\", \"class\":\"%s\", "
                        + "\"method\":\"%s\", \"result\":\"failure\", \"stack\":\"%s\"}",
                        mModuleName, mClassName, description.getMethodName(), escapeJson(stack)));
            } else if (mAssumptionFailures.containsKey(description)) {
                sendEvent(String.format(
                        "{\"event\":\"test-finish\", \"module\":\"%s\", \"class\":\"%s\", "
                        + "\"method\":\"%s\", \"result\":\"skip\"}",
                        mModuleName, mClassName, description.getMethodName()));
            } else {
                sendEvent(String.format(
                        "{\"event\":\"test-finish\", \"module\":\"%s\", \"class\":\"%s\", "
                        + "\"method\":\"%s\", \"result\":\"pass\"}",
                        mModuleName, mClassName, description.getMethodName()));
            }
        }

        @Override
        public void testFailure(Failure failure) {
            mFailures.put(failure.getDescription(), failure);
            System.err.println("STACKTRACE:");
            failure.getException().printStackTrace(System.err);
        }

        @Override
        public void testAssumptionFailure(Failure failure) {
            mAssumptionFailures.put(failure.getDescription(), failure);
        }

        @Override
        public void testIgnored(Description description) {
            // Ignored tests don't call testStarted/testFinished, so we send both here
            sendEvent(String.format(
                    "{\"event\":\"test-start\", \"module\":\"%s\", \"class\":\"%s\", "
                    + "\"method\":\"%s\"}",
                    mModuleName, mClassName, description.getMethodName()));
            sendEvent(String.format(
                    "{\"event\":\"test-finish\", \"module\":\"%s\", \"class\":\"%s\", "
                    + "\"method\":\"%s\", \"result\":\"skip\"}",
                    mModuleName, mClassName, description.getMethodName()));
        }

        private static String getStackTrace(Throwable t) {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            t.printStackTrace(pw);
            return sw.toString();
        }

        private static String escapeJson(String s) {
            if (s == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                switch (ch) {
                    case '"':
                        sb.append("\\\"");
                        break;
                    case '\\':
                        sb.append("\\\\");
                        break;
                    case '\b':
                        sb.append("\\b");
                        break;
                    case '\f':
                        sb.append("\\f");
                        break;
                    case '\n':
                        sb.append("\\n");
                        break;
                    case '\r':
                        sb.append("\\r");
                        break;
                    case '\t':
                        sb.append("\\t");
                        break;
                    default:
                        if ((ch >= '\u0000' && ch <= '\u001F')
                                || (ch >= '\u007F' && ch <= '\u009F')
                                || (ch >= '\u2000' && ch <= '\u20FF')) {
                            String ss = Integer.toHexString(ch);
                            sb.append("\\u");
                            for (int k = 0; k < 4 - ss.length(); k++) {
                                sb.append('0');
                            }
                            sb.append(ss.toUpperCase());
                        } else {
                            sb.append(ch);
                        }
                }
            }
            return sb.toString();
        }
    }
}
