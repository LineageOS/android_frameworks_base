/*
 * Copyright (C) 2024 The Android Open Source Project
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
package com.android.wm.shell.windowdecor.common

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.PackageManager.NameNotFoundException
import android.content.pm.ProviderInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.UserHandle
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.testing.AndroidTestingRunner
import android.testing.TestableContext
import android.util.DisplayMetrics
import androidx.test.filters.SmallTest
import com.android.launcher3.icons.BaseIconFactory
import com.android.launcher3.icons.BaseIconFactory.Companion.MODE_DEFAULT
import com.android.launcher3.icons.IconProvider
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestRunningTaskInfoBuilder
import com.android.wm.shell.TestShellExecutor
import com.android.wm.shell.common.UserProfileContexts
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.windowdecor.common.WindowDecorTaskResourceLoaderImpl.AppResources
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import kotlin.test.assertFailsWith
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.verifyNoMoreInteractions
import org.mockito.kotlin.whenever

/**
 * Tests for [WindowDecorTaskResourceLoaderImpl].
 *
 * Build/Install/Run: atest WindowDecorTaskResourceLoaderTest
 */
@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidTestingRunner::class)
class WindowDecorTaskResourceLoaderTest : ShellTestCase() {
    private val testExecutor = TestShellExecutor()
    private val shellInit = ShellInit(testExecutor)
    private val mockShellController = mock<ShellController>()
    private val mockPackageManager = mock<PackageManager>()
    private val mockIconProvider = mock<IconProvider>()
    private val mockHeaderIconFactory = mock<BaseIconFactory>()
    private val mockVeilIconFactory = mock<BaseIconFactory>()
    private val mMockUserProfileContexts = mock<UserProfileContexts>()
    private val mockHandler = mock<Handler>()
    private val mockLooper = mock<Looper>()
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private lateinit var spyContext: TestableContext
    private lateinit var loader: WindowDecorTaskResourceLoaderImpl

