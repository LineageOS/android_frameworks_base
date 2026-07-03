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

package com.android.emojirenderingtestapp;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Activity to test supplemental font loading.
 * It renders a single character specified by its hex codepoint passed via Intent extra.
 */
public class SupplementalFontTestActivity extends Activity {

    /**
     * Intent extra key for the hex codepoint of the character to render.
     * Expected format: Hexadecimal string (case-insensitive).
     * Examples:
     *   - "61" for 'a' (U+0061)
     *   - "EE00" for U+EE00
     */
    public static final String EXTRA_CODEPOINT = "extra_codepoint";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String text = "";
        String hexCodepoint = getIntent().getStringExtra(EXTRA_CODEPOINT);

        if (hexCodepoint != null && !hexCodepoint.isEmpty()) {
            try {
                // Parse the hex string to an integer codepoint
                int codepoint = Integer.parseInt(hexCodepoint, 16);
                text = new String(Character.toChars(codepoint));
            } catch (NumberFormatException e) {
                text = "Invalid Hex: " + hexCodepoint;
            }
        }

        LinearLayout container = new LinearLayout(this);
        TextView textView = new TextView(this);
        textView.setTypeface(Typeface.SANS_SERIF);
        textView.setText(text);
        textView.setTextSize(30);

        container.addView(textView);
        setContentView(container);
    }
}
