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
package com.android.ravenwood.perfetto;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Utilities for verifying Perfetto traces in Ravenwood tests using PerfettoSQL.
 *
 * <p>Example:
 * <pre>{@code
 * // 1. Setup the session (config is a perfetto.protos.TraceConfig)
 * try (var session = new PerfettoTrace.Session(true, config.toByteArray())) {
 *     // 2. Emit trace events
 *     PerfettoTrace.instant(category, "frame").emit();
 *
 *     // 3. Close session and verify the trace
 *     byte[] traceBytes = session.close();
 *     RavenwoodPerfettoTraceVerifier.assertQueryEquals(traceBytes,
 *             "SELECT name FROM slice ORDER BY ts;",
 *             """
 *             "name"
 *             "frame"
 *             """);
 * }
 * }</pre>
 */
public final class RavenwoodPerfettoTraceVerifier {

    /** Result of a query: headers and stringified rows. */
    public static final class Result {
        private final List<String> mHeaders;
        private final List<List<String>> mRows;
        private final String mRawCsv;

        Result(List<String> headers, List<List<String>> rows, String rawCsv) {
            mHeaders = List.copyOf(headers);
            mRows = List.copyOf(rows);
            mRawCsv = rawCsv;
        }

        /** Returns the column names. */
        public List<String> headers() {
            return mHeaders;
        }

        /** Returns the stringified rows. */
        public List<List<String>> rows() {
            return mRows;
        }

        /** Returns the CSV-formatted result. */
        public String csv() {
            return mRawCsv;
        }
    }

    private RavenwoodPerfettoTraceVerifier() {}

    /** Dumps the trace bytes to the given path. Returns the absolute path. */
    public static Path dumpTrace(byte[] traceBytes, Path path) {
        try {
            Files.write(path, traceBytes);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write trace to " + path, e);
        }
        return path.toAbsolutePath();
    }

    /** Runs the SQL query against the trace and returns the result. */
    public static Result runQuery(byte[] traceBytes, String sql) {
        try (TraceProcessor tp = new TraceProcessor()) {
            tp.parse(traceBytes);
            try (QueryResult r = tp.executeQuery(ensureTrailingSemicolon(sql))) {
                return collect(r);
            }
        }
    }

    /**
     * Asserts that the query result matches the expected CSV output.
     * Normalizes whitespace before comparison.
     */
    public static void assertQueryEquals(byte[] traceBytes, String sql, String expectedCsv) {
        final Result result = runQuery(traceBytes, sql);
        final String actual = normalize(result.csv());
        final String expected = normalize(expectedCsv);
        if (!actual.equals(expected)) {
            throw new AssertionError(
                    "PerfettoSQL query result mismatch.\n"
                            + "SQL:\n" + sql + "\n"
                            + "Expected:\n" + indent(expected, "  ")
                            + "\nActual:\n" + indent(actual, "  "));
        }
    }

    private static Result collect(QueryResult cursor) {
        final int columnCount = cursor.columnCount();
        final List<String> headers = new ArrayList<>(columnCount);
        for (int i = 0; i < columnCount; i++) headers.add(cursor.columnName(i));

        final List<List<String>> rows = new ArrayList<>();
        final StringBuilder csv = new StringBuilder(256);
        csv.append(quoteRow(headers));
        while (cursor.next()) {
            final List<String> row = new ArrayList<>(columnCount);
            for (int i = 0; i < columnCount; i++) {
                final Object value = cursor.get(i);
                row.add(value == null ? "[NULL]" : value.toString());
            }
            rows.add(row);
            csv.append('\n').append(quoteRow(row));
        }
        return new Result(headers, rows, csv.toString());
    }

    // Mirrors trace_processor_shell's default CSV output: every cell wrapped
    // in double quotes, embedded quotes doubled (RFC 4180), comma separators.
    private static String quoteRow(List<String> cells) {
        final StringBuilder sb = new StringBuilder(cells.size() * 16);
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append('"');
            final String cell = cells.get(i);
            for (int j = 0; j < cell.length(); j++) {
                final char c = cell.charAt(j);
                if (c == '"') sb.append('"').append('"');
                else sb.append(c);
            }
            sb.append('"');
        }
        return sb.toString();
    }

    private static String ensureTrailingSemicolon(String sql) {
        final String trimmed = sql.strip();
        return trimmed.endsWith(";") ? trimmed : trimmed + ";";
    }

    private static String normalize(String s) {
        final List<String> lines = new ArrayList<>();
        for (String line : s.split("\\R", -1)) {
            lines.add(line.stripTrailing());
        }
        int end = lines.size();
        while (end > 0 && lines.get(end - 1).isEmpty()) end--;
        return String.join("\n", lines.subList(0, end));
    }

    private static String indent(String text, String prefix) {
        final StringBuilder sb = new StringBuilder(text.length() + 16);
        for (String line : text.split("\\R", -1)) {
            sb.append(prefix).append(line).append('\n');
        }
        return sb.toString();
    }
}
