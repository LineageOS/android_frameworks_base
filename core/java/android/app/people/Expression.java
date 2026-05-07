/**
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.people;

import static com.android.internal.util.Preconditions.checkArgument;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.people.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Generic representation of an expression (logical, arithmetic, etc.).
 *
 * @hide
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
public final class Expression implements Parcelable {
    @Operator.Type private final int mOperator;
    @NonNull private final List<Operand> mOperands;
    private final boolean mReduce;

    private Expression(@NonNull Builder builder) {
        mOperator = builder.mOperator;
        mOperands = checkOperands(builder.mOperands);
        mReduce = builder.mReduce;
    }

    private Expression(@NonNull Parcel in) {
        mOperator = in.readInt();
        List<Operand> operands = new ArrayList<>();
        in.readTypedList(operands, Operand.CREATOR);
        mOperands = checkOperands(operands);
        mReduce = in.readBoolean();
    }

    @NonNull
    private static final List<Operand> checkOperands(@NonNull List<Operand> operands) {
        checkArgument(operands != null && !operands.isEmpty(), "operands cannot be null or empty");
        return Collections.unmodifiableList(operands);
    }

    /** Returns the operator of the expression. */
    @Operator.Type
    public int getOperator() {
        return mOperator;
    }

    /** Returns the operands of the expression. */
    @NonNull
    public List<Operand> getOperands() {
        return mOperands;
    }

    /** Returns whether to reduce to a single value using the operator (if applicable). */
    public boolean isReduce() {
        return mReduce;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o != null && o instanceof Expression other) {
            return mOperator == other.mOperator
                    && Objects.equals(mOperands, other.mOperands)
                    && mReduce == other.mReduce;
        }
        return false;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mOperator, mOperands, mReduce);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mOperator);
        dest.writeTypedList(mOperands, flags);
        dest.writeBoolean(mReduce);
    }

    @NonNull
    public static final Parcelable.Creator<Expression> CREATOR =
            new Parcelable.Creator<Expression>() {
                @Override
                public Expression createFromParcel(@NonNull Parcel in) {
                    return new Expression(in);
                }

                @Override
                public Expression[] newArray(int size) {
                    return new Expression[size];
                }
            };

    /**
     * Builder for {@link Expression}.
     *
     * @hide
     */
    @SystemApi
    @FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
    public static final class Builder {
        private final int mOperator;
        @NonNull private List<Operand> mOperands = Collections.emptyList();
        private boolean mReduce = false;

        /** Constructs a new {@link Builder} with the given operator. */
        public Builder(@Operator.Type int operator) {
            mOperator = operator;
        }

        /** Sets the operands of the list expression. */
        @NonNull
        public Builder setOperands(@NonNull List<Operand> operands) {
            mOperands = operands;
            return this;
        }

        /** Sets whether to reduce to a single value using the operator (if applicable). */
        @NonNull
        public Builder setReduce(boolean reduce) {
            mReduce = reduce;
            return this;
        }

        /** Builds a {@link Expression}. */
        @NonNull
        public Expression build() {
            return new Expression(this);
        }
    }
}
