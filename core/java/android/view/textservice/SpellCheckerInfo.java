/*
 * Copyright (C) 2011 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

package android.view.textservice;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.AttributeSet;
import android.util.PrintWriterPrinter;
import android.util.Slog;
import android.util.Xml;

import com.android.internal.annotations.VisibleForTesting;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.ArrayList;

/**
 * This class is used to specify meta information of a spell checker.
 *
 * The XML file specifying metadata for a spell checker service must adhere to the following
 * constraints:
 * <ul>
 * <li>All literal strings and resolved string resources must not exceed 1,000 characters in
 * length each.</li>
 * <li>The total size of the XML file must not exceed 204,800 bytes (200 KiB).</li>
 * <li>The total length of all literal strings, resolved string resources, integers, and resource
 * IDs must not exceed 204,800 bytes (200 KiB).</li>
 * </ul>
 */
public final class SpellCheckerInfo implements Parcelable {
    private static final String TAG = SpellCheckerInfo.class.getSimpleName();
    private final ResolveInfo mService;
    private final String mId;
    private final int mLabel;

    /**
     * The spell checker setting activity's name, used by the system settings to
     * launch the setting activity.
     */
    private final String mSettingsActivityName;

    /**
     * The array of subtypes.
     */
    private ArrayList<SpellCheckerSubtype> mSubtypes = new ArrayList<>();

    /**
     * The maximum length of any string in a spell checker service resource.
     */
    private static final int STRING_MAX_LENGTH = 1000;

    /**
     * The maximum combined length of all literal strings, resolved string resources, integers, and
     * resource IDs in a spell checker service resource.
     */
    private static final int STRING_MAX_TOTAL_LENGTH = 200 * 1024; // 200 KiB

    /**
     * The maximum allowed size in bytes for a spell checker service's metadata XML file
     * (typically {@code spellchecker.xml} referenced by
     * {@link SpellCheckerSession#SERVICE_META_DATA}).
     * This limit is enforced to prevent {@link OutOfMemoryError OutOfMemoryErrors}
     * when the Android system parses spell checker manifests.
     * <p>
     * An excessively large metadata file, whether due to misconfiguration or
     * malicious intent, could consume an unreasonable amount of memory in the
     * system process, potentially leading to instability or denial of service.
     * </p>
     */
    private static final int MAX_METADATA_SIZE_BYTES = 200 * 1024; // 200 KiB

