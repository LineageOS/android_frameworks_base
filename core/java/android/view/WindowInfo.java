/*
 * Copyright (C) 2014 The Android Open Source Project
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

package android.view;

import android.annotation.Hide;
import android.app.ActivityTaskManager;
import android.graphics.Matrix;
import android.graphics.Region;
import android.os.IBinder;
import android.os.LocaleList;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Pools;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * This class represents information about a window from the
 * window manager to another part of the system.
 */
@Hide
public class WindowInfo implements Parcelable {
    private static final int MAX_POOL_SIZE = 10;

    private static final Pools.SynchronizedPool<WindowInfo> sPool =
            new Pools.SynchronizedPool<WindowInfo>(MAX_POOL_SIZE);

    public int type;
    public int layer;
    public IBinder token;
    public IBinder parentToken;
    // The attached window that is directly associated with this one, which may provide controls
    // that affect this window (ie. a caption bar window may control this task)
    public IBinder attachedToWindowToken;
    public IBinder activityToken;
    public boolean focused;
    public Region regionInScreen = new Region();
    public List<IBinder> childTokens;
    // The list of windows that this window is associated with and may affect (ie. if this window
    // is a caption bar, the attachedByWindowTokens may be the task it controls)
    public List<IBinder> attachedByWindowTokens;
    public CharSequence title;
    public long accessibilityIdOfAnchor = AccessibilityNodeInfo.UNDEFINED_NODE_ID;
    public boolean inPictureInPicture;
    public boolean hasFlagWatchOutsideTouch;
    public int displayId = Display.INVALID_DISPLAY;
    public int taskId = ActivityTaskManager.INVALID_TASK_ID;

    /**
     * The region of the window that has been verified as transparent.
     */
    @Hide
    public Region verifiedTransparentRegion = new Region();

    // The matrix applied to the bounds in window coordinate to get the corresponding values in
    // screen coordinates.
    public float[] mTransformMatrix = new float[9];

    public MagnificationSpec mMagnificationSpec = new MagnificationSpec();

    public LocaleList locales = LocaleList.getEmptyLocaleList();

    private WindowInfo() {
        /* do nothing - hide constructor */
    }

    public static WindowInfo obtain() {
        WindowInfo window = sPool.acquire();
        if (window == null) {
            window = new WindowInfo();
        }
        return window;
    }

    public static WindowInfo obtain(WindowInfo other) {
        WindowInfo window = obtain();
        window.displayId = other.displayId;
        window.taskId = other.taskId;
        window.type = other.type;
        window.layer = other.layer;
        window.token = other.token;
        window.parentToken = other.parentToken;
        window.attachedToWindowToken = other.attachedToWindowToken;
        window.activityToken = other.activityToken;
        window.focused = other.focused;
        window.regionInScreen.set(other.regionInScreen);
        window.title = other.title;
        window.accessibilityIdOfAnchor = other.accessibilityIdOfAnchor;
        window.inPictureInPicture = other.inPictureInPicture;
        window.hasFlagWatchOutsideTouch = other.hasFlagWatchOutsideTouch;
        window.verifiedTransparentRegion.set(other.verifiedTransparentRegion);
        for (int i = 0; i < window.mTransformMatrix.length; i++) {
            window.mTransformMatrix[i] = other.mTransformMatrix[i];
        }

        if (other.childTokens != null && !other.childTokens.isEmpty()) {
            if (window.childTokens == null) {
                window.childTokens = new ArrayList<>(other.childTokens);
            } else {
                window.childTokens.clear();
                window.childTokens.addAll(other.childTokens);
            }
        }
        if (other.attachedByWindowTokens != null && !other.attachedByWindowTokens.isEmpty()) {
            if (window.attachedByWindowTokens == null) {
                window.attachedByWindowTokens = new ArrayList<>(other.attachedByWindowTokens);
            } else {
                window.attachedByWindowTokens.clear();
                window.attachedByWindowTokens.addAll(other.attachedByWindowTokens);
            }
        }
        window.mMagnificationSpec.setTo(other.mMagnificationSpec);
        window.locales = other.locales;
        return window;
    }

