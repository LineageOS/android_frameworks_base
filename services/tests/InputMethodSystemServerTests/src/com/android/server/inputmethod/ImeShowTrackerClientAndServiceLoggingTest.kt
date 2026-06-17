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

package com.android.server.inputmethod

import android.os.SystemProperties
import android.text.TextUtils
import android.view.inputmethod.ImeTracker
import android.view.inputmethod.ImeTracker.ImeShowTracker
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.compatibility.common.util.SystemUtil
import com.android.internal.inputmethod.ImeTrackerServiceWrapper
import com.android.internal.inputmethod.SoftInputShowHideReason
import com.android.server.testutils.OffsettableClock
import com.android.server.testutils.TestHandler
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.hamcrest.Matcher
import org.hamcrest.MatcherAssert.assertThat
import org.hamcrest.Matchers.arrayContaining
import org.hamcrest.Matchers.matchesPattern
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.invocation.InvocationOnMock
import org.mockito.kotlin.anyVararg
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever

/**
 * Tests which verify [ImeShowTracker] message logging, testing both [ImeShowTracker] (client) and
 * [ImeTrackerService] simultaneously.
 *
 * <p>These components are tested together here due to the responsibility of logging being split
 * between them: [ImeShowTracker] emits logs immediately and without the need for IPC, but holds no
 * request state, while [ImeTrackerService] holds request state, but requires an IPC call and a
 * global lock acquisition for most events.
 *
 * Note that in this test, the client and the server are running in the same process, making IPC
 * between them synchronous. This means that in cases where both the client and the server emit logs
 * for a single event, their order in the test will be deterministic, but potentially different from
 * a production environment, where the server typically emits its log after the client due to
 * synchronous IPC.
 *
 * <p>See [ImeTrackerServiceTest] for tests for non-logging aspects of [ImeTrackerService].
 */
@RunWith(AndroidJUnit4::class)
class ImeShowTrackerClientAndServiceLoggingTest {
    companion object {
        private const val SYSTEM_PROPERTY_KEY_LOG_ON_PROGRESS = "persist.debug.imetracker"
        private const val SYSTEM_PROPERTY_KEY_LOG_STACK_TRACE =
            "persist.debug.imerequest.logstacktrace"

        private final val REQUEST_TIMEOUT = 3.seconds

        private val systemPropertiesToRestore = HashMap<String, String>()

        @AfterClass
        @JvmStatic
        fun tearDownClass() {
            systemPropertiesToRestore.forEach { key, value -> runSetpropCommand(key, value) }
        }

        private fun runSetpropCommand(key: String, value: String) {
            assertNotEquals("", key)

            // Workaround for not being able to provide an empty argument via
            // SystemUtil#runShellCommandOrThrow. This assumes that "0" is a valid and reasonable
            // default value for the property.
            var value = if (value.isNotEmpty()) value else "0"

            SystemUtil.runShellCommandOrThrow("setprop $key $value")
        }
    }

    private lateinit var clock: OffsettableClock
    private lateinit var serviceHandler: TestHandler
    private lateinit var logs: ArrayList<String>
    private var autoIncrementingTokenId: Long = 1_000_000

    private lateinit var service: ImeTrackerService
    private lateinit var client: ImeShowTracker

    @Before
    fun setUp() {
        clock = OffsettableClock.Stopped()
        serviceHandler = TestHandler(/* callback= */ null, clock)
        logs = ArrayList()

        val logAnswer = { invocation: InvocationOnMock ->
            logs.add(
                TextUtils.formatSimple(
                    invocation.getArgument<String>(0),
                    *invocation.getArguments().drop(1).toTypedArray(),
                )
            )
        }

        service =
            spy(
                ImeTrackerService(
                    ImeTrackerService.History(),
                    serviceHandler,
                    /* timeoutMs= */ REQUEST_TIMEOUT.inWholeMilliseconds,
                    /* metricsRecorder= */ { entry -> },
                )
            )
        doAnswer(logAnswer).whenever(service).log(anyString(), anyVararg())

        client = spy(ImeShowTracker())
        doAnswer(logAnswer).whenever(client).log(anyString(), anyVararg())
        doReturn(ImeTrackerServiceWrapper(service)).whenever(client).getService()

        setSystemPropertyBoolean(SYSTEM_PROPERTY_KEY_LOG_ON_PROGRESS, false)
        setSystemPropertyBoolean(SYSTEM_PROPERTY_KEY_LOG_STACK_TRACE, false)
    }

