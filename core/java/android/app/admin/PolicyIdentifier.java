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

package android.app.admin;

import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING;
import static android.app.admin.flags.Flags.FLAG_POLICY_STREAMLINING_APPLICATION_POLICY;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;

import com.android.internal.annotations.VisibleForTesting;

/**
 * Represents a type safe identifier for a policy. Use it as a key for {@link
 * DevicePolicyManager#setPolicy setPolicy} and related APIs.
 *
 * <p>Policies should be structured as:
 *
 * <pre>{@code
 * {@literal @}TypePolicyDefinition
 * private static final PolicyIdentifier<Type> POLICY_NAME =
 *     new SimplePolicyIdentifier<>("POLICY_NAME");
 * }</pre>
 *
 * <p>Currently policy definitions are restricted to the {@code android.app.admin.policy} namespace.
 * This restriction might be lifted in the future.
 *
 * @param <T> Represents the type of the value that is associated with this identifier.
 */
@FlaggedApi(FLAG_POLICY_STREAMLINING)
public class PolicyIdentifier<T> {
    private final String mId;

    /**
     * Create an instance of PolicyIdentifier. Should only be used to create the static definitions
     * in the {@code android.app.admin.policy} namespace.
     *
     * <p><b>This API should only be invoked to create the static policy definitions inside the
     * android.app.admin.policy namespace. Nobody else should invoke this constructor!</b>
     */
    @Hide
    public PolicyIdentifier(@NonNull String id) {
        this.mId = id;
    }

    /**
     * Create an instance of PolicyIdentifier for testing purposes. This must NOT be used in any
     * real production code.
     *
     * @deprecated Use {@link SimplePolicyIdentifier#createForTesting(String)} instead.
     */
    @NonNull
    @VisibleForTesting
    @Deprecated
    public static <U> PolicyIdentifier<U> createForTesting(@NonNull String id) {
        return SimplePolicyIdentifier.createForTesting(id);
    }

    /**
     * Get the string representation of this identifier.
     *
     * @return The string representation of this identifier
     */
    @Hide
    @NonNull
    public String getId() {
        return mId;
    }

    /**
     * Represents a type safe identifier for a generic policy that can be set on the device or a
     * specific user, but which cannot be set on a per-application basis.
     *
     * @param <T> Represents the type of the value that is associated with this identifier.
     */
    @FlaggedApi(FLAG_POLICY_STREAMLINING_APPLICATION_POLICY)
    public static final class SimplePolicyIdentifier<T> extends PolicyIdentifier<T> {
        @Hide
        public SimplePolicyIdentifier(@NonNull String id) {
            super(id);
        }

        /**
         * Create an instance of SimplePolicyIdentifier for testing purposes. This must NOT be used
         * in any real production code.
         */
        @NonNull
        @VisibleForTesting
        public static <U> SimplePolicyIdentifier<U> createForTesting(@NonNull String id) {
            return new SimplePolicyIdentifier<U>(id);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof SimplePolicyIdentifier)) return false;
            var that = (SimplePolicyIdentifier<?>) o;
            return getId().equals(that.getId());
        }

        @Override
        public int hashCode() {
            return getId().hashCode();
        }

        @Override
        @NonNull
        public String toString() {
            return getId();
        }
    }
}