    public void recycle() {
        clear();
        sPool.release(this);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel parcel, int flags) {
        parcel.writeInt(displayId);
        parcel.writeInt(taskId);
        parcel.writeInt(type);
        parcel.writeInt(layer);
        parcel.writeStrongBinder(token);
        parcel.writeStrongBinder(parentToken);
        parcel.writeStrongBinder(attachedToWindowToken);
        parcel.writeStrongBinder(activityToken);
        parcel.writeInt(focused ? 1 : 0);
        regionInScreen.writeToParcel(parcel, flags);
        parcel.writeCharSequence(title);
        parcel.writeLong(accessibilityIdOfAnchor);
        parcel.writeInt(inPictureInPicture ? 1 : 0);
        parcel.writeInt(hasFlagWatchOutsideTouch ? 1 : 0);
        parcel.writeFloatArray(mTransformMatrix);
        verifiedTransparentRegion.writeToParcel(parcel, flags);

        if (childTokens != null && !childTokens.isEmpty()) {
            parcel.writeInt(1);
            parcel.writeBinderList(childTokens);
        } else {
            parcel.writeInt(0);
        }
        if (attachedByWindowTokens != null && !attachedByWindowTokens.isEmpty()) {
            parcel.writeInt(1);
            parcel.writeBinderList(attachedByWindowTokens);
        } else {
            parcel.writeInt(0);
        }
        mMagnificationSpec.writeToParcel(parcel, flags);
        parcel.writeParcelable(locales, flags);
    }

    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder();
        builder.append("WindowInfo[");
        builder.append("title=").append(title);
        builder.append(", displayId=").append(displayId);
        builder.append(", taskId=").append(taskId);
        builder.append(", type=").append(type);
        builder.append(", layer=").append(layer);
        builder.append(", token=").append(token);
        builder.append(", region=").append(regionInScreen);
        builder.append(", verifiedTransparentRegion=").append(verifiedTransparentRegion);
        builder.append(", bounds=").append(regionInScreen.getBounds());
        builder.append(", parent=").append(parentToken);
        builder.append(", attachedTo=").append(attachedToWindowToken);
        builder.append(", focused=").append(focused);
        builder.append(", children=").append(childTokens);
        builder.append(", attachedBy=").append(attachedByWindowTokens);
        builder.append(", accessibility anchor=").append(accessibilityIdOfAnchor);
        builder.append(", pictureInPicture=").append(inPictureInPicture);
        builder.append(", watchOutsideTouch=").append(hasFlagWatchOutsideTouch);
        Matrix matrix = new Matrix();
        matrix.setValues(mTransformMatrix);
        builder.append(", mTransformMatrix=").append(matrix);
        builder.append(", mMagnificationSpec=").append(mMagnificationSpec);
        builder.append(", locales=").append(locales);
        builder.append(']');
        return builder.toString();
    }

    private void initFromParcel(Parcel parcel) {
        displayId = parcel.readInt();
        taskId = parcel.readInt();
        type = parcel.readInt();
        layer = parcel.readInt();
        token = parcel.readStrongBinder();
        parentToken = parcel.readStrongBinder();
        attachedToWindowToken = parcel.readStrongBinder();
        activityToken = parcel.readStrongBinder();
        focused = (parcel.readInt() == 1);
        regionInScreen = Region.CREATOR.createFromParcel(parcel);
        title = parcel.readCharSequence();
        accessibilityIdOfAnchor = parcel.readLong();
        inPictureInPicture = (parcel.readInt() == 1);
        hasFlagWatchOutsideTouch = (parcel.readInt() == 1);
        parcel.readFloatArray(mTransformMatrix);
        verifiedTransparentRegion = Region.CREATOR.createFromParcel(parcel);
        final boolean hasChildren = (parcel.readInt() == 1);
        if (hasChildren) {
            if (childTokens == null) {
                childTokens = new ArrayList<>();
            }
            parcel.readBinderList(childTokens);
        }
        final boolean hasAttachedBy = (parcel.readInt() == 1);
        if (hasAttachedBy) {
            if (attachedByWindowTokens == null) {
                attachedByWindowTokens = new ArrayList<>();
            }
            parcel.readBinderList(attachedByWindowTokens);
        }
        mMagnificationSpec = MagnificationSpec.CREATOR.createFromParcel(parcel);
        locales = parcel.readParcelable(null, LocaleList.class);
    }

    private void clear() {
        displayId = Display.INVALID_DISPLAY;
        taskId = ActivityTaskManager.INVALID_TASK_ID;
        type = 0;
        layer = 0;
        token = null;
        parentToken = null;
        attachedToWindowToken = null;
        activityToken = null;
        focused = false;
        regionInScreen.setEmpty();
        verifiedTransparentRegion.setEmpty();
        if (childTokens != null) {
            childTokens.clear();
        }
        if (attachedByWindowTokens != null) {
            attachedByWindowTokens.clear();
        }
        inPictureInPicture = false;
        hasFlagWatchOutsideTouch = false;
        for (int i = 0; i < mTransformMatrix.length; i++) {
            mTransformMatrix[i] = 0;
        }
        mMagnificationSpec.clear();
        title = null;
        accessibilityIdOfAnchor = AccessibilityNodeInfo.UNDEFINED_NODE_ID;
        locales = LocaleList.getEmptyLocaleList();
    }

    public static final @android.annotation.NonNull Parcelable.Creator<WindowInfo> CREATOR =
            new Creator<WindowInfo>() {
        @Override
        public WindowInfo createFromParcel(Parcel parcel) {
            WindowInfo window = obtain();
            window.initFromParcel(parcel);
            return window;
        }

        @Override
        public WindowInfo[] newArray(int size) {
            return new WindowInfo[size];
        }
    };
}
