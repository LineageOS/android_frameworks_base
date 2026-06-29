/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.pm;

import static android.os.Process.ROOT_UID;
import static android.os.Process.SHELL_UID;
import static android.os.Process.SYSTEM_UID;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_BACKUP;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_CACHE;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_CRATES;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_DATABASE;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_FILES;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_PREFS;
import static android.os.UserManager.CONTEXT_ISSUE_USERLESS_METHOD_CALL_FROM_SYSTEM;
import static android.os.UserManager.ContextIssueType;
import static android.os.UserManager.UserLockLoggingStatus;
import static android.os.UserManager.userLockLoggingStatusToString;

import android.annotation.Nullable;
import android.annotation.SpecialUsers.CanBeALL;
import android.annotation.UserIdInt;
import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.multiuser.Flags;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.ShellCommand;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.os.UserManager;
import android.service.notification.StatusBarNotification;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.DebugUtils;
import android.util.IndentingPrintWriter;
import android.util.SparseArray;
import android.util.SparseIntArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.internal.util.DumpUtils;
import com.android.server.utils.Slogf;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Class used to report events that indicate the potential existence of non-multiuser-compliant
 * features, such as the API calls to check for "main user" (deprecated) and the activities and
 * notifications on headless system user.
 */
final class MultiuserComplianceLogger extends Binder {

    static final String SERVICE_NAME = "multiuser_compliance_logger";

    private static final String TAG = SERVICE_NAME;

    private static final String PROP_ENABLE_IT = "fw.user.log_non_compliance";

    /**
     * When this property is set to {@code true}, the title of the notifications shown in the HSU
     * (Headless System User) will be logged.
     *
     * <p>This is fine because it's unlikely that the title will contain PII:
     *   <ul>
     *     <li>If the target user is USER_SYSTEM, it wouldn't have PII because the HSU is not
     *         associated with a “human” user (for example, it cannot have accounts or apps manually
     *         installed from the app store).
     *     <li>If it's USER_ALL, the same title would be shown to all users – hence, if a
     *         system app / service is adding PII about a particular user in the title of a
     *         notification sent to USER_ALL, it’s leaking that PII to the other users.
     *   </ul>
     */
    @VisibleForTesting
    static final String PROP_SHOW_HSU_NOTIFICATION_TITLE = "fw.user.log_hsu_notification_title";

    private static final int PROP_ENABLED = 1;
    private static final int PROP_DEFAULT = -1;

    private final Context mContext;
    private final Handler mHandler;
    private final Injector mInjector;

    // TODO(b/414326600): we need to resolve the uid -> package when saving the metrics, otherwise
    // dump() would show it as "unknown" if the package is removed

    // TODO(b/414326600): merge collections below and/or use the proper proto / structure. For
    // example, instead of having 2 sets for mLaunchedHsuActivities and mBlockedHsuActivities,
    // we should have just one for the activity and an @IntDef with the result.

    /** Key is "absolute" uid  / app id (i.e., stripping out the user id part), value is count. */
    @Nullable
    private final SparseIntArray mGetMainUserCalls;

    /** Key is "absolute" uid  / app id (i.e., stripping out the user id part), value is count. */
    @Nullable
    private final SparseIntArray mIsMainUserCalls;

    /** Key is package name, value is list of callers (typically class:line) */
    @Nullable
    private final ArrayMap<String, ArraySet<String>> mContextUserlessCalls;

    /** Key is canonical UID (appId), value is a List of issues for that UID. */
    @Nullable
    private final SparseArray<List<ContextStorageIssue>> mContextStorageIssues;

    /**
     * Activities launched while the current user is the headless system user.
     *
     * <p>Key is activity name, value is number of times it was launched.
     */
    @Nullable
    private final Map<ComponentName, Integer> mLaunchedHsuActivities;

    /**
     * Activities blocked while the current user is the headless system user.
     *
     * <p>Key is activity name, value is number of times it was blocked.
     */
    @Nullable
    private final Map<ComponentName, Integer> mBlockedHsuActivities;

    /**
     * Notifications posted while the current user is the headless system user.
     *
     * <p>Key is notification, value is number of times it was blocked.
     */
    @Nullable
    private final Map<HsuNotification, Integer> mPostedHsuNotifications;