    @After
    fun tearDown() {
        client.close()
    }

    @Test
    fun testOnStart() {
        val token = createToken("token.tag")
        client.onStart(
            token,
            100,
            ImeTracker.TYPE_SHOW,
            ImeTracker.ORIGIN_CLIENT,
            SoftInputShowHideReason.SHOW_SOFT_INPUT,
            false,
            200,
            300,
        )
        assertLogged(
            "token.tag: onRequestShow at ORIGIN_CLIENT " +
                "reason SHOW_SOFT_INPUT " +
                "fromUser false " +
                "userId 200 " +
                "displayId 300"
        )
    }

    /**
     * Tests the [ImeShowTracker.onStart] overload without a [ImeTracker.Token] argument. Other
     * tests use the overload with an [ImeTracker.Token] argument to ensure a deterministic token
     * identifier.
     */
    @Test
    fun testOnStartWithoutExplicitToken() {
        client.onStart(
            "component",
            12345,
            ImeTracker.TYPE_HIDE,
            ImeTracker.ORIGIN_SERVER,
            SoftInputShowHideReason.HIDE_RECENTS_ANIMATION,
            true,
            10,
            14,
        )
        assertLoggedMatches(
            matchesPattern(
                """component:[0-9a-f]{8}: onRequestHide at ORIGIN_SERVER """ +
                    "reason HIDE_RECENTS_ANIMATION " +
                    "fromUser true " +
                    "userId 10 " +
                    "displayId 14"
            )
        )
    }

    @Test
    fun testOnStartWithStackTraceLoggingEnabled() {
        setSystemPropertyBoolean(SYSTEM_PROPERTY_KEY_LOG_STACK_TRACE, true)

        val token = createToken("token.tag")
        client.onStart(
            token,
            100,
            ImeTracker.TYPE_USER,
            ImeTracker.ORIGIN_IME,
            SoftInputShowHideReason.CONTROL_WINDOW_INSETS_ANIMATION,
            false,
            0,
            0,
        )
        assertLoggedMatches(
            matchesPattern(
                """token.tag: onRequestUser at ORIGIN_IME """ +
                    "reason CONTROL_WINDOW_INSETS_ANIMATION " +
                    "fromUser false " +
                    "userId 0 " +
                    "displayId 0 " +
                    """Stack trace=(.|\n)+"""
            )
        )
    }

    @Test
    fun testOnStartTwiceWithSameToken() {
        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onStart(
            token,
            100,
            ImeTracker.TYPE_SHOW,
            ImeTracker.ORIGIN_CLIENT,
            SoftInputShowHideReason.SHOW_SOFT_INPUT,
            false,
            200,
            300,
        )
        assertLogged(
            "token.tag: onStart on previously started and not finished token: token.tag",
            "token.tag: onRequestShow at ORIGIN_CLIENT " +
                "reason SHOW_SOFT_INPUT " +
                "fromUser false " +
                "userId 200 " +
                "displayId 300",
        )
    }

    @Test
    fun testOnStartTwiceWithSameTokenId() {
        val token = createAndStartToken("token.tag", id = 1)
        clearLogged()

        val otherToken = createToken("other.token.tag", id = 1)
        client.onStart(
            otherToken,
            100,
            ImeTracker.TYPE_SHOW,
            ImeTracker.ORIGIN_CLIENT,
            SoftInputShowHideReason.SHOW_SOFT_INPUT,
            false,
            200,
            300,
        )
        assertLogged(
            "other.token.tag: onStart on previously finished token",
            "other.token.tag: onRequestShow at ORIGIN_CLIENT " +
                "reason SHOW_SOFT_INPUT " +
                "fromUser false " +
                "userId 200 " +
                "displayId 300",
        )
    }

