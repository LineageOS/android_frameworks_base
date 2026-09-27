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

package android.app.personalcontext.hint;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.CallSuper;
import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;
import android.service.personalcontext.Flags;
import android.text.TextUtils;
import android.util.ArraySet;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.android.collect.Sets;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Filter for hint refiners and understanders to indicate which hints they want to receive. The
 * filter can be a combination of different criteria, such as the publisher's package or the type
 * of {@link ContextHint}. Each parameter can be customized with a number of filter flags.
 * Specifying {@code FILTER_TYPE_ALLOWED} limits the returned set to only include the those hints
 * that match the associated filter. Specifying {@code FILTER_TYPE_FILTER_TYPE_REQUIRED} means that
 * a hint matching this filter must be present for the set to be returned.
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_PUBLIC_APIS)
public final class HintFilter implements Parcelable {
    private static final String TAG = "HintFilter";

    /**
     * A base class for {@link ContextHint} filters to extend.
     */
    private abstract static class FilterEntry implements Parcelable {

        private final @FilterType int mFilterType;

        FilterEntry(@FilterType int filterType) {
            // Mark required filters as also being allowed.
            if ((filterType & FILTER_TYPE_REQUIRED) > 0) {
                filterType = filterType | FILTER_TYPE_ALLOWED;
            }

            mFilterType = filterType;
        }

        FilterEntry(Parcel src) {
            mFilterType = src.readInt();
        }

        @CallSuper
        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeInt(mFilterType);
        }

        public final int getFilterType() {
            return mFilterType;
        }

        /**
         * Returns {@code true} if the supplied hint matches this filter.
         * @param hint The {@link ContextHint} to be chcked
         * @return {@code true} if matches, {@code false} otherwise.
         */
        public abstract boolean matches(ContextHint hint);

