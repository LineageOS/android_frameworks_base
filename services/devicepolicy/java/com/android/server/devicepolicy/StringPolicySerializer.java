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

package com.android.server.devicepolicy;

import android.annotation.NonNull;
import android.app.admin.StringPolicyValue;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import java.io.IOException;
import java.util.Objects;

public final class StringPolicySerializer implements PolicySerializer<String> {
    private static final String ATTR_VALUE = "value";

    @Override
    public void saveToXml(TypedXmlSerializer serializer, @NonNull String value) throws IOException {
        Objects.requireNonNull(value);
        serializer.attribute(/* namespace= */ null, ATTR_VALUE, value);
    }

    @NonNull
    @Override
    public StringPolicyValue readFromXml(TypedXmlPullParser parser) {
        return new StringPolicyValue(parser.getAttributeValue(/* namespace= */ null, ATTR_VALUE));
    }

    @Override
    public StringPolicyValue makePolicyValue(String value) {
        return new StringPolicyValue(value);
    }
}
