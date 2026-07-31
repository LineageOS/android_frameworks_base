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

package com.android.server.security.trusttoken

import android.annotation.RequiresNoPermission
import android.os.Bundle
import android.security.trusttoken.TrustTokenManager
import android.security.trusttoken.TrustTokenVerificationResult
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat.getSystemService
import kotlin.random.Random

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize().systemBarsPadding(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    TrustTokenStatsScreen()
                }
            }
        }
    }
}

@Composable
fun TrustTokenStatsScreen() {
    val context = LocalContext.current
    var status by remember { mutableStateOf("") }
    var challengeText by remember { mutableStateOf("") }
    var numTokensText by remember { mutableStateOf("1") }

    Column(modifier = Modifier.padding(16.dp)) {
        Button(
            onClick = {
                try {
                    val numTokens = numTokensText.toIntOrNull() ?: 1
                    challengeText = Random.nextBytes(8).toHexString()
                    val challenge = challengeText.toByteArray(kotlin.text.Charsets.UTF_8)
                    status = ""
                    val manager = context.getSystemService(TrustTokenManager::class.java)

                    var acquiredCount = 0
                    status +=
                        if (numTokens == 1) "Acquiring..." else "Acquiring $numTokens tokens..."

                    val tokensToVerify =
                        (0 until numTokens).mapNotNull {
                            try {
                                val t = manager.acquireVerifiedDeviceToken(challenge)
                                acquiredCount++
                                t
                            } catch (e: Exception) {
                                if (numTokens == 1) throw e
                                null
                            }
                        }

                    status +=
                        if (numTokens == 1) "\nToken acquired"
                        else "\nAcquired $acquiredCount tokens"

                    status += "\nRequesting trust configuration..."
                    val intent =
                        android.content.Intent("android.security.trusttoken.TrustTokenService")
                    val pm = context.packageManager
                    val resolved =
                        pm.resolveService(
                            intent,
                            android.content.pm.PackageManager.MATCH_SYSTEM_ONLY,
                        )
                    if (resolved?.serviceInfo != null) {
                        intent.component =
                            android.content.ComponentName(
                                resolved.serviceInfo.packageName,
                                resolved.serviceInfo.name,
                            )

                        var connection: android.content.ServiceConnection? = null
                        connection =
                            object : android.content.ServiceConnection {
                                override fun onServiceConnected(
                                    name: android.content.ComponentName?,
                                    binder: android.os.IBinder?,
                                ) {
                                    try {
                                        val service =
                                            android.security.trusttoken.ITrustTokenService.Stub
                                                .asInterface(binder)
                                        service.onRequestTrustTokens(
                                            android.security.trusttoken.TrustTokenRequest.Builder()
                                                .build(),
                                            object :
                                                android.security.trusttoken.ITrustTokenCallback.Stub() {
                                                @RequiresNoPermission
                                                override fun onSuccess(
                                                    response:
                                                        android.security.trusttoken.TrustTokenResponse
                                                ) {
                                                    try {
                                                        val anchor =
                                                            com.google.android.security.trusttoken
                                                                .TrustAnchor(
                                                                    response.rootAuthorityKeys
                                                                )
                                                        if (numTokens == 1) {
                                                            val tokenWithChallenge =
                                                                tokensToVerify[0]
                                                            val token =
                                                                com.google.android.security
                                                                    .trusttoken
                                                                    .TrustToken(
                                                                        anchor,
                                                                        tokenWithChallenge.token
                                                                            .encoded(),
                                                                    )
                                                            status += "\n\nToken Information:"
                                                            val hexPubKey =
                                                                token.publicKey.joinToString("") {
                                                                    "%02x".format(it)
                                                                }
                                                            status += "\nPublic Key: $hexPubKey"
                                                            status +=
                                                                "\nIssued At: ${token.issuedAt}"
                                                            status +=
                                                                "\nExpiration: ${token.expirationTime}"
                                                            status += "\nPolicy: ${token.policy}"
                                                            status += "\n\nVerifying..."
                                                            val result =
                                                                manager
                                                                    .verifyTrustToken(
                                                                        tokenWithChallenge.token,
                                                                        tokenWithChallenge
                                                                            .challengeResponse,
                                                                        challenge,
                                                                    )
                                                            status +=
                                                                "\n" +
                                                                    when (result.resultCode) {
                                                                        TrustTokenVerificationResult
                                                                            .SUCCESS -> "SUCCESS"
                                                                        TrustTokenVerificationResult
                                                                            .FAILURE_SIGNATURE_INVALID ->
                                                                            "FAILURE_SIGNATURE_INVALID"
                                                                        TrustTokenVerificationResult
                                                                            .FAILURE_CHALLENGE_INCORRECT ->
                                                                            "FAILURE_CHALLENGE_INCORRECT"
                                                                        TrustTokenVerificationResult
                                                                            .FAILURE_UNKNOWN ->
                                                                            "FAILURE_UNKNOWN"
                                                                        else -> "invalid status"
                                                                    }

                                                            token.close()
                                                        } else {
                                                            var verifiedCount = 0
                                                            for (twc in tokensToVerify) {
                                                                val token =
                                                                    com.google.android.security
                                                                        .trusttoken
                                                                        .TrustToken(
                                                                            anchor,
                                                                            twc.token.encoded(),
                                                                        )
                                                                val result =
                                                                    manager
                                                                        .verifyTrustToken(
                                                                            twc.token,
                                                                            twc.challengeResponse,
                                                                            challenge,
                                                                        )
                                                                if (
                                                                    result.resultCode ==
                                                                        TrustTokenVerificationResult
                                                                            .SUCCESS
                                                                ) {
                                                                    verifiedCount++
                                                                }
                                                                token.close()
                                                            }
                                                            status +=
                                                                "\nVerified $verifiedCount out of $acquiredCount tokens."
                                                        }
                                                        anchor.close()
                                                    } catch (e: Exception) {
                                                        status += "\n${e.message}"
                                                    }
                                                    connection?.let { context.unbindService(it) }
                                                }

                                                @RequiresNoPermission
                                                override fun onFailure(errorCode: Int) {
                                                    status += "\nFailure: $errorCode"
                                                    connection?.let { context.unbindService(it) }
                                                }

                                                @RequiresNoPermission
                                                override fun onRemoteCancellationSignal(
                                                    signal: android.os.ICancellationSignal?
                                                ) {}
                                            },
                                        )
                                    } catch (e: Exception) {
                                        status += "\nError making binder call: ${e.message}"
                                        connection?.let { context.unbindService(it) }
                                    }
                                }

                                override fun onServiceDisconnected(
                                    name: android.content.ComponentName?
                                ) {}
                            }
                        context.bindService(
                            intent,
                            connection,
                            android.content.Context.BIND_AUTO_CREATE,
                        )
                    } else {
                        status += "\nTrustTokenService not found"
                    }
                } catch (e: Exception) {
                    status += "\nError: ${e.message}"
                }
            }
        ) {
            Text("Acquire & Verify")
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = numTokensText,
            onValueChange = { numTokensText = it },
            label = { Text("Number of tokens") },
            singleLine = true,
        )

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = challengeText,
            onValueChange = { challengeText = it },
            label = { Text("Challenge") },
            singleLine = true,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(text = status, modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}

        /* Hidden Pull Stats button
        Button(
            onClick = {
                token = "Pulling stats..."
                val configId = System.currentTimeMillis()
                val triggerMatcherId = configId + 10
                val pullerMatcherId = configId + 11
                val metricId = configId + 100
                val config =
                    StatsdConfig.newBuilder()
                        .setId(configId)
                        .addAllowedLogSource("AID_SYSTEM")
                        .addDefaultPullPackages("AID_SYSTEM")
                        .addWhitelistedAtomIds(FrameworkStatsLog.TRUST_TOKEN_STATE)
                        .addAtomMatcher(
                            AtomMatcher.newBuilder()
                                .setId(pullerMatcherId)
                                .setSimpleAtomMatcher(
                                    SimpleAtomMatcher.newBuilder()
                                        .setAtomId(FrameworkStatsLog.TRUST_TOKEN_STATE)
                                )
                        )
                        .addGaugeMetric(
                            GaugeMetric.newBuilder()
                                .setId(metricId)
                                .setWhat(pullerMatcherId)
                                // .setTriggerEvent(triggerMatcherId)
                                .setGaugeFieldsFilter(FieldFilter.newBuilder().setIncludeAll(true))
                                .setBucket(TimeUnit.CTS)
                                .setSamplingType(GaugeMetric.SamplingType.FIRST_N_SAMPLES)
                                .setMaxNumGaugeAtomsPerBucket(1000)
                        )
                        .addPullAtomPackages(
                            PullAtomPackages.newBuilder()
                                .setAtomId(FrameworkStatsLog.TRUST_TOKEN_STATE)
                                .addPackages(context.getPackageName())
                        )
                        .build()
                val statsManager = context.getSystemService(StatsManager::class.java)
                statsManager.addConfig(configId, config.toByteArray())
                val report = ConfigMetricsReportList.parseFrom(statsManager.getReports(configId))
                token += report.toString()
            }
        ) {
            Text("Pull Stats")
        }
        */
