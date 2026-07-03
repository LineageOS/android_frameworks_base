package android.app.appfunctions;

import android.app.appfunctions.ExecuteAppFunctionAidlRequest;
import android.app.appfunctions.IExecuteAppFunctionCallback;
import android.os.ICancellationSignal;

/**
 * Interface representing a remote session to execute app functions.
 * @hide
 */
interface IAppFunctionSession {
    @JavaPassthrough(annotation="@android.annotation.RequiresPermission(value = android.Manifest.permission.EXECUTE_APP_FUNCTIONS, conditional = true)")
    ICancellationSignal executeAppFunction(
        in ExecuteAppFunctionAidlRequest request, in IExecuteAppFunctionCallback callback
    );

    @RequiresNoPermission
    oneway void close();
}
