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

package com.android.dataleakprevention

import android.content.Intent
import android.os.Bundle
import android.service.dataleakprevention.DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_ADMIN_MESSAGE as EXTRA_ADMIN_MESSAGE
import android.service.dataleakprevention.DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_MAIN_CONTENT as EXTRA_MAIN_CONTENT
import android.service.dataleakprevention.DataLeakPreventionConstants.EXTRA_BLOCK_DIALOG_TITLE as EXTRA_TITLE
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CorporateFare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.DialogProperties
import dagger.hilt.android.AndroidEntryPoint

/**
 * An activity that displays a dialog informing the user when an operation or data transfer has been
 * blocked by Data Leak Prevention (DLP) policy.
 */
@AndroidEntryPoint(ComponentActivity::class)
class BlockDialogActivity : Hilt_BlockDialogActivity() {

    private var titleState by mutableStateOf("")
    private var mainContentState by mutableStateOf("")
    private var adminMessageState by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.i(TAG, "BlockDialogActivity started")

        updateState()
        setContent {
            DataLeakPreventionTheme {
                BlockDialogContent(
                    title = titleState,
                    mainContent = mainContentState,
                    adminMessage = adminMessageState,
                ) {
                    Log.i(TAG, "Dismiss clicked or dialog dismissed, finishing Activity")
                    finish()
                }
            }
        }
    }

    public override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Log.i(TAG, "onNewIntent called with new extras")
        setIntent(intent)
        updateState()
    }

    private fun updateState() {
        if (intent == null) return
        titleState = intent.getStringExtra(EXTRA_TITLE) ?: ""
        mainContentState = intent.getStringExtra(EXTRA_MAIN_CONTENT) ?: ""
        adminMessageState = intent.getStringExtra(EXTRA_ADMIN_MESSAGE)
    }

    companion object {
        private const val TAG = "BlockDialog"
    }
}

@Composable
fun BlockDialogContent(
    title: String,
    mainContent: String,
    adminMessage: String?,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Rounded.CorporateFare,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(dimensionResource(id = R.dimen.dialog_icon_size)),
                )

                Spacer(
                    modifier =
                        Modifier.height(
                            dimensionResource(id = R.dimen.dialog_vertical_spacing_large)
                        )
                )

                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                )

                Spacer(
                    modifier =
                        Modifier.height(
                            dimensionResource(id = R.dimen.dialog_vertical_spacing_large)
                        )
                )

                Text(
                    text = mainContent,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (adminMessage.isNullOrEmpty()) {
                    return@Column
                }

                Spacer(
                    modifier =
                        Modifier.height(
                            dimensionResource(id = R.dimen.dialog_vertical_spacing_large)
                        )
                )

                Text(
                    text = stringResource(id = R.string.admin_message_header),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(
                    modifier =
                        Modifier.height(
                            dimensionResource(id = R.dimen.dialog_vertical_spacing_small)
                        )
                )

                Column(
                    modifier =
                        Modifier.fillMaxWidth()
                            .background(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape =
                                    RoundedCornerShape(
                                        dimensionResource(id = R.dimen.admin_box_corner_radius)
                                    ),
                            )
                            .padding(dimensionResource(id = R.dimen.admin_box_padding))
                ) {
                    Text(
                        text = adminMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors =
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
            ) {
                Text(text = stringResource(id = R.string.got_it))
            }
        },
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true),
    )
}