    /**
     * Notifications blocked while the current user is the headless system user.
     *
     * <p>Key is notification, value is number of times it was blocked.
     */
    @Nullable
    private final Map<HsuNotification, Integer> mBlockedHsuNotifications;

    private final int mMaxEntriesPerUid;

    @VisibleForTesting
    record HsuNotification(
            String pkg,
            @Nullable String tag,
            int id,
            @CanBeALL @UserIdInt int targetUserId,
            int visibility,
            @Nullable String title,
            boolean redacted,
            @Nullable String category,
            @Nullable String channel) {

        HsuNotification {
            if (title == null) {
                redacted = false;
            } else {
                // TODO(b/414326600): current notifications are only logged for the HSU, but if /
                // once the mechanism becomes more generic, it should check that the actual user is
                // the HSU (notice that's different than the target user, which could be USER_ALL).
                redacted = !SystemProperties.getBoolean(PROP_SHOW_HSU_NOTIFICATION_TITLE, false);
                if (redacted) {
                    title = title.length() + "_chars";
                }
            }
        }

        void dump(IndentingPrintWriter pw) {
            pw.print("[pkg="); pw.print(pkg);
            pw.print(", tag="); pw.print(tag);
            pw.print(", id="); pw.print(id);
            pw.print(", targetUserId="); pw.print(targetUserId);
            pw.print(", title=");
            if (title == null) {
                pw.print("null");
            } else if (redacted) {
                // Don't need to wrap with "" (i.e. "title") as it will be X_chars
                pw.printf("%s (redacted)", title);
            } else {
                pw.printf("\"%s\"", title);
            }
            pw.print(", vis="); pw.print(Notification.visibilityToString(visibility));
            pw.print(", category="); pw.print(category);
            pw.print(", channel="); pw.print(channel);
            pw.print("]");
        }

        @Override
        public int hashCode() {
            return Objects.hash(category, channel, id, pkg, redacted, tag, targetUserId, title,
                    visibility);
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof HsuNotification)) {
                return false;
            }
            HsuNotification other = (HsuNotification) obj;
            return Objects.equals(category, other.category)
                    && Objects.equals(channel, other.channel) && id == other.id
                    && Objects.equals(pkg, other.pkg) && redacted == other.redacted
                    && Objects.equals(tag, other.tag) && targetUserId == other.targetUserId
                    && Objects.equals(title, other.title) && visibility == other.visibility;
        }
    }

    @VisibleForTesting
    record ContextStorageIssue(
            @ContextIssueType int issueType,
            @UserLockLoggingStatus int userLockLoggingStatus,
            int userId,
            String packageName,
            String caller) {

        void dump(IndentingPrintWriter pw) {
            pw.print("[pkg="); pw.print(packageName);
            pw.print(", userId="); pw.print(userId);
            pw.print(", lockState=");
            pw.print(userLockLoggingStatusToString(userLockLoggingStatus));
            pw.print(", issueType="); pw.print(contextStorageIssueToString(issueType));
            pw.print(", caller="); pw.print(caller);
            pw.print("]");
        }
    }

    MultiuserComplianceLogger(Context context) {
        this(context, BackgroundThread.getHandler(), new Injector() {});
    }

    @VisibleForTesting
    MultiuserComplianceLogger(Context context, Handler handler, Injector injector) {
        mContext = context;
        mHandler = handler;
        mInjector = injector;
        if (Build.isDebuggable()
                || SystemProperties.getInt(PROP_ENABLE_IT, PROP_DEFAULT) == PROP_ENABLED) {
            mGetMainUserCalls = new SparseIntArray();
            mIsMainUserCalls = new SparseIntArray();
            mLaunchedHsuActivities = new LinkedHashMap<>();
            mBlockedHsuActivities = new LinkedHashMap<>();
            mPostedHsuNotifications = new LinkedHashMap<>();
            mBlockedHsuNotifications = new LinkedHashMap<>();
            mContextUserlessCalls = new ArrayMap<>();
            mContextStorageIssues = new SparseArray<>();
        } else {
            mGetMainUserCalls = null;
            mIsMainUserCalls = null;
            mLaunchedHsuActivities = null;
            mBlockedHsuActivities = null;
            mPostedHsuNotifications = null;
            mBlockedHsuNotifications = null;
            mContextUserlessCalls = null;
            mContextStorageIssues = null;
        }
        mMaxEntriesPerUid = SystemProperties.getInt("fw.user.max_compliance_entries", 10);
    }

    void logGetMainUserCall(int callingUid) {
        logMainUserCall(mGetMainUserCalls, callingUid);
    }

    void logIsMainUserCall(int callingUid) {
        logMainUserCall(mIsMainUserCalls, callingUid);
    }

    private void logMainUserCall(@Nullable SparseIntArray calls, int callingUid) {
        if (calls == null) {
            return;
        }

        mHandler.post(() -> {
            int canonicalUid = UserHandle.getAppId(callingUid);
            int newCount = calls.get(canonicalUid, 0) + 1;
            calls.put(canonicalUid, newCount);
        });
    }

    void logContextIssue(@ContextIssueType int issueType,
            @UserLockLoggingStatus int userLockLoggingStatus, int userId,
            String packageName, String caller) {
        switch (issueType) {
            case CONTEXT_ISSUE_USERLESS_METHOD_CALL_FROM_SYSTEM -> {
                final int callingUid = mInjector.getBinderCallingUid();
                if (callingUid != SYSTEM_UID) {
                    // This method is only used to log calls from SYSTEM_UID (and ContextImpl checks
                    // that but given that any app could call the binder transaction, this extra
                    // check prevents malicious apps from spamming the metrics.
                    // Ideally it should throw a SecurityException instead of logging, but that
                    // might break unit tests (and it cannot be logged with wtf() as it's
                    // resource-intensive and a malicious app could use it to DDoS the system).
                    Slogf.e(TAG,
                            "logContextIssue(CONTEXT_ISSUE_USERLESS_METHOD_CALL_FROM_SYSTEM, %s, "
                            + "%s) called from app (uid %d); ignoring it", packageName, caller,
                            callingUid);
                    return;
                }
                logUserlessContextCallFromSystemProcess(packageName, caller);
            }
            case CONTEXT_ISSUE_STORAGE_ACCESS_FILES,
                 CONTEXT_ISSUE_STORAGE_ACCESS_PREFS,
                 CONTEXT_ISSUE_STORAGE_ACCESS_CACHE,
                 CONTEXT_ISSUE_STORAGE_ACCESS_DATABASE,
                 CONTEXT_ISSUE_STORAGE_ACCESS_BACKUP,
                 CONTEXT_ISSUE_STORAGE_ACCESS_CRATES -> {
                // Note: other methods don't need to check callingUid due to max entries
                // limitations.
                logContextStorageIssue(
                        issueType, userLockLoggingStatus, userId, packageName, caller);
            }
            default -> Slogf.e(TAG, "logContextIssue(): invalid issue type %d", issueType);
        }
    }

    // NOTE: we cannot infer the package from the calling uid, as the calling uid should be
    // the system in the "legitimated" usage, and hence the package resolved to "shared", so
    // it's passed as an argument.
    @VisibleForTesting
    void logUserlessContextCallFromSystemProcess(String pkgName, String caller) {
        if (mContextUserlessCalls == null) {
            return;
        }
        mHandler.post(() -> {
            var issues = mContextUserlessCalls.get(pkgName);
            if (issues == null) {
                issues = new ArraySet<>();
                mContextUserlessCalls.put(pkgName, issues);
            }
            if (issues.contains(caller)) {
                return;
            }
            issues.add(caller);
        });
    }

    // TODO(b/414326600): we need to resolve the uid -> package when saving the metrics, otherwise
    // dump() would show it as "unknown" if the package is removed
    @VisibleForTesting
    void logContextStorageIssue(@ContextIssueType int issueType,
            @UserLockLoggingStatus int userLockLoggingStatus, int userId,
            String packageName, String caller) {
        if (mContextStorageIssues == null) {
            return;
        }
        mHandler.post(() -> {
            int uid;
            try {
                uid = mContext.getPackageManager().getPackageUidAsUser(packageName, userId);
            } catch (PackageManager.NameNotFoundException e) {
                Slogf.e(TAG,
                        "logContextStorageIssue(): package %s not found for user %d",
                        packageName, userId);
                return;
            }
            int canonicalUid = UserHandle.getAppId(uid);

            List<ContextStorageIssue> uidIssues = mContextStorageIssues.get(canonicalUid);
            if (uidIssues == null) {
                uidIssues = new ArrayList<>();
                mContextStorageIssues.put(canonicalUid, uidIssues);
            }

            if (uidIssues.size() >= mMaxEntriesPerUid) {
                return;
            }

            ContextStorageIssue issue = new ContextStorageIssue(
                    issueType, userLockLoggingStatus, userId, packageName, caller);

            if (uidIssues.contains(issue)) {
                return;
            }

            uidIssues.add(issue);
        });
    }

    void logLaunchedHsuActivity(ComponentName activity) {
        incrementCount(mLaunchedHsuActivities, activity);
    }

    void logBlockedHsuActivity(ComponentName activity) {
        incrementCount(mBlockedHsuActivities, activity);
    }

    void logBlockedHsuNotification(StatusBarNotification sbn) {
        logHsuNotification(mBlockedHsuNotifications, sbn);
    }

    void logPostedHsuNotification(StatusBarNotification sbn) {
        logHsuNotification(mPostedHsuNotifications, sbn);
    }

    void logHsuNotification(@Nullable Map<HsuNotification, Integer> notifications,
            StatusBarNotification sbn) {
        if (notifications == null) {
            return;
        }
        Notification notification = sbn.getNotification();
        CharSequence tmpTitle = notification.extras.getCharSequence(Notification.EXTRA_TITLE);
        String title = tmpTitle == null ? null : tmpTitle.toString();
        // NOTE: title could have PII, so it must be redacted, but that's done in the
        // HsuNotification constructor.
        // TODO(b/483110541, 414326600): the channel on the notification object is not
        // guaranteed to be the channel the notification is actually posted to, so we might
        // need to add it as an argument (on this method and related places)
        HsuNotification notif = new HsuNotification(
                sbn.getPackageName(), sbn.getTag(), sbn.getId(), sbn.getUser().getIdentifier(),
                notification.visibility, title, /* redacted= */ true, notification.category,
                notification.getChannelId());
        incrementCount(notifications, notif);
    }

    private <T> void incrementCount(Map<T, Integer> map, T element) {
        if (map == null) {
            return;
        }
        mHandler.post(() -> {
            Integer currentCount = map.get(element);
            if (currentCount == null) {
                map.put(element, 1);
            } else {
                map.put(element, currentCount + 1);
            }
        });
    }

    @Override
    public void onShellCommand(FileDescriptor in, FileDescriptor out,
            FileDescriptor err, String[] args, ShellCallback callback,
            ResultReceiver resultReceiver) {
        new MultiuserComplianceLoggerShellCommand(this).exec(this, in, out, err, args, callback,
                resultReceiver);
    }

    @Override
    protected void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
        if (!DumpUtils.checkDumpPermission(mContext, TAG, pw)) return;

        dump(new IndentingPrintWriter(pw));
    }

    void dump(IndentingPrintWriter pw) {
        dumpDeprecatedCalls(pw, "getMainUser", mGetMainUserCalls);
        pw.println();
        dumpDeprecatedCalls(pw, "isMainUser", mIsMainUserCalls);
        pw.println();
        dumpContextUserlessCalls(pw);
        pw.println();
        dumpContextStorageIssues(pw);

        // Sections below would be no-op when not HSUM, so there's no point on dumping them...
        if (!UserManager.isHeadlessSystemUserMode()) {
            return;
        }
        pw.println();
        dumpHsuActivities(pw, mBlockedHsuActivities, "blocked");
        pw.println();
        dumpHsuActivities(pw, mLaunchedHsuActivities, "launched");
        pw.println();
        dumpHsuNotifications(pw, mBlockedHsuNotifications, "blocked");
        pw.println();
        dumpHsuNotifications(pw, mPostedHsuNotifications, "posted");
    }

    private void dumpDeprecatedCalls(
            IndentingPrintWriter pw, String method, @Nullable SparseIntArray calls) {
        if (calls == null) {
            pw.printf("Not logging %s() calls\n", method);
            return;
        }

        // TODO(b/414326600): should dump in the mHandler thread (as its state is written in that
        // thread), but it would require blocking the caller until it's done

        // TODO(b/414326600): should also dump on proto, but we need to wait until the format is
        // properly defined (for example, we might want to log a generic "user violation" that would
        // include other metrics such as stuff that shouldn't be called when the current user is the
        // headless system user)
        int size = calls.size();
        pw.printf("%d apps called %s()\n", size, method);
        pw.increaseIndent();
        for (int i = 0; i < size; i++) {
            int canonicalUid = calls.keyAt(i);
            int count = calls.valueAt(i);
            String pkgName = getPackageNameForLoggingPurposes(canonicalUid);
            // uid is the canonical UID, but including "canonical" would add extra churn / bytes
            pw.printf("UID %d (%s): %d calls\n", canonicalUid, pkgName, count);
        }
        pw.decreaseIndent();
    }

    private void dumpContextUserlessCalls(IndentingPrintWriter pw) {
        if (mContextUserlessCalls == null) {
            pw.printf("Not logging context issues");
            return;
        }
        // TODO(b/414326600): should dump in the mHandler thread (as its state is written in that
        // thread), but it would require blocking the caller until it's done

        // TODO(b/414326600): should also dump on proto, but we need to wait until the format is
        // properly defined (for example, we might want to log a generic "user violation" that would
        // include other metrics such as stuff that shouldn't be called when the current user is the
        // headless system user)

        int numberApps = mContextUserlessCalls.size();
        pw.printf("%d apps made Context calls on system process without explicit user:\n",
                numberApps);
        pw.increaseIndent();
        for (int i = 0; i < numberApps; i++) {
            var pkgName = mContextUserlessCalls.keyAt(i);
            var callers = mContextUserlessCalls.valueAt(i);
            int numberCallers = callers.size();
            pw.printf("%s (%d callers):\n", pkgName, numberCallers);
            pw.increaseIndent();
            for (int j = 0; j < numberCallers; j++) {
                pw.println(callers.valueAt(j));
            }
            pw.decreaseIndent();
        }
        pw.decreaseIndent();
    }

    private void dumpContextStorageIssues(IndentingPrintWriter pw) {
        if (mContextStorageIssues == null) {
            pw.printf("Not logging context storage issues");
            return;
        }
        // TODO(b/414326600): should dump in the mHandler thread (as its state is written in that
        // thread), but it would require blocking the caller until it's done

        // TODO(b/414326600): should also dump on proto, but we need to wait until the format is
        // properly defined (for example, we might want to log a generic "user violation" that would
        // include other metrics such as stuff that shouldn't be called when the current user is the
        // headless system user)

        int numberApps = mContextStorageIssues.size();
        pw.printf("%d apps had context storage issues (limit %d/UID):\n",
                numberApps, mMaxEntriesPerUid);
        pw.increaseIndent();
        for (int i = 0; i < numberApps; i++) {
            int canonicalUid = mContextStorageIssues.keyAt(i);
            List<ContextStorageIssue> issues = mContextStorageIssues.valueAt(i);
            int numberIssues = issues.size();
            String pkgName = getPackageNameForLoggingPurposes(canonicalUid);
            pw.printf("UID %d (%s) (%d issues):\n",
                    canonicalUid, pkgName, numberIssues);
            pw.increaseIndent();
            for (int j = 0; j < numberIssues; j++) {
                issues.get(j).dump(pw);
                pw.println();
            }
            pw.decreaseIndent();
        }
        pw.decreaseIndent();
    }

    // NOTE: we could squash / refactor the 2 dump() methods below into one, but it would require
    // another String arg for the element ("activities", "notifications") and a lambda to dump the
    // keys, so it's not worth it.
    private void dumpHsuActivities(IndentingPrintWriter pw, Map<ComponentName, Integer> activities,
            String what) {
        if (activities == null) {
            pw.printf("Not logging %s HSU activities\n", what);
            return;
        }
        // TODO(b/414326600): should dump in the mHandler thread (as its state is written in that
        // thread), but it would require blocking the caller until it's done
        int size = activities.size();

        pw.printf("%d activities %s on HSU\n", size, what);
        pw.increaseIndent();
        for (Map.Entry<ComponentName, Integer> entry : activities.entrySet()) {
            String activity = entry.getKey().flattenToShortString();
            int count = entry.getValue();
            pw.printf("%s: %d times\n", activity, count);
        }
        pw.decreaseIndent();
    }

    private void dumpHsuNotifications(IndentingPrintWriter pw,
            Map<HsuNotification, Integer> notifications, String what) {
        if (notifications == null) {
            pw.printf("Not logging %s HSU notifications\n", what);
            return;
        }

        int size = notifications.size();
        pw.printf("%d notifications %s on HSU\n", size, what);
        pw.increaseIndent();
        for (Map.Entry<HsuNotification, Integer> entry : notifications.entrySet()) {
            entry.getKey().dump(pw);
            pw.printf(": %d times\n", entry.getValue());
        }
        pw.decreaseIndent();
    }

    void reset() {
        if (Flags.multiuserComplianceLoggerService()) {
            ensureCalledByAdb();
        }
        // TODO(b/414326600): should reset in the mHandler thread (as its state is written in that
        // thread), but it would require blocking the caller until it's done

        clear(mGetMainUserCalls);
        clear(mIsMainUserCalls);
        clear(mBlockedHsuActivities);
        clear(mLaunchedHsuActivities);
        clear(mBlockedHsuNotifications);
        clear(mPostedHsuNotifications);
        clear(mContextUserlessCalls);
        clear(mContextStorageIssues);
    }

    private static void clear(@Nullable SparseIntArray array) {
        if (array != null) {
            array.clear();
        }
    }

    private static void clear(@Nullable Map<?, ?> map) {
        if (map != null) {
            map.clear();
        }
    }

    private static void clear(@Nullable SparseArray<?> array) {
        if (array != null) {
            array.clear();
        }
    }

    private String getPackageNameForLoggingPurposes(int uid) {
        // pkgs is either null or an array with one or more elements.
        String[] pkgs = mContext.getPackageManager().getPackagesForUid(uid);
        if (pkgs == null) {
            // The caller package might have been uninstsalled or not installed for user 0.
            return "unknown";
        }
        if (pkgs.length > 1) {
            // The UID is shared by multiple packages with sharedUserId.
            return "shared";
        }
        return pkgs[0];
    }

    private void ensureCalledByAdb() {
        int callingUid = mInjector.getBinderCallingUid();
        if (callingUid != SHELL_UID && callingUid != ROOT_UID) {
            throw new SecurityException("Must be called by shell or root, not " + callingUid);
        }
    }

    @VisibleForTesting
    interface Injector {
        // TODO(b/414326600): refactor methods that take a calling uid to use it instead
        default int getBinderCallingUid() {
            return Binder.getCallingUid();
        }
    }

    private static String contextStorageIssueToString(int issueType) {
        return DebugUtils.constantToString(UserManager.class, "CONTEXT_ISSUE_", issueType);
    }

    @VisibleForTesting
    static final class MultiuserComplianceLoggerShellCommand extends ShellCommand {

        private final MultiuserComplianceLogger mService;

        MultiuserComplianceLoggerShellCommand(MultiuserComplianceLogger service) {
            mService = service;
        }

        @Override
        public int onCommand(String cmd) {
            Slogf.d(TAG, "onCommand(%s)", cmd);
            if (cmd == null) {
                return handleDefaultCommands(null);
            }
            return switch (cmd) {
                case "reset" -> runReset();
                default -> handleDefaultCommands(cmd);
            };
        }

        private int runReset() {
            Slogf.i(TAG, "calling reset()");
            mService.reset();
            getOutPrintWriter().println("Reset");

            return 0;
        }

        @Override
        public void onHelp() {
            PrintWriter pw = getOutPrintWriter();

            pw.printf("User Compliance Logger (%s) commands:\n", SERVICE_NAME);
            pw.println("  help");
            pw.println("    Prints this help text.");
            pw.println();
            pw.println("  reset");
            pw.println("    Resets all metrics.");
        }
    }
}
