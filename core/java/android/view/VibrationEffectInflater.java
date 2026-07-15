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

package android.view;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.content.Context;
import android.content.res.XmlResourceParser;
import android.os.VibrationEffect;
import android.os.vibrator.Flags;
import android.os.vibrator.persistence.VibrationXmlParser;
import com.android.internal.util.XmlUtils;

import java.io.IOException;
import java.util.Objects;

/**
 * Instantiates {@link VibrationEffect} objects from Android XML resources.
 */
@FlaggedApi(Flags.FLAG_VIBRATION_XML_APIS_V2)
public final class VibrationEffectInflater {

    private final Context mContext;

    private VibrationEffectInflater(Context context) {
        mContext = context;
    }

    /**
     * Obtains the {@link VibrationEffectInflater} associated with the given context.
     *
     * @param context The context to access resources.
     * @return The {@link VibrationEffectInflater} instance.
     */
    @NonNull
    @FlaggedApi(Flags.FLAG_VIBRATION_XML_APIS_V2)
    public static VibrationEffectInflater from(@NonNull Context context) {
        Objects.requireNonNull(context);
        return new VibrationEffectInflater(context);
    }

    /**
     * Inflates a {@link VibrationEffect} from an Android XML resource containing a
     * vibration pattern (e.g., stored inside {@code res/xml/}).
     *
     * <p>For dynamic vibration patterns, see {@link VibrationEffect#parseFromXml}.
     *
     * @param resId The resource ID containing the vibration XML pattern.
     * @return Parsed {@link VibrationEffect}.
     * @throws InflateException If there's an inflation error.
     */
    @NonNull
    @FlaggedApi(Flags.FLAG_VIBRATION_XML_APIS_V2)
    public VibrationEffect inflate(@androidx.annotation.XmlRes int resId) {
        XmlResourceParser parser = mContext.getResources().getXml(resId);
        try {
            return VibrationXmlParser.parseVibrationEffect(XmlUtils.makeTyped(parser));
        } catch (IOException e) {
            throw new InflateException("Error inflating vibration XML", e);
        } finally {
            parser.close();
        }
    }
}
