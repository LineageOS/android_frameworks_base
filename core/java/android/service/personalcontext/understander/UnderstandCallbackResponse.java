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

package android.service.personalcontext.understander;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.PendingIntent;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Parcelable;
import android.service.personalcontext.destination.ContextDestination;
import android.service.personalcontext.embedded.IInsightVisualizer;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** Response data type for {@link IUnderstander#understand}. */
@Hide
public final class UnderstandCallbackResponse implements Parcelable {
    final Map<ContextDestination, ContextInsight> mInsights;
    private final @Nullable PendingIntent mFeedbackActivity;
    private final IBinder mVisualizerBinder;

    public UnderstandCallbackResponse(
            Map<ContextDestination, ContextInsight> insights,
            @Nullable PendingIntent feedbackActivity) {
        mInsights = insights != null ? insights : Collections.emptyMap();
        mFeedbackActivity = feedbackActivity;
        // TODO(b/534431572): plumb in binder once UnderstandResult is updated to take a visualizer
        //  binder
        mVisualizerBinder = null;
    }

    private UnderstandCallbackResponse(Parcel in) {
        mInsights = new HashMap<>();
        int size = in.readInt();
        for (int i = 0; i < size; i++) {
            mInsights.put(
                    in.readParcelable(null, ContextDestination.class),
                    in.readParcelable(null, ContextInsightWrapper.class).getContextInsight());
        }
        mFeedbackActivity = in.readParcelable(null, PendingIntent.class);
        mVisualizerBinder = in.readStrongBinder();
    }

    public static final Creator<UnderstandCallbackResponse> CREATOR =
            new Creator<>() {
                @Override
                public UnderstandCallbackResponse createFromParcel(Parcel in) {
                    return new UnderstandCallbackResponse(in);
                }

                @Override
                public UnderstandCallbackResponse[] newArray(int size) {
                    return new UnderstandCallbackResponse[size];
                }
            };

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mInsights.size());
        for (Map.Entry<ContextDestination, ContextInsight> entry : mInsights.entrySet()) {
            dest.writeParcelable(entry.getKey(), flags);
            dest.writeParcelable(new ContextInsightWrapper(entry.getValue()), flags);
        }
        dest.writeParcelable(mFeedbackActivity, flags);
        dest.writeStrongBinder(mVisualizerBinder);
    }

    public Map<ContextDestination, ContextInsight> getInsights() {
        return mInsights;
    }

    @Nullable
    public PendingIntent getFeedbackActivity() {
        return mFeedbackActivity;
    }

    @Nullable
    public IInsightVisualizer getVisualizerBinder() {
        return IInsightVisualizer.Stub.asInterface(mVisualizerBinder);
    }
}
