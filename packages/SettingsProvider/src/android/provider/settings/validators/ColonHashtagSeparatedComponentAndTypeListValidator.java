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

package android.provider.settings.validators;

import static android.provider.settings.validators.SettingsValidators.COMPONENT_NAME_VALIDATOR;

import android.annotation.Hide;
import android.annotation.Nullable;
import android.text.TextUtils;

/**
 * Validates a list of components and their types separated by a hashtag.
 * The list elements are separated by colons.
 */
@Hide
public final class ColonHashtagSeparatedComponentAndTypeListValidator extends ListValidator {

    public ColonHashtagSeparatedComponentAndTypeListValidator() {
        super(":");
    }

    @Override
    public boolean validate(@Nullable String value) {
        if (value == null || value.isEmpty()) {
            return true;
        }
        return super.validate(value);
    }

    @Override
    protected boolean isEntryValid(@Nullable String entry) {
        return entry != null;
    }

    @Override
    protected boolean isItemValid(@Nullable String item) {
        if (TextUtils.isEmpty(item)) {
            return false;
        }
        String[] parts = item.split("#");
        if (parts.length != 2) {
            return false;
        }
        if (!COMPONENT_NAME_VALIDATOR.validate(parts[0])) {
            return false;
        }
        try {
            Integer.parseInt(parts[1]);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
