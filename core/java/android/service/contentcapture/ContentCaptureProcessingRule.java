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
package android.service.contentcapture;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Log;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Represents a general Content Capture processing configuration rule.
 *
 * <p>Subclasses implement specific fields for different processing domains.
 */
@SystemApi
@SuppressLint("ParcelNotFinal")
@FlaggedApi(android.view.contentcapture.flags.Flags.FLAG_ENABLE_CONTENT_CAPTURE_PROCESSING_SERVICE)
public abstract class ContentCaptureProcessingRule implements Parcelable {
    private static final String TAG = "CCProcessingRule";

    /** Rule applying to conversational features, such as message intent extraction. */
    public static final int TYPE_CONVERSATION_RULE = 1;

    /** Rule applying to memory processing features, such as recent view hints. */
    public static final int TYPE_MEMORY_RECENT_VIEW_RULE = 2;

    /** Rule applying to memory processing features, such as user input hints. */
    public static final int TYPE_MEMORY_USER_INPUT_RULE = 3;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(
            prefix = {"TYPE_"},
            value = {
                TYPE_CONVERSATION_RULE,
                TYPE_MEMORY_RECENT_VIEW_RULE,
                TYPE_MEMORY_USER_INPUT_RULE
            })
    public @interface RuleType {}

    private final @RuleType int mType;

    /** Base constructor invoked by subclasses. */
    @Hide
    protected ContentCaptureProcessingRule(@RuleType int type) {
        mType = type;
    }

    @RuleType
    int getType() {
        return mType;
    }

    /** Subclasses must write their distinct payload fields here. */
    @Hide
    protected abstract void writeToParcelImpl(@NonNull Parcel dest, int flags);

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mType);
        writeToParcelImpl(dest, flags);
    }

    @NonNull
    public static final Creator<ContentCaptureProcessingRule> CREATOR =
            new Creator<ContentCaptureProcessingRule>() {
                @Nullable
                @Override
                public ContentCaptureProcessingRule createFromParcel(Parcel in) {
                    int type = in.readInt();
                    // Subclasses will register their own unparceling logic here.
                    switch (type) {
                        case TYPE_MEMORY_RECENT_VIEW_RULE:
                            return new MemoryRecentViewRule(in);
                        case TYPE_MEMORY_USER_INPUT_RULE:
                            return new MemoryUserInputRule(in);
                        case TYPE_CONVERSATION_RULE:
                            return new ConversationRule(in);
                        default:
                            Log.w(
                                    TAG,
                                    "Unparceling for specific rule types not yet mapped: " + type);
                            throw new IllegalArgumentException("Unsupported rule type: " + type);
                    }
                }

                @Override
                public ContentCaptureProcessingRule[] newArray(int size) {
                    return new ContentCaptureProcessingRule[size];
                }
            };

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ContentCaptureProcessingRule that = (ContentCaptureProcessingRule) o;
        return mType == that.mType;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mType);
    }
}
