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
package com.android.server.appfunctions

import android.app.AppInteractionManagerInternal
import android.app.AppInteractionAttribution
import android.app.IUriGrantsManager
import android.app.appfunctions.AppFunctionException
import android.app.appfunctions.AppFunctionMetadata
import android.app.appfunctions.ExecuteAppFunctionAidlRequest
import android.app.appfunctions.ExecuteAppFunctionRequest
import android.app.appfunctions.ExecuteAppFunctionResponse
import android.app.appfunctions.IExecuteAppFunctionCallback
import android.app.appsearch.GenericDocument
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageManagerInternal
import android.os.IBinder
import android.os.UserHandle
import android.app.appfunctions.flags.Flags.FLAG_ENABLE_APP_INTERACTION_API
import android.app.appfunctions.flags.Flags.FLAG_FIX_GET_PACKAGE_UID_IN_LOGGING
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.dx.mockito.inline.extended.ExtendedMockito
import com.android.modules.utils.testing.ExtendedMockitoRule
import com.android.server.LocalServices
import com.android.server.appfunctions.allowlist.AppFunctionAllowlistReader
import com.android.server.appfunctions.dynamic.MultiUserDynamicAppFunctionRegistry
import com.android.server.appfunctions.reader.AppFunctionMetadataReader
import com.android.server.appinteraction.AppInteractionService
import com.android.server.uri.UriGrantsManagerInternal
import com.android.server.wm.ActivityTaskManagerInternal
import com.google.common.util.concurrent.MoreExecutors
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/** Tests that AppFunctionsStatsLog logs AppFunctionsRequestReported with the expected values. */
@RunWith(AndroidJUnit4::class)
class AppFunctionsLoggingTest {

    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    @get:Rule
    val mExtendedMockitoRule: ExtendedMockitoRule =
        ExtendedMockitoRule.Builder(this)
            .mockStatic(AppFunctionsStatsLog::class.java)
            .mockStatic(LocalServices::class.java)
            .build()
    private val mContext: Context
        get() = ApplicationProvider.getApplicationContext()

    private val mMockPackageManager = mock<PackageManager>()

    private val mMetadataReader = mock<AppFunctionMetadataReader>()

    private val mAppFunctionsLoggerWrapper =
        AppFunctionsLoggerWrapper(
            mMockPackageManager,
            MoreExecutors.directExecutor(),
            { TEST_CURRENT_TIME_MILLIS },
        )

    private val mServiceImpl =
        AppFunctionManagerServiceImpl(
            mContext,
            mock<PackageManagerInternal>(),
            mock<IUriGrantsManager>(),
            mock<UriGrantsManagerInternal>().apply {
                whenever(this.newUriPermissionOwner(any())).thenReturn(mock<IBinder>())
            },
            mAppFunctionsLoggerWrapper,
            mock<MultiUserDynamicAppFunctionRegistry>(),
            mock<AppInteractionService>(),
            mMetadataReader,
            mock<ActivityTaskManagerInternal>(),
            mock<AppFunctionAllowlistReader>(),
            mock<AppInteractionManagerInternal>(),
        )

    @Before
    fun setup() {
        whenever(mMockPackageManager.getPackageUid(eq(TEST_TARGET_PACKAGE), any<Int>()))
            .thenReturn(TEST_TARGET_UID)
        whenever(
            mMockPackageManager.getPackageUidAsUser(
                eq(TEST_TARGET_PACKAGE),
                any<Int>(),
                eq(UserHandle.CURRENT.identifier)
            )
        )
            .thenReturn(TEST_TARGET_UID)
    }

    @RequiresFlagsDisabled(FLAG_ENABLE_APP_INTERACTION_API)
    @Test
    fun testOnSuccess_logsSuccessResponse_withoutAttribution() {
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID).build(),
                UserHandle.CURRENT,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        safeCallback.setExecutionStartTimeAfterBindMillis(TEST_EXECUTION_TIME_AFTER_BIND_MILLIS)
        val response =
            ExecuteAppFunctionResponse(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
                    .setPropertyLong("longProperty", 42L)
                    .setPropertyString("stringProperty", "text")
                    .build()
            )

