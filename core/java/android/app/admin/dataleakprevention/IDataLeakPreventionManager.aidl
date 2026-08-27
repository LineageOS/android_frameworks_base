package android.app.admin.dataleakprevention;

import android.app.admin.dataleakprevention.CheckContentUriAccessParams;
import android.app.admin.dataleakprevention.CheckContentUriOperationParams;
import android.app.admin.dataleakprevention.DataLeakPreventionVerdictTransport;
import android.os.UserHandle;
import android.print.PrintJobInfo;

/**
 * Interface for DataLeakPreventionManager for managing DataLeakPreventionManagerService.
 *
 * @hide
 */
interface IDataLeakPreventionManager {
    /**
     * Returns whether Data Leak Prevention (DLP) is enabled for the specified user.
     */
    @EnforcePermission("CHECK_DATA_LEAK_PREVENTION")
    boolean isDataLeakPreventionEnabledForUser(in int userId);

    /**
     * Evaluates whether a content URI operation (e.g., copy/move) is allowed
     * as specified in params.
     */
    @EnforcePermission("CHECK_DATA_LEAK_PREVENTION")
    DataLeakPreventionVerdictTransport checkContentUriOperation(
            in CheckContentUriOperationParams params, in int uiHandlingMode);

    /**
     * Evaluates whether a specific app (UID) can access the content URI specified in params.
     */
    @EnforcePermission("CHECK_DATA_LEAK_PREVENTION")
    DataLeakPreventionVerdictTransport checkContentUriAccess(
            in CheckContentUriAccessParams params, in int uiHandlingMode);

    /**
     * Checks whether a printing action is allowed by Data Leak Prevention policy.
     */
    @EnforcePermission("CHECK_DATA_LEAK_PREVENTION")
    DataLeakPreventionVerdictTransport checkPrintingAction(
            in int userId, in PrintJobInfo info);
}
