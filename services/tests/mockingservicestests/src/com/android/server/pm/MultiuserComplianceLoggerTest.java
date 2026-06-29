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

import static android.content.pm.PackageManager.PERMISSION_DENIED;
import static android.multiuser.Flags.FLAG_MULTIUSER_COMPLIANCE_LOGGER_SERVICE;
import static android.os.Process.ROOT_UID;
import static android.os.Process.SHELL_UID;
import static android.os.UserHandle.USER_ALL;
import static android.os.UserHandle.USER_SYSTEM;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_CACHE;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_FILES;
import static android.os.UserManager.CONTEXT_ISSUE_STORAGE_ACCESS_PREFS;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_LOCKED;
import static android.os.UserManager.USER_LOCK_LOGGING_STATUS_UNLOCKED;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doAnswer;
import static com.android.server.pm.MultiuserComplianceLogger.PROP_SHOW_HSU_NOTIFICATION_TITLE;

import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.PermissionResult;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.notification.StatusBarNotification;
import android.util.IndentingPrintWriter;
import android.util.Log;

import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.pm.MultiuserComplianceLogger.HsuNotification;
import com.android.server.pm.MultiuserComplianceLogger.Injector;
import com.android.server.testutils.TestHandler;

import com.google.common.testing.EqualsTester;
import com.google.common.truth.Expect;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.Mock;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class MultiuserComplianceLoggerTest {

    private static final String TAG = MultiuserComplianceLoggerTest.class.getSimpleName();
    private static final boolean DEBUG = false;

    @Rule
    public final Expect expect = Expect.create();

    @Rule
    public final ExtendedMockitoRule extendedMockito = new ExtendedMockitoRule.Builder(this)
            .mockStatic(SystemProperties.class)
            .spyStatic(UserManager.class)
            .build();

    @Rule
    public final SetFlagsRule setFlagsRule =
            new SetFlagsRule(SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT);

    @Mock
    private Context mMockContext;
    @Mock
    private PackageManager mMockPackageManager;
    @Mock
    private Injector mInjector;

    private final Context mTargetContext = getInstrumentation().getTargetContext();
    private final TestHandler mHandler = new TestHandler(/* callback= */ null);
    private MultiuserComplianceLogger mLogger;

    @Before
    public void setFixtures() {
        mockGetSystemProperty("fw.user.max_compliance_entries", 10, 10);
        mLogger = new MultiuserComplianceLogger(mMockContext, mHandler, mInjector);

        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);

        // Most tests are for HSU-related features
        mockIsHsum(true);
    }

    @Test
    public void testEmptyDump_hsum() {
        mockIsHsum(true); // Explicitly sets it - Justin Case.
        assertPendingMessagesAndFlushHandler(0);

        expect.withMessage("dump() with no logs")
                .that(dump(mLogger))
                .isEqualTo("""
                           0 apps called getMainUser()

                           0 apps called isMainUser()

                           0 apps made Context calls on system process without explicit user:

                           0 apps had context storage issues (limit 10/UID):

                           0 activities blocked on HSU

                           0 activities launched on HSU

                           0 notifications blocked on HSU

                           0 notifications posted on HSU
                           """);
    }

    @Test
    public void testEmptyDump_nonHsum() {
        mockIsHsum(false);
        assertPendingMessagesAndFlushHandler(0);

        expect.withMessage("dump() with no logs")
                .that(dump(mLogger))
                .isEqualTo("""
                           0 apps called getMainUser()

                           0 apps called isMainUser()

                           0 apps made Context calls on system process without explicit user:

                           0 apps had context storage issues (limit 10/UID):
                           """);
    }

    @Test
    public void testLogMainUserCalls() {
        // Simulate shared UIDs.
        mockPackagesForUid(1000, new String[]{"pkg1", "pkg2"});
        mockPackagesForUid(10001, new String[]{"pkg3"});

        // Simulate the case where the package isn't installed for user 0.
        mockPackagesForUid(10002, null);

        mLogger.logGetMainUserCall(1000);
        mLogger.logIsMainUserCall(1000);
        mLogger.logIsMainUserCall(10001);
        mLogger.logIsMainUserCall(10001);
        mLogger.logIsMainUserCall(10002);
        assertPendingMessagesAndFlushHandler(5);

        expect.withMessage("dump() after logging some main user calls")
                .that(dump(mLogger))
                .contains("""
                           1 apps called getMainUser()
                             UID 1000 (shared): 1 calls

                           3 apps called isMainUser()
                             UID 1000 (shared): 1 calls
                             UID 10001 (pkg3): 2 calls
                             UID 10002 (unknown): 1 calls
                           """);
    }

    @Test
    public void testLogUserlessContextCallFromSystemProcess() {
        mLogger.logUserlessContextCallFromSystemProcess("I.just.call", "to.say.I.love:you");
        mLogger.logUserlessContextCallFromSystemProcess("I.just.call", "Stevie.Wonder:1984");
        mLogger.logUserlessContextCallFromSystemProcess("Call.me", "Blondie:1980");

        assertPendingMessagesAndFlushHandler(3);

        expect.withMessage("dump() after logging userless context calls from system process")
                .that(dump(mLogger))
                .contains("""
                           2 apps made Context calls on system process without explicit user:
                             Call.me (1 callers):
                               Blondie:1980
                             I.just.call (2 callers):
                               to.say.I.love:you
                               Stevie.Wonder:1984
                           """);
    }

    @Test
    public void testLogUserlessContextCall_duplicateCallerIgnored() {
        mLogger.logUserlessContextCallFromSystemProcess("pkg", "caller1");
        mLogger.logUserlessContextCallFromSystemProcess("pkg", "caller1"); // Duplicate

        assertPendingMessagesAndFlushHandler(2);

        expect.withMessage("dump after duplicate call")
                .that(dump(mLogger))
                .contains("""
                           1 apps made Context calls on system process without explicit user:
                             pkg (1 callers):
                               caller1
                           """);
    }

    @Test
    public void testLogBlockedAndPostedHsuNotifications_nullTitleAndTag() {
        Notification notification = new Notification.Builder(mTargetContext, "TEST")
                .setCategory(Notification.CATEGORY_SYSTEM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
        StatusBarNotification sbn1 = newStatusBarNotification("test.pkg", /* id= */ 42,
                /* tag= */ null, notification, USER_ALL);
        StatusBarNotification sbn2 = newStatusBarNotification("test.pkg", /* id= */ 666,
                /* tag= */ null, notification, USER_ALL);

        mLogger.logPostedHsuNotification(sbn1);
        mLogger.logBlockedHsuNotification(sbn2);

        assertPendingMessagesAndFlushHandler(2);
        expect.withMessage("dump() after logging a notification on HSU")
                .that(dump(mLogger))
                .contains("""
                           1 notifications blocked on HSU
                             [pkg=test.pkg, tag=null, id=666, targetUserId=-1, \
                           title=null, vis=PUBLIC, category=sys, channel=TEST]: 1 times

                           1 notifications posted on HSU
                             [pkg=test.pkg, tag=null, id=42, targetUserId=-1, title=null, \
                           vis=PUBLIC, category=sys, channel=TEST]: 1 times
                           """);
    }

    @Test
    public void testLogBlockedAndPostedHsuNotifications_titleRedacted() {
        mockSetPropertyShowTitle(false);
        Notification notification = new Notification.Builder(mTargetContext, "TEST")
                .setCategory(Notification.CATEGORY_SYSTEM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
        setTitle(notification, "Supreme Leader");
        StatusBarNotification sbn1 = newStatusBarNotification("test.pkg", /* id= */ 42, "TestTag",
                notification, USER_ALL);
        StatusBarNotification sbn2 = newStatusBarNotification("test.pkg", /* id= */ 666, "D'OH!",
                notification, USER_ALL);

        mLogger.logPostedHsuNotification(sbn1);
        mLogger.logBlockedHsuNotification(sbn2);

        assertPendingMessagesAndFlushHandler(2);
        assertWithMessage("dump() after logging a notification on HSU")
                .that(dump(mLogger))
                .contains("""
                           1 notifications blocked on HSU
                             [pkg=test.pkg, tag=D'OH!, id=666, targetUserId=-1, \
                           title=14_chars (redacted), vis=PUBLIC, category=sys, channel=TEST]: \
                           1 times

                           1 notifications posted on HSU
                             [pkg=test.pkg, tag=TestTag, id=42, targetUserId=-1, title=14_chars \
                           (redacted), vis=PUBLIC, category=sys, channel=TEST]: 1 times
                           """);
    }

    @Test
    public void testLogBlockedAndPostedHsuNotifications_titleNotRedacted() {
        mockSetPropertyShowTitle(true);

        Notification notification = new Notification.Builder(mTargetContext, "TEST")
                .setCategory(Notification.CATEGORY_SYSTEM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
        setTitle(notification, "Supreme Leader");
        StatusBarNotification sbn1 = newStatusBarNotification("test.pkg", /* id= */ 42, "TestTag",
                notification, USER_ALL);
        StatusBarNotification sbn2 = newStatusBarNotification("test.pkg", /* id= */ 666, "D'OH!",
                notification, USER_ALL);

        mLogger.logPostedHsuNotification(sbn1);
        mLogger.logBlockedHsuNotification(sbn2);

        assertPendingMessagesAndFlushHandler(2);
        assertWithMessage("dump() after logging a notification on HSU")
                .that(dump(mLogger))
                .contains("""
                           1 notifications blocked on HSU
                             [pkg=test.pkg, tag=D'OH!, id=666, targetUserId=-1, \
                           title=\"Supreme Leader\", vis=PUBLIC, category=sys, channel=TEST]: \
                           1 times

                           1 notifications posted on HSU
                             [pkg=test.pkg, tag=TestTag, id=42, targetUserId=-1, \
                           title=\"Supreme Leader\", vis=PUBLIC, category=sys, channel=TEST]: \
                           1 times
                           """);
    }

    @Test
    public void testLogBlockedAndLaunchedHsuActivities() {
        mLogger.logBlockedHsuActivity(ComponentName.createRelative("some.pkg", ".SomeActivity"));
        mLogger.logLaunchedHsuActivity(
                ComponentName.createRelative("some.pkg", ".AwesomeActivity"));

        assertPendingMessagesAndFlushHandler(2);
        expect.withMessage("dump() after logging blocked and launched activities on HSU")
                .that(dump(mLogger))
                .contains("""
                           1 activities blocked on HSU
                             some.pkg/.SomeActivity: 1 times

                           1 activities launched on HSU
                             some.pkg/.AwesomeActivity: 1 times
                           """);
    }

    @Test
    public void testLogEverythingMultipleTimes() {
        mockSetPropertyShowTitle(true);
        String app1 = "life.universe.and.everything";
        String app2 = "the.package.of.the.beast";

        mockPackagesForUid(42, new String[]{ app1 });
        mockPackagesForUid(666, new String[]{ app2 });

        mLogger.logGetMainUserCall(42);
        mLogger.logGetMainUserCall(42);
        mLogger.logGetMainUserCall(666);
        mLogger.logGetMainUserCall(666);
        mLogger.logGetMainUserCall(666);
        int getMainUserCalls = 5;

        mLogger.logIsMainUserCall(42);
        mLogger.logIsMainUserCall(42);
        mLogger.logIsMainUserCall(42);
        mLogger.logIsMainUserCall(666);
        mLogger.logIsMainUserCall(666);
        int isMainUserCalls = 5;

        ComponentName app1GoodActivity = ComponentName.createRelative(app1, ".you.re.good");
        ComponentName app1BadActivity = ComponentName.createRelative(app1, ".no.can.do");
        ComponentName app2GoodActivity = ComponentName.createRelative(app2, ".you.re.good");
        ComponentName app2BadActivity = ComponentName.createRelative(app2, ".no.can.do");

        // launched app2 first because it's package name (the..) is higher than app1 (life...)
        mLogger.logBlockedHsuActivity(app2BadActivity);
        mLogger.logLaunchedHsuActivity(app2GoodActivity);
        mLogger.logBlockedHsuActivity(app2BadActivity);
        mLogger.logLaunchedHsuActivity(app2GoodActivity);

        mLogger.logLaunchedHsuActivity(app1GoodActivity);
        mLogger.logLaunchedHsuActivity(app1GoodActivity);
        mLogger.logBlockedHsuActivity(app1BadActivity);
        mLogger.logBlockedHsuActivity(app1BadActivity);
        mLogger.logLaunchedHsuActivity(app1BadActivity);

        // this will be the 4th entry
        mLogger.logLaunchedHsuActivity(app2BadActivity);
        int activitiesCalls = 10;

        Notification notification = new Notification.Builder(mTargetContext, "English")
                .setCategory(Notification.CATEGORY_SYSTEM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build();
        setTitle(notification, "Supreme Leader");
        StatusBarNotification app1GoodNotif = newStatusBarNotification(app1, /* id= */ 42, "Taggo",
                notification, USER_SYSTEM);
        StatusBarNotification app1BadNotif = newStatusBarNotification(app1, /* id= */ 666, "D'OH!",
                notification, USER_ALL);
        StatusBarNotification app2GoodNotif = newStatusBarNotification(app2, /* id= */ 42, "Taggo",
                notification, USER_SYSTEM);
        StatusBarNotification app2BadNotif = newStatusBarNotification(app2, /* id= */ 666, "D'OH!",
                notification, USER_ALL);

        // post from app2 first because it's package name (the..) is higher than app1 (life...)
        mLogger.logBlockedHsuNotification(app2BadNotif);
        mLogger.logPostedHsuNotification(app2GoodNotif);
        mLogger.logBlockedHsuNotification(app2BadNotif);
        mLogger.logPostedHsuNotification(app2GoodNotif);

        mLogger.logPostedHsuNotification(app1GoodNotif);
        mLogger.logPostedHsuNotification(app1GoodNotif);
        mLogger.logBlockedHsuNotification(app1BadNotif);
        mLogger.logBlockedHsuNotification(app1BadNotif);
        mLogger.logPostedHsuNotification(app1BadNotif);

        // this will be the 4th entry
        mLogger.logPostedHsuNotification(app2BadNotif);
        int notificationsCalls = 10;

        assertPendingMessagesAndFlushHandler(
                getMainUserCalls + isMainUserCalls + activitiesCalls + notificationsCalls);
        assertWithMessage("dump() after logging a notification on HSU")
                .that(dump(mLogger))
                .isEqualTo("""
                           2 apps called getMainUser()
                             UID 42 (life.universe.and.everything): 2 calls
                             UID 666 (the.package.of.the.beast): 3 calls

                           2 apps called isMainUser()
                             UID 42 (life.universe.and.everything): 3 calls
                             UID 666 (the.package.of.the.beast): 2 calls

                           0 apps made Context calls on system process without explicit user:

                           0 apps had context storage issues (limit 10/UID):

                           2 activities blocked on HSU
                             the.package.of.the.beast/.no.can.do: 2 times
                             life.universe.and.everything/.no.can.do: 2 times

                           4 activities launched on HSU
                             the.package.of.the.beast/.you.re.good: 2 times
                             life.universe.and.everything/.you.re.good: 2 times
                             life.universe.and.everything/.no.can.do: 1 times
                             the.package.of.the.beast/.no.can.do: 1 times

                           2 notifications blocked on HSU
                             [pkg=the.package.of.the.beast, tag=D'OH!, id=666, \
                           targetUserId=-1, title=\"Supreme Leader\", vis=PUBLIC, category=sys, \
                           channel=English]: 2 times
                             [pkg=life.universe.and.everything, tag=D'OH!, id=666, \
                           targetUserId=-1, title=\"Supreme Leader\", vis=PUBLIC, category=sys, \
                           channel=English]: 2 times

                           4 notifications posted on HSU
                             [pkg=the.package.of.the.beast, tag=Taggo, id=42, targetUserId=0, \
                           title=\"Supreme Leader\", vis=PUBLIC, category=sys, \
                           channel=English]: 2 times
                             [pkg=life.universe.and.everything, tag=Taggo, id=42, targetUserId=0, \
                           title=\"Supreme Leader\", vis=PUBLIC, category=sys, \
                           channel=English]: 2 times
                             [pkg=life.universe.and.everything, tag=D'OH!, id=666, \
                           targetUserId=-1, title=\"Supreme Leader\", vis=PUBLIC, category=sys, \
                           channel=English]: 1 times
                             [pkg=the.package.of.the.beast, tag=D'OH!, id=666, targetUserId=-1, \
                           title=\"Supreme Leader\", vis=PUBLIC, category=sys, \
                           channel=English]: 1 times
                           """);
    }

    @Test
    @EnableFlags(FLAG_MULTIUSER_COMPLIANCE_LOGGER_SERVICE)
    public void testReset_nonAdbUser() {
        int myUid = Process.myUid();
        mockGetBinderCallingUid(myUid);

        Throwable thrown = assertThrows(SecurityException.class, () -> mLogger.reset());

        expect.withMessage("exception message")
                .that(thrown).hasMessageThat().contains(String.valueOf(myUid));
    }

    @Test
    @EnableFlags(FLAG_MULTIUSER_COMPLIANCE_LOGGER_SERVICE)
    public void testReset_shellUser() {
        mockGetBinderCallingUid(SHELL_UID);
        testResetWhenAllowed();
    }

    @Test
    @EnableFlags(FLAG_MULTIUSER_COMPLIANCE_LOGGER_SERVICE)
    public void testReset_rootUser() {
        mockGetBinderCallingUid(ROOT_UID);
        testResetWhenAllowed();
    }

    @Test
    @DisableFlags(FLAG_MULTIUSER_COMPLIANCE_LOGGER_SERVICE)
    public void testReset_nonAdbUser_flagDisabled() {
        mockGetBinderCallingUid(Process.myUid());
        testResetWhenAllowed();
    }

    @Test
    @DisableFlags(FLAG_MULTIUSER_COMPLIANCE_LOGGER_SERVICE)
    public void testReset_shellUser_flagDisabled() {
        mockGetBinderCallingUid(SHELL_UID);
        testResetWhenAllowed();
    }

    @Test
    @DisableFlags(FLAG_MULTIUSER_COMPLIANCE_LOGGER_SERVICE)
    public void testReset_rootUser_flagDisabled() {
        mockGetBinderCallingUid(ROOT_UID);
        testResetWhenAllowed();
    }

    private void testResetWhenAllowed() {
        mLogger.logGetMainUserCall(1000);
        mLogger.logIsMainUserCall(1000);

        ComponentName activity = ComponentName.createRelative("some.pkg", ".SomeActivity");
        mLogger.logBlockedHsuActivity(activity);
        mLogger.logLaunchedHsuActivity(activity);

        Notification notification = new Notification.Builder(mTargetContext, "TEST").build();
        StatusBarNotification sbn = newStatusBarNotification("pkg", 42, "Tag", notification, 666);
        mLogger.logBlockedHsuNotification(sbn);
        mLogger.logPostedHsuNotification(sbn);

        mLogger.logUserlessContextCallFromSystemProcess("I.just.call.to.say.I.love.you",
                "Stevie.Wonder:1984");

        assertPendingMessagesAndFlushHandler(7);

        mLogger.reset();

        assertPendingMessagesAndFlushHandler(0);
        expect.withMessage("dump() after reset()")
                .that(dump(mLogger))
                .isEqualTo("""
                           0 apps called getMainUser()

                           0 apps called isMainUser()

                           0 apps made Context calls on system process without explicit user:

                           0 apps had context storage issues (limit 10/UID):

                           0 activities blocked on HSU

                           0 activities launched on HSU

                           0 notifications blocked on HSU

                           0 notifications posted on HSU
                           """);
    }

    // TODO(b/414326600): move to its own test class
    @Test
    public void testHsuNotifications_equalsHashcode() {
        mockSetPropertyShowTitle(true);
        var withoutTitle1 = new HsuNotification("pkg", "tag", 42, 666, 108, null, true, "category",
                "channel");
        var withoutTitle2 = new HsuNotification("pkg", "tag", 42, 666, 108, null, true, "category",
                "channel");
        var withTitle1 = new HsuNotification("pkg", "tag", 42, 666, 108, "title", true, "category",
                "channel");
        var withTitle2 = new HsuNotification("pkg", "tag", 42, 666, 108, "title", true, "category",
                "channel");
        // Redacted should be instantiated exactly as "withTitle" - the title will be null, though.
        mockSetPropertyShowTitle(false);
        var redacted1 = new HsuNotification("pkg", "tag", 42, 666, 108, "title", true, "category",
                "channel");
        var redacted2 = new HsuNotification("pkg", "tag", 42, 666, 108, "title", true, "category",
                "channel");

        new EqualsTester()
                .addEqualityGroup(withTitle1, withTitle2)
                .addEqualityGroup(withoutTitle1, withoutTitle2)
                .addEqualityGroup(redacted1, redacted2)
                .testEquals();
    }

    @Test
    public void testBinderDump_requiresPermission() throws Exception {
        mockPermission(android.Manifest.permission.DUMP, PERMISSION_DENIED);
        FileDescriptor fd = new FileDescriptor();
        String[] args = null;

        try (StringWriter sw = new StringWriter()) {
            mLogger.dump(fd, new PrintWriter(sw), args);
            String dump = sw.toString();
            if (DEBUG) {
                Log.v(TAG, "dump():\n" + dump);
            }
            expect.withMessage("dump()").that(dump).contains(android.Manifest.permission.DUMP);
        }
    }

    @Test
    public void testLogContextStorageIssues() throws Exception {
        mockPackageUidAsUser("pkg.files", USER_SYSTEM, 10001);
        mockPackageUidAsUser("pkg.prefs", USER_SYSTEM, 10002);
        mockPackagesForUid(10001, new String[]{"pkg.files"});
        mockPackagesForUid(10002, new String[]{"pkg.prefs"});

        mLogger.logContextIssue(
                CONTEXT_ISSUE_STORAGE_ACCESS_FILES, USER_LOCK_LOGGING_STATUS_LOCKED,
                USER_SYSTEM, "pkg.files", "FilesCaller:10");
        mLogger.logContextIssue(
                CONTEXT_ISSUE_STORAGE_ACCESS_PREFS, USER_LOCK_LOGGING_STATUS_UNLOCKED,
                USER_SYSTEM, "pkg.prefs", "PrefsCaller:20");

        assertPendingMessagesAndFlushHandler(2);

        expect.withMessage("dump() after logging context storage issues")
                .that(dump(mLogger))
                .contains("""
                           2 apps had context storage issues (limit 10/UID):
                             UID 10001 (pkg.files) (1 issues):
                               [pkg=pkg.files, userId=0, lockState=LOCKED, issueType=STORAGE_ACCESS_FILES, caller=FilesCaller:10]
                             UID 10002 (pkg.prefs) (1 issues):
                               [pkg=pkg.prefs, userId=0, lockState=UNLOCKED, issueType=STORAGE_ACCESS_PREFS, caller=PrefsCaller:20]
                           """);
    }

    @Test
    public void testLogContextStorageIssues_limitReached() throws Exception {
        mockGetSystemProperty("fw.user.max_compliance_entries", 10, 2); // Stub to 2!
        MultiuserComplianceLogger limitedLogger = new MultiuserComplianceLogger(
                mMockContext, mHandler, mInjector);

        mockPackageUidAsUser("pkg.files", USER_SYSTEM, 10001);
        mockPackagesForUid(10001, new String[]{"pkg.files"});

        // Log 3 different issues for same UID
        limitedLogger.logContextIssue(
                CONTEXT_ISSUE_STORAGE_ACCESS_FILES, USER_LOCK_LOGGING_STATUS_LOCKED,
                USER_SYSTEM, "pkg.files", "Caller:1");
        limitedLogger.logContextIssue(
                CONTEXT_ISSUE_STORAGE_ACCESS_PREFS, USER_LOCK_LOGGING_STATUS_LOCKED,
                USER_SYSTEM, "pkg.files", "Caller:2");
        limitedLogger.logContextIssue(
                CONTEXT_ISSUE_STORAGE_ACCESS_CACHE, USER_LOCK_LOGGING_STATUS_LOCKED,
                USER_SYSTEM, "pkg.files", "Caller:3"); // This should be discarded

        assertPendingMessagesAndFlushHandler(3);

        String dumpOutput = dump(limitedLogger);
        expect.withMessage("dump()").that(dumpOutput).contains("UID 10001 (pkg.files) (2 issues):");
        expect.withMessage("dump()").that(dumpOutput).contains("issueType=STORAGE_ACCESS_FILES");
        expect.withMessage("dump()").that(dumpOutput).contains("issueType=STORAGE_ACCESS_PREFS");
        expect.withMessage("dump()").that(dumpOutput).doesNotContain("issueType=STORAGE_ACCESS_CACHE");
    }

    @Test
    public void testLogUserlessContextCallFromSystemProcess_concurrency() throws Exception {
        runConcurrently((logger, threadId, iteration) -> {
            logger.logUserlessContextCallFromSystemProcess(
                    "pkg_" + threadId + "_" + iteration, "caller_" + iteration);
        });
    }

    @Test
    public void testLogGetMainUserCall_concurrency() throws Exception {
        runConcurrently((logger, threadId, iteration) -> {
            logger.logGetMainUserCall(1000 + threadId + iteration);
        });
    }

    @Test
    public void testLogIsMainUserCall_concurrency() throws Exception {
        runConcurrently((logger, threadId, iteration) -> {
            logger.logIsMainUserCall(1000 + threadId + iteration);
        });
    }

    @Test
    public void testLogLaunchedHsuActivity_concurrency() throws Exception {
        runConcurrently((logger, threadId, iteration) -> {
            logger.logLaunchedHsuActivity(new ComponentName(
                    "pkg_" + threadId + "_" + iteration, "cls_" + iteration));
        });
    }

    @Test
    public void testLogBlockedHsuActivity_concurrency() throws Exception {
        runConcurrently((logger, threadId, iteration) -> {
            logger.logBlockedHsuActivity(new ComponentName(
                    "pkg_" + threadId + "_" + iteration, "cls_" + iteration));
        });
    }

    @Test
    public void testLogBlockedHsuNotification_concurrency() throws Exception {
        Notification notification = new Notification.Builder(mTargetContext, "TEST").build();

        runConcurrently((logger, threadId, iteration) -> {
            StatusBarNotification sbn = newStatusBarNotification(
                    "pkg_" + threadId + "_" + iteration, iteration, "tag_" + iteration,
                    notification, USER_ALL);
            logger.logBlockedHsuNotification(sbn);
        });
    }

    @Test
    public void testLogPostedHsuNotification_concurrency() throws Exception {
        Notification notification = new Notification.Builder(mTargetContext, "TEST").build();

        runConcurrently((logger, threadId, iteration) -> {
            StatusBarNotification sbn = newStatusBarNotification(
                    "pkg_" + threadId + "_" + iteration, iteration, "tag_" + iteration,
                    notification, USER_ALL);
            logger.logPostedHsuNotification(sbn);
        });
    }

    @Test
    public void testLogContextStorageIssue_concurrency() throws Exception {
        when(mMockPackageManager.getPackageUidAsUser(anyString(), anyInt())).thenReturn(10001);
        runConcurrently((logger, threadId, iteration) -> {
            logger.logContextStorageIssue(
                    CONTEXT_ISSUE_STORAGE_ACCESS_FILES,
                    USER_LOCK_LOGGING_STATUS_LOCKED,
                    USER_SYSTEM,
                    "pkg_" + threadId,
                    "caller_" + iteration);
        });
    }

    private void runConcurrently(
            ThrowingConsumer<MultiuserComplianceLogger> loggingCall)
            throws Exception {
        HandlerThread handlerThread = new HandlerThread("runConcurrently");
        handlerThread.start();
        try {
            Handler handler = new Handler(handlerThread.getLooper());
            MultiuserComplianceLogger logger = new MultiuserComplianceLogger(
                    mMockContext, handler, mInjector);

            if (DEBUG) {
                Log.d(TAG, "runConcurrently(): starting concurrency test");
            }

            int numThreads = 10;
            int numIterations = 100;
            ExecutorService executor = Executors.newFixedThreadPool(numThreads);
            List<Future<?>> futures = new ArrayList<>();

            for (int i = 0; i < numThreads; i++) {
                final int threadId = i;
                futures.add(executor.submit(() -> {
                    for (int j = 0; j < numIterations; j++) {
                        try {
                            loggingCall.accept(logger, threadId, j);
                        } catch (Exception e) {
                            Log.e(TAG, "Exception in concurrent thread execution", e);
                            throw new RuntimeException(e);
                        }
                    }
                }));
            }

            executor.shutdown();
            executor.awaitTermination(5, TimeUnit.SECONDS);

            // Propagate exceptions thrown in background execution to fail the test.
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            handlerThread.quitSafely();
        }
    }

    @Test
    public void testContextStorageIssues_equalsHashcode() {
        var issue1 = new MultiuserComplianceLogger.ContextStorageIssue(
                1, 2, 3, "pkg", "caller");
        var issue2 = new MultiuserComplianceLogger.ContextStorageIssue(
                1, 2, 3, "pkg", "caller");
        var issue3 = new MultiuserComplianceLogger.ContextStorageIssue(
                2, 2, 3, "pkg", "caller");

        new EqualsTester()
                .addEqualityGroup(issue1, issue2)
                .addEqualityGroup(issue3)
                .testEquals();
    }

    private String dump(MultiuserComplianceLogger logger) {
        try {
            try (StringWriter sw = new StringWriter()) {
                logger.dump(new IndentingPrintWriter(sw));
                String dump = sw.toString();
                if (DEBUG) {
                    Log.v(TAG, "dump():\n" + dump);
                }
                return dump;
            }
        } catch (IOException e) {
            fail("Failed to call dump() on logger: " + e);
            return "";
        }
    }

    private void mockPackagesForUid(int uid, @Nullable String[] packages) {
        when(mMockPackageManager.getPackagesForUid(uid)).thenReturn(packages);
    }

    private void mockPermission(String permission, @PermissionResult int result) {
        when(mMockContext.checkCallingOrSelfPermission(permission)).thenReturn(result);
    }

    private void mockIsHsum(boolean hsum) {
        doAnswer(inv -> {
            Log.d(TAG, "UserManager.isHeadlessSystemUserMode(): returning " + hsum);
            return hsum;
        }).when(() -> UserManager.isHeadlessSystemUserMode());
    }

    private static void setTitle(Notification notification, CharSequence title) {
        notification.extras.putCharSequence(Notification.EXTRA_TITLE, title);
    }

    private static StatusBarNotification newStatusBarNotification(String pkg, int id, String tag,
            Notification notification, @UserIdInt int userId) {
        String opPkg = null;
        int uid = Process.myUid();
        int pid = Process.myPid();
        UserHandle user = UserHandle.of(userId);
        String overrideGroupKey = null;
        long postTime = System.currentTimeMillis();

        return new StatusBarNotification(pkg, opPkg, id, tag, uid, pid, notification, user,
                overrideGroupKey, postTime);
    }

    private void mockPackageUidAsUser(String pkg, int userId, int uid) throws Exception {
        when(mMockPackageManager.getPackageUidAsUser(eq(pkg), eq(userId))).thenReturn(uid);
    }

    private static void mockGetSystemProperty(String name, boolean defaultValue,
            boolean mockedValue) {
        doAnswer(inv -> {
            Log.d(TAG, "SystemProperties.getBoolean(" + name + ", " + defaultValue + "): returning "
                    + mockedValue);
            return mockedValue;
        }).when(() -> SystemProperties.getBoolean(name, defaultValue));
    }

    private static void mockGetSystemProperty(String name, int defaultValue,
            int mockedValue) {
        doAnswer(inv -> {
            Log.d(TAG, "SystemProperties.getInt(" + name + ", " + defaultValue + "): returning "
                    + mockedValue);
            return mockedValue;
        }).when(() -> SystemProperties.getInt(name, defaultValue));
    }

    private static void mockSetPropertyShowTitle(boolean value) {
        // NOTE: it's explicitly passing the default value as false - instead of anyBoolean() - to
        // make sure it's refacting by default.
        mockGetSystemProperty(PROP_SHOW_HSU_NOTIFICATION_TITLE, /* def= */ false, value);
    }

    private void mockGetBinderCallingUid(int uid) {
        when(mInjector.getBinderCallingUid()).thenReturn(uid);
    }

    private void assertPendingMessagesAndFlushHandler(int expectedNumberOfMessages) {
        expect.withMessage("number of pending messages on handler")
                .that(mHandler.getPendingMessages())
                .hasSize(expectedNumberOfMessages);
        mHandler.flush();
    }

    @FunctionalInterface
    private interface ThrowingConsumer<T> {
        void accept(T logger, int threadId, int iteration) throws Exception;
    }
}
