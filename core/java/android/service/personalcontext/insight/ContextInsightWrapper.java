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

package android.service.personalcontext.insight;

import android.annotation.FlaggedApi;
import android.annotation.TestApi;
import android.os.Parcel;
import android.os.Parcelable;
import android.service.personalcontext.Flags;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** This class wraps a {@link ContextInsight} as a {@link Parcelable}. */
@TestApi
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class ContextInsightWrapper implements Parcelable {
    @NonNull private final ContextInsight mInsight;

    /** Construct a wrapper for the given {@link ContextInsight}. */
    public ContextInsightWrapper(@NonNull ContextInsight insight) {
        mInsight = insight;
    }

    /**
     * Utility method to unwrap a collection of {@link ContextInsightWrapper} into a list of {@link
     * ContextInsight}.
     */
    @NonNull
    public static List<ContextInsight> unwrapList(
            @NonNull Collection<ContextInsightWrapper> wrappers) {
        return unwrapInto(wrappers, new ArrayList<>());
    }

    /**
     * Utility method to unwrap a collection of {@link ContextInsightWrapper} into a list of a
     * specific {@link ContextInsight} subtype, performing runtime type validation on each element.
     */
    @NonNull
    public static <T extends ContextInsight> List<T> unwrapList(
            @NonNull Collection<ContextInsightWrapper> wrappers, @NonNull Class<T> clazz) {
        return unwrapInto(wrappers, new ArrayList<>(), clazz);
    }

    /**
     * Utility method to unwrap a collection of {@link ContextInsightWrapper} into a collection of
     * {@link ContextInsight}.
     */
    @NonNull
    public static <T extends Collection<ContextInsight>> T unwrapInto(
            @NonNull Collection<ContextInsightWrapper> wrappers, @NonNull T into) {
        for (ContextInsightWrapper wrapper : wrappers) {
            into.add(wrapper.getContextInsight());
        }
        return into;
    }

    /**
     * Utility method to unwrap a collection of {@link ContextInsightWrapper} into a collection of a
     * specific {@link ContextInsight} subtype, performing runtime type validation on each element.
     */
    @NonNull
    public static <T extends Collection<I>, I extends ContextInsight> T unwrapInto(
            @NonNull Collection<ContextInsightWrapper> wrappers,
            @NonNull T into,
            @NonNull Class<I> clazz) {
        for (ContextInsightWrapper wrapper : wrappers) {
            ContextInsight insight = wrapper.getContextInsight();
            if (!clazz.isInstance(insight)) {
                throw new IllegalArgumentException(
                        TextUtils.formatSimple(
                                "Expected insight of type %s but received %s",
                                clazz.getSimpleName(), insight.getClass().getSimpleName()));
            }
            into.add(clazz.cast(insight));
        }
        return into;
    }

    /**
     * Utility method to wrap a collection of {@link ContextInsight} into a list of {@link
     * ContextInsightWrapper}.
     */
    @NonNull
    public static List<ContextInsightWrapper> wrapList(
            @NonNull Collection<? extends ContextInsight> insights) {
        List<ContextInsightWrapper> list = new ArrayList<>();
        for (ContextInsight insight : insights) {
            list.add(new ContextInsightWrapper(insight));
        }
        return list;
    }

    /** Return the {@link ContextInsight} contained within this wrapper. */
    @NonNull
    public ContextInsight getContextInsight() {
        return mInsight;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        if (Flags.insightSerializationByParcel()) {
            mInsight.writeToParcel(dest, flags, true);
        } else {
            dest.writeBundle(mInsight.toBundle());
        }
    }

    @NonNull
    public static final Creator<ContextInsightWrapper> CREATOR =
            new Creator<>() {
                @Override
                public ContextInsightWrapper createFromParcel(@NonNull Parcel source) {
                    if (Flags.insightSerializationByParcel()) {
                        return new ContextInsightWrapper(ContextInsight.readFromParcel(source));
                    } else {
                        return new ContextInsightWrapper(
                                ContextInsight.createInsightFromBundle(source.readBundle()));
                    }
                }

                @Override
                public ContextInsightWrapper[] newArray(int size) {
                    return new ContextInsightWrapper[size];
                }
            };
}
