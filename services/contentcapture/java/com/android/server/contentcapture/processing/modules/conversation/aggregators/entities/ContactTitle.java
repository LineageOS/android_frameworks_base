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

package com.android.server.contentcapture.processing.modules.conversation.aggregators.entities;

import android.annotation.Nullable;

import java.util.Objects;

/**
 * Holds contactName and title used to compute whether the conversation is an individual chat.
 * This is an immutable value class.
 */
public final class ContactTitle {

    private final String mContactName;
    private final String mTitle;

    private ContactTitle(Builder builder) {
        this.mContactName = builder.mContactName;
        this.mTitle = builder.mTitle;
    }

  /** Gets the contact name. */
    public String contactName() {
        return mContactName;
    }

  /** Gets the title. */
    public String title() {
        return mTitle;
    }

  /** Creates a new {@link Builder} instance. */
    public static Builder builder() {
        return new Builder();
    }

  /** Creates a Builder instance initialized with the current ContactTitle's values. */
    public Builder toBuilder() {
        return new Builder().setContactName(this.mContactName).setTitle(this.mTitle);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ContactTitle)) {
            return false;
        }
        ContactTitle that = (ContactTitle) o;
        return mContactName.equals(that.mContactName) && mTitle.equals(that.mTitle);
    }


    @Override
    public int hashCode() {
        return Objects.hash(mContactName, mTitle);
    }

    @Override
    public String toString() {
        return "ContactTitle{}";
    }

  /** Builder for creating {@link ContactTitle} instances. */
    public static final class Builder {
        @Nullable private String mContactName;
        @Nullable private String mTitle;

        /** Sets the contact name. */
        public Builder setContactName(String value) {
            this.mContactName = Objects.requireNonNull(value);
            return this;
        }

        /** Sets the conversation title. */
        public Builder setTitle(String value) {
            this.mTitle = Objects.requireNonNull(value);
            return this;
        }

        /** Builds the {@link ContactTitle} instance. */
        public ContactTitle build() {
            Objects.requireNonNull(mContactName, "ContactName is required");
            Objects.requireNonNull(mTitle, "Title is required");
            return new ContactTitle(this);
        }
    }
}
