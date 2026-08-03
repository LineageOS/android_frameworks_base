/*
 * Copyright (C) 2006 The Android Open Source Project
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

package android.content.res;

import static android.content.res.Resources.ID_NULL;
import static android.system.OsConstants.EINVAL;

import android.annotation.AnyRes;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.compat.annotation.UnsupportedAppUsage;
import android.os.Build;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;
import android.util.TypedValue;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.pm.pkg.component.AconfigFlags;
import com.android.internal.util.XmlUtils;

import dalvik.annotation.optimization.CriticalNative;
import dalvik.annotation.optimization.FastNative;

import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.lang.ref.Cleaner;
import java.lang.ref.Reference;

/**
 * Wrapper around a compiled XML file.
 */
@Hide
@VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
@RavenwoodKeepWholeClass
public final class XmlBlock implements AutoCloseable {
    private static final boolean DEBUG=false;
    public static final String ANDROID_RESOURCES = "http://schemas.android.com/apk/res/android";

    @UnsupportedAppUsage
    public XmlBlock(byte[] data) {
        mAssets = null;
        long xmlBlock = nativeCreate(data, 0, data.length);
        mStrings = new StringBlock(nativeGetStringBlock(xmlBlock), false);
        mUsesFeatureFlags = true;
        mState = new NativeState(xmlBlock, null, hashCode(), mStrings);
        mCleanable = AssetManager.getCleaner().register(this, new Destroyer(mState));
    }

    public XmlBlock(byte[] data, int offset, int size) {
        mAssets = null;
        long xmlBlock = nativeCreate(data, offset, size);
        mStrings = new StringBlock(nativeGetStringBlock(xmlBlock), false);
        mUsesFeatureFlags = true;
        mState = new NativeState(xmlBlock, null, hashCode(), mStrings);
        mCleanable = AssetManager.getCleaner().register(this, new Destroyer(mState));
    }

    @Override
    public void close() {
        synchronized (this) {
            if (mOpen) {
                mOpen = false;
                mCleanable.clean();
            }
        }
    }

    @UnsupportedAppUsage
    public XmlResourceParser newParser() {
        return newParser(ID_NULL);
    }

    public XmlResourceParser newParser(@AnyRes int resId) {
        synchronized (mState) {
            if (mState.mNative != 0) {
                return new Parser(nativeCreateParseState(mState.mNative, resId), this);
            }
            return null;
        }
    }

    /**
     * Returns a XmlResourceParser that validates the xml using the given validator.
     */
    public XmlResourceParser newParser(@AnyRes int resId, Validator validator) {
        synchronized (mState) {
            if (mState.mNative != 0) {
                return new Parser(nativeCreateParseState(mState.mNative, resId), this, validator);
            }
            return null;
        }
    }

