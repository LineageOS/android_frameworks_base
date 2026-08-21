/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.display.config;

import android.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Supported display mode data. Display mode is uniquely identified by refreshRate-vsync pair
 */
public class SupportedModeData {
    public final float refreshRate;
    public final float vsyncRate;

    public SupportedModeData(float refreshRate, float vsyncRate) {
        this.refreshRate = refreshRate;
        this.vsyncRate = vsyncRate;
    }

    //equals() and hashCode() methods will be removed in a follow-up CL: b/546068518
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        SupportedModeData that = (SupportedModeData) o;
        return Float.compare(that.refreshRate, refreshRate) == 0
                && Float.compare(that.vsyncRate, vsyncRate) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(refreshRate, vsyncRate);
    }

    @Override
    public String toString() {
        return "SupportedModeData{"
                + "refreshRate= " + refreshRate
                + ", vsyncRate= " + vsyncRate
                + '}';
    }

    static List<SupportedModeData> load(@Nullable NonNegativeFloatToFloatMap configMap) {
        ArrayList<SupportedModeData> supportedModes = new ArrayList<>();
        if (configMap != null) {
            for (NonNegativeFloatToFloatPoint supportedMode : configMap.getPoint()) {
                supportedModes.add(new SupportedModeData(supportedMode.getFirst().floatValue(),
                        supportedMode.getSecond().floatValue()));
            }
        }
        return supportedModes;
    }
}
