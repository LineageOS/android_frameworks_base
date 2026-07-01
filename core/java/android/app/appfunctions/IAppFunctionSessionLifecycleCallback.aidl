package android.app.appfunctions;

import android.os.ParcelableException;
import android.app.appfunctions.IAppFunctionSession;

/**
 * Callback for AppFunctionSession operations.
 *
 * @hide
 */
oneway interface IAppFunctionSessionLifecycleCallback {
    void onSessionCreated(in IAppFunctionSession session);
    void onError(in ParcelableException exception);
    void onSessionClosed();
}