    /**
     * Reference Error.h UNEXPECTED_NULL
     */
    private static final int ERROR_NULL_DOCUMENT = Integer.MIN_VALUE + 8;
    /**
     * The reason not to ResXMLParser::BAD_DOCUMENT which is -1 is that other places use the same
     * value. Reference Error.h BAD_VALUE = -EINVAL
     */
    private static final int ERROR_BAD_DOCUMENT = -EINVAL;

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    public final class Parser implements XmlResourceParser {
        Validator mValidator;
        private final Cleaner.Cleanable mCleanable;
        private final NativeState mState;

        Parser(long parseState, XmlBlock block) {
            mParseState = parseState;
            mState = block.mState;
            synchronized (mState) {
                mState.mOpenCount++;
            }
            mCleanable = AssetManager.getCleaner().register(this,
                    new ParserDestroyer(parseState, mState));
        }

        Parser(long parseState, XmlBlock block, Validator validator) {
            this(parseState, block);
            mValidator = validator;
        }

        @AnyRes
        public int getSourceResId() {
            try {
                return nativeGetSourceResId(mParseState);
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        public void setFeature(String name, boolean state) throws XmlPullParserException {
            if (FEATURE_PROCESS_NAMESPACES.equals(name) && state) {
                return;
            }
            if (FEATURE_REPORT_NAMESPACE_ATTRIBUTES.equals(name) && state) {
                return;
            }
            throw new XmlPullParserException("Unsupported feature: " + name);
        }
        public boolean getFeature(String name) {
            if (FEATURE_PROCESS_NAMESPACES.equals(name)) {
                return true;
            }
            if (FEATURE_REPORT_NAMESPACE_ATTRIBUTES.equals(name)) {
                return true;
            }
            return false;
        }
        public void setProperty(String name, Object value) throws XmlPullParserException {
            throw new XmlPullParserException("setProperty() not supported");
        }
        public Object getProperty(String name) {
            return null;
        }
        public void setInput(Reader in) throws XmlPullParserException {
            throw new XmlPullParserException("setInput() not supported");
        }
        public void setInput(InputStream inputStream, String inputEncoding) throws XmlPullParserException {
            throw new XmlPullParserException("setInput() not supported");
        }
        public void defineEntityReplacementText(String entityName, String replacementText) throws XmlPullParserException {
            throw new XmlPullParserException("defineEntityReplacementText() not supported");
        }
        public String getNamespacePrefix(int pos) throws XmlPullParserException {
            throw new XmlPullParserException("getNamespacePrefix() not supported");
        }
        public String getInputEncoding() {
            return null;
        }
        public String getNamespace(String prefix) {
            throw new RuntimeException("getNamespace() not supported");
        }
        public int getNamespaceCount(int depth) throws XmlPullParserException {
            throw new XmlPullParserException("getNamespaceCount() not supported");
        }
        public String getPositionDescription() {
            return "Binary XML file line #" + getLineNumber();
        }
        public String getNamespaceUri(int pos) throws XmlPullParserException {
            throw new XmlPullParserException("getNamespaceUri() not supported");
        }
        public int getColumnNumber() {
            return -1;
        }
        public int getDepth() {
            return mDepth;
        }
        @Nullable
        public String getText() {
            try {
                int id = nativeGetText(mParseState);
                return id >= 0 ? getSequenceString(mStrings.getSequence(id)) : null;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int getLineNumber() {
            try {
                final int lineNumber = nativeGetLineNumber(mParseState);
                if (lineNumber == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                return lineNumber;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int getEventType() throws XmlPullParserException {
            return mEventType;
        }
        public boolean isWhitespace() throws XmlPullParserException {
            // whitespace was stripped by aapt.
            return false;
        }
        public String getPrefix() {
            throw new RuntimeException("getPrefix not supported");
        }
        public char[] getTextCharacters(int[] holderForStartAndLength) {
            String txt = getText();
            char[] chars = null;
            if (txt != null) {
                holderForStartAndLength[0] = 0;
                holderForStartAndLength[1] = txt.length();
                chars = new char[txt.length()];
                txt.getChars(0, txt.length(), chars, 0);
            }
            return chars;
        }
        @Nullable
        public String getNamespace() {
            try {
                int id = nativeGetNamespace(mParseState);
                return id >= 0 ? getSequenceString(mStrings.getSequence(id)) : "";
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        @Nullable
        public String getName() {
            try {
                int id = nativeGetName(mParseState);
                return id >= 0 ? getSequenceString(mStrings.getSequence(id)) : null;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        @NonNull
        public String getAttributeNamespace(int index) {
            try {
                final int id = nativeGetAttributeNamespace(mParseState, index);
                if (id == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                if (DEBUG) System.out.println("getAttributeNamespace of " + index + " = " + id);
                if (id >= 0) {
                    return getSequenceString(mStrings.getSequence(id));
                } else if (id == -1) {
                    return "";
                }
                throw new IndexOutOfBoundsException(String.valueOf(index));
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        @NonNull
        public String getAttributeName(int index) {
            try {
                final int id = nativeGetAttributeName(mParseState, index);
                if (DEBUG) System.out.println("getAttributeName of " + index + " = " + id);
                if (id == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                if (id >= 0) return getSequenceString(mStrings.getSequence(id));
                throw new IndexOutOfBoundsException(String.valueOf(index));
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public String getAttributePrefix(int index) {
            throw new RuntimeException("getAttributePrefix not supported");
        }
        public boolean isEmptyElementTag() throws XmlPullParserException {
            // XXX Need to detect this.
            return false;
        }
        public int getAttributeCount() {
            if (mEventType == START_TAG) {
                try {
                    final int count = nativeGetAttributeCount(mParseState);
                    if (count == ERROR_NULL_DOCUMENT) {
                        throw new NullPointerException("Null document");
                    }
                    return count;
                } finally {
                    Reference.reachabilityFence(this);
                }
            } else {
                return -1;
            }
        }
        @NonNull
        public String getAttributeValue(int index) {
            try {
                final int id = nativeGetAttributeStringValue(mParseState, index);
                if (id == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                if (DEBUG) System.out.println("getAttributeValue of " + index + " = " + id);
                if (id >= 0) return getSequenceString(mStrings.getSequence(id));

                // May be some other type...  check and try to convert if so.
                final int t = nativeGetAttributeDataType(mParseState, index);
                if (t == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                if (t == TypedValue.TYPE_NULL) {
                    throw new IndexOutOfBoundsException(String.valueOf(index));
                }

                final int v = nativeGetAttributeData(mParseState, index);
                if (v == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                return TypedValue.coerceToString(t, v);
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public String getAttributeType(int index) {
            return "CDATA";
        }
        public boolean isAttributeDefault(int index) {
            return false;
        }
        public int nextToken() throws XmlPullParserException,IOException {
            return next();
        }
        public String getAttributeValue(String namespace, String name) {
            try {
                int idx = nativeGetAttributeIndex(mParseState, namespace, name);
                if (idx >= 0) {
                    if (DEBUG) {
                        System.out.println("getAttributeName of "
                                + namespace + ":" + name + " index = " + idx);
                    }
                    if (DEBUG) {
                        System.out.println(
                                "Namespace=" + getAttributeNamespace(idx)
                                + "Name=" + getAttributeName(idx)
                                + ", Value=" + getAttributeValue(idx));
                    }
                    String value = getAttributeValue(idx);
                    if (mValidator != null) {
                        mValidator.validateStrAttr(this, name, value);
                    }
                    return value;
                }
                return null;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int next() throws XmlPullParserException,IOException {
            try {
                if (!mStarted) {
                    mStarted = true;
                    return START_DOCUMENT;
                }
                if (mParseState == 0) {
                    return END_DOCUMENT;
                }
                int ev = nativeNext(mParseState);
                if (ev == ERROR_BAD_DOCUMENT) {
                    throw new XmlPullParserException("Corrupt XML binary file");
                }

                if (Flags.layoutReadwriteFlags() && mUsesFeatureFlags && ev == START_TAG) {
                    FlagInfo flag = nativeGetFlagInfo(mParseState);
                    if (flag != null && flag.mNameIndex > 0) {
                        AconfigFlags flags = AconfigFlags.getInstance();
                        String flagName = getSequenceString(mStrings.getSequence(flag.mNameIndex));
                        if (flags.skip(/* pkg= */ null, flagName, flag.mNegated)) {
                            int depth = 1;
                            while (depth > 0) {
                                int ev2 = nativeNext(mParseState);
                                if (ev2 == ERROR_BAD_DOCUMENT) {
                                    throw new XmlPullParserException("Corrupt XML binary file");
                                } else if (ev2 == START_TAG) {
                                    depth++;
                                } else if (ev2 == END_TAG) {
                                    depth--;
                                }
                            }
                            return next();
                        }
                    }
                }
                if (mDecNextDepth) {
                    mDepth--;
                    mDecNextDepth = false;
                }
                switch (ev) {
                    case START_TAG:
                        mDepth++;
                        break;
                    case END_TAG:
                        mDecNextDepth = true;
                        break;
                }
                mEventType = ev;
                if (mValidator != null) {
                    mValidator.validate(this);
                }
                if (ev == END_DOCUMENT) {
                    // Automatically close the parse when we reach the end of
                    // a document, since the standard XmlPullParser interface
                    // doesn't have such an API so most clients will leave us
                    // dangling.
                    close();
                }
                return ev;
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        public void require(int type, String namespace, String name) throws XmlPullParserException,IOException {
            if (type != getEventType()
                || (namespace != null && !namespace.equals( getNamespace () ) )
                || (name != null && !name.equals( getName() ) ) )
                throw new XmlPullParserException( "expected "+ TYPES[ type ]+getPositionDescription());
        }
        public String nextText() throws XmlPullParserException,IOException {
            if(getEventType() != START_TAG) {
               throw new XmlPullParserException(
                 getPositionDescription()
                 + ": parser must be on START_TAG to read next text", this, null);
            }
            int eventType = next();
            if(eventType == TEXT) {
               String result = getText();
               eventType = next();
               if(eventType != END_TAG) {
                 throw new XmlPullParserException(
                    getPositionDescription()
                    + ": event TEXT it must be immediately followed by END_TAG", this, null);
                }
                return result;
            } else if(eventType == END_TAG) {
               return "";
            } else {
               throw new XmlPullParserException(
                 getPositionDescription()
                 + ": parser must be on START_TAG or TEXT to read text", this, null);
            }
        }
        public int nextTag() throws XmlPullParserException,IOException {
            int eventType = next();
            if(eventType == TEXT && isWhitespace()) {   // skip whitespace
               eventType = next();
            }
            if (eventType != START_TAG && eventType != END_TAG) {
               throw new XmlPullParserException(
                   getPositionDescription()
                   + ": expected start or end tag", this, null);
            }
            return eventType;
        }

        public int getAttributeNameResource(int index) {
            try {
                final int resourceNameId = nativeGetAttributeResource(mParseState, index);
                if (resourceNameId == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                return resourceNameId;
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        public int getAttributeListValue(String namespace, String attribute,
                String[] options, int defaultValue) {
            try {
                int idx = nativeGetAttributeIndex(mParseState, namespace, attribute);
                if (idx >= 0) {
                    return getAttributeListValue(idx, options, defaultValue);
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public boolean getAttributeBooleanValue(String namespace, String attribute,
                boolean defaultValue) {
            try {
                int idx = nativeGetAttributeIndex(mParseState, namespace, attribute);
                if (idx >= 0) {
                    return getAttributeBooleanValue(idx, defaultValue);
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int getAttributeResourceValue(String namespace, String attribute,
                int defaultValue) {
            try {
                int idx = nativeGetAttributeIndex(mParseState, namespace, attribute);
                if (idx >= 0) {
                    return getAttributeResourceValue(idx, defaultValue);
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int getAttributeIntValue(String namespace, String attribute,
                int defaultValue) {
            try {
                int idx = nativeGetAttributeIndex(mParseState, namespace, attribute);
                if (idx >= 0) {
                    return getAttributeIntValue(idx, defaultValue);
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int getAttributeUnsignedIntValue(String namespace, String attribute,
                                                int defaultValue)
        {
            try {
                int idx = nativeGetAttributeIndex(mParseState, namespace, attribute);
                if (idx >= 0) {
                    return getAttributeUnsignedIntValue(idx, defaultValue);
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public float getAttributeFloatValue(String namespace, String attribute,
                float defaultValue) {
            try {
                int idx = nativeGetAttributeIndex(mParseState, namespace, attribute);
                if (idx >= 0) {
                    return getAttributeFloatValue(idx, defaultValue);
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        public int getAttributeListValue(int idx,
                String[] options, int defaultValue) {
            try {
                final int t = nativeGetAttributeDataType(mParseState, idx);
                if (t == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                final int v = nativeGetAttributeData(mParseState, idx);
                if (v == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                if (t == TypedValue.TYPE_STRING) {
                    return XmlUtils.convertValueToList(
                        mStrings.getSequence(v), options, defaultValue);
                }
                return v;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public boolean getAttributeBooleanValue(int idx,
                boolean defaultValue) {
            try {
                final int t = nativeGetAttributeDataType(mParseState, idx);
                if (t == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                // Note: don't attempt to convert any other types, because
                // we want to count on aapt doing the conversion for us.
                if (t >= TypedValue.TYPE_FIRST_INT && t <= TypedValue.TYPE_LAST_INT) {
                    final int v = nativeGetAttributeData(mParseState, idx);
                    if (v == ERROR_NULL_DOCUMENT) {
                        throw new NullPointerException("Null document");
                    }
                    return v != 0;
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int getAttributeResourceValue(int idx, int defaultValue) {
            try {
                final int t = nativeGetAttributeDataType(mParseState, idx);
                if (t == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                // Note: don't attempt to convert any other types, because
                // we want to count on aapt doing the conversion for us.
                if (t == TypedValue.TYPE_REFERENCE) {
                    final int v = nativeGetAttributeData(mParseState, idx);
                    if (v == ERROR_NULL_DOCUMENT) {
                        throw new NullPointerException("Null document");
                    }
                    return v;
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int getAttributeIntValue(int idx, int defaultValue) {
            try {
                final int t = nativeGetAttributeDataType(mParseState, idx);
                if (t == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                // Note: don't attempt to convert any other types, because
                // we want to count on aapt doing the conversion for us.
                if (t >= TypedValue.TYPE_FIRST_INT && t <= TypedValue.TYPE_LAST_INT) {
                    final int v = nativeGetAttributeData(mParseState, idx);
                    if (v == ERROR_NULL_DOCUMENT) {
                        throw new NullPointerException("Null document");
                    }
                    return v;
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public int getAttributeUnsignedIntValue(int idx, int defaultValue) {
            try {
                int t = nativeGetAttributeDataType(mParseState, idx);
                if (t == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                // Note: don't attempt to convert any other types, because
                // we want to count on aapt doing the conversion for us.
                if (t >= TypedValue.TYPE_FIRST_INT && t <= TypedValue.TYPE_LAST_INT) {
                    final int v = nativeGetAttributeData(mParseState, idx);
                    if (v == ERROR_NULL_DOCUMENT) {
                        throw new NullPointerException("Null document");
                    }
                    return v;
                }
                return defaultValue;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        public float getAttributeFloatValue(int idx, float defaultValue) {
            try {
                final int t = nativeGetAttributeDataType(mParseState, idx);
                if (t == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                // Note: don't attempt to convert any other types, because
                // we want to count on aapt doing the conversion for us.
                if (t == TypedValue.TYPE_FLOAT) {
                    final int v = nativeGetAttributeData(mParseState, idx);
                    if (v == ERROR_NULL_DOCUMENT) {
                        throw new NullPointerException("Null document");
                    }
                    return Float.intBitsToFloat(v);
                }
                throw new RuntimeException("not a float!");
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        @Nullable
        public String getIdAttribute() {
            try {
                final int id = nativeGetIdAttribute(mParseState);
                if (id == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                return id >= 0 ? getSequenceString(mStrings.getSequence(id)) : null;
            } finally {
                Reference.reachabilityFence(this);
            }
        }
        @Nullable
        public String getClassAttribute() {
            try {
                final int id = nativeGetClassAttribute(mParseState);
                if (id == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                return id >= 0 ? getSequenceString(mStrings.getSequence(id)) : null;
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        public int getIdAttributeResourceValue(int defaultValue) {
            //todo: create and use native method
            return getAttributeResourceValue(null, "id", defaultValue);
        }

        public int getStyleAttribute() {
            try {
                final int styleAttributeId = nativeGetStyleAttribute(mParseState);
                if (styleAttributeId == ERROR_NULL_DOCUMENT) {
                    throw new NullPointerException("Null document");
                }
                return styleAttributeId;
            } finally {
                Reference.reachabilityFence(this);
            }
        }

        private String getSequenceString(@Nullable CharSequence str) {
            if (str == null) {
                // A value of null retrieved from a StringPool indicates that retrieval of the
                // string failed due to incremental installation. The presence of all the XmlBlock
                // data is verified when it is created, so this exception must not be possible.
                throw new IllegalStateException("Retrieving a string from the StringPool of an"
                        + " XmlBlock should never fail");
            }
            return str.toString();
        }

        public void close() {
            boolean performClean = false;
            synchronized (mState) {
                if (mParseState != 0) {
                    mParseState = 0;
                    performClean = true;
                }
            }
            if (performClean) {
                mCleanable.clean();
            }
        }

        private static final class ParserDestroyer implements Runnable {
            private final long mParseState;
            private final NativeState mState;

            ParserDestroyer(long parseState, NativeState state) {
                mParseState = parseState;
                mState = state;
            }

            @Override
            public void run() {
                if (mParseState != 0) {
                    nativeDestroyParseState(mParseState);
                }
                mState.decOpenCount();
            }
        }

        @Nullable
        /*package*/ final CharSequence getPooledString(int id) {
            return mStrings.getSequence(id);
        }

        @UnsupportedAppUsage(maxTargetSdk = Build.VERSION_CODES.R, trackingBug = 170729553)
        /*package*/ long mParseState;
        private boolean mStarted = false;
        private boolean mDecNextDepth = false;
        private int mDepth = 0;
        private int mEventType = START_DOCUMENT;
    }

    /**
     * Create from an existing xml block native object.  This is
     * -extremely- dangerous -- only use it if you absolutely know what you
     *  are doing!  The given native object must exist for the entire lifetime
     *  of this newly creating XmlBlock.
     */
    XmlBlock(@Nullable AssetManager assets, long xmlBlock, boolean usesFeatureFlags) {
        mAssets = assets;
        mStrings = new StringBlock(nativeGetStringBlock(xmlBlock), false);
        mUsesFeatureFlags = usesFeatureFlags;
        mState = new NativeState(xmlBlock, assets, hashCode(), mStrings);
        mCleanable = AssetManager.getCleaner().register(this, new Destroyer(mState));
    }

    private @Nullable final AssetManager mAssets;
    /*package*/ final StringBlock mStrings;
    private boolean mOpen = true;
    private final boolean mUsesFeatureFlags;
    private final NativeState mState;
    private final Cleaner.Cleanable mCleanable;

    private static final class NativeState {
        long mNative;
        int mOpenCount;
        final StringBlock mStrings;
        final AssetManager mAssets;
        final int mHashCode;

        NativeState(long nativePtr, AssetManager assets, int hashCode, StringBlock strings) {
            mNative = nativePtr;
            mAssets = assets;
            mHashCode = hashCode;
            mStrings = strings;
            mOpenCount = 1;
        }

        void decOpenCount() {
            synchronized (this) {
                mOpenCount--;
                if (mOpenCount == 0) {
                    if (mStrings != null) {
                        mStrings.close();
                    }
                    if (mNative != 0) {
                        nativeDestroy(mNative);
                        mNative = 0;
                    }
                    if (mAssets != null) {
                        mAssets.xmlBlockGone(mHashCode);
                    }
                }
            }
        }
    }

    private static final class Destroyer implements Runnable {
        private final NativeState mState;

        Destroyer(NativeState state) {
            mState = state;
        }

        @Override
        public void run() {
            mState.decOpenCount();
        }
    }

    // This class only exists for JNI communication
    private static class FlagInfo {
        private int mNameIndex;
        private boolean mNegated;

        private FlagInfo(int nameIndex, boolean negated) {
            mNameIndex = nameIndex;
            mNegated = negated;
        }
    }

    private static final native long nativeCreate(byte[] data,
                                                 int offset,
                                                 int size);
    private static final native long nativeGetStringBlock(long obj);
    private static final native long nativeCreateParseState(long obj, int resId);
    private static final native void nativeDestroyParseState(long state);
    private static final native void nativeDestroy(long obj);

    // ----------- @FastNative ------------------

    @FastNative
    private static native int nativeGetAttributeIndex(
            long state, String namespace, String name);

    // ----------- @CriticalNative ------------------
    @CriticalNative
    /*package*/ static final native int nativeNext(long state);

    @CriticalNative
    private static final native int nativeGetNamespace(long state);

    @CriticalNative
    /*package*/ static final native int nativeGetName(long state);

    @CriticalNative
    private static final native int nativeGetText(long state);

    @CriticalNative
    private static final native int nativeGetLineNumber(long state);

    @CriticalNative
    private static final native int nativeGetAttributeCount(long state);

    @CriticalNative
    private static final native int nativeGetAttributeNamespace(long state, int idx);

    @CriticalNative
    private static final native int nativeGetAttributeName(long state, int idx);

    @CriticalNative
    private static final native int nativeGetAttributeResource(long state, int idx);

    @CriticalNative
    private static final native int nativeGetAttributeDataType(long state, int idx);

    @CriticalNative
    private static final native int nativeGetAttributeData(long state, int idx);

    @CriticalNative
    private static final native int nativeGetAttributeStringValue(long state, int idx);

    @CriticalNative
    private static final native int nativeGetIdAttribute(long state);

    @CriticalNative
    private static final native int nativeGetClassAttribute(long state);

    @CriticalNative
    private static final native int nativeGetStyleAttribute(long state);

    @CriticalNative
    private static final native int nativeGetSourceResId(long state);

    @FastNative
    private static final native FlagInfo nativeGetFlagInfo(long state);
}
