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

package com.android.server.theming;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;

public class HardwareColorRule implements TestRule {
    public String color = "";
    public String[] options = {"*|TONAL_SPOT|#00FF00"};
    public boolean isTesting = false;
    public final SystemPropertiesReader sysPropReader;

    public HardwareColorRule() {
        sysPropReader = new SystemPropertiesReader() {
            @NonNull
            @Override
            public String get(@NonNull String key, @Nullable String def) {
                return color;
            }
        };
    }

    @Override
    public Statement apply(Statement base, Description description) {
        HardwareColors hardwareColors = description.getTestClass().getAnnotation(
                HardwareColors.class);
        if (hardwareColors == null) {
            hardwareColors = description.getAnnotation(HardwareColors.class);
        }

        if (hardwareColors != null) {
            color = hardwareColors.color();
            options = hardwareColors.options();
            isTesting = true;
        }
        return base;
    }

    @Override
    public String toString() {
        JSONObject obj = new JSONObject();

        try {
            obj.append("color", color);
            JSONArray optionsArray = new JSONArray();
            for (String option : options) {
                optionsArray.put(option);
            }
            obj.append("options", optionsArray);
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }
}