        /**
         * Passes self to visit.
         * @param visitor
         */
        public abstract void visit(FilterEntryVisitor visitor);
    }

    /**
     * An interface in order to visit the various filter entry types.
     */
    private interface FilterEntryVisitor {
        default void onVisit(PackageEntry entry) {}
        default void onVisit(ContextHintClassEntry entry) {}
        default void onVisit(BundleHintTypeNameEntry entry) {}
    }

    /**
     * {@link ContextHint} filter for package names.
     */
    private static class PackageEntry extends FilterEntry {
        private final String mPackageName;

        PackageEntry(@FilterType int filterType, String packageName) {
            super(filterType);
            mPackageName = packageName;
        }

        PackageEntry(Parcel in) {
            super(in);
            mPackageName = in.readString8();
        }

        public String getPackageName() {
            return mPackageName;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            super.writeToParcel(dest, flags);
            dest.writeString8(mPackageName);
        }

        @Override
        public boolean matches(ContextHint hint) {
            return TextUtils.equals(hint.getPublishingPackage(), mPackageName);
        }

        public static final Creator<PackageEntry> CREATOR = new Creator<>() {
            @Override
            public PackageEntry createFromParcel(Parcel in) {
                return new PackageEntry(in);
            }

            @Override
            public PackageEntry[] newArray(int size) {
                return new PackageEntry[size];
            }
        };

        @Override
        public void visit(FilterEntryVisitor visitor) {
            visitor.onVisit(this);
        }
    }

    /**
     * {@link ContextHint} filter for types specified on {@link BundleHint}.
     */
    private static class BundleHintTypeNameEntry extends FilterEntry {
        private final String mBundleHintTypeName;

        protected BundleHintTypeNameEntry(@FilterType int filterType, String hintTypeName) {
            super(filterType);
            mBundleHintTypeName = hintTypeName;
        }
        protected BundleHintTypeNameEntry(Parcel in) {
            super(in);
            mBundleHintTypeName = in.readString();
        }

        public String getBundleHintTypeName() {
            return mBundleHintTypeName;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            super.writeToParcel(dest, flags);
            dest.writeString(mBundleHintTypeName);
        }

        public static final Creator<BundleHintTypeNameEntry> CREATOR =
                new Creator<>() {
                    @Override
                    public BundleHintTypeNameEntry createFromParcel(Parcel in) {
                        return new BundleHintTypeNameEntry(in);
                    }

                    @Override
                    public BundleHintTypeNameEntry[] newArray(int size) {
                        return new BundleHintTypeNameEntry[size];
                    }
                };

        @Override
        public boolean matches(ContextHint hint) {
            return TextUtils.equals(hint.getHintTypeName(), mBundleHintTypeName);
        }

        @Override
        public void visit(FilterEntryVisitor visitor) {
            visitor.onVisit(this);
        }
    }

    /**
     * {@link ContextHint} filter for {@link ContextHint} subtypes.
     */
    private static class ContextHintClassEntry extends FilterEntry {
        final String mContextHintClassName;

        ContextHintClassEntry(
                @FilterType int filterType,
                Class<? extends ContextHint> contextHintClassType) {
            super(filterType);
            mContextHintClassName = contextHintClassType.getName();
        }

        protected ContextHintClassEntry(Parcel in) {
            super(in);
            mContextHintClassName = in.readString8();
        }

        public Class getContextHintClass() throws ClassNotFoundException {
            return Class.forName(mContextHintClassName);
        }

        @Override
        public boolean matches(ContextHint hint) {
            return TextUtils.equals(hint.getClass().getName(), mContextHintClassName);
        }

        @Override
        public void visit(FilterEntryVisitor visitor) {
            visitor.onVisit(this);
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            super.writeToParcel(dest, flags);
            dest.writeString8(mContextHintClassName);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        public static final Creator<ContextHintClassEntry> CREATOR =
                new Creator<>() {
                    @Override
                    public ContextHintClassEntry createFromParcel(Parcel in) {
                        return new ContextHintClassEntry(in);
                    }

                    @Override
                    public ContextHintClassEntry[] newArray(int size) {
                        return new ContextHintClassEntry[size];
                    }
                };
    }

    /**
     * A base class for {@link PublishedContextHint} filters to extend. Legacy.
     */
    private abstract static class FilterEntryLegacy implements Parcelable {

        private final @FilterType int mFilterType;

        FilterEntryLegacy(@FilterType int filterType) {
            // Mark required filters as also being allowed.
            if ((filterType & FILTER_TYPE_REQUIRED) > 0) {
                filterType = filterType | FILTER_TYPE_ALLOWED;
            }

            mFilterType = filterType;
        }

        FilterEntryLegacy(Parcel src) {
            mFilterType = src.readInt();
        }

        @CallSuper
        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            dest.writeInt(mFilterType);
        }

        public final int getFilterType() {
            return mFilterType;
        }

        /**
         * Returns {@code true} if the supplied hint matches this filter.
         * @param hint The {@link PublishedContextHint} to be checked
         * @return {@code true} if matches, {@code false} otherwise.
         */
        public abstract boolean matches(PublishedContextHint hint);

        /**
         * Passes self to visit.
         * @param visitor
         */
        public abstract void visit(FilterEntryVisitorLegacy visitor);
    }

    /**
     * An interface in order to visit the various filter entry types. Legacy.
     */
    private interface FilterEntryVisitorLegacy {
        default void onVisit(PackageEntryLegacy entry) {}
        default void onVisit(ContextHintClassEntryLegacy entry) {}
        default void onVisit(BundleHintTypeNameEntryLegacy entry) {}
    }

    /**
     * {@link PublishedContextHint} filter for package names. Legacy.
     */
    private static class PackageEntryLegacy extends FilterEntryLegacy {
        private final String mPackageName;

        PackageEntryLegacy(@FilterType int filterType, String packageName) {
            super(filterType);
            mPackageName = packageName;
        }

        PackageEntryLegacy(Parcel in) {
            super(in);
            mPackageName = in.readString8();
        }

        public String getPackageName() {
            return mPackageName;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            super.writeToParcel(dest, flags);
            dest.writeString8(mPackageName);
        }

        @Override
        public boolean matches(PublishedContextHint hint) {
            return TextUtils.equals(hint.getOriginatingPackage(), mPackageName);
        }

        public static final Creator<PackageEntryLegacy> CREATOR = new Creator<>() {
            @Override
            public PackageEntryLegacy createFromParcel(Parcel in) {
                return new PackageEntryLegacy(in);
            }

            @Override
            public PackageEntryLegacy[] newArray(int size) {
                return new PackageEntryLegacy[size];
            }
        };

        @Override
        public void visit(FilterEntryVisitorLegacy visitor) {
            visitor.onVisit(this);
        }
    }

    /**
     * {@link PublishedContextHint} filter for types specified on {@link BundleHint}. Legacy.
     */
    private static class BundleHintTypeNameEntryLegacy extends FilterEntryLegacy {
        private final String mBundleHintTypeName;

        protected BundleHintTypeNameEntryLegacy(@FilterType int filterType, String hintTypeName) {
            super(filterType);
            mBundleHintTypeName = hintTypeName;
        }
        protected BundleHintTypeNameEntryLegacy(Parcel in) {
            super(in);
            mBundleHintTypeName = in.readString();
        }

        public String getBundleHintTypeName() {
            return mBundleHintTypeName;
        }

        @Override
        public int describeContents() {
            return 0;
        }

        @Override
        public void writeToParcel(@NonNull Parcel dest, int flags) {
            super.writeToParcel(dest, flags);
            dest.writeString(mBundleHintTypeName);
        }

        public static final Creator<BundleHintTypeNameEntryLegacy> CREATOR =
                new Creator<>() {
                    @Override
                    public BundleHintTypeNameEntryLegacy createFromParcel(Parcel in) {
                        return new BundleHintTypeNameEntryLegacy(in);
                    }

                    @Override
                    public BundleHintTypeNameEntryLegacy[] newArray(int size) {
                        return new BundleHintTypeNameEntryLegacy[size];
                    }
                };

        @Override
        public boolean matches(PublishedContextHint hint) {
            return TextUtils.equals(hint.getContextHint().getHintTypeName(), mBundleHintTypeName);
        }

        @Override
        public void visit(FilterEntryVisitorLegacy visitor) {
            visitor.onVisit(this);
        }
    }

    /**
     * {@link PublishedContextHint} filter for {@link ContextHint} subtypes. Legacy.
     */
    private static class ContextHintClassEntryLegacy extends FilterEntryLegacy {
        final String mContextHintClassName;

        ContextHintClassEntryLegacy(
                @FilterType int filterType,
                Class<? extends ContextHint> contextHintClassType) {
            super(filterType);
            mContextHintClassName = contextHintClassType.getName();
        }

        protected ContextHintClassEntryLegacy(Parcel in) {
            super(in);
            mContextHintClassName = in.readString8();
        }

        public Class getContextHintClass() throws ClassNotFoundException {
            return Class.forName(mContextHintClassName);
        }

        @Override
        public boolean matches(PublishedContextHint hint) {
            return TextUtils.equals(
                    hint.getContextHint().getClass().getName(),
                    mContextHintClassName);
        }

        @Override
        public void visit(FilterEntryVisitorLegacy visitor) {
            visitor.onVisit(this);
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            super.writeToParcel(dest, flags);
            dest.writeString8(mContextHintClassName);
        }

        @Override
        public int describeContents() {
            return 0;
        }

        public static final Creator<ContextHintClassEntryLegacy> CREATOR =
                new Creator<>() {
                    @Override
                    public ContextHintClassEntryLegacy createFromParcel(Parcel in) {
                        return new ContextHintClassEntryLegacy(in);
                    }

                    @Override
                    public ContextHintClassEntryLegacy[] newArray(int size) {
                        return new ContextHintClassEntryLegacy[size];
                    }
                };
    }

    @Hide
    @IntDef(flag = true, prefix = { "FILTER_TYPE_" }, value = {
            FILTER_TYPE_NONE,
            FILTER_TYPE_ALLOWED,
            FILTER_TYPE_REQUIRED,
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface FilterType {}

    /**
     * Flag indicating no filter is applied
     */
    public static final int FILTER_TYPE_NONE = 0;

    /**
     * Flag indicating that only hints matching this filter should be included.
     */
    public static final int FILTER_TYPE_ALLOWED = 1;

    /**
     * Flag indicating that the returned set must include a hint that matches this filter.
     */
    public static final int FILTER_TYPE_REQUIRED = 1 << 1;

    private final Set<FilterEntry> mFilterEntries;
    private final Set<FilterEntryLegacy> mFilterEntriesLegacy;

    private HintFilter(
            Collection<FilterEntry> filterEntries,
            Collection<FilterEntryLegacy> filterEntriesLegacy) {
        mFilterEntries = filterEntries == null
                ? Collections.emptySet() : Set.copyOf(filterEntries);
        mFilterEntriesLegacy = filterEntriesLegacy == null
                ? Collections.emptySet() : Set.copyOf(filterEntriesLegacy);
    }

    @SuppressWarnings({"unchecked"})
    private HintFilter(Parcel in) {
        if (Flags.surfaceBasedWorkflows()) {
            mFilterEntries = Set.copyOf((Set<FilterEntry>)
                    in.readArraySet(/* classLoader= */ null));
            mFilterEntriesLegacy = Collections.emptySet();
        } else {
            mFilterEntries = Collections.emptySet();
            mFilterEntriesLegacy = Set.copyOf((Set<FilterEntryLegacy>)
                    in.readArraySet(/* classLoader= */ null));
        }
    }

    /**
     * Returns the publishing packages checked for within this filter.
     * @param filter the {@link FilterType} flags that should be set on the matching filters.
     * @return A set of package names in the filter that match the supplied filter type flags.
     */
    @NonNull
    public Set<String> getPackages(@FilterType int filter) {
        final HashSet<String> returnSet = new HashSet<>();
        if (Flags.surfaceBasedWorkflows()) {
            for (FilterEntry entry : getFilterEntries(filter)) {
                entry.visit(new FilterEntryVisitor() {
                    @Override
                    public void onVisit(PackageEntry entry) {
                        returnSet.add(entry.getPackageName());
                    }
                });
            }
        } else {
            for (FilterEntryLegacy entry : getFilterEntriesLegacy(filter)) {
                entry.visit(new FilterEntryVisitorLegacy() {
                    @Override
                    public void onVisit(PackageEntryLegacy entry) {
                        returnSet.add(entry.getPackageName());
                    }
                });
            }
        }

        return returnSet;
    }

    /**
     * Returns the publishing packages checked for within this filter.
     * @return A set of package names in the filter.
     */
    @NonNull
    public Set<String> getPackages() {
        return getPackages(FILTER_TYPE_NONE);
    }

    /**
     * Returns the {@link ContextHint} classes within this filter.
     * @param filter the {@link FilterType} flags that should be set on the filters for returned
     * {@link ContextHint} classes
     * @return A set of classes in the filter that match the supplied filter type flags.
     */
    @NonNull
    public Set<Class> getHintTypes(@FilterType int filter) {
        final HashSet<Class> returnSet = new HashSet<>();
        if (Flags.surfaceBasedWorkflows()) {
            for (FilterEntry entry : getFilterEntries(filter)) {
                entry.visit(new FilterEntryVisitor() {
                    @Override
                    public void onVisit(ContextHintClassEntry entry) {
                        try {
                            returnSet.add(entry.getContextHintClass());
                        } catch (Exception e) {
                            Log.e(TAG, "could not get class type for:" + entry, e);
                        }
                    }
                });
            }
        } else {
            for (FilterEntryLegacy entry : getFilterEntriesLegacy(filter)) {
                entry.visit(new FilterEntryVisitorLegacy() {
                    @Override
                    public void onVisit(ContextHintClassEntryLegacy entry) {
                        try {
                            returnSet.add(entry.getContextHintClass());
                        } catch (Exception e) {
                            Log.e(TAG, "could not get class type for:" + entry, e);
                        }
                    }
                });
            }
        }

        return returnSet;
    }

    /**
     * Returns the {@link ContextHint} classes within this filter.
     * @return A set of classes in the filter that match the supplied filter type flags.
     */
    @NonNull
    public Set<Class> getHintTypes() {
        return getHintTypes(FILTER_TYPE_NONE);
    }

    /**
     * Returns the {@link BundleHint} hint type names within the filter.
     *
     * @param filter the {@link FilterType} flags that should be present on the filtered type names.
     * @see BundleHint#getHintTypeName()
     * @return A set of {@link BundleHint} hint type names within this filter that match the
     * specified filter flags.
     */
    @Hide
    @NonNull
    public Set<String> getBundleHintTypeNames(@FilterType int filter) {
        final HashSet<String> returnSet = new HashSet<>();
        if (Flags.surfaceBasedWorkflows()) {
            for (FilterEntry entry : getFilterEntries(filter)) {
                entry.visit(new FilterEntryVisitor() {
                    @Override
                    public void onVisit(BundleHintTypeNameEntry entry) {
                        returnSet.add(entry.getBundleHintTypeName());
                    }
                });
            }
        } else {
            for (FilterEntryLegacy entry : getFilterEntriesLegacy(filter)) {
                entry.visit(new FilterEntryVisitorLegacy() {
                    @Override
                    public void onVisit(BundleHintTypeNameEntryLegacy entry) {
                        returnSet.add(entry.getBundleHintTypeName());
                    }
                });
            }
        }

        return returnSet;
    }

    /**
     * Returns the {@link BundleHint} hint type names within the filter.
     * @return A set of {@link BundleHint} hint type names within this filter
     */
    @Hide
    @NonNull
    public Set<String> getBundleHintTypeNames() {
        return getBundleHintTypeNames(FILTER_TYPE_NONE);
    }

    private ArraySet<FilterEntry> getFilterEntries(@FilterType int filterType) {
        final ArraySet<FilterEntry> matchingFilters = new ArraySet<>();
        // Get required filters
        for (FilterEntry entry : mFilterEntries) {
            if ((entry.getFilterType() & filterType) == filterType) {
                matchingFilters.add(entry);
            }
        }

        return matchingFilters;
    }

    private ArraySet<FilterEntryLegacy> getFilterEntriesLegacy(@FilterType int filterType) {
        final ArraySet<FilterEntryLegacy> matchingFilters = new ArraySet<>();
        // Get required filters
        for (FilterEntryLegacy entry : mFilterEntriesLegacy) {
            if ((entry.getFilterType() & filterType) == filterType) {
                matchingFilters.add(entry);
            }
        }

        return matchingFilters;
    }

    private Set<FilterEntry> findMatchingFilters(ContextHint hint, Set<FilterEntry> entries) {
        final HashSet<FilterEntry> matches = new HashSet<>();
        for (FilterEntry entry : entries) {
            if (entry.matches(hint)) {
                matches.add(entry);
            }
        }

        return matches;
    }

    // TODO(b/500111551): Add @Deprecated or remove altogether when we're ready to make API changes.
    /**
     * Filters the given set of published hints to return only those clusters that match
     * this filter.
     *
     * @param allContextHints the set of all available published context hints to filter
     * @param unusedSeenIDs set of UUIDs of hints that have been seen but are currently unused
     * @return the subset of published context hints that match this filter
     */
    @Hide
    @NonNull
    public Set<PublishedContextHint> getInterestedHintClusters(
            @NonNull Set<PublishedContextHint> allContextHints,
            @NonNull Set<UUID> unusedSeenIDs) {
        if (Flags.surfaceBasedWorkflows()) {
            final Set<PublishedContextHint> result = new HashSet<>();
            for (ContextHint hint : getInterestedHintClusters(
                    PublishedContextHint.unwrapInto(allContextHints, new HashSet<>()))) {
                result.add(new PublishedContextHint(hint));
            }
            return result;
        } else {
            return getInterestedHintClustersLegacy(allContextHints);
        }
    }

    /**
     * Returns the interested legacy hint clusters matching this filter.
     *
     * @param allContextHints All the context hints to filter
     * @return The filtered set of published context hints
     */
    @Hide
    @NonNull
    public Set<PublishedContextHint> getInterestedHintClustersLegacy(
            @NonNull Set<PublishedContextHint> allContextHints) {
        final ArraySet<FilterEntryLegacy> requiredFilters =
                getFilterEntriesLegacy(FILTER_TYPE_REQUIRED);
        final ArraySet<FilterEntryLegacy> allowedFilters =
                getFilterEntriesLegacy(FILTER_TYPE_ALLOWED);

        final Set<PublishedContextHint> interestingHints = new HashSet<>();
        for (PublishedContextHint hintWithSignature : allContextHints) {
            // Filter out hints that don't match at least one filter.
            Set<FilterEntryLegacy> matchingFilters = new HashSet<>();
            for (FilterEntryLegacy entry : allowedFilters) {
                if (entry.matches(hintWithSignature)) {
                    matchingFilters.add(entry);
                }
            }
            if (!allowedFilters.isEmpty() && matchingFilters.isEmpty()) {
                continue;
            }

            // Add the hint to the results and remove any matching filters that are satisfied.
            requiredFilters.removeAll(matchingFilters);
            interestingHints.add(hintWithSignature);
        }

        // If we're missing any required filters then we haven't met requirements, return nothing.
        if (!requiredFilters.isEmpty()) {
            return Collections.emptySet();
        }

        return interestingHints;
    }

    /**
     * Filters the given set of hints and returns the interested hint clusters.
     */
    @Hide
    @NonNull
    public Set<ContextHint> getInterestedHintClusters(
            @NonNull Set<ContextHint> allContextHints) {
        final ArraySet<FilterEntry> requiredFilters = getFilterEntries(FILTER_TYPE_REQUIRED);
        final ArraySet<FilterEntry> allowedFilters = getFilterEntries(FILTER_TYPE_ALLOWED);

        final Set<ContextHint> interestingHints = new HashSet<>();
        for (ContextHint hint : allContextHints) {
            // Filter out hints that don't match at least one filter.
            Set<FilterEntry> matchingFilters =
                    findMatchingFilters(hint, allowedFilters);
            if (!allowedFilters.isEmpty() && matchingFilters.isEmpty()) {
                continue;
            }

            // Add the hint to the results and remove any matching filters that are satisfied.
            requiredFilters.removeAll(matchingFilters);
            interestingHints.add(hint);
        }

        // If we're missing any required filters then we haven't met requirements, return nothing.
        if (!requiredFilters.isEmpty()) {
            return Collections.emptySet();
        }

        return interestingHints;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        if (Flags.surfaceBasedWorkflows()) {
            dest.writeArraySet(new ArraySet<>(mFilterEntries));
        } else {
            dest.writeArraySet(new ArraySet<>(mFilterEntriesLegacy));
        }
    }

    @NonNull
    public static final Creator<HintFilter> CREATOR =
            new Creator<>() {
                @Override
                public HintFilter createFromParcel(Parcel in) {
                    return new HintFilter(in);
                }

                @Override
                public HintFilter[] newArray(int size) {
                    return new HintFilter[size];
                }
            };

    /** Builder for a {@link HintFilter}. */
    public static final class Builder {
        private final Set<FilterEntry> mFilterEntries = Sets.newHashSet();
        private final Set<FilterEntryLegacy> mFilterEntriesLegacy = Sets.newHashSet();

        /**
         * Creates a new instance of a {@link HintFilter} {@link Builder}.
         */
        public Builder() { }

        /**
         * Adds a filter that matches based on the hint type name specified on a {@link BundleHint}.
         * @see BundleHint#getHintTypeName()
         *
         * @param hintTypeName the {@link BundleHint} type name to match on
         * @param filterType the filter flags that should be applied when looking for the type name
         */
        @Hide
        @NonNull
        public Builder addBundleHintTypeName(@NonNull String hintTypeName,
                @FilterType int filterType) {
            if (Flags.surfaceBasedWorkflows()) {
                mFilterEntries.add(new BundleHintTypeNameEntry(filterType, hintTypeName));
            } else {
                mFilterEntriesLegacy.add(
                        new BundleHintTypeNameEntryLegacy(filterType, hintTypeName));
            }
            return this;
        }

        /**
         * Adds a filter that matches on a {@link ContextHint} subclass type.
         * @param hintClass the {@link ContextHint} subclass to match on
         * @param filterType the filter flags that should be applied when looking for the class
         */
        @NonNull
        public Builder addHintType(@NonNull Class<? extends ContextHint> hintClass,
                @FilterType int filterType) {
            if (Flags.surfaceBasedWorkflows()) {
                mFilterEntries.add(new ContextHintClassEntry(filterType, hintClass));
            } else {
                mFilterEntriesLegacy.add(new ContextHintClassEntryLegacy(filterType, hintClass));
            }
            return this;
        }

        /**
         * Adds a filter that matches based on the hint publisher's package.
         * @param packageName the name of the publishing package to look for.
         * @param filterType the filter flags that should be applied when looking for this package
         */
        @NonNull
        public Builder addPackage(@NonNull String packageName, @FilterType int filterType) {
            if (Flags.surfaceBasedWorkflows()) {
                mFilterEntries.add(new PackageEntry(filterType, packageName));
            } else {
                mFilterEntriesLegacy.add(new PackageEntryLegacy(filterType, packageName));
            }
            return this;
        }

        /** Builds the new HintFilter. */
        @NonNull
        public HintFilter build() {
            if (Flags.surfaceBasedWorkflows()) {
                return new HintFilter(mFilterEntries, null);
            } else {
                return new HintFilter(null, mFilterEntriesLegacy);
            }
        }
    }
}
