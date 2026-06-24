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

package android.app;

import static android.app.ContextImpl.SYSPROP_LOG_MESSAGE_ONLY_ISSUE;
import static android.app.WarnsIfCallingFromSystemProcessCaller.StackTraceWith.CONTEXT_METHOD;
import static android.app.WarnsIfCallingFromSystemProcessCaller.StackTraceWith.CONTEXT_IMPL_METHOD;
import static android.app.WarnsIfCallingFromSystemProcessCaller.StackTraceWith.START_ACTIVITY_WITH_INTENT;
import static android.os.Process.SYSTEM_UID;
import static android.os.Process.myUid;
import static android.os.UserHandle.myUserId;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_BACKUP;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_CACHE;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_CRATES;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_DATABASE;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_FILES;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_PREFS;
import static android.os.UserManager.CONTEXT_ISSUE_USERLESS_METHOD_CALL_FROM_SYSTEM;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNKNOWN;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNLOCKED;
import static android.os.UserManager.userLockLoggingStatusToString;
import static android.app.ContextImpl.CALLED_FROM_SYSTEM_PROCESS_MESSAGE_PREFIX;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.any;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.anyBoolean;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.anyInt;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doThrow;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.eq;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.never;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.same;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.startsWith;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.times;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeTrue;

import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.WarnsIfCallingFromSystemProcessCaller.StackTraceWith;
import android.companion.virtualdevice.flags.Flags;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextParams;
import android.content.ContextWrapper;
import android.os.Process;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.UserManager.ContextIssueType;
import android.os.UserManager.UserLockLoggingStatus;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;
import android.util.Slog;

import com.android.modules.utils.testing.ExtendedMockitoRule;

import com.google.common.truth.Expect;
import com.google.errorprone.annotations.FormatMethod;
import com.google.errorprone.annotations.FormatString;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.verification.VerificationMode;

import java.io.File;

public final class ContextImplTest {

    private static final String CONTEXT_IMPL_TAG = "ContextImpl";
    private static final String CONTEXT_IMPL_CLASS_NAME = "android.app.ContextImpl";

    @Rule public final Expect expect = Expect.create();

    @Rule
    public final ExtendedMockitoRule extendedMockito = new ExtendedMockitoRule.Builder(this)
            .mockStatic(SystemProperties.class)
            .spyStatic(Log.class)
            .spyStatic(Os.class)
            .spyStatic(Process.class)
            .spyStatic(Slog.class)
            .build();

    @Rule
    public final SetFlagsRule setFlagsRule =
            new SetFlagsRule(SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT);

    private final Context mSpiedContext = getInstrumentation().getTargetContext();
    private final String mMyPackageName = mSpiedContext.getPackageName();
    private final @UserIdInt int mMyContextUserId = mSpiedContext.getUserId();

    private final ErrnoException mErrornoException =
            new ErrnoException("D'OH!", OsConstants.EACCES);

    @Mock
    private UserManager mMockUserManager;

    @Before
    public void setFixtures() {
        // ContextImpl is package-private, so we can't mock it directly or use it as a type;
        // spyOn() allows us to mock its internal methods (like getDataDir()) by using its
        // base Context class.
        spyOn(mSpiedContext);
        assumeContextImpl("spied context", mSpiedContext);

        // Most tests assume it's set, so it'll be explicitly mocked as null when needed
        mockContextUserManager(mMockUserManager);
    }