    /**
     * Constructor.
     */
    @Hide
    public SpellCheckerInfo(Context context, ResolveInfo service)
            throws XmlPullParserException, IOException {
        mService = service;
        ServiceInfo si = service.serviceInfo;
        mId = new ComponentName(si.packageName, si.name).flattenToShortString();

        final PackageManager pm = context.getPackageManager();
        int label = 0;
        String settingsActivityComponent = null;
        final ArrayList<SpellCheckerSubtype> subtypes = new ArrayList<>();

        XmlResourceParser parser = null;
        try {
            final Resources res = pm.getResourcesForApplication(si.applicationInfo);
            validateXmlMetaData(si, res);
            parser = si.loadXmlMetaData(pm, SpellCheckerSession.SERVICE_META_DATA);
            if (parser == null) {
                throw new XmlPullParserException("No "
                        + SpellCheckerSession.SERVICE_META_DATA + " meta-data");
            }

            final AttributeSet attrs = Xml.asAttributeSet(parser);
            int type;
            while ((type=parser.next()) != XmlPullParser.END_DOCUMENT
                    && type != XmlPullParser.START_TAG) {
            }

            final String nodeName = parser.getName();
            if (!"spell-checker".equals(nodeName)) {
                throw new XmlPullParserException(
                        "Meta-data does not start with spell-checker tag");
            }

            final MetadataReadBytesTracker readTracker = new MetadataReadBytesTracker();
            try (TypedArrayWrapper sa = new TypedArrayWrapper(
                    res.obtainAttributes(attrs, com.android.internal.R.styleable.SpellChecker),
                    readTracker)) {
                label = sa.getResourceId(com.android.internal.R.styleable.SpellChecker_label, 0);
                settingsActivityComponent = sa.getString(
                    com.android.internal.R.styleable.SpellChecker_settingsActivity);
            }

            final int depth = parser.getDepth();
            // Parse all subtypes
            while (((type = parser.next()) != XmlPullParser.END_TAG || parser.getDepth() > depth)
                    && type != XmlPullParser.END_DOCUMENT) {
                if (type == XmlPullParser.START_TAG) {
                    final String subtypeNodeName = parser.getName();
                    if (!"subtype".equals(subtypeNodeName)) {
                        throw new XmlPullParserException(
                                "Meta-data in spell-checker does not start with subtype tag");
                    }

                    final SpellCheckerSubtype subtype;

                    try (TypedArrayWrapper a = new TypedArrayWrapper(
                            res.obtainAttributes(
                                attrs,
                                com.android.internal.R.styleable.SpellChecker_Subtype),
                            readTracker)) {
                        subtype = new SpellCheckerSubtype(
                            a.getResourceId(com.android.internal.R.styleable
                                    .SpellChecker_Subtype_label, 0),
                            a.getString(com.android.internal.R.styleable
                                    .SpellChecker_Subtype_subtypeLocale),
                            a.getString(com.android.internal.R.styleable
                                    .SpellChecker_Subtype_languageTag),
                            a.getString(com.android.internal.R.styleable
                                    .SpellChecker_Subtype_subtypeExtraValue),
                            a.getInt(com.android.internal.R.styleable
                                    .SpellChecker_Subtype_subtypeId, 0));
                    }

                    subtypes.add(subtype);
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Caught exception: " + e);
            throw new XmlPullParserException(
                    "Unable to create context for: " + si.packageName);
        } finally {
            if (parser != null) parser.close();
        }
        mLabel = label;
        mSettingsActivityName = settingsActivityComponent;
        mSubtypes = subtypes;
    }

    /**
     * Constructor.
     */
    @Hide
    public SpellCheckerInfo(Parcel source) {
        mLabel = source.readInt();
        mId = source.readString();
        mSettingsActivityName = source.readString();
        mService = ResolveInfo.CREATOR.createFromParcel(source);
        source.readTypedList(mSubtypes, SpellCheckerSubtype.CREATOR);
    }

    /**
     * Return a unique ID for this spell checker.  The ID is generated from
     * the package and class name implementing the method.
     */
    public String getId() {
        return mId;
    }

    /**
     * Return the component of the service that implements.
     */
    public ComponentName getComponent() {
        return new ComponentName(
                mService.serviceInfo.packageName, mService.serviceInfo.name);
    }

    /**
     * Return the .apk package that implements this.
     */
    public String getPackageName() {
        return mService.serviceInfo.packageName;
    }

    /**
     * Used to package this object into a {@link Parcel}.
     *
     * @param dest The {@link Parcel} to be written.
     * @param flags The flags used for parceling.
     */
    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(mLabel);
        dest.writeString(mId);
        dest.writeString(mSettingsActivityName);
        mService.writeToParcel(dest, flags);
        dest.writeTypedList(mSubtypes);
    }


    /**
     * Used to make this class parcelable.
     */
    public static final @android.annotation.NonNull Parcelable.Creator<SpellCheckerInfo> CREATOR
            = new Parcelable.Creator<SpellCheckerInfo>() {
        @Override
        public SpellCheckerInfo createFromParcel(Parcel source) {
            return new SpellCheckerInfo(source);
        }

        @Override
        public SpellCheckerInfo[] newArray(int size) {
            return new SpellCheckerInfo[size];
        }
    };

    /**
     * Load the user-displayed label for this spell checker.
     *
     * @param pm Supply a PackageManager used to load the spell checker's resources.
     */
    public CharSequence loadLabel(PackageManager pm) {
        if (mLabel == 0 || pm == null) return "";
        return pm.getText(getPackageName(), mLabel, mService.serviceInfo.applicationInfo);
    }

    /**
     * Load the user-displayed icon for this spell checker.
     *
     * @param pm Supply a PackageManager used to load the spell checker's resources.
     */
    public Drawable loadIcon(PackageManager pm) {
        return mService.loadIcon(pm);
    }


    /**
     * Return the raw information about the Service implementing this
     * spell checker.  Do not modify the returned object.
     */
    public ServiceInfo getServiceInfo() {
        return mService.serviceInfo;
    }

    /**
     * Return the class name of an activity that provides a settings UI.
     * You can launch this activity be starting it with
     * an {@link android.content.Intent} whose action is MAIN and with an
     * explicit {@link android.content.ComponentName}
     * composed of {@link #getPackageName} and the class name returned here.
     *
     * <p>A null will be returned if there is no settings activity.
     */
    public String getSettingsActivity() {
        return mSettingsActivityName;
    }

    /**
     * Return the count of the subtypes.
     */
    public int getSubtypeCount() {
        return mSubtypes.size();
    }

    /**
     * Return the subtype at the specified index.
     *
     * @param index the index of the subtype to return.
     */
    public SpellCheckerSubtype getSubtypeAt(int index) {
        return mSubtypes.get(index);
    }

    /**
     * Used to make this class parcelable.
     */
    @Override
    public int describeContents() {
        return 0;
    }

    @Hide
    public void dump(final PrintWriter pw, final String prefix) {
        pw.println(prefix + "mId=" + mId);
        pw.println(prefix + "mSettingsActivityName=" + mSettingsActivityName);
        pw.println(prefix + "Service:");
        mService.dump(new PrintWriterPrinter(pw), prefix + "  ");
        final int N = getSubtypeCount();
        for (int i = 0; i < N; i++) {
            final SpellCheckerSubtype st = getSubtypeAt(i);
            pw.println(prefix + "  " + "Subtype #" + i + ":");
            pw.println(prefix + "    " + "locale=" + st.getLocale()
                    + " languageTag=" + st.getLanguageTag());
            pw.println(prefix + "    " + "extraValue=" + st.getExtraValue());
        }
    }

    /**
     * Validates the XML metadata for a spell checker to prevent OOM errors from excessively large
     * XML files.
     *
     * @param si The ServiceInfo of the spell checker.
     * @param res The spell checker app resources.
     * @throws IOException if there's an issue reading the resource.
     * @throws NameNotFoundException if the application's resources cannot be found.
     * @throws XmlPullParserException if the metadata file exceeds the size limit.
     */
    private static void validateXmlMetaData(@NonNull ServiceInfo si, @NonNull Resources res)
            throws IOException, NameNotFoundException, XmlPullParserException {
        final Bundle metaData = si.metaData;
        if (metaData == null) {
            // No metadata, skip validation.
            return;
        }
        final int resourceId = metaData.getInt(SpellCheckerSession.SERVICE_META_DATA);
        if (resourceId == 0) {
            // No metadata, skip validation.
            return;
        }

        if (si.name != null && si.name.length() > STRING_MAX_LENGTH) {
            throw new XmlPullParserException(
                    "Spell checker name exceeds "
                    + STRING_MAX_LENGTH
                    + " characters (got "
                    + si.name.length()
                    + ").");
        }

        // Validate file size using InputStream.skip()
        long totalBytesSkipped = 0;
        // Loop to ensure we skip the required number of bytes, as a single
        // call to skip() is not guaranteed to skip the full amount.
        try (InputStream is = res.openRawResource(resourceId)) {
            while (totalBytesSkipped < MAX_METADATA_SIZE_BYTES) {
                long bytesSkipped = is.skip(MAX_METADATA_SIZE_BYTES - totalBytesSkipped);
                if (bytesSkipped <= 0) {
                    // end of the stream.
                    break;
                }
                totalBytesSkipped += bytesSkipped;
            }

            // If we successfully skipped exactly MAX_METADATA_SIZE_BYTES
            if (totalBytesSkipped == MAX_METADATA_SIZE_BYTES) {
                // try to read one more byte.
                if (is.read() != -1) {
                    throw new XmlPullParserException(
                            "Spell checker service metadata XML file exceeds maximum allowed size "
                            + "limit of " + MAX_METADATA_SIZE_BYTES + " bytes for " + si.packageName
                            + ". Spell checker will not be loaded.");
                }
            }
        }
    }

    /**
     * A wrapper class for {@link TypedArray} that enforces limits on the size of the metadata
     * read from the XML. Methods throw an {@link XmlPullParserException} if the limit is surpassed.
     *
     * <p>This class works in conjunction with {@link MetadataReadBytesTracker} to:
     * <ul>
     *     <li>Limit the length of individual string attributes to at most {@link
     *     #STRING_MAX_LENGTH} characters.</li>
     *     <li>Track the total amount of data read from the metadata XML. The
     *     {@link MetadataReadBytesTracker} ensures that the cumulative size of all attributes
     *     does not exceed {@link #STRING_MAX_TOTAL_LENGTH}.
     * </ul>
     */
    @Hide
    @VisibleForTesting
    public static final class TypedArrayWrapper implements AutoCloseable {
        /** The underlying {@link TypedArray} to read from. */
        @NonNull
        private final TypedArray mTypedArray;
        /** Tracker for enforcing metadata size limits. */
        @NonNull
        private final MetadataReadBytesTracker mReadTracker;

        /**
         * Creates a {@link TypedArrayWrapper} for parsing attributes of tags.
         *
         * @param wrapped The {@link TypedArray} obtained for the tag.
         * @param readTracker The tracker for monitoring data size.
         * @return A new {@link TypedArrayWrapper} instance.
         */
        @VisibleForTesting
        public TypedArrayWrapper(
                @NonNull TypedArray wrapped,
                @NonNull MetadataReadBytesTracker readTracker) {
            mTypedArray = wrapped;
            mReadTracker = readTracker;
        }

        /** Retrieves an integer value for the attribute at {@code index}. */
        @VisibleForTesting
        public int getInt(int index, int defaultValue) throws XmlPullParserException {
            if (!mTypedArray.hasValue(index)) {
                return defaultValue;
            }
            final int ret = mTypedArray.getInt(index, defaultValue);
            mReadTracker.onReadBytes(Integer.BYTES);
            return ret;
        }

        /** Retrieves the string value for the attribute at {@code index}. */
        @VisibleForTesting
        public String getString(int index) throws XmlPullParserException {
            final String ret = mTypedArray.getString(index);
            if (ret != null && ret.length() > STRING_MAX_LENGTH) {
                throw new XmlPullParserException(
                        "String resources in spell checker exceed the length limit of "
                                + STRING_MAX_LENGTH + " characters (got " + ret.length() + ").");
            }
            mReadTracker.onReadBytes(ret == null ? 0 : ret.length() * Character.BYTES);
            return ret;
        }

        /** Retrieves a resource identifier for the attribute at {@code index}. */
        @VisibleForTesting
        public int getResourceId(int index, int defaultValue) throws XmlPullParserException {
            if (!mTypedArray.hasValue(index)) {
                return defaultValue;
            }
            final int ret = mTypedArray.getResourceId(index, defaultValue);
            mReadTracker.onReadBytes(Integer.BYTES);
            return ret;
        }

        @Override
        public void close() {
            mTypedArray.recycle();
        }
    }

    @Hide
    @VisibleForTesting
    public static final class MetadataReadBytesTracker {
        private int mRemainingBytes = STRING_MAX_TOTAL_LENGTH;

        @VisibleForTesting
        public MetadataReadBytesTracker() {
        }

        private void onReadBytes(int bytes) throws XmlPullParserException {
            mRemainingBytes -= bytes;
            if (mRemainingBytes < 0) {
                throw new XmlPullParserException(
                        "The spell checker service has metadata exceeding the "
                        + STRING_MAX_TOTAL_LENGTH + " byte limit");
            }
        }
    }
}
