package android.app.appfunctions;

/**
 * Interface representing a remote session to execute app functions.
 * @hide
 */
oneway interface IAppFunctionSession {
    @RequiresNoPermission
    void close();
}