    private val userChangeListenerCaptor = argumentCaptor<UserChangeListener>()
    private val userChangeListener: UserChangeListener by lazy {
        userChangeListenerCaptor.firstValue
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        whenever(mockHandler.looper).thenReturn(mockLooper)
        whenever(mockLooper.isCurrentThread).thenReturn(true)

        spyContext = spy(mContext)
        spyContext.setMockPackageManager(mockPackageManager)
        spyContext
            .getOrCreateTestableResources()
            .addOverride(R.array.config_windowDecorTaskDescriptionAllowlist, TEST_ALLOWLIST)
        doReturn(spyContext).whenever(spyContext).createContextAsUser(any(), any())
        doReturn(spyContext).whenever(mMockUserProfileContexts)[any()]
        doReturn(spyContext).whenever(mMockUserProfileContexts).getOrCreate(any())
        doAnswer { invocation ->
                spyContext.resources.configuration.updateFrom(
                    invocation.arguments[0] as Configuration
                )
                return@doAnswer spyContext
            }
            .whenever(spyContext)
            .createConfigurationContext(any())
        loader =
            WindowDecorTaskResourceLoaderImpl(
                shellInit = shellInit,
                shellController = mockShellController,
                mainHandler = mockHandler,
                mainScope = testScope,
                mainImmediateDispatcher = testDispatcher,
                bgDispatcher = testDispatcher,
                shellCommandHandler = mock(),
                userProfilesContexts = mMockUserProfileContexts,
                iconProvider = mockIconProvider,
                headerIconFactory = mockHeaderIconFactory,
                veilIconFactory = mockVeilIconFactory,
                taskDescriptionAllowlist = TEST_ALLOWLIST,
            )
        shellInit.init()
        testExecutor.flushAll()
        verify(mockShellController).addUserChangeListener(userChangeListenerCaptor.capture())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        testScope.cancel()
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_BASE_INTENT_LABEL_FOR_APP_HEADER_TITLE)
    fun testGetNameAndHeaderIcon_notCached_loadsResourceAndCaches_applicationLabel() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)

        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        verify(mockPackageManager).getApplicationLabel(task.topActivityInfo!!.applicationInfo)
        verify(mockIconProvider).getIcon(task.topActivityInfo, DENSITY_DPI)
        verify(mockHeaderIconFactory).createScaledBitmap(any(), eq(MODE_DEFAULT))
        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isEqualTo(APP_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isNotNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_BASE_INTENT_LABEL_FOR_APP_HEADER_TITLE)
    fun testGetNameAndHeaderIcon_notCached_loadsResourceAndCaches() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)

        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        verify(mockPackageManager)
            .getText(
                task.topActivityInfo!!.packageName,
                task.topActivityInfo!!.labelRes,
                task.topActivityInfo!!.applicationInfo,
            )
        verify(mockIconProvider).getIcon(task.topActivityInfo, DENSITY_DPI)
        verify(mockHeaderIconFactory).createScaledBitmap(any(), eq(MODE_DEFAULT))
        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isEqualTo(ACTIVITY_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isNotNull()
    }

    @Test
    fun testGetNameAndHeaderIcon_cached_returnsFromCache() = runTest {
        val task = createTaskInfo(context.userId)
        task.configuration.setLocales(LocaleList(Locale.US))
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(APP_LABEL, mock(), mock(), DENSITY_DPI, shouldCacheResult = true)
        loader.localeListOnCache[task.taskId] = LocaleList(Locale.US)

        loader.getNameAndHeaderIcon(task)

        verifyNoMoreInteractions(mockPackageManager, mockIconProvider, mockHeaderIconFactory)
    }

    @Test
    @DisableFlags(Flags.FLAG_USE_BASE_INTENT_LABEL_FOR_APP_HEADER_TITLE)
    fun testGetNameAndHeaderIcon_cached_localesChanged_loadsResourceAndCaches_applicationLabel() =
        runTest {
            val task = createTaskInfo(context.userId)
            loader.onWindowDecorCreated(task)
            loader.taskToResourceCache[task.taskId] =
                AppResources(APP_LABEL, mock(), mock(), DENSITY_DPI, shouldCacheResult = true)
            loader.localeListOnCache[task.taskId] = LocaleList(Locale.US, Locale.FRANCE)
            task.configuration.setLocales(LocaleList(Locale.FRANCE, Locale.US))
            val frenchAppLabel = "Le nom de l'application"
            doReturn(frenchAppLabel).whenever(mockPackageManager).getApplicationLabel(any())

            val result = loader.getNameAndHeaderIcon(task)
            advanceUntilIdle()

            assertThat(result.first).isEqualTo(frenchAppLabel)
            assertThat(loader.taskToResourceCache[task.taskId]?.appName).isEqualTo(frenchAppLabel)
        }

    @Test
    @EnableFlags(Flags.FLAG_USE_BASE_INTENT_LABEL_FOR_APP_HEADER_TITLE)
    fun testGetNameAndHeaderIcon_cached_localesChanged_loadsResourceAndCaches() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(ACTIVITY_LABEL, mock(), mock(), DENSITY_DPI, shouldCacheResult = true)
        loader.localeListOnCache[task.taskId] = LocaleList(Locale.US, Locale.FRANCE)
        task.configuration.setLocales(LocaleList(Locale.FRANCE, Locale.US))
        val frenchActivityLabel = "Le nom de l'activité"
        doReturn(frenchActivityLabel).whenever(mockPackageManager).getText(any(), any(), any())

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(result.first).isEqualTo(frenchActivityLabel)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isEqualTo(frenchActivityLabel)
    }

    @Test
    @EnableFlags(Flags.FLAG_USE_BASE_INTENT_LABEL_FOR_APP_HEADER_TITLE)
    fun testGetNameAndHeaderIcon_cached_densityDpiChanged_loadsResourceAndCaches() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(ACTIVITY_LABEL, mock(), mock(), DENSITY_DPI, shouldCacheResult = true)
        loader.localeListOnCache[task.taskId] = LocaleList(Locale.US)
        task.configuration.densityDpi = ALTERNATIVE_DENSITY_DPI

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        verify(mockIconProvider).getIcon(task.topActivityInfo, ALTERNATIVE_DENSITY_DPI)
        verify(mockHeaderIconFactory).createScaledBitmap(any(), eq(MODE_DEFAULT))
        assertThat(result.second).isNotNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isNotNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.densityDpi)
            .isEqualTo(ALTERNATIVE_DENSITY_DPI)
    }

    @Test
    fun testGetVeilIcon_notCached_loadsResourceAndCaches() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)

        loader.getVeilIcon(task)

        verify(mockVeilIconFactory).createScaledBitmap(any(), any())
        assertThat(loader.taskToResourceCache[task.taskId]?.veilIcon).isNotNull()
    }

    @Test
    fun testGetVeilIcon_cached_returnsFromCache() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(ACTIVITY_LABEL, mock(), mock(), DENSITY_DPI, shouldCacheResult = true)

        loader.getVeilIcon(task)

        verifyNoMoreInteractions(mockPackageManager, mockIconProvider, mockVeilIconFactory)
    }

    @Test
    fun testGetVeilIcon_cached_dpiDensityChanged_loadsResourceAndCaches() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(ACTIVITY_LABEL, mock(), mock(), DENSITY_DPI, shouldCacheResult = true)

        task.configuration.densityDpi = ALTERNATIVE_DENSITY_DPI

        loader.getVeilIcon(task)

        verify(mockVeilIconFactory).createScaledBitmap(any(), any())
        assertThat(loader.taskToResourceCache[task.taskId]?.veilIcon).isNotNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.densityDpi)
            .isEqualTo(ALTERNATIVE_DENSITY_DPI)
    }

    @Test
    fun testUserChange_clearsCache() = runTest {
        val newUser = 5000
        val newContext = mock<Context>()
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        loader.getNameAndHeaderIcon(task)

        userChangeListener.onUserChanged(newUser, newContext)

        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isNull()
        assertThat(loader.localeListOnCache[task.taskId]).isNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testThemeChanged_uiModeChanged_inAllowlist_reloadsResource() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.configuration.uiMode = Configuration.UI_MODE_NIGHT_NO
        loader.onWindowDecorCreated(task)
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(loader.taskToResourceCache[task.taskId]?.uiMode)
            .isEqualTo(Configuration.UI_MODE_NIGHT_NO)

        task.configuration.uiMode = Configuration.UI_MODE_NIGHT_YES
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(loader.taskToResourceCache[task.taskId]?.uiMode)
            .isEqualTo(Configuration.UI_MODE_NIGHT_YES)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testThemeChanged_uiModeChanged_notInAllowlist_doesNotReloadResource() = runTest {
        val task = createTaskInfo(context.userId, packageName = NON_ALLOWLISTED_PACKAGE)
        task.configuration.uiMode = Configuration.UI_MODE_NIGHT_NO
        loader.onWindowDecorCreated(task)
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(loader.taskToResourceCache[task.taskId]?.uiMode)
            .isEqualTo(Configuration.UI_MODE_NIGHT_NO)

        task.configuration.uiMode = Configuration.UI_MODE_NIGHT_YES
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        // Non-allowlisted task should not invalidate cache on uiMode change
        assertThat(loader.taskToResourceCache[task.taskId]?.uiMode)
            .isEqualTo(Configuration.UI_MODE_NIGHT_NO)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testThemeChanged_uiModeChanged_flagDisabled_doesNotReloadResource() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.configuration.uiMode = Configuration.UI_MODE_NIGHT_NO
        loader.onWindowDecorCreated(task)
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(loader.taskToResourceCache[task.taskId]?.uiMode)
            .isEqualTo(Configuration.UI_MODE_NIGHT_NO)

        task.configuration.uiMode = Configuration.UI_MODE_NIGHT_YES
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        // When flag is disabled, allowlisted task should not invalidate cache on uiMode change
        assertThat(loader.taskToResourceCache[task.taskId]?.uiMode)
            .isEqualTo(Configuration.UI_MODE_NIGHT_NO)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testThemeChanged_assetsSeqChanged_inAllowlist_reloadsResource() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.configuration.assetsSeq = 100
        loader.onWindowDecorCreated(task)
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(loader.taskToResourceCache[task.taskId]?.assetsSeq).isEqualTo(100)

        task.configuration.assetsSeq = 200
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(loader.taskToResourceCache[task.taskId]?.assetsSeq).isEqualTo(200)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testThemeChanged_assetsSeqChanged_notInAllowlist_doesNotReloadResource() = runTest {
        val task = createTaskInfo(context.userId, packageName = NON_ALLOWLISTED_PACKAGE)
        task.configuration.assetsSeq = 100
        loader.onWindowDecorCreated(task)
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(loader.taskToResourceCache[task.taskId]?.assetsSeq).isEqualTo(100)

        task.configuration.assetsSeq = 200
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        // Non-allowlisted task should not invalidate cache on assetsSeq change
        assertThat(loader.taskToResourceCache[task.taskId]?.assetsSeq).isEqualTo(100)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testThemeChanged_assetsSeqChanged_flagDisabled_doesNotReloadResource() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.configuration.assetsSeq = 100
        loader.onWindowDecorCreated(task)
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(loader.taskToResourceCache[task.taskId]?.assetsSeq).isEqualTo(100)

        task.configuration.assetsSeq = 200
        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        // When flag is disabled, allowlisted task should not invalidate cache on assetsSeq change
        assertThat(loader.taskToResourceCache[task.taskId]?.assetsSeq).isEqualTo(100)
    }

    @Test
    fun testGet_nonexistentDecor_throws() = runTest {
        val task = createTaskInfo(context.userId)

        assertFailsWith<Exception> { loader.getNameAndHeaderIcon(task) }
    }

    @Test
    fun testGet_nonexistentPackage_returnsDefaultAndDontCache() = runTest {
        val componentName = ComponentName("com.foo", "BarActivity")
        val appIconDrawable = mock<Drawable>()
        val task =
            TestRunningTaskInfoBuilder()
                .setUserId(context.userId)
                .setBaseIntent(Intent().apply { component = componentName })
                .build()
        loader.onWindowDecorCreated(task)
        doReturn(appIconDrawable).whenever(mockPackageManager).getDefaultActivityIcon()
        whenever(mockHeaderIconFactory.createScaledBitmap(appIconDrawable, MODE_DEFAULT))
            .thenReturn(mock())
        whenever(mockVeilIconFactory.createScaledBitmap(appIconDrawable, MODE_DEFAULT))
            .thenReturn(mock())
        doThrow(NameNotFoundException())
            .whenever(mockPackageManager)
            .getActivityInfo(eq(componentName), any<Int>())

        loader.getVeilIcon(task)

        verify(mockVeilIconFactory).createScaledBitmap(appIconDrawable, MODE_DEFAULT)
        assertThat(loader.taskToResourceCache[task.taskId]).isNull()
    }

    @Test
    fun testGet_taskWithNoComponent_returnsDefaultAndDontCache() = runTest {
        val appIconDrawable = mock<Drawable>()
        val task =
            TestRunningTaskInfoBuilder().setUserId(context.userId).setBaseIntent(Intent()).build()
        loader.onWindowDecorCreated(task)
        doReturn(appIconDrawable).whenever(mockPackageManager).getDefaultActivityIcon()
        whenever(mockHeaderIconFactory.createScaledBitmap(appIconDrawable, MODE_DEFAULT))
            .thenReturn(mock())
        whenever(mockVeilIconFactory.createScaledBitmap(appIconDrawable, MODE_DEFAULT))
            .thenReturn(mock())
        loader.getVeilIcon(task)
        verify(mockVeilIconFactory).createScaledBitmap(appIconDrawable, MODE_DEFAULT)
        assertThat(loader.taskToResourceCache[task.taskId]).isNull()
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_inAllowlist_withIcon_cachesResult() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        val customIcon = mock<Bitmap>()
        val mockDrawable = mock<Drawable>()
        doReturn(mockDrawable)
            .whenever(mockPackageManager)
            .getUserBadgedIcon(any<Drawable>(), any<UserHandle>())
        doReturn(customIcon)
            .whenever(mockHeaderIconFactory)
            .createScaledBitmap(mockDrawable, MODE_DEFAULT)
        doReturn(mock<Bitmap>()).whenever(mockVeilIconFactory).createScaledBitmap(any(), any())

        task.taskDescription = createTaskDescription(inMemoryIcon = customIcon)
        loader.onWindowDecorCreated(task)

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(result.first.toString()).isEqualTo(CUSTOM_LABEL)
        assertThat(result.second).isEqualTo(customIcon)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString())
            .isEqualTo(CUSTOM_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isEqualTo(customIcon)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_inAllowlist_withRawIcon_cachesResult() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        val (customRawIcon, customDrawable) = createMockIcon()
        val customBitmap = stubCustomIconDrawing(customDrawable)

        task.taskDescription = createTaskDescription(rawIcon = customRawIcon)
        loader.onWindowDecorCreated(task)

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(result.first.toString()).isEqualTo(CUSTOM_LABEL)
        assertThat(result.second).isEqualTo(customBitmap)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString())
            .isEqualTo(CUSTOM_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isEqualTo(customBitmap)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_inAllowlist_dynamicTdUpdate_refreshesCache() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.taskDescription = createTaskDescription(label = INITIAL_LABEL)
        loader.onWindowDecorCreated(task)

        val initialResult = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()
        assertThat(initialResult.first.toString()).isEqualTo(INITIAL_LABEL)

        task.taskDescription = createTaskDescription(label = UPDATED_LABEL)

        val updatedResult = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()
        assertThat(updatedResult.first.toString()).isEqualTo(UPDATED_LABEL)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testInFlightJob_dynamicTdUpdateWhileInFlight_invokesAllAwaitingCallbacksWithLatest() =
        runTest {
            val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
            task.taskDescription = createTaskDescription(label = INITIAL_LABEL)
            loader.onWindowDecorCreated(task)

            var firstCallbackResult: Pair<CharSequence, Bitmap>? = null
            var secondCallbackResult: Pair<CharSequence, Bitmap>? = null

            // Initial fetch starts an in-flight background job
            loader.getNameAndHeaderIcon(task) { name, icon ->
                firstCallbackResult = Pair(name, icon)
            }

            // Before advancing dispatcher, TaskDescription is dynamically updated
            task.taskDescription = createTaskDescription(label = UPDATED_LABEL)
            loader.loadIfInvalid(task) { name, icon -> secondCallbackResult = Pair(name, icon) }

            // Advance dispatcher so background load finishes
            advanceUntilIdle()

            assertThat(firstCallbackResult?.first?.toString()).isEqualTo(UPDATED_LABEL)
            assertThat(secondCallbackResult?.first?.toString()).isEqualTo(UPDATED_LABEL)
            assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString())
                .isEqualTo(UPDATED_LABEL)
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_notInAllowlist_ignoresTaskDescription() = runTest {
        val task = createTaskInfo(context.userId, packageName = NON_ALLOWLISTED_PACKAGE)
        task.taskDescription = createTaskDescription(label = TD_LABEL)
        loader.onWindowDecorCreated(task)

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(result.first).isNotEqualTo(TD_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isNotEqualTo(TD_LABEL)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_inAllowlist_flagDisabled_loadsStaticTaskDescription() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.taskDescription = createTaskDescription(label = TD_LABEL)
        loader.onWindowDecorCreated(task)

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(result.first.toString()).isEqualTo(TD_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString()).isEqualTo(TD_LABEL)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_inAllowlist_withUriIcon_matchingPackage_loadsIcon() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        val (customUriIcon, customDrawable) =
            createMockIcon(type = Icon.TYPE_URI, uri = MATCHING_URI)
        val customBitmap = stubCustomIconDrawing(customDrawable)

        val providerInfo = ProviderInfo().apply { packageName = ALLOWLISTED_PACKAGE }
        doReturn(providerInfo)
            .whenever(mockPackageManager)
            .resolveContentProvider(eq(URI_AUTHORITY), eq(0))

        task.taskDescription = createTaskDescription(rawIcon = customUriIcon)
        loader.onWindowDecorCreated(task)

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        assertThat(result.first.toString()).isEqualTo(CUSTOM_LABEL)
        assertThat(result.second).isEqualTo(customBitmap)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_inAllowlist_withUnsafeUri_rejectsIcon() = runTest {
        val providerInfo = ProviderInfo().apply { packageName = OTHER_PACKAGE }
        doReturn(providerInfo)
            .whenever(mockPackageManager)
            .resolveContentProvider(eq(OTHER_URI_AUTHORITY), eq(0))

        for (unsafeUri in listOf(MISMATCHED_URI, CROSS_USER_URI)) {
            val task = createTaskInfo(0, packageName = ALLOWLISTED_PACKAGE)
            val (customUriIcon, _) = createMockIcon(type = Icon.TYPE_URI, uri = unsafeUri)
            task.taskDescription = createTaskDescription(rawIcon = customUriIcon)

            loader.onWindowDecorCreated(task)
            val result = loader.getNameAndHeaderIcon(task)
            advanceUntilIdle()

            verify(customUriIcon, never()).loadDrawable(any())
            assertThat(result.first.toString()).isEqualTo(CUSTOM_LABEL)
            loader.onWindowDecorClosed(task)
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_inAllowlist_withRawIconAndBadge_cachesResult() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        val (customRawIcon, customDrawable) = createMockIcon()
        val (customBadgeIcon, customBadgeDrawable) = createMockIcon()
        val customBitmap = stubCustomIconDrawing(customDrawable)
        val badgeBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        whenever(mockVeilIconFactory.createScaledBitmap(customBadgeDrawable, MODE_DEFAULT))
            .thenReturn(badgeBitmap)

        task.taskDescription =
            createTaskDescription(rawIcon = customRawIcon, badge = customBadgeIcon)
        loader.onWindowDecorCreated(task)

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        verify(mockVeilIconFactory).createScaledBitmap(customBadgeDrawable, MODE_DEFAULT)
        assertThat(result.first.toString()).isEqualTo(CUSTOM_LABEL)
        assertThat(result.second).isEqualTo(customBitmap)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString())
            .isEqualTo(CUSTOM_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isEqualTo(customBitmap)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetNameAndHeaderIcon_inAllowlist_withBadge_createsBadgedIcon() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        val (customBadgeIcon, customBadgeDrawable) = createMockIcon(type = Icon.TYPE_RESOURCE)
        val customBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        whenever(mockHeaderIconFactory.createScaledBitmap(any(), eq(MODE_DEFAULT)))
            .thenReturn(customBitmap)
        whenever(mockVeilIconFactory.createScaledBitmap(any(), eq(MODE_DEFAULT)))
            .thenReturn(customBitmap)

        task.taskDescription = createTaskDescription(badge = customBadgeIcon)
        loader.onWindowDecorCreated(task)

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        verify(mockVeilIconFactory).createScaledBitmap(customBadgeDrawable, MODE_DEFAULT)
        assertThat(result.first.toString()).isEqualTo(CUSTOM_LABEL)
        assertThat(result.second).isEqualTo(customBitmap)
    }

    @Test
    fun testLoadIfInvalid_notCached_loadsResourceAndInvokesCallback() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)

        var callbackCalled = false
        var callbackName: CharSequence? = null
        loader.loadIfInvalid(task) { name, _ ->
            callbackCalled = true
            callbackName = name
        }
        advanceUntilIdle()

        assertThat(callbackCalled).isTrue()
        assertThat(callbackName).isEqualTo(ACTIVITY_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isEqualTo(ACTIVITY_LABEL)
    }

    @Test
    fun testLoadIfInvalid_cached_doesNothing() = runTest {
        val task = createTaskInfo(context.userId)
        task.configuration.setLocales(LocaleList(Locale.US))
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(APP_LABEL, mock(), mock(), DENSITY_DPI, shouldCacheResult = true)
        loader.localeListOnCache[task.taskId] = LocaleList(Locale.US)

        var callbackCalled = false
        loader.loadIfInvalid(task) { _, _ -> callbackCalled = true }
        advanceUntilIdle()

        assertThat(callbackCalled).isFalse()
        verifyNoMoreInteractions(mockPackageManager, mockIconProvider, mockHeaderIconFactory)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testLoadIfInvalid_cached_tdChanged_loadsAndInvokesCallback() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.taskDescription = createTaskDescription(label = INITIAL_LABEL)
        loader.onWindowDecorCreated(task)

        loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()
        assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString())
            .isEqualTo(INITIAL_LABEL)

        task.taskDescription = createTaskDescription(label = UPDATED_LABEL)
        var callbackCalled = false
        var callbackName: CharSequence? = null
        loader.loadIfInvalid(task) { name, _ ->
            callbackCalled = true
            callbackName = name
        }
        advanceUntilIdle()

        assertThat(callbackCalled).isTrue()
        assertThat(callbackName.toString()).isEqualTo(UPDATED_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString())
            .isEqualTo(UPDATED_LABEL)
    }

    @Test
    fun testShouldUseTaskDescription() {
        val allowlistedTask = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        val nonAllowlistedTask =
            createTaskInfo(context.userId, packageName = NON_ALLOWLISTED_PACKAGE)
        val noComponentTask =
            TestRunningTaskInfoBuilder().setUserId(context.userId).setBaseIntent(Intent()).build()
        val allowlistedBaseWithNonAllowlistedTopTask =
            createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE).apply {
                topActivity = ComponentName(NON_ALLOWLISTED_PACKAGE, "OtherActivity")
                topActivityInfo = ActivityInfo().apply { packageName = NON_ALLOWLISTED_PACKAGE }
            }
        val allowlistedTopWithNonAllowlistedBaseTask =
            createTaskInfo(context.userId, packageName = NON_ALLOWLISTED_PACKAGE).apply {
                topActivity = ComponentName(ALLOWLISTED_PACKAGE, "AllowlistedActivity")
                topActivityInfo = ActivityInfo().apply { packageName = ALLOWLISTED_PACKAGE }
            }

        assertThat(loader.shouldUseTaskDescription(allowlistedTask)).isTrue()
        assertThat(loader.shouldUseTaskDescription(nonAllowlistedTask)).isFalse()
        assertThat(loader.shouldUseTaskDescription(noComponentTask)).isFalse()
        assertThat(loader.shouldUseTaskDescription(allowlistedBaseWithNonAllowlistedTopTask))
            .isTrue()
        assertThat(loader.shouldUseTaskDescription(allowlistedTopWithNonAllowlistedBaseTask))
            .isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetAppName_inAllowlist_flagDisabled_dynamicTdUpdate_doesNotRefreshCache() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.taskDescription = createTaskDescription(label = INITIAL_LABEL)
        loader.onWindowDecorCreated(task)

        val initialResult = loader.getAppName(task)
        advanceUntilIdle()
        assertThat(initialResult.toString()).isEqualTo(INITIAL_LABEL)

        task.taskDescription = createTaskDescription(label = UPDATED_LABEL)

        val updatedResult = loader.getAppName(task)
        advanceUntilIdle()
        assertThat(updatedResult.toString()).isEqualTo(INITIAL_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString())
            .isEqualTo(INITIAL_LABEL)
    }

    @Test
    fun testIsTaskDescriptionMatching() {
        val td1 = ActivityManager.TaskDescription.Builder().setLabel(CUSTOM_LABEL).build()
        val td2 = ActivityManager.TaskDescription.Builder().setLabel(CUSTOM_LABEL).build()
        val td3 = ActivityManager.TaskDescription.Builder().setLabel(UPDATED_LABEL).build()

        assertThat(WindowDecorTaskResourceLoaderImpl.isTaskDescriptionMatching(null, null)).isTrue()
        assertThat(WindowDecorTaskResourceLoaderImpl.isTaskDescriptionMatching(td1, null)).isFalse()
        assertThat(WindowDecorTaskResourceLoaderImpl.isTaskDescriptionMatching(null, td1)).isFalse()
        assertThat(WindowDecorTaskResourceLoaderImpl.isTaskDescriptionMatching(td1, td2)).isTrue()
        assertThat(WindowDecorTaskResourceLoaderImpl.isTaskDescriptionMatching(td1, td3)).isFalse()
    }

    private fun createMockIcon(
        drawable: Drawable = mock(),
        type: Int = Icon.TYPE_RESOURCE,
        uri: Uri? = null,
    ): Pair<Icon, Drawable> {
        val icon =
            mock<Icon> {
                on { this.type } doReturn type
                if (uri != null) {
                    on { this.uri } doReturn uri
                }
                on { loadDrawable(any()) } doReturn drawable
            }
        return Pair(icon, drawable)
    }

    private fun createTaskDescription(
        label: String? = CUSTOM_LABEL,
        rawIcon: Icon? = null,
        badge: Icon? = null,
        inMemoryIcon: Bitmap? = null,
    ): ActivityManager.TaskDescription {
        val icon = rawIcon ?: inMemoryIcon?.let { Icon.createWithBitmap(it) }
        return ActivityManager.TaskDescription.Builder()
            .setLabel(label)
            .setIcon(icon)
            .setBadge(badge)
            .build()
    }

    private fun stubCustomIconDrawing(
        customDrawable: Drawable,
        customBitmap: Bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888),
    ): Bitmap {
        val badgedDrawable = mock<Drawable>()
        doReturn(badgedDrawable)
            .whenever(mockPackageManager)
            .getUserBadgedIcon(eq(customDrawable), any<UserHandle>())
        doReturn(customBitmap)
            .whenever(mockHeaderIconFactory)
            .createScaledBitmap(badgedDrawable, MODE_DEFAULT)
        val veilBitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        doReturn(veilBitmap)
            .whenever(mockVeilIconFactory)
            .createScaledBitmap(eq(customDrawable), any())
        return customBitmap
    }

    @Test
    fun testGetAppName_loadsOnlyNameWithoutIcons() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)

        val name = loader.getAppName(task)
        advanceUntilIdle()

        assertThat(name).isEqualTo(ACTIVITY_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isEqualTo(ACTIVITY_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.veilIcon).isNull()
        assertThat(loader.localeListOnCache[task.taskId]).isEqualTo(task.configuration.locales)
        verifyNoMoreInteractions(mockIconProvider, mockHeaderIconFactory, mockVeilIconFactory)
    }

    @Test
    fun testGetAppName_cached_returnsFromCache() = runTest {
        val task = createTaskInfo(context.userId)
        task.configuration.setLocales(LocaleList(Locale.US))
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(
                appName = ACTIVITY_LABEL,
                densityDpi = DENSITY_DPI,
                shouldCacheResult = true,
            )
        loader.localeListOnCache[task.taskId] = LocaleList(Locale.US)

        val name = loader.getAppName(task)

        assertThat(name).isEqualTo(ACTIVITY_LABEL)
        verifyNoMoreInteractions(mockPackageManager, mockIconProvider, mockHeaderIconFactory)
    }

    @Test
    fun testGetAppName_cached_localesChanged_loadsResourceAndCaches() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(
                appName = ACTIVITY_LABEL,
                densityDpi = DENSITY_DPI,
                shouldCacheResult = true,
            )
        loader.localeListOnCache[task.taskId] = LocaleList(Locale.US, Locale.FRANCE)
        task.configuration.setLocales(LocaleList(Locale.FRANCE, Locale.US))
        val frenchActivityLabel = "Le nom de l'activité"
        doReturn(frenchActivityLabel).whenever(mockPackageManager).getText(any(), any(), any())

        val result = loader.getAppName(task)
        advanceUntilIdle()

        assertThat(result).isEqualTo(frenchActivityLabel)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isEqualTo(frenchActivityLabel)
        assertThat(loader.localeListOnCache[task.taskId])
            .isEqualTo(LocaleList(Locale.FRANCE, Locale.US))
    }

    @Test
    fun testGetAppName_afterGetNameAndHeaderIcon_localesChanged_updatesCache() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        val mockIcon = mock<Bitmap>()
        val mockVeilIcon = mock<Bitmap>()
        loader.taskToResourceCache[task.taskId] =
            AppResources(
                ACTIVITY_LABEL,
                mockIcon,
                mockVeilIcon,
                DENSITY_DPI,
                shouldCacheResult = true,
            )
        loader.localeListOnCache[task.taskId] = LocaleList(Locale.US, Locale.FRANCE)
        task.configuration.setLocales(LocaleList(Locale.FRANCE, Locale.US))
        val frenchAppLabel = "Le nom de l'activité"
        doReturn(frenchAppLabel).whenever(mockPackageManager).getText(any(), any(), any())

        val result = loader.getAppName(task)
        advanceUntilIdle()

        assertThat(result).isEqualTo(frenchAppLabel)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName).isEqualTo(frenchAppLabel)
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isEqualTo(mockIcon)
        assertThat(loader.taskToResourceCache[task.taskId]?.veilIcon).isEqualTo(mockVeilIcon)
        assertThat(loader.localeListOnCache[task.taskId])
            .isEqualTo(LocaleList(Locale.FRANCE, Locale.US))
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_DYNAMIC_WINDOW_DECOR_TASK_DESCRIPTION)
    fun testGetAppName_inAllowlist_dynamicTdUpdate_refreshesCache() = runTest {
        val task = createTaskInfo(context.userId, packageName = ALLOWLISTED_PACKAGE)
        task.taskDescription = createTaskDescription(label = INITIAL_LABEL)
        loader.onWindowDecorCreated(task)

        val initialResult = loader.getAppName(task)
        advanceUntilIdle()
        assertThat(initialResult.toString()).isEqualTo(INITIAL_LABEL)

        task.taskDescription = createTaskDescription(label = UPDATED_LABEL)

        val updatedResult = loader.getAppName(task)
        advanceUntilIdle()
        assertThat(updatedResult.toString()).isEqualTo(UPDATED_LABEL)
        assertThat(loader.taskToResourceCache[task.taskId]?.appName.toString())
            .isEqualTo(UPDATED_LABEL)
    }

    @Test
    fun testGetNameAndHeaderIcon_afterGetAppName_loadsAndCachesIcons() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(
                appName = ACTIVITY_LABEL,
                densityDpi = DENSITY_DPI,
                shouldCacheResult = true,
            )
        loader.localeListOnCache[task.taskId] = task.configuration.locales

        val result = loader.getNameAndHeaderIcon(task)
        advanceUntilIdle()

        verify(mockIconProvider).getIcon(task.topActivityInfo, DENSITY_DPI)
        verify(mockHeaderIconFactory).createScaledBitmap(any(), eq(MODE_DEFAULT))
        assertThat(result.first).isEqualTo(ACTIVITY_LABEL)
        assertThat(result.second).isNotNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isNotNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.veilIcon).isNotNull()
    }

    @Test
    fun testGetVeilIcon_afterGetAppName_loadsAndCachesIcons() = runTest {
        val task = createTaskInfo(context.userId)
        loader.onWindowDecorCreated(task)
        loader.taskToResourceCache[task.taskId] =
            AppResources(
                appName = ACTIVITY_LABEL,
                densityDpi = DENSITY_DPI,
                shouldCacheResult = true,
            )
        loader.localeListOnCache[task.taskId] = task.configuration.locales

        val result = loader.getVeilIcon(task)

        verify(mockVeilIconFactory).createScaledBitmap(any(), any())
        assertThat(result).isNotNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.veilIcon).isNotNull()
        assertThat(loader.taskToResourceCache[task.taskId]?.appIcon).isNotNull()
    }

    private fun createTaskInfo(
        userId: Int,
        packageName: String = ALLOWLISTED_PACKAGE,
    ): ActivityManager.RunningTaskInfo {
        val appIconDrawable = mock<Drawable>()
        val badgedAppIconDrawable = mock<Drawable>()
        val activityInfo =
            ActivityInfo().apply {
                applicationInfo = ApplicationInfo()
                labelRes = 1234
                this.packageName = packageName
            }
        val componentName = ComponentName(packageName, "BarActivity")
        whenever(mockPackageManager.getActivityInfo(eq(componentName), any<Int>()))
            .thenReturn(activityInfo)
        whenever(mockPackageManager.getApplicationLabel(activityInfo.applicationInfo))
            .thenReturn(APP_LABEL)
        whenever(
                mockPackageManager.getText(
                    activityInfo.packageName,
                    activityInfo.labelRes,
                    activityInfo.applicationInfo,
                )
            )
            .thenReturn(ACTIVITY_LABEL)
        whenever(mockPackageManager.getUserBadgedIcon(appIconDrawable, UserHandle.of(userId)))
            .thenReturn(badgedAppIconDrawable)
        whenever(mockIconProvider.getIcon(activityInfo, DENSITY_DPI)).thenReturn(appIconDrawable)
        whenever(mockIconProvider.getIcon(activityInfo, ALTERNATIVE_DENSITY_DPI))
            .thenReturn(appIconDrawable)
        whenever(mockHeaderIconFactory.createScaledBitmap(badgedAppIconDrawable, MODE_DEFAULT))
            .thenReturn(mock())
        whenever(mockVeilIconFactory.createScaledBitmap(appIconDrawable, MODE_DEFAULT))
            .thenReturn(mock())
        return TestRunningTaskInfoBuilder()
            .setUserId(userId)
            .setBaseIntent(Intent().apply { component = componentName })
            .build()
            .apply {
                topActivity = componentName
                topActivityInfo = activityInfo
                configuration.densityDpi = DENSITY_DPI
            }
    }

    companion object {
        private const val APP_LABEL = "Test App"
        private const val ACTIVITY_LABEL = "Test Activity"
        private const val CUSTOM_LABEL = "Custom Task Label"
        private const val INITIAL_LABEL = "Initial Label"
        private const val UPDATED_LABEL = "Updated Label"
        private const val TD_LABEL = "TaskDescription Label"

        private const val ALLOWLISTED_PACKAGE = "com.foo"
        private const val NON_ALLOWLISTED_PACKAGE = "com.non_allowlisted"
        private const val OTHER_PACKAGE = "com.other"

        private const val URI_AUTHORITY = "com.foo.provider"
        private const val OTHER_URI_AUTHORITY = "com.other.provider"
        private val MATCHING_URI = Uri.parse("content://$URI_AUTHORITY/icon.png")
        private val MISMATCHED_URI = Uri.parse("content://$OTHER_URI_AUTHORITY/icon.png")
        private val CROSS_USER_URI = Uri.parse("content://10@$URI_AUTHORITY/icon.png")

        private val TEST_ALLOWLIST = arrayOf(ALLOWLISTED_PACKAGE, "com.bar")

        private const val DENSITY_DPI = DisplayMetrics.DENSITY_MEDIUM
        private const val ALTERNATIVE_DENSITY_DPI = DisplayMetrics.DENSITY_HIGH
    }
}
