/*
 * Copyright 2026 The Android Open Source Project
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

package android.service.personalcontext.embedded;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.graphics.Color;
import android.os.Bundle;
import android.service.personalcontext.Flags;
import android.view.View;

import java.util.Objects;

/** Data class containing the state of the client surface. */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class InsightVisualizerClientConfig {
    private final int mMaximumWidth;
    private final int mMaximumHeight;
    private final Color mBackgroundColor;
    private final Bundle mExtras;

    @Hide
    public InsightVisualizerClientConfig(
            int maximumWidth,
            int maximumHeight,
            @NonNull Color backgroundColor,
            @NonNull Bundle extras) {
        mMaximumWidth = maximumWidth;
        mMaximumHeight = maximumHeight;
        mBackgroundColor = Objects.requireNonNull(backgroundColor);
        mExtras = Objects.requireNonNull(extras);
    }

    /** Creates an instance of this class from an {@link InsightSurfaceClientInfo}. */
    @Hide
    @NonNull
    public static InsightVisualizerClientConfig from(@NonNull InsightSurfaceClientInfo info) {
        final int widthMode = View.MeasureSpec.getMode(info.getMeasureSpecWidth());
        final int heightMode = View.MeasureSpec.getMode(info.getMeasureSpecHeight());
        final int maxWidth =
                (widthMode == View.MeasureSpec.UNSPECIFIED)
                        ? 0
                        : View.MeasureSpec.getSize(info.getMeasureSpecWidth());
        final int maxHeight =
                (heightMode == View.MeasureSpec.UNSPECIFIED)
                        ? 0
                        : View.MeasureSpec.getSize(info.getMeasureSpecHeight());
        return new InsightVisualizerClientConfig(
                maxWidth, maxHeight, info.getBackgroundColor(), info.getExtras());
    }

    /**
     * Returns the maximum available width in pixels for the visualization to display in.
     *
     * <p>A value of {@code 0} indicates that there is no maximum width limit.
     */
    public int getMaximumWidth() {
        return mMaximumWidth;
    }

    /**
     * Returns the maximum available height in pixels for the visualization to display in.
     *
     * <p>A value of {@code 0} indicates that there is no maximum height limit.
     */
    public int getMaximumHeight() {
        return mMaximumHeight;
    }

    /**
     * Returns the background color of the client over which the embedded surface will be rendered.
     *
     * <p>The visualizer should use this color for any "empty" portions of the UI, such as the
     * corners outside a rounded chip. Otherwise, if the client application is displaying the
     * surface in z-below mode, those areas will display as black as the entire area reserved for
     * the surface is rendered solely by the visualizer.
     */
    @NonNull
    public Color getBackgroundColor() {
        return mBackgroundColor;
    }

    /**
     * Returns a bundle of extra data provided by the client app. This may contain client
     * configuration that is specific to this particular client.
     *
     * <p>This {@link Bundle} is meant only for theming information and can safely be ignored in
     * terms of semantics.
     */
    @NonNull
    public Bundle getExtras() {
        return new Bundle(mExtras);
    }
}