        safeCallback.onResult(response)

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionsLoggerWrapper.SUCCESS_RESPONSE_CODE),
                /* requestSizeBytes= */ eq<Int>(aidlRequest.clientRequest.requestDataSize),
                /* responseSizeBytes= */ eq<Int>(response.responseDataSize),
                /* requestDurationMs= */ eq<Long>(TEST_EXPECTED_E2E_DURATION_MILLIS),
                /* requestOverheadMs= */ eq<Long>(TEST_EXPECTED_OVERHEAD_DURATION_MILLIS),
                /* interactionType= */ eq<Int>(
                    AppFunctionsLoggerWrapper.INTERACTION_TYPE_UNSPECIFIED
                ),
                /* functionType= */ eq<Int>(AppFunctionsLoggerWrapper.FUNCTION_TYPE_STATIC),
            )
        }
    }

    @RequiresFlagsDisabled(FLAG_ENABLE_APP_INTERACTION_API)
    @Test
    fun testOnError_logsFailureResponse_withoutAttribution() {
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID).build(),
                UserHandle.CURRENT,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        safeCallback.setExecutionStartTimeAfterBindMillis(TEST_EXECUTION_TIME_AFTER_BIND_MILLIS)
        safeCallback.onError(
            AppFunctionException(AppFunctionException.ERROR_DENIED, "Error: permission denied")
        )

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionException.ERROR_DENIED),
                /* requestSizeBytes= */ eq<Int>(aidlRequest.clientRequest.requestDataSize),
                /* responseSizeBytes= */ eq<Int>(0),
                /* requestDurationMs= */ eq<Long>(TEST_EXPECTED_E2E_DURATION_MILLIS),
                /* requestOverheadMs= */ eq<Long>(TEST_EXPECTED_OVERHEAD_DURATION_MILLIS),
                /* interactionType= */ eq<Int>(
                    AppFunctionsLoggerWrapper.INTERACTION_TYPE_UNSPECIFIED
                ),
                /* functionType= */ eq<Int>(AppFunctionsLoggerWrapper.FUNCTION_TYPE_STATIC),
            )
        }
    }

    @RequiresFlagsEnabled(FLAG_ENABLE_APP_INTERACTION_API)
    @Test
    fun testOnSuccess_logsSuccessResponse_withUsrQueryAttribution() {
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID)
                    .setAttribution(
                        AppInteractionAttribution.Builder(
                                AppInteractionAttribution.INTERACTION_TYPE_USER_QUERY
                            )
                            .build()
                    )
                    .build(),
                UserHandle.CURRENT,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        safeCallback.setExecutionStartTimeAfterBindMillis(TEST_EXECUTION_TIME_AFTER_BIND_MILLIS)
        val response =
            ExecuteAppFunctionResponse(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
                    .setPropertyLong("longProperty", 42L)
                    .setPropertyString("stringProperty", "text")
                    .build()
            )

        safeCallback.onResult(response)

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionsLoggerWrapper.SUCCESS_RESPONSE_CODE),
                /* requestSizeBytes= */ eq<Int>(aidlRequest.clientRequest.requestDataSize),
                /* responseSizeBytes= */ eq<Int>(response.responseDataSize),
                /* requestDurationMs= */ eq<Long>(TEST_EXPECTED_E2E_DURATION_MILLIS),
                /* requestOverheadMs= */ eq<Long>(TEST_EXPECTED_OVERHEAD_DURATION_MILLIS),
                /* interactionType= */ eq<Int>(
                    AppFunctionsLoggerWrapper.INTERACTION_TYPE_USER_QUERY
                ),
                /* functionType= */ eq<Int>(AppFunctionsLoggerWrapper.FUNCTION_TYPE_STATIC),
            )
        }
    }

    @RequiresFlagsEnabled(FLAG_ENABLE_APP_INTERACTION_API)
    @Test
    fun testOnSuccess_logsSuccessResponse_withUserScheduledAttribution() {
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID)
                    .setAttribution(
                        AppInteractionAttribution.Builder(
                                AppInteractionAttribution.INTERACTION_TYPE_USER_SCHEDULED
                            )
                            .build()
                    )
                    .build(),
                UserHandle.CURRENT,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        safeCallback.setExecutionStartTimeAfterBindMillis(TEST_EXECUTION_TIME_AFTER_BIND_MILLIS)
        val response =
            ExecuteAppFunctionResponse(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
                    .setPropertyLong("longProperty", 42L)
                    .setPropertyString("stringProperty", "text")
                    .build()
            )

        safeCallback.onResult(response)

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionsLoggerWrapper.SUCCESS_RESPONSE_CODE),
                /* requestSizeBytes= */ eq<Int>(aidlRequest.clientRequest.requestDataSize),
                /* responseSizeBytes= */ eq<Int>(response.responseDataSize),
                /* requestDurationMs= */ eq<Long>(TEST_EXPECTED_E2E_DURATION_MILLIS),
                /* requestOverheadMs= */ eq<Long>(TEST_EXPECTED_OVERHEAD_DURATION_MILLIS),
                /* interactionType= */ eq<Int>(
                    AppFunctionsLoggerWrapper.INTERACTION_TYPE_USER_SCHEDULED
                ),
                /* functionType= */ eq<Int>(AppFunctionsLoggerWrapper.FUNCTION_TYPE_STATIC),
            )
        }
    }

    @RequiresFlagsEnabled(FLAG_ENABLE_APP_INTERACTION_API)
    @Test
    fun testOnSuccess_logsSuccessResponse_withCustomAttribution() {
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID)
                    .setAttribution(
                        AppInteractionAttribution.Builder(
                                AppInteractionAttribution.INTERACTION_TYPE_OTHER
                            )
                            .setCustomInteractionType("TEST_INTERACTION_TYPE")
                            .build()
                    )
                    .build(),
                UserHandle.CURRENT,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        safeCallback.setExecutionStartTimeAfterBindMillis(TEST_EXECUTION_TIME_AFTER_BIND_MILLIS)
        val response =
            ExecuteAppFunctionResponse(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
                    .setPropertyLong("longProperty", 42L)
                    .setPropertyString("stringProperty", "text")
                    .build()
            )

        safeCallback.onResult(response)

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionsLoggerWrapper.SUCCESS_RESPONSE_CODE),
                /* requestSizeBytes= */ eq<Int>(aidlRequest.clientRequest.requestDataSize),
                /* responseSizeBytes= */ eq<Int>(response.responseDataSize),
                /* requestDurationMs= */ eq<Long>(TEST_EXPECTED_E2E_DURATION_MILLIS),
                /* requestOverheadMs= */ eq<Long>(TEST_EXPECTED_OVERHEAD_DURATION_MILLIS),
                /* interactionType= */ eq<Int>(AppFunctionsLoggerWrapper.INTERACTION_TYPE_OTHER),
                /* functionType= */ eq<Int>(AppFunctionsLoggerWrapper.FUNCTION_TYPE_STATIC),
            )
        }
    }

    @Test
    fun testOnSuccess_logsSuccessResponse_withStaticFunctionType() {
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID).build(),
                UserHandle.CURRENT,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        whenever(
                mMetadataReader.getAppFunctionType(
                    eq(TEST_TARGET_PACKAGE),
                    eq(TEST_FUNCTION_ID),
                    any(),
                )
            )
            .thenReturn(AppFunctionMetadata.APP_FUNCTION_TYPE_STATIC)
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        val response =
            ExecuteAppFunctionResponse(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "").build()
            )

        safeCallback.onResult(response)

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionsLoggerWrapper.SUCCESS_RESPONSE_CODE),
                /* requestSizeBytes= */ any(),
                /* responseSizeBytes= */ any(),
                /* requestDurationMs= */ any(),
                /* requestOverheadMs= */ any(),
                /* interactionType= */ any(),
                /* functionType= */ eq<Int>(AppFunctionsLoggerWrapper.FUNCTION_TYPE_STATIC),
            )
        }
    }

    @Test
    fun testOnSuccess_logsSuccessResponse_withDynamicActivityFunctionType() {
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID).build(),
                UserHandle.CURRENT,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        whenever(
                mMetadataReader.getAppFunctionType(
                    eq(TEST_TARGET_PACKAGE),
                    eq(TEST_FUNCTION_ID),
                    any(),
                )
            )
            .thenReturn(AppFunctionMetadata.APP_FUNCTION_TYPE_DYNAMIC_ACTIVITY)
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        val response =
            ExecuteAppFunctionResponse(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "").build()
            )

        safeCallback.onResult(response)

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionsLoggerWrapper.SUCCESS_RESPONSE_CODE),
                /* requestSizeBytes= */ any(),
                /* responseSizeBytes= */ any(),
                /* requestDurationMs= */ any(),
                /* requestOverheadMs= */ any(),
                /* interactionType= */ any(),
                /* functionType= */ eq<Int>(
                    AppFunctionsLoggerWrapper.FUNCTION_TYPE_DYNAMIC_ACTIVITY
                ),
            )
        }
    }

    @Test
    fun testOnError_logsFailureResponse_withDynamicGlobalAppFunctionType() {
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID).build(),
                UserHandle.CURRENT,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        whenever(
                mMetadataReader.getAppFunctionType(
                    eq(TEST_TARGET_PACKAGE),
                    eq(TEST_FUNCTION_ID),
                    any(),
                )
            )
            .thenReturn(AppFunctionMetadata.APP_FUNCTION_TYPE_DYNAMIC_GLOBAL)
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        safeCallback.onError(
            AppFunctionException(AppFunctionException.ERROR_DENIED, "Error: permission denied")
        )

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionException.ERROR_DENIED),
                /* requestSizeBytes= */ any(),
                /* responseSizeBytes= */ any(),
                /* requestDurationMs= */ any(),
                /* requestOverheadMs= */ any(),
                /* interactionType= */ any(),
                /* functionType= */ eq<Int>(AppFunctionsLoggerWrapper.FUNCTION_TYPE_DYNAMIC_GLOBAL),
            )
        }
    }

    @RequiresFlagsEnabled(FLAG_FIX_GET_PACKAGE_UID_IN_LOGGING)
    @Test
    fun testLogging_usesCorrectUserIdForTargetPackageUid() {
        val targetUserId = 10
        val userHandle = UserHandle.of(targetUserId)
        whenever(
            mMockPackageManager.getPackageUidAsUser(
                eq(TEST_TARGET_PACKAGE),
                any<Int>(),
                eq(targetUserId)
            )
        )
            .thenReturn(TEST_TARGET_UID)
        val aidlRequest =
            ExecuteAppFunctionAidlRequest(
                ExecuteAppFunctionRequest.Builder(TEST_TARGET_PACKAGE, TEST_FUNCTION_ID).build(),
                userHandle,
                TEST_CALLING_PKG,
                TEST_INITIAL_REQUEST_TIME_MILLIS,
                System.currentTimeMillis(),
            )
        val safeCallback =
            mServiceImpl.initializeSafeExecuteAppFunctionCallback(
                aidlRequest,
                mock<IExecuteAppFunctionCallback>(),
                TEST_CALLING_UID,
            )
        safeCallback.setExecutionStartTimeAfterBindMillis(TEST_EXECUTION_TIME_AFTER_BIND_MILLIS)
        val response =
            ExecuteAppFunctionResponse(
                GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
                    .setPropertyLong("longProperty", 42L)
                    .build()
            )

        safeCallback.onResult(response)

        ExtendedMockito.verify {
            AppFunctionsStatsLog.write(
                /* atomId= */ eq<Int>(AppFunctionsStatsLog.APP_FUNCTIONS_REQUEST_REPORTED),
                /* callerPackageUid= */ eq<Int>(TEST_CALLING_UID),
                /* targetPackageUid= */ eq<Int>(TEST_TARGET_UID),
                /* errorCode= */ eq<Int>(AppFunctionsLoggerWrapper.SUCCESS_RESPONSE_CODE),
                /* requestSizeBytes= */ eq<Int>(aidlRequest.clientRequest.requestDataSize),
                /* responseSizeBytes= */ eq<Int>(response.responseDataSize),
                /* requestDurationMs= */ eq<Long>(TEST_EXPECTED_E2E_DURATION_MILLIS),
                /* requestOverheadMs= */ eq<Long>(TEST_EXPECTED_OVERHEAD_DURATION_MILLIS),
                /* interactionType= */ eq<Int>(
                    AppFunctionsLoggerWrapper.INTERACTION_TYPE_UNSPECIFIED
                ),
                /* functionType= */ eq<Int>(AppFunctionsLoggerWrapper.FUNCTION_TYPE_STATIC),
            )
        }
    }

    private companion object {
        const val TEST_CALLING_PKG = "com.android.trusted.caller"
        const val TEST_CALLING_UID = 12345
        const val TEST_TARGET_PACKAGE = "com.android.trusted.target"
        const val TEST_TARGET_UID = 54321
        const val TEST_FUNCTION_ID = "com.android.valid.target.doSomething"

        const val TEST_INITIAL_REQUEST_TIME_MILLIS = 10L
        const val TEST_EXECUTION_TIME_AFTER_BIND_MILLIS = 20L
        const val TEST_CURRENT_TIME_MILLIS = 50L
        const val TEST_EXPECTED_E2E_DURATION_MILLIS =
            TEST_CURRENT_TIME_MILLIS - TEST_INITIAL_REQUEST_TIME_MILLIS
        const val TEST_EXPECTED_OVERHEAD_DURATION_MILLIS =
            TEST_EXECUTION_TIME_AFTER_BIND_MILLIS - TEST_INITIAL_REQUEST_TIME_MILLIS
    }
}
