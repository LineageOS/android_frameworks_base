/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.row

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PendingIntent.FLAG_IMMUTABLE
import android.app.userProfileBadgeProvider
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.UserHandle
import androidx.core.os.bundleOf
import com.android.internal.logging.MetricsLogger
import com.android.internal.logging.UiEventLogger
import com.android.internal.statusbar.IStatusBarService
import com.android.systemui.TestableDependency
import com.android.systemui.classifier.FalsingManagerFake
import com.android.systemui.flags.FakeFeatureFlagsClassic
import com.android.systemui.flags.FeatureFlagsClassic
import com.android.systemui.flags.Flags
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.media.NotificationMediaManager
import com.android.systemui.media.dialog.MediaOutputDialogManager
import com.android.systemui.notifications.content.icon.FakeNotificationPackage
import com.android.systemui.notifications.visualalerts.briefs.domain.notificationBriefContentExtractor
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.plugins.statusbar.statusBarStateController
import com.android.systemui.res.R
import com.android.systemui.settings.UserTracker
import com.android.systemui.shared.system.ActivityManagerWrapper
import com.android.systemui.shared.system.DevicePolicyManagerWrapper
import com.android.systemui.shared.system.PackageManagerWrapper
import com.android.systemui.statusbar.NotificationRemoteInputManager
import com.android.systemui.statusbar.NotificationShadeWindowController
import com.android.systemui.statusbar.RankingBuilder
import com.android.systemui.statusbar.SmartReplyController
import com.android.systemui.statusbar.notification.BundleInteractionLogger
import com.android.systemui.statusbar.notification.ColorUpdateLogger
import com.android.systemui.statusbar.notification.ConversationNotificationManager
import com.android.systemui.statusbar.notification.ConversationNotificationProcessor
import com.android.systemui.statusbar.notification.NotificationActivityStarter
import com.android.systemui.statusbar.notification.collection.BundleEntry
import com.android.systemui.statusbar.notification.collection.BundleSpec
import com.android.systemui.statusbar.notification.collection.NotificationEntry
import com.android.systemui.statusbar.notification.collection.NotificationEntryBuilder
import com.android.systemui.statusbar.notification.collection.PipelineEntry
import com.android.systemui.statusbar.notification.collection.buildNotificationEntry
import com.android.systemui.statusbar.notification.collection.buildSummaryNotificationEntry
import com.android.systemui.statusbar.notification.collection.coordinator.summarizationDecorator as kosmosSummarizationDecorator
import com.android.systemui.statusbar.notification.collection.mockNotifCollection
import com.android.systemui.statusbar.notification.collection.notifcollection.CommonNotifCollection
import com.android.systemui.statusbar.notification.collection.notifcollection.NotifCollectionListener
import com.android.systemui.statusbar.notification.collection.provider.NotificationDismissibilityProvider
import com.android.systemui.statusbar.notification.collection.provider.mockNotificationDismissibilityProvider
import com.android.systemui.statusbar.notification.collection.render.GroupMembershipManager
import com.android.systemui.statusbar.notification.collection.render.GroupMembershipManagerImpl
import com.android.systemui.statusbar.notification.collection.render.groupExpansionManager
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager
import com.android.systemui.statusbar.notification.headsup.mockHeadsUpManager
import com.android.systemui.statusbar.notification.icon.IconBuilder
import com.android.systemui.statusbar.notification.icon.IconManager
import com.android.systemui.statusbar.notification.people.PeopleNotificationIdentifier
import com.android.systemui.statusbar.notification.promoted.promotedNotificationContentExtractor
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow.ExpandableNotificationRowLogger
import com.android.systemui.statusbar.notification.row.ExpandableNotificationRow.OnExpandClickListener
import com.android.systemui.statusbar.notification.row.NotificationRowContentBinder.FLAG_CONTENT_VIEW_ALL
import com.android.systemui.statusbar.notification.row.NotificationRowContentBinder.InflationFlag
import com.android.systemui.statusbar.notification.row.icon.notificationRowIconViewInflaterFactory
import com.android.systemui.statusbar.notification.stack.NotificationChildrenContainerLogger
import com.android.systemui.statusbar.phone.KeyguardBypassController
import com.android.systemui.statusbar.phone.KeyguardDismissUtil
import com.android.systemui.statusbar.policy.SmartActionInflaterImpl
import com.android.systemui.statusbar.policy.SmartReplyConstants
import com.android.systemui.statusbar.policy.SmartReplyInflaterImpl
import com.android.systemui.statusbar.policy.SmartReplyStateInflaterImpl
import com.android.systemui.statusbar.policy.dagger.RemoteInputViewSubcomponent
import com.android.systemui.util.Assert.runWithCurrentThreadAsMainThread
import com.android.systemui.util.animation.data.repository.animationStatusRepository
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.time.fakeSystemClock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertTrue
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito
import org.mockito.kotlin.whenever

