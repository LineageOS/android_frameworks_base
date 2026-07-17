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

package com.android.server.am;

import android.util.Slog;

import com.android.internal.annotations.VisibleForTesting;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Helper class to read and parse PMGD configuration.
 */
class PmgdConfigReader {
    private static final String TAG = "PmgdConfigReader";

    /**
     * The location of the PMGD configuration file.
     */
    static final String PMGD_CONFIG_PATH = "/vendor/etc/pmgd/config.json";

    /**
     * A single watched process is identified by its UID and its name.
     */
    record WatchedProcess(int uid, String name) {}

    /**
     * Reads the default PMGD configuration file and returns the list of watched processes.
     */
    static List<WatchedProcess> readPmgdProcesses() {
        return readPmgdProcesses(PMGD_CONFIG_PATH);
    }

    /**
     * Reads the PMGD configuration file and returns the list of target processes.
     *
     * @param path The path to the PMGD configuration file.
     * @return A list of watched processes, or an empty list if the file does not exist or cannot
     * be parsed.
     */
    @VisibleForTesting
    static List<WatchedProcess> readPmgdProcesses(String path) {
        ArrayList<WatchedProcess> processes = new ArrayList<>();
        if (path == null) {
            return processes;
        }
        File file = new File(path);
        if (!file.exists()) {
            Slog.i(TAG, "PMGD config file not found: " + path);
            return processes;
        }
        try {
            String jsonStr = Files.readString(file.toPath());
            JSONObject jsonObj = new JSONObject(jsonStr);
            if (jsonObj.has("targets")) {
                JSONArray targets = jsonObj.getJSONArray("targets");
                for (int i = 0; i < targets.length(); i++) {
                    JSONObject target = targets.getJSONObject(i);
                    if (target.has("target_cmd") && target.has("uid")) {
                        processes.add(new WatchedProcess(target.getInt("uid"),
                                        target.getString("target_cmd")));
                    }
                }
            }
        } catch (IOException | JSONException e) {
            Slog.e(TAG, "Failed to parse PMGD config: " + path, e);
            // Erase any collected information.  It is not trustworthy.
            processes.clear();
        }
        return processes;
    }
}