    @Test
    fun testOnProgressWithLoggingDisabled() {
        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onProgress(token, ImeTracker.PHASE_IME_SHOW_WINDOW)
        assertLogged(/* nothing */ )
    }

    @Test
    fun testOnProgressWithLoggingEnabled() {
        setSystemPropertyBoolean(SYSTEM_PROPERTY_KEY_LOG_ON_PROGRESS, true)

        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onProgress(token, ImeTracker.PHASE_IME_SHOW_WINDOW)
        assertLogged("token.tag: onProgress at PHASE_IME_SHOW_WINDOW")
    }

    @Test
    fun testOnShown() {
        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onShown(token)
        assertLogged("token.tag: onShown")
    }

    @Test
    fun testOnHidden() {
        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onHidden(token)
        assertLogged("token.tag: onHidden")
    }

    @Test
    fun testOnFailed() {
        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onFailed(token, ImeTracker.PHASE_SERVER_ALREADY_VISIBLE)
        assertLogged("token.tag: onFailed at PHASE_SERVER_ALREADY_VISIBLE")
    }

    @Test
    fun testOnCancelled() {
        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onCancelled(token, ImeTracker.PHASE_SERVER_ALREADY_VISIBLE)
        assertLogged("token.tag: onCancelled at PHASE_SERVER_ALREADY_VISIBLE")
    }

    /** onUserFinished is only expected to occur after onDispatched */
    @Test
    fun testOnDispatchedAndOnUserFinished() {
        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onDispatched(token)
        client.onUserFinished(token, true)
        assertLogged("token.tag: onDispatched", "token.tag: onUserFinished shown")
    }

    @Test
    fun testOnFinishedTwiceWithSameInactiveToken() {
        val token = createAndStartToken("token.tag")
        client.onShown(token)
        clearLogged()

        // Token is inactive (completed), as it was started and finished
        client.onCancelled(token, ImeTracker.PHASE_SERVER_SYSTEM_READY)
        assertLogged(
            "token.tag: onFinished on previously finished token " +
                "at PHASE_SERVER_SYSTEM_READY " +
                "with STATUS_CANCEL",
            "token.tag: onCancelled at PHASE_SERVER_SYSTEM_READY",
        )
    }

    @Test
    fun testOnFinishedTwiceWithSameActiveToken() {
        val token = createToken("token.tag")
        client.onShown(token)
        clearLogged()

        // Token is active, as it was never started
        client.onCancelled(token, ImeTracker.PHASE_CLIENT_ALREADY_HIDDEN)
        assertLogged(
            "token.tag: onFinished on previously finished but active token " +
                "at PHASE_CLIENT_ALREADY_HIDDEN " +
                "with STATUS_CANCEL",
            "token.tag: onCancelled at PHASE_CLIENT_ALREADY_HIDDEN",
        )
    }

    @Test
    fun testOnFinishedTwiceWithActiveTokenWithSameId() {
        val token = createToken("token.tag", id = 1)
        client.onShown(token)
        val tokenWithSameId = createToken("other.token.tag", id = 1)
        clearLogged()

        // Token is active, as neither of the tokens with the same id was started
        client.onFailed(tokenWithSameId, ImeTracker.PHASE_SHELL_ANIMATION_RUNNING)
        assertLogged(
            "other.token.tag: onFinished on previously finished token " +
                "at PHASE_SHELL_ANIMATION_RUNNING " +
                "with STATUS_FAIL",
            "other.token.tag: onFailed at PHASE_SHELL_ANIMATION_RUNNING",
        )
    }