class ExpandableNotificationRowBuilder(
    val context: Context,
    val kosmos: Kosmos,
    dependency: TestableDependency,
    featureFlags: FakeFeatureFlagsClassic = FakeFeatureFlagsClassic(),
    private val createStatusBarIcons: Boolean = true,
) {

    private val mMockLogger: ExpandableNotificationRowLogger
    private val mStatusBarStateController: StatusBarStateController
    private val mKeyguardBypassController: KeyguardBypassController
    private val mGroupMembershipManager: GroupMembershipManager
    private val mHeadsUpManager: HeadsUpManager
    private val mIconManager: IconManager
    private val mContentBinder: NotificationRowContentBinder
    private val mBindStage: RowContentBindStage
    private val mBindPipeline: NotifBindPipeline
    private val mBindPipelineEntryListener: NotifCollectionListener
    private val mPeopleNotificationIdentifier: PeopleNotificationIdentifier
    private val mOnUserInteractionCallback: OnUserInteractionCallback
    private val mDismissibilityProvider: NotificationDismissibilityProvider
    private val mSmartReplyController: SmartReplyController
    private val mSmartReplyConstants: SmartReplyConstants
    private val mTestScope: TestScope = TestScope()
    private val mBgCoroutineContext = mTestScope.backgroundScope.coroutineContext
    private val mMainCoroutineContext = mTestScope.coroutineContext
    private val mFakeSystemClock = kosmos.fakeSystemClock
    private val mMainExecutor = FakeExecutor(mFakeSystemClock)
    private val mHeadsUpStyleProvider: HeadsUpStyleProvider
    private val animationStatusRepository = kosmos.animationStatusRepository

    init {
        featureFlags.setDefault(Flags.BIGPICTURE_NOTIFICATION_LAZY_LOADING)

        dependency.injectTestDependency(FeatureFlagsClassic::class.java, featureFlags)
        dependency.injectMockDependency(NotificationMediaManager::class.java)
        dependency.injectMockDependency(NotificationShadeWindowController::class.java)
        dependency.injectMockDependency(MediaOutputDialogManager::class.java)

        mMockLogger = kosmos.expandableNotificationRowLogger
        mStatusBarStateController = kosmos.statusBarStateController
        mKeyguardBypassController = Mockito.mock(KeyguardBypassController::class.java, STUB_ONLY)
        mGroupMembershipManager = GroupMembershipManagerImpl()
        mSmartReplyController = Mockito.mock(SmartReplyController::class.java, STUB_ONLY)
        mHeadsUpStyleProvider = kosmos.headsUpStyleProvider

        mHeadsUpManager =
            kosmos.mockHeadsUpManager.apply {
                whenever(isTrackingHeadsUp()).thenReturn(MutableStateFlow(false))
            }
        mIconManager =
            IconManager(
                Mockito.mock(CommonNotifCollection::class.java, STUB_ONLY),
                Mockito.mock(LauncherApps::class.java, STUB_ONLY),
                IconBuilder(context),
                mTestScope,
                mBgCoroutineContext,
                mMainCoroutineContext,
                context,
            )

        mSmartReplyConstants = SmartReplyConstants(context)
        val remoteViewsFactories = getNotifRemoteViewsFactoryContainer(featureFlags)
        val remoteInputManager = Mockito.mock(NotificationRemoteInputManager::class.java, STUB_ONLY)
        val smartReplyStateInflater =
            SmartReplyStateInflaterImpl(
                constants = mSmartReplyConstants,
                activityManagerWrapper = ActivityManagerWrapper.getInstance(),
                packageManagerWrapper = PackageManagerWrapper.getInstance(),
                devicePolicyManagerWrapper = DevicePolicyManagerWrapper.getInstance(),
                smartRepliesInflater =
                    SmartReplyInflaterImpl(
                        constants = mSmartReplyConstants,
                        keyguardDismissUtil =
                            Mockito.mock(KeyguardDismissUtil::class.java, STUB_ONLY),
                        remoteInputManager = remoteInputManager,
                        smartReplyController = mSmartReplyController,
                        context = context,
                    ),
                smartActionsInflater =
                    SmartActionInflaterImpl(
                        constants = mSmartReplyConstants,
                        activityStarter = Mockito.mock(ActivityStarter::class.java, STUB_ONLY),
                        smartReplyController = mSmartReplyController,
                        headsUpManager = mHeadsUpManager,
                    ),
            )
        val notifLayoutInflaterFactoryProvider =
            object : NotifLayoutInflaterFactory.Provider {
                override fun provide(
                    row: ExpandableNotificationRow,
                    layoutType: Int,
                ): NotifLayoutInflaterFactory =
                    NotifLayoutInflaterFactory(row, layoutType, remoteViewsFactories)
            }
        val conversationProcessor =
            ConversationNotificationProcessor(
                Mockito.mock(LauncherApps::class.java, STUB_ONLY),
                Mockito.mock(ConversationNotificationManager::class.java, STUB_ONLY),
                decorator = kosmos.kosmosSummarizationDecorator,
            )

        mContentBinder =
            NotificationRowContentBinderImpl(
                Mockito.mock(NotifRemoteViewCache::class.java, STUB_ONLY),
                remoteInputManager,
                conversationProcessor,
                Mockito.mock(Executor::class.java, STUB_ONLY),
                smartReplyStateInflater,
                notifLayoutInflaterFactoryProvider,
                mHeadsUpStyleProvider,
                kosmos.promotedNotificationContentExtractor,
                kosmos.notificationBriefContentExtractor,
                kosmos.notificationRowContentBinderLogger,
            )
        mContentBinder.setInflateSynchronously(true)
        mContentBinder.setUserProfileBadgeProvider(kosmos.userProfileBadgeProvider)
        mBindStage =
            RowContentBindStage(
                mContentBinder,
                Mockito.mock(NotifInflationErrorManager::class.java, STUB_ONLY),
                Mockito.mock(RowContentBindStageLogger::class.java, STUB_ONLY),
            )

        val collection = Mockito.mock(CommonNotifCollection::class.java)

        mBindPipeline =
            NotifBindPipeline(
                collection,
                Mockito.mock(NotifBindPipelineLogger::class.java, STUB_ONLY),
                NotificationEntryProcessorFactoryExecutorImpl(mMainExecutor),
            )
        mBindPipeline.setStage(mBindStage)

        val collectionListenerCaptor = ArgumentCaptor.forClass(NotifCollectionListener::class.java)
        Mockito.verify(collection).addCollectionListener(collectionListenerCaptor.capture())
        mBindPipelineEntryListener = collectionListenerCaptor.value
        mPeopleNotificationIdentifier =
            Mockito.mock(PeopleNotificationIdentifier::class.java, STUB_ONLY)
        mOnUserInteractionCallback = kosmos.onUserInteractionCallback
        mDismissibilityProvider = kosmos.mockNotificationDismissibilityProvider
        val mFutureDismissalRunnable = Mockito.mock(Runnable::class.java)
        whenever(
                kosmos.mockNotifCollection.registerFutureDismissal(
                    ArgumentMatchers.any(NotificationEntry::class.java),
                    ArgumentMatchers.anyInt(),
                    ArgumentMatchers.any(),
                )
            )
            .thenReturn(mFutureDismissalRunnable)
    }

    private fun getNotifRemoteViewsFactoryContainer(
        featureFlags: FeatureFlagsClassic
    ): NotifRemoteViewsFactoryContainer {
        return NotifRemoteViewsFactoryContainerImpl(
            featureFlags,
            PrecomputedTextViewFactory(),
            BigPictureLayoutInflaterFactory(),
            NotificationOptimizedLinearLayoutFactory(),
            { Mockito.mock(NotificationViewFlipperFactory::class.java) },
            kosmos.notificationRowIconViewInflaterFactory,
            kosmos.centralizedImageLayoutInflaterFactory,
            kosmos.notificationImageViewFactory,
        )
    }

    fun createRowGroup(
        childCount: Int = 4,
        channel: NotificationChannel? = null,
    ): ExpandableNotificationRow {
        val children = ArrayList<NotificationEntry>()
        for (i in 0..<childCount) {
            val childEntry = kosmos.buildNotificationEntry {
                Notification.Builder(context, "channel")
                    .setSmallIcon(R.drawable.ic_person)
                    .setGroup("group")
                channel?.let { setChannel(channel) }
            }
            childEntry.row = createRow(childEntry)
            children.add(childEntry)
        }
        val summary =
            kosmos.buildSummaryNotificationEntry(
                children,
                {
                    Notification.Builder(context, "channel")
                        .setSmallIcon(R.drawable.ic_person)
                        .setGroupSummary(true)
                        .setGroup("group")
                    channel?.let { setChannel(channel) }
                },
            )
        summary.row = createRow(summary)
        for (child in children) {
            summary.row.addChildNotification(child.row)
        }
        summary.row.updateChildrenAppearance()
        return summary.row
    }

    fun createRowGroup(
        childrenNotifications: List<Notification>,
        summaryNotification: Notification? = null,
        channel: NotificationChannel? = null,
    ): ExpandableNotificationRow {
        val children = ArrayList<NotificationEntry>()
        for (notification in childrenNotifications) {
            val childEntry =
                kosmos.buildNotificationEntry(notification) {
                    modifyNotification(context).setGroup("groupId")
                    channel?.let { setChannel(channel) }
                }
            childEntry.row = createRow(childEntry)
            children.add(childEntry)
        }
        val summary =
            if (summaryNotification != null) {
                kosmos.buildSummaryNotificationEntry(children) {
                    setNotification(summaryNotification)
                    modifyNotification(context).setGroupSummary(true).setGroup("groupId")
                    channel?.let { setChannel(channel) }
                }
            } else {
                kosmos.buildSummaryNotificationEntry(
                    children,
                    {
                        modifyNotification(context)
                            .setSmallIcon(R.drawable.ic_person)
                            .setGroupSummary(true)
                            .setGroup("groupId")
                        channel?.let { setChannel(channel) }
                    },
                )
            }
        summary.row = createRow(summary)
        for (child in children) {
            summary.row.addChildNotification(child.row)
        }
        summary.row.updateChildrenAppearance()
        return summary.row
    }

    fun createRow(): ExpandableNotificationRow {
        return createRow(
            Notification.Builder(context, "channel")
                .setSmallIcon(R.drawable.ic_person)
                .setContentTitle("title!")
                .setContentText(
                    "this is the content text. It can wrap to a couple of lines if we let" +
                        " it. Isn't that cool?"
                )
                .setContentIntent(
                    PendingIntent.getActivity(
                        context,
                        0,
                        Intent(Intent.ACTION_VIEW),
                        FLAG_IMMUTABLE,
                    )
                )
                .setPublicVersion(
                    Notification.Builder(context, "channel")
                        .setSmallIcon(R.drawable.ic_person)
                        .build()
                )
                .build()
        )
    }

    fun createCompactHUN(
        notification: Notification,
        fakePackage: FakeNotificationPackage? = null,
    ): ExpandableNotificationRow {
        whenever(mHeadsUpStyleProvider.shouldApplyCompactStyle(context.displayId)).thenReturn(true)
        val row = createRow(notification, fakePackage)
        row.isHeadsUp = true
        Mockito.reset(mHeadsUpStyleProvider)
        return row
    }

    fun createRow(
        notification: Notification,
        fakePackage: FakeNotificationPackage? = null,
    ): ExpandableNotificationRow {
        val channel =
            NotificationChannel(
                notification.channelId,
                notification.channelId,
                NotificationManager.IMPORTANCE_DEFAULT,
            )
        channel.isBlockable = true

        val promoted = notification.isOngoingEvent && notification.isRequestPromotedOngoing
        val packageName = fakePackage?.packageName ?: PKG
        val computerControlEligible = notification.hasFlag(Notification.FLAG_COMPUTER_CONTROL)
        val entry =
            NotificationEntryBuilder()
                .setPkg(packageName)
                .setOpPkg(packageName)
                .setId(123321)
                .setUid(UID)
                .setInitialPid(2000)
                .setNotification(notification)
                .setUser(USER_HANDLE)
                .setPostTime(System.currentTimeMillis())
                .setChannel(channel)
                .setFlag(context, Notification.FLAG_PROMOTED_ONGOING, promoted)
                .setFlag(context, Notification.FLAG_CAN_COLORIZE, notification.isColorizedRequested)
                .setFlag(context, Notification.FLAG_COMPUTER_CONTROL, computerControlEligible)
                .setEligibleForAnimatedBackground(computerControlEligible)
                .build()

        return generateRow(entry, INFLATION_FLAGS, fakePackage)
    }

    fun createRow(entry: NotificationEntry): ExpandableNotificationRow {
        return generateRow(entry, INFLATION_FLAGS)
    }

    fun createRowBundle(spec: BundleSpec): ExpandableNotificationRow {
        return generateRow(BundleEntry(spec))
    }

    private fun initRow(
        entry: PipelineEntry,
        fakePackage: FakeNotificationPackage? = null,
    ): ExpandableNotificationRow {
        val userTracker = Mockito.mock(UserTracker::class.java, STUB_ONLY)
        whenever(userTracker.userHandle).thenReturn(context.user)

        val rowInflaterTask =
            RowInflaterTask(
                mFakeSystemClock,
                Mockito.mock(RowInflaterTaskLogger::class.java, STUB_ONLY),
                userTracker,
                Mockito.mock(AsyncRowInflater::class.java, STUB_ONLY),
            )
        val row = rowInflaterTask.inflateSynchronously(context, null, entry)
        val entryAdapter = kosmos.entryAdapterFactory.create(entry)
        val appName = fakePackage?.label ?: APP_NAME
        row.initialize(
            entryAdapter,
            Mockito.mock(RemoteInputViewSubcomponent.Factory::class.java, STUB_ONLY),
            appName,
            entry.key,
            mMockLogger,
            mKeyguardBypassController,
            mGroupMembershipManager,
            kosmos.groupExpansionManager,
            mHeadsUpManager,
            mBindStage,
            Mockito.mock(OnExpandClickListener::class.java, STUB_ONLY),
            FalsingManagerFake(),
            mStatusBarStateController,
            mPeopleNotificationIdentifier,
            mOnUserInteractionCallback,
            Mockito.mock(NotificationGutsManager::class.java, STUB_ONLY),
            mDismissibilityProvider,
            Mockito.mock(MetricsLogger::class.java, STUB_ONLY),
            Mockito.mock(NotificationChildrenContainerLogger::class.java, STUB_ONLY),
            Mockito.mock(ColorUpdateLogger::class.java, STUB_ONLY),
            mSmartReplyConstants,
            mSmartReplyController,
            Mockito.mock(IStatusBarService::class.java, STUB_ONLY),
            Mockito.mock(UiEventLogger::class.java, STUB_ONLY),
            Mockito.mock(NotificationRebindingTracker::class.java, STUB_ONLY),
            Mockito.mock(BundleInteractionLogger::class.java, STUB_ONLY),
            Mockito.mock(NotificationActivityStarter::class.java, STUB_ONLY),
            kosmos.animatedNotificationBackgroundProvider,
            animationStatusRepository,
        )
        row.setAboveShelfChangedListener {}
        return row
    }

    private fun generateRow(
        entry: NotificationEntry,
        @InflationFlag extraInflationFlags: Int,
        fakePackage: FakeNotificationPackage? = null,
    ): ExpandableNotificationRow {
        // NOTE: This flag is read when the ExpandableNotificationRow is inflated, so it needs to be
        //  set, but we do not want to override an existing value that is needed by a specific test.

        applyRankingFakes(entry)

        if (!entry.summarization.isNullOrEmpty()) {
            kosmos.kosmosSummarizationDecorator.decorateSummarization(entry, null)
        }

        val row = initRow(entry, fakePackage)
        entry.row = row
        if (createStatusBarIcons) {
            mIconManager.createIcons(entry)
        }
        mBindPipelineEntryListener.onEntryInit(entry)
        mBindPipeline.manageRow(entry, row)

        mBindStage.getStageParams(entry).requireContentViews(extraInflationFlags)
        inflateAndWait(entry)

        applyRowFakes(entry, row)
        cleanupTestFakes(entry)
        return row
    }

    private fun generateRow(entry: BundleEntry): ExpandableNotificationRow {
        val row = initRow(entry)
        entry.row = row
        return row
    }

    private fun inflateAndWait(entry: NotificationEntry) {
        val countDownLatch = CountDownLatch(1)
        mBindStage.requestRebind(entry) { en: NotificationEntry? -> countDownLatch.countDown() }
        runWithCurrentThreadAsMainThread(mMainExecutor::runAllReady)
        assertTrue(countDownLatch.await(500, TimeUnit.MILLISECONDS))
    }

    private fun applyRankingFakes(entry: NotificationEntry) {
        val notification = entry.sbn.notification
        val nasSummary = notification.extras.getCharSequence(FAKE_NAS_SUMMARY)

        if (notification.isConversationStyleNotification || nasSummary != null) {
            val rankingBuilder = RankingBuilder(entry.ranking)

            if (notification.isConversationStyleNotification) {
                val channel =
                    entry.ranking.channel
                        ?: NotificationChannel("id", "name", NotificationManager.IMPORTANCE_DEFAULT)
                channel.apply {
                    setConversationId(parentChannelId ?: "parent", conversationId ?: "convo")
                    setImportantConversation(notification.isImportantConversation)
                }
                rankingBuilder.setIsConversation(true).setChannel(channel)
            }

            if (nasSummary != null) {
                rankingBuilder.setSummarization(nasSummary.toString())
            }

            entry.ranking = rankingBuilder.build()
        }
    }

    private fun applyRowFakes(entry: NotificationEntry, row: ExpandableNotificationRow) {
        if (entry.sbn.notification.isRecentlyAudiblyAlerted) {
            row.setLastAudiblyAlertedMs(System.currentTimeMillis())
        }
    }

    private fun cleanupTestFakes(entry: NotificationEntry) {
        // Clean up all test-only fake extras
        entry.sbn.notification.extras?.keySet()?.removeAll { it.startsWith("test.fake.") }
    }

    companion object {
        private const val APP_NAME = "appName"
        private const val PKG = "com.android.systemui"
        private const val UID = 1000
        private val USER_HANDLE = UserHandle.of(ActivityManager.getCurrentUser())

        private const val INFLATION_FLAGS = FLAG_CONTENT_VIEW_ALL

        private const val FAKE_CONVERSATION = "test.fake.ranking.is_conversation"
        private const val FAKE_IMPORTANT_CONVERSATION =
            "test.fake.ranking.is_important_conversation"
        private const val FAKE_RECENTLY_AUDIBLY_ALERTED = "test.fake.row.last_audibly_alerted"
        private const val FAKE_NAS_SUMMARY = "test.fake.ranking.nas_summary"

        private const val EXTRA_APP_SUMMARIZATION = "android.app.extra.app_summarization"
        private const val EXTRA_CONTAINS_SUMMARIZATION = "android.app.extra.contains_summarization"

        private val Notification.isConversationStyleNotification
            get() = extras.getBoolean(FAKE_CONVERSATION, false)

        private val Notification.isImportantConversation
            get() = extras.getBoolean(FAKE_IMPORTANT_CONVERSATION, false)

        private val Notification.isRecentlyAudiblyAlerted
            get() = extras.getBoolean(FAKE_RECENTLY_AUDIBLY_ALERTED, false)

        private val STUB_ONLY = Mockito.withSettings().stubOnly()

        fun markAsRecentlyAudiblyAlerted(builder: Notification.Builder) {
            builder.addExtras(bundleOf(FAKE_RECENTLY_AUDIBLY_ALERTED to true))
        }

        fun markAsConversation(builder: Notification.Builder, isImportant: Boolean = false) {
            builder.addExtras(
                bundleOf(FAKE_CONVERSATION to true, FAKE_IMPORTANT_CONVERSATION to isImportant)
            )
        }

        fun markAsSummarizedByApp(builder: Notification.Builder, summaryText: CharSequence) {
            builder.addExtras(
                bundleOf(
                    EXTRA_APP_SUMMARIZATION to summaryText,
                    EXTRA_CONTAINS_SUMMARIZATION to true,
                )
            )
        }

        fun markAsSummarizedByNAS(builder: Notification.Builder, summaryText: CharSequence) {
            builder.addExtras(bundleOf(FAKE_NAS_SUMMARY to summaryText))
        }
    }
}