    /**
     * Template method for tests that verify what's logged when {@code getSharedPreferencesPath()}
     * fails.
     *
     * <p>NOTE: In reality, it's testing {@code ensurePrivateDirExists()} /
     * {@code logStorageError()}, but those methods are private, so it's instead using the most
     * common public method that triggers such warnings.
     */
    @FormatMethod
    private void assertGetSharedPreferencesPathLogsWarning(@FormatString String msgFmt,
            @Nullable Object... msgArgs) throws Exception {
        mockGetDataDirFailure();
        String msg = String.format(msgFmt, msgArgs);

        File prefsPath = mSpiedContext.getSharedPreferencesPath("whatsoever");

        assertWithMessage("getSharedPreferencesPath(whatsoever)").that(prefsPath).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s%s", prefsPath.getParentFile(),
                msg);
    }

    private void assertGetSharedPreferencesPathLogsWarning(
            @UserLockLoggingStatus int userLockLoggingStatus) throws Exception {
        mockGetDataDirFailure();
        String msgSuffix = getLogWarningSuffix(userLockLoggingStatus);

        File prefsPath = mSpiedContext.getSharedPreferencesPath("whatsoever");

        assertWithMessage("getSharedPreferencesPath(whatsoever)").that(prefsPath).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s%s", prefsPath.getParentFile(),
                msgSuffix);
        verifyUmLogContextIssueWithAnyCaller(CONTEXT_ISSUE_STORAGE_ACCESS_PREFS,
                userLockLoggingStatus);
    }
    @Test
    @DisableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetSharedPreferencesPath_logsFailure_flagDisabled() throws Exception {
        mockGetDataDirFailure();

        File prefsPath = mSpiedContext.getSharedPreferencesPath("whatsoever");

        assertWithMessage("getSharedPreferencesPath(whatsoever)").that(prefsPath).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s%s", prefsPath.getParentFile(),
                "");
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetSharedPreferencesPath_logsFailure_noUserManager() throws Exception {
        mockContextUserManager(null);

        int procUserId = myUserId();
        assertGetSharedPreferencesPathLogsWarning(" (package:%s, procUid:%d, procUserId:%d, "
                + "ctxUserId: %d - can't check if user is unlocked because UserManager is not"
                + "set yet)", mMyPackageName, myUid(), procUserId, mMyContextUserId);
    }

    // NOTE: checking for one user-locking status is enough
    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetSharedPreferencesPath_logsFailure_userUnlocked() throws Exception {
        mockUmGetUserLockLoggingStatus(USER_LOCK_LOGGING_STATUS_UNLOCKED);

        assertGetSharedPreferencesPathLogsWarning(USER_LOCK_LOGGING_STATUS_UNLOCKED);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_FIX_USER_ID_USAGE_ON_CONTEXT_IMPL)
    public void testGetSharedPreferencesPath_throwsWhenUserIsLocked() throws Exception {
        mockIsCredentialProtectedStorage(true);
        mockIsUserUnlockingOrUnlocked(false);
        mockContextUser(42);

        Throwable thrown = assertThrows(IllegalStateException.class,
                () -> mSpiedContext.getSharedPreferences("whatsoever", Context.MODE_PRIVATE));

        assertWithMessage("exception msg").that(thrown).hasMessageThat()
                .contains("context user (id 42; process userId is " + myUserId() + ")");
        verifyExceptionNotLogged(thrown);
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_FIX_USER_ID_USAGE_ON_CONTEXT_IMPL)
    public void testGetSharedPreferencesPath_throwsWhenUserIsLocked_flagDisabled()
            throws Exception {
        mockIsCredentialProtectedStorage(true);
        mockIsUserUnlockingOrUnlocked(false);
        mockContextUser(42);

        Throwable thrown = assertThrows(IllegalStateException.class,
                () -> mSpiedContext.getSharedPreferences("whatsoever", Context.MODE_PRIVATE));

        assertWithMessage("exception msg").that(thrown).hasMessageThat()
                .contains("user (id:" + myUserId() + ")");
        verifyExceptionNotLogged(thrown);
    }

    // We don't need a test method for every scenario above, one is enough (NOTE: we could try
    // to test logException() directly, but it would require exposing it (as package protected)
    // and using reflection
    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetSharedPreferencesPath_doesntLogStackTraceWhenSyspropIsSet()
            throws Exception {
        mockGetSystemProperty(SYSPROP_LOG_MESSAGE_ONLY_ISSUE, true);
        mockGetDataDirFailure();
        String msgSuffix = getLogWarningSuffix(USER_LOCK_LOGGING_STATUS_UNKNOWN);

        File prefsPath = mSpiedContext.getSharedPreferencesPath("whatsoever");

        assertWithMessage("getSharedPreferencesPath(whatsoever)").that(prefsPath).isNotNull();
        verifyWarningLogged("Failed to ensure %s%s: %s", prefsPath.getParentFile(),
                msgSuffix, mErrornoException);
        verifyExceptionNotLogged(mErrornoException);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetFiles_logsFailure() throws Exception {
        mockGetDataDirFailure();
        String msgSuffix = getLogWarningSuffix(USER_LOCK_LOGGING_STATUS_UNKNOWN);

        File filesDir = mSpiedContext.getFilesDir();

        assertWithMessage("getFilesDir()").that(filesDir).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s/files%s",
                filesDir.getParentFile(), msgSuffix);
        verifyUmLogContextIssueWithAnyCaller(CONTEXT_ISSUE_STORAGE_ACCESS_FILES,
                USER_LOCK_LOGGING_STATUS_UNKNOWN);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetCache_logsFailure() throws Exception {
        mockGetDataDirFailure();
        String msgSuffix = getLogWarningSuffix(USER_LOCK_LOGGING_STATUS_UNKNOWN);

        File cacheDir = mSpiedContext.getCacheDir();

        assertWithMessage("getCacheDir()").that(cacheDir).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s/cache%s",
                cacheDir.getParentFile(), msgSuffix);
        verifyUmLogContextIssueWithAnyCaller(CONTEXT_ISSUE_STORAGE_ACCESS_CACHE,
                USER_LOCK_LOGGING_STATUS_UNKNOWN);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetDatabasePath_logsFailure() throws Exception {
        mockGetDataDirFailure();
        String msgSuffix = getLogWarningSuffix(USER_LOCK_LOGGING_STATUS_UNKNOWN);

        File dbPath = mSpiedContext.getDatabasePath("my_db");

        assertWithMessage("getDatabasePath(my_db)").that(dbPath).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s%s",
                dbPath.getParentFile(), msgSuffix);
        verifyUmLogContextIssueWithAnyCaller(CONTEXT_ISSUE_STORAGE_ACCESS_DATABASE,
                USER_LOCK_LOGGING_STATUS_UNKNOWN);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetNoBackupFiles_logsFailure() throws Exception {
        mockGetDataDirFailure();
        String msgSuffix = getLogWarningSuffix(USER_LOCK_LOGGING_STATUS_UNKNOWN);

        File noBackupDir = mSpiedContext.getNoBackupFilesDir();

        assertWithMessage("getNoBackupFilesDir()").that(noBackupDir).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s/no_backup%s",
                noBackupDir.getParentFile(), msgSuffix);
        verifyUmLogContextIssueWithAnyCaller(CONTEXT_ISSUE_STORAGE_ACCESS_BACKUP,
                USER_LOCK_LOGGING_STATUS_UNKNOWN);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testGetCrate_logsFailure() throws Exception {
        File dataDir = mockGetDataDirFailure();
        String msgSuffix = getLogWarningSuffix(USER_LOCK_LOGGING_STATUS_UNKNOWN);

        File crateDir = mSpiedContext.getCrateDir("my_crate");

        assertWithMessage("getCrateDir()").that(crateDir).isNotNull();
        verifyWarningLogged(mErrornoException, "Failed to ensure %s%s", crateDir, msgSuffix);
        File parentDir = new File(dataDir, "crates");
        verifyWarningLogged(mErrornoException, "Failed to ensure %s%s", parentDir, msgSuffix);

        verifyUmLogContextIssueWithAnyCaller(CONTEXT_ISSUE_STORAGE_ACCESS_CRATES,
                USER_LOCK_LOGGING_STATUS_UNKNOWN, times(2));
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testWarnIfCallingFromSystemProcess_includesContextOnStackTrace_flagDisabled() {
        var caller = new WarnsIfCallingFromSystemProcessCaller(getContextImpl());
        mockCalledFromSystemProcess();

        caller.contextMethod();

        verifyLoggedMessageLegacyFormat(CONTEXT_METHOD);
        verifyUmLogContextIssueNeverCalled();
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testWarnIfCallingFromSystemProcess_includesContextImplOnStackTrace_flagDisabled() {
        var caller = new WarnsIfCallingFromSystemProcessCaller(getContextImpl());
        mockCalledFromSystemProcess();

        caller.contextImplMethod();

        verifyLoggedMessageLegacyFormat(CONTEXT_IMPL_METHOD);
        verifyUmLogContextIssueNeverCalled();
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void
            testWarnIfCallingFromSystemProcess_includesContextWrapperOnStackTrace_flagDisabled() {
        var caller =
                new WarnsIfCallingFromSystemProcessCaller(new ContextWrapper(getContextImpl()));
        mockCalledFromSystemProcess();

        caller.contextImplMethod();

        verifyLoggedMessageLegacyFormat(CONTEXT_IMPL_METHOD);
        verifyUmLogContextIssueNeverCalled();
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testWarnIfCallingFromSystemProcess_includesContextOnStackTrace() {
        var caller = new WarnsIfCallingFromSystemProcessCaller(getContextImpl());
        mockCalledFromSystemProcess();

        caller.contextMethod();

        verifyLoggedMessageDoesntContainContextMethods(CONTEXT_METHOD);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testWarnIfCallingFromSystemProcess_includesContextImplOnStackTrace() {
        var caller = new WarnsIfCallingFromSystemProcessCaller(getContextImpl());
        mockCalledFromSystemProcess();

        caller.contextImplMethod();

        verifyLoggedMessageDoesntContainContextMethods(CONTEXT_IMPL_METHOD);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testWarnIfCallingFromSystemProcess_includesContextWrapperOnStackTrace() {
        var caller =
                new WarnsIfCallingFromSystemProcessCaller(new ContextWrapper(getContextImpl()));
        mockCalledFromSystemProcess();

        caller.contextImplMethod();

        verifyLoggedMessageDoesntContainContextMethods(CONTEXT_IMPL_METHOD);
    }

    @Test
    @DisableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testWarnIfCallingFromSystemProcess_contextCreatedForUser_flagDisabled() {
        var context = getContextImpl().createContextAsUser(mSpiedContext.getUser(), /* flags= */ 0);
        var caller = new WarnsIfCallingFromSystemProcessCaller(context);
        mockCalledFromSystemProcess();

        caller.contextImplMethod();

        verifyLoggedMessageLegacyFormat(CONTEXT_IMPL_METHOD);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testWarnIfCallingFromSystemProcess_contextCreatedForUser() {
        var context = getContextImpl().createContextAsUser(mSpiedContext.getUser(), /* flags= */ 0);
        var caller = new WarnsIfCallingFromSystemProcessCaller(context);
        mockCalledFromSystemProcess();

        caller.contextImplMethod();

        verifyWarningNotSlogged();
    }

    // startActivity() used to log twice, so it's explicitly tested
    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testStartActivity_dontCallWarnIfCallingFromSystemProcessTwice() {
        var caller =
                new WarnsIfCallingFromSystemProcessCaller(new ContextWrapper(getContextImpl()));
        mockCalledFromSystemProcess();

        caller.startActivityWithIntent();

        verifyLoggedMessageDoesntContainContextMethods(START_ACTIVITY_WITH_INTENT);
    }

    @Test
    @EnableFlags(Flags.FLAG_VDM_PROPAGATE_DEVICE_ID_TO_ATTRIBUTION_CONTEXT)
    public void testCreateContext_propagatesDeviceIdFromNextAttributionSource() {
        int virtualDeviceId = 42;
        AttributionSource nextSource = new AttributionSource.Builder(myUid())
                .setDeviceId(virtualDeviceId)
                .build();
        ContextParams params = new ContextParams.Builder()
                .setNextAttributionSource(nextSource)
                .build();

        Context newContext = mSpiedContext.createContext(params);

        assertWithMessage("Device ID should be propagated from next attribution source")
                .that(newContext.getDeviceId()).isEqualTo(virtualDeviceId);
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_IMPROVE_MESSAGE_ON_INVALID_CONTEXT_STORAGE_ACCESS)
    public void testWarnIfCallingFromSystemProcess_callsUserManager() {
        mockContextUserManager(mMockUserManager);
        var callerMethod =
                new WarnsIfCallingFromSystemProcessCaller(mSpiedContext);
        mockCalledFromSystemProcess();

        callerMethod.contextImplMethod();

        String loggedMsg = verifyWarningSlogged().getValue();
        String caller = loggedMsg.substring(CALLED_FROM_SYSTEM_PROCESS_MESSAGE_PREFIX.length());

        // We cannot use CONTEXT_IMPL_METHOD because we need to use the spy (to mock UserManager),
        // and the "real" caller will be something like java.lang.reflect.Method:-2
        verifyUmLogUserlessContextCallFromSystemProcess(caller);
    }

    private void verifyLoggedMessageDoesntContainContextMethods(StackTraceWith expectedCaller) {
        String loggedMsg = verifyWarningSlogged().getValue();
        var expectThatLoggedMsg = expect.withMessage("logged message").that(loggedMsg);

        expectThatLoggedMsg
                .isEqualTo(CALLED_FROM_SYSTEM_PROCESS_MESSAGE_PREFIX + expectedCaller.caller());
        expectThatLoggedMsg.doesNotContain(Context.class.getName());
        expectThatLoggedMsg.doesNotContain(CONTEXT_IMPL_CLASS_NAME);
        expectThatLoggedMsg.doesNotContain(ContextWrapper.class.getName());
    }

    private void verifyLoggedMessageLegacyFormat(StackTraceWith expectedCaller) {
        String loggedMsg = verifyWarningSlogged().getValue();
        var expectThatLoggedMsg = expect.withMessage("logged message").that(loggedMsg);

        expectThatLoggedMsg.contains(expectedCaller.caller());
    }

    private File mockGetDataDir(String path) {
        File dir = new File(path);
        doReturn(dir).when(mSpiedContext).getDataDir();
        return dir;
    }

    private void mockMkdirFailure(File dirOrParentDir, ErrnoException e) throws ErrnoException {
        // NOTE: we could pass the full path, but then the caller would need to know what the child
        // directory is (for example, "shared_prefs"); using the parent is enough for this test
        // purposes.

        doThrow(e).when(
                () -> Os.mkdir(startsWith(dirOrParentDir.getAbsolutePath()), /* mode= */ anyInt()));
    }

    private void mockContextUserManager(@Nullable UserManager mgr) {
        doReturn(mgr).when(mSpiedContext).getSystemService(UserManager.class);
        doReturn(mgr).when(mSpiedContext).getSystemService(Context.USER_SERVICE);
    }

    private void mockUmGetUserLockLoggingStatus(@UserLockLoggingStatus int value) {
        when(mMockUserManager.getUserLockLoggingStatus()).thenReturn(value);
    }

    private void mockContextUser(@UserIdInt int userId) {
        doReturn(userId).when(mSpiedContext).getUserId();
        doReturn(UserHandle.of(userId)).when(mSpiedContext).getUser();
    }

    private SecurityException mockIsUserUnlockingOrUnlockedThrowsPermissionException() {
        SecurityException e = new SecurityException("Thou shall not pass!");
        when(mMockUserManager.isUserUnlockingOrUnlocked(mMyContextUserId)).thenThrow(e);
        return e;
    }

    private void mockIsUserUnlockingOrUnlocked(boolean value) {
        when(mMockUserManager.isUserUnlockingOrUnlocked(mMyContextUserId)).thenReturn(value);
    }

    private void mockIsCredentialProtectedStorage(boolean value) {
        doReturn(value).when(mSpiedContext).isCredentialProtectedStorage();
    }

    private void mockCalledFromSystemProcess() {
        doReturn(SYSTEM_UID).when(Process::myUid);
        // Make sure it was mocked correctly
        assertWithMessage("Process.myUid() after mocking it").that(myUid()).isEqualTo(SYSTEM_UID);
    }

    private void mockGetSystemProperty(String name, boolean value) {
        doReturn(value).when(() -> SystemProperties.getBoolean(eq(name), anyBoolean()));
    }

    private File mockGetDataDirFailure() throws ErrnoException {
        File dataDir = mockGetDataDir("whatever");
        mockMkdirFailure(dataDir, mErrornoException);
        return dataDir;
    }

    private String getLogWarningSuffix(@UserLockLoggingStatus int userLockLoggingStatus) {
        int procUserId = UserHandle.getUserId(myUid());
        return String.format(" (package:%s, procUid:%d, procUserId:%d, ctxUser:%d, lockState: %s)",
                mMyPackageName, myUid(), procUserId, mMyContextUserId,
                userLockLoggingStatusToString(userLockLoggingStatus));
    }

    @FormatMethod
    private void verifyWarningLogged(Throwable exception, @FormatString String msgFmt,
            @Nullable Object... msgArgs) {
        verify(() -> Log.w(CONTEXT_IMPL_TAG, String.format(msgFmt, msgArgs), exception));
    }

    private ArgumentCaptor<String> verifyWarningSlogged() {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(() -> Slog.w(eq(CONTEXT_IMPL_TAG), captor.capture()));
        return captor;
    }

    private void verifyWarningNotSlogged() {
        verify(() -> Slog.w(eq(CONTEXT_IMPL_TAG), any(String.class)), never());
        verify(() -> Slog.w(eq(CONTEXT_IMPL_TAG), any(Exception.class)), never());
        verify(() -> Slog.w(eq(CONTEXT_IMPL_TAG), any(), any()), never());
    }

    @FormatMethod
    private void verifyWarningLogged(@FormatString String msgFmt, @Nullable Object... msgArgs) {
        verify(() -> Log.w(CONTEXT_IMPL_TAG, String.format(msgFmt, msgArgs)));
    }

    private void verifyExceptionNotLogged(Throwable exception) {
        verify(() -> Log.w(eq(CONTEXT_IMPL_TAG), /* msg= */ any(), same(exception)), never());
        verify(() -> Log.w(eq(CONTEXT_IMPL_TAG), same(exception)), never());

        verify(() -> Log.e(eq(CONTEXT_IMPL_TAG), /* msg= */ any(), same(exception)), never());

        verify(() -> Log.wtf(eq(CONTEXT_IMPL_TAG), /* msg= */ any(), same(exception)), never());
        verify(() -> Log.wtf(eq(CONTEXT_IMPL_TAG), same(exception)), never());
    }

    private void verifyUmLogUserlessContextCallFromSystemProcess(String caller) {
        verifyUmLogContextIssue(CONTEXT_ISSUE_USERLESS_METHOD_CALL_FROM_SYSTEM,
                USER_LOCK_LOGGING_STATUS_UNKNOWN, caller);
    }

    private void verifyUmLogContextIssue(@ContextIssueType int issueType,
            @UserLockLoggingStatus int userLockLoggingStatus, String caller) {
        verify(mMockUserManager).logContextIssue(issueType, userLockLoggingStatus,
                mMyContextUserId, mMyPackageName, caller);
    }

    // This method can be used when the caller is unknown - typically when calling a method from
    // mSpiedContext
    private void verifyUmLogContextIssueWithAnyCaller(@ContextIssueType int issueType,
            @UserLockLoggingStatus int userLockLoggingStatus) {
        verifyUmLogContextIssueWithAnyCaller(issueType, userLockLoggingStatus, times(1));
    }

    private void verifyUmLogContextIssueWithAnyCaller(@ContextIssueType int issueType,
            @UserLockLoggingStatus int userLockLoggingStatus, VerificationMode verificationMode) {
        verify(mMockUserManager, verificationMode).logContextIssue(eq(issueType),
                eq(userLockLoggingStatus), eq(mMyContextUserId), eq(mMyPackageName),
                /* caller= */ any());
    }

    private void verifyUmLogContextIssueNeverCalled() {
        verify(mMockUserManager, never()).logContextIssue(anyInt(), anyInt(), anyInt(), any(),
                any());
    }

    private static Context getContextImpl() {
        // We cannot instantiate a ContextImpl, so we need to get it from the instrumentation
        // (and we cannot use the target context, as it's spied)
        // Similarly, it cannot return a ContextImpl directly, as that class is hidden.
        return assumeContextImpl("instrumentation context", getInstrumentation().getContext());
    }

    private static Context assumeContextImpl(String what, Context context) {
        assumeTrue(what + " is not a ContextImpl",
                context.getClass().getName().equals(CONTEXT_IMPL_CLASS_NAME));
        return context;
    }
}