    @Test
    fun testOnTimeout() {
        val token = createAndStartToken("token.tag")
        clearLogged()

        client.onProgress(token, ImeTracker.PHASE_CLIENT_UPDATE_REQUESTED_VISIBLE_TYPES)
        advanceTime(REQUEST_TIMEOUT)
        assertLogged("token.tag: onTimeout at PHASE_CLIENT_UPDATE_REQUESTED_VISIBLE_TYPES")
    }

    @Test
    fun testEventsWithFullHistory() {
        setSystemPropertyBoolean(SYSTEM_PROPERTY_KEY_LOG_ON_PROGRESS, true)

        // Fill ImeTrackerService history with active entries
        repeat(ImeTrackerService.History.ACTIVE_CAPACITY) {
            createAndStartToken("filler.token.tag")
        }
        clearLogged()

        val token = createToken("token.tag")
        client.onStart(
            token,
            100,
            ImeTracker.TYPE_SHOW,
            ImeTracker.ORIGIN_CLIENT,
            SoftInputShowHideReason.SHOW_SOFT_INPUT,
            false,
            200,
            300,
        )
        client.onProgress(token, ImeTracker.PHASE_SERVER_WAIT_IME)
        client.onCancelled(token, ImeTracker.PHASE_SERVER_SHOULD_HIDE)
        assertLogged(
            "token.tag: onStart while active entries are full, not tracking request",
            "token.tag: onRequestShow at ORIGIN_CLIENT " +
                "reason SHOW_SOFT_INPUT " +
                "fromUser false " +
                "userId 200 " +
                "displayId 300",
            "token.tag: onProgress while active entries are full, not tracking request",
            "token.tag: onProgress at PHASE_SERVER_WAIT_IME",
            "token.tag: onFinished " +
                "at PHASE_SERVER_SHOULD_HIDE " +
                "with STATUS_CANCEL " +
                "while active entries are full, not tracking request",
            "token.tag: onCancelled at PHASE_SERVER_SHOULD_HIDE",
        )
    }

    @Test
    fun testAllNonOnStartEventsWithNullToken() {
        client.onProgress(null, ImeTracker.PHASE_SERVER_HAS_IME)
        client.onFailed(null, ImeTracker.PHASE_IME_HIDE_SOFT_INPUT)
        client.onCancelled(null, ImeTracker.PHASE_SERVER_SHOULD_HIDE)
        client.onShown(null)
        client.onHidden(null)
        client.onDispatched(null)
        client.onUserFinished(null, true)
        assertLogged(/* nothing */ )
    }

    private fun setSystemProperty(key: String, value: String) {
        systemPropertiesToRestore.getOrPut(key) { SystemProperties.get(key) }
        runSetpropCommand(key, value)

        // Call ImeShowTracker#updateSystemProperties directly, as
        // ActivityManager#notifySystemPropertiesChanged does not propagate immediately.
        client.updateSystemProperties()
    }

    private fun setSystemPropertyBoolean(key: String, value: Boolean) {
        setSystemProperty(key, value.toString())
    }

    private fun advanceTime(duration: Duration) {
        clock.fastForward(duration.inWholeMilliseconds)
        serviceHandler.timeAdvance()
    }

    private fun createToken(tag: String, id: Long? = null): ImeTracker.Token {
        val id = id ?: autoIncrementingTokenId++
        return ImeTracker.Token(id, tag)
    }

    private fun createAndStartToken(tag: String, id: Long? = null): ImeTracker.Token {
        val token = createToken(tag, id)
        client.onStart(
            token,
            100,
            ImeTracker.TYPE_SHOW,
            ImeTracker.ORIGIN_CLIENT,
            SoftInputShowHideReason.SHOW_SOFT_INPUT,
            false,
            200,
            300,
        )
        return token
    }

    private fun clearLogged() {
        logs.clear()
    }

    private fun assertLogged(vararg expectedLogs: String) {
        assertArrayEquals(expectedLogs, logs.toTypedArray())
    }

    private fun assertLoggedMatches(vararg matchers: Matcher<String>) {
        assertThat(logs.toTypedArray(), arrayContaining(*matchers))
    }
}
