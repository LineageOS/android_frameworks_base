/*
 * Copyright (C) 2007 The Android Open Source Project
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

package android.database.sqlite;

import android.annotation.Hide;
import android.compat.annotation.UnsupportedAppUsage;

import java.io.Closeable;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/**
 * An object created from a SQLiteDatabase that can be closed.
 *
 * This class implements a primitive reference counting scheme for database objects.
 */
@android.ravenwood.annotation.RavenwoodKeepWholeClass
public abstract class SQLiteClosable implements Closeable {
    @UnsupportedAppUsage
    private volatile int mReferenceCount = 1;

    private static final VarHandle sRef;

    /**
     * True if the instance should record when it was closed.  Tracking closure can be expensive,
     * so it is best reserved for subclasses that have long lifetimes.
     */
    @Hide
    protected volatile boolean mTrackClosure = false;

    /**
     * The caller that finally released this instance.  If this is not null, it is supplied as the
     * cause to the IllegalStateException that is thrown when the object is reopened.  Subclasses
     * are responsible for populating this field, if they wish to use it.
     */
    private volatile Throwable mClosedBy = null;

    private static final VarHandle sClosedBy;

    static {
        try {
            MethodHandles.Lookup l = MethodHandles.lookup();
            sRef = l.findVarHandle(SQLiteClosable.class, "mReferenceCount", int.class);
            sClosedBy = l.findVarHandle(SQLiteClosable.class, "mClosedBy", Throwable.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /**
     * Called when the last reference to the object was released by
     * a call to {@link #releaseReference()} or {@link #close()}.
     */
    protected abstract void onAllReferencesReleased();

    /**
     * Called when the last reference to the object was released by
     * a call to {@link #releaseReferenceFromContainer()}.
     *
     * @deprecated Do not use.
     */
    @Deprecated
    protected void onAllReferencesReleasedFromContainer() {
        onAllReferencesReleased();
    }

    /**
     * Acquires a reference to the object.
     *
     * @throws IllegalStateException if the last reference to the object has already
     * been released.
     */
    public void acquireReference() {
        while (true) {
            int refCount = (int) sRef.getOpaque(this);
            if (refCount <= 0) {
                throw new IllegalStateException(
                        "attempt to re-open an already-closed object: " + this,
                        (Throwable) sClosedBy.getOpaque(this));
            }
            if (sRef.compareAndSet(this, refCount, refCount + 1)) {
                break;
            }
        }
    }

    /**
     * Releases a reference to the object, closing the object if the last reference
     * was released.
     *
     * @see #onAllReferencesReleased()
     */
    public void releaseReference() {
        if (((int) sRef.getAndAdd(this, -1)) == 1) {
            onAllReferencesReleased();
        }
        java.lang.ref.Reference.reachabilityFence(this);
    }

    /**
     * Releases a reference to the object that was owned by the container of the object,
     * closing the object if the last reference was released.
     *
     * @see #onAllReferencesReleasedFromContainer()
     * @deprecated Do not use.
     */
    @Deprecated
    public void releaseReferenceFromContainer() {
        if (((int) sRef.getAndAdd(this, -1)) == 1) {
            onAllReferencesReleasedFromContainer();
        }
    }

    /**
     * Releases a reference to the object, closing the object if the last reference
     * was released.
     *
     * Calling this method is equivalent to calling {@link #releaseReference}.
     *
     * @see #releaseReference()
     * @see #onAllReferencesReleased()
     */
    public void close() {
        releaseReference();
        if (mTrackClosure && sClosedBy.getOpaque(this) == null) {
            String name = getClass().getName();
            sClosedBy.compareAndSet(
                    this, null, new Exception("closed by " + name + ".close()"));
        }
    }
}
