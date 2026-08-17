/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.os;

import android.annotation.Hide;
import android.annotation.Nullable;
import android.util.ArrayMap;

import java.util.ArrayList;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * A helper that deduplicates specific object types written to a Parcel to reduce kernel overhead
 * and payload size.
 *
 * <p>Use the {@link Builder} to configure which types (Binders, String8, String16) should be
 * deduplicated.
 *
 * <p>Deduplication introduces a small overhead:
 * <ul>
 *   <li><b>Size:</b> 4 bytes extra (an index marker) for each unique value written to the parcel.
 *   <li><b>Performance:</b> CPU and memory overhead for tracking written/read values in a cache
 *       to detect duplicates.
 * </ul>
 * Consequently, deduplication should be selectively enabled only for fields that are likely
 * to contain repeated values across objects in the parcel, and disabled for fields where values
 * are mostly unique to minimize size and computation overhead.
 *
 * <p>To selectively enable/disable deduplication for specific fields:
 * <pre>{@code
 * ParcelDedupHelper helper = new ParcelDedupHelper.Builder()
 *     .dedupString8(true)
 *     .setEnabled(false) // Start with dedup disabled
 *     .build();
 *
 * parcel.setReadWriteHelper(helper);
 *
 * // Write field where duplication is unlikely (no dedup overhead)
 * parcel.writeString8("unique_value");
 *
 * // Enable dedup for fields likely to contain duplicate values across objects
 * helper.setEnabled(true);
 * parcel.writeString8("commonly_repeated_value");
 * parcel.writeString8("commonly_repeated_value"); // This will be deduped
 *
 * // Disable dedup again
 * helper.setEnabled(false);
 * parcel.writeString8("another_value");
 * }</pre>
 *
 * <p>Note: A new instance of {@link ParcelDedupHelper} must be used for each Parcel.
 */
@android.ravenwood.annotation.RavenwoodKeepWholeClass
@Hide
public final class ParcelDedupHelper extends Parcel.ReadWriteHelper {

    @Nullable private final DedupCache<IBinder> mBinderCache;
    @Nullable private final DedupCache<String> mString8Cache;
    @Nullable private final DedupCache<String> mString16Cache;

    private boolean mDedupActive;

    private ParcelDedupHelper(
            boolean dedupBinders,
            boolean dedupString8,
            boolean dedupString16,
            boolean initialEnabled) {
        mBinderCache =
                dedupBinders
                        ? new DedupCache<>(super::writeStrongBinder, super::readStrongBinder)
                        : null;
        mString8Cache =
                dedupString8 ? new DedupCache<>(super::writeString8, super::readString8) : null;
        mString16Cache =
                dedupString16 ? new DedupCache<>(super::writeString16, super::readString16) : null;
        mDedupActive = initialEnabled;
    }

    /**
     * Dynamically enables or disables deduplication for subsequent fields written to or read from
     * the parcel.
     *
     * <p>See the class-level Javadoc for details on when to enable/disable deduplication to
     * optimize parcel size and performance.
     *
     * @param enabled {@code true} to enable deduplication for subsequent fields, {@code false} to
     *     disable
     * @return the previous deduplication enabled state
     */
    public boolean setEnabled(boolean enabled) {
        boolean prev = mDedupActive;
        mDedupActive = enabled;
        return prev;
    }

    /** Returns whether deduplication is currently enabled for fields in the parcel. */
    public boolean isEnabled() {
        return mDedupActive;
    }

    @Override
    public void writeStrongBinder(Parcel p, IBinder val) {
        if (mDedupActive && mBinderCache != null) {
            mBinderCache.write(p, val);
        } else {
            super.writeStrongBinder(p, val);
        }
    }

    @Override
    public IBinder readStrongBinder(Parcel p) {
        if (mDedupActive && mBinderCache != null) {
            return mBinderCache.read(p);
        } else {
            return super.readStrongBinder(p);
        }
    }

    @Override
    public void writeString8(Parcel p, String val) {
        if (mDedupActive && mString8Cache != null) {
            mString8Cache.write(p, val);
        } else {
            super.writeString8(p, val);
        }
    }

    @Override
    public String readString8(Parcel p) {
        if (mDedupActive && mString8Cache != null) {
            return mString8Cache.read(p);
        } else {
            return super.readString8(p);
        }
    }

    @Override
    public void writeString16(Parcel p, String val) {
        if (mDedupActive && mString16Cache != null) {
            mString16Cache.write(p, val);
        } else {
            super.writeString16(p, val);
        }
    }

    @Override
    public String readString16(Parcel p) {
        if (mDedupActive && mString16Cache != null) {
            return mString16Cache.read(p);
        } else {
            return super.readString16(p);
        }
    }

    /** A cache for deduplicating a specific type. */
    private static final class DedupCache<T> {
        private final BiConsumer<Parcel, T> mWriter;
        private final Function<Parcel, T> mReader;

        private final ArrayMap<T, Integer> mWritten = new ArrayMap<>();
        private final ArrayList<T> mRead = new ArrayList<>();

        private static final int NEW_ENTRY_INDEX = -1;

        /**
         * Creates a new {@link DedupCache}.
         *
         * @param writer the function to write the value to the parcel
         * @param reader the function to read the value from the parcel
         */
        DedupCache(BiConsumer<Parcel, T> writer, Function<Parcel, T> reader) {
            mWriter = writer;
            mReader = reader;
        }

        void write(Parcel p, T val) {
            Integer cachedIndex = mWritten.get(val);
            if (cachedIndex != null) {
                p.writeInt(cachedIndex);
            } else {
                p.writeInt(NEW_ENTRY_INDEX);
                mWritten.put(val, mWritten.size());
                mWriter.accept(p, val);
            }
        }

        T read(Parcel p) {
            int index = p.readInt();
            if (index == NEW_ENTRY_INDEX) {
                T val = mReader.apply(p);
                mRead.add(val);
                return val;
            } else {
                if (index < 0 || index >= mRead.size()) {
                    throw new IllegalStateException("Corrupt Parcel: Bad dedup index " + index);
                }
                return mRead.get(index);
            }
        }
    }

    /** A builder for {@link ParcelDedupHelper}. All options default to false. */
    public static final class Builder {
        private boolean mDedupBinders = false;
        private boolean mDedupString8 = false;
        private boolean mDedupString16 = false;
        private boolean mInitialEnabled = true;

        public Builder dedupBinders(boolean enabled) {
            mDedupBinders = enabled;
            return this;
        }

        public Builder dedupString8(boolean enabled) {
            mDedupString8 = enabled;
            return this;
        }

        public Builder dedupString16(boolean enabled) {
            mDedupString16 = enabled;
            return this;
        }

        /**
         * Sets whether deduplication is initially active upon creation. Defaults to {@code true}.
         *
         * <p>Setting {@code setEnabled(false)} enables field-scoped deduplication: callers can
         * keep deduplication disabled by default and selectively enable it via {@link
         * #setEnabled(boolean)} only for fields likely to contain duplicate values.
         */
        public Builder setEnabled(boolean enabled) {
            mInitialEnabled = enabled;
            return this;
        }

        public ParcelDedupHelper build() {
            return new ParcelDedupHelper(
                    mDedupBinders, mDedupString8, mDedupString16, mInitialEnabled);
        }
    }
}
