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

package com.android.printspooler.ui

import android.annotation.RequiresFlag
import android.content.Context
import android.os.Bundle
import android.print.PrintJobInfo
import android.print.PrintManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.printspooler.R
import com.android.printspooler.flags.Flags
import com.android.printspooler.model.PrintSpoolerProvider

@RequiresFlag(Flags.FLAG_NEW_PRINT_PREVIEW)
class PrintPreviewActivity : ComponentActivity() {

    private val viewModel: PrintPreviewViewModel by viewModels { PrintPreviewViewModel.Factory }
    private lateinit var spoolerProvider: PrintSpoolerProvider
    private lateinit var printJob: PrintJobInfo

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        printJob =
            intent.extras?.getParcelable(PrintManager.EXTRA_PRINT_JOB, PrintJobInfo::class.java)
                ?: throw IllegalArgumentException(PrintManager.EXTRA_PRINT_JOB + " cannot be null")
        viewModel.setDocumentTitle(printJob.label)

        spoolerProvider = providerFactory(this) {}

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Column(
                        modifier =
                            Modifier.fillMaxSize().safeDrawingPadding().padding(start = 16.dp)
                    ) {
                        TitleBar(title = uiState.title)
                        Pages(pageCount = uiState.pageCount)
                        DestinationSelect()
                        Options(modifier = Modifier.weight(1f))
                        Actions(
                            onCancel = {
                                spoolerProvider.spooler?.setPrintJobState(
                                    printJob.id,
                                    PrintJobInfo.STATE_CANCELED,
                                    null,
                                )
                                finish()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (this::spoolerProvider.isInitialized) {
            spoolerProvider.destroy()
        }
    }

    companion object {
        private val LOG_TAG = "PrintPreviewActivity"

        @VisibleForTesting
        var providerFactory: (Context, Runnable) -> PrintSpoolerProvider = { context, callback ->
            PrintSpoolerProvider(context, callback)
        }
    }
}

@Composable
fun TitleBar(title: String?) {
    Text(
        text = title ?: stringResource(R.string.print_dialog),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}

@Composable
fun Pages(pageCount: Int) {
    val displayPageCount = if (pageCount > 0) pageCount else 5 // 5 as placeholder for development.
    val itemWidth = 186.dp
    val itemHeight = itemWidth * (11f / 8.5f) // ~240.7.dp (8.5:11 aspect ratio)

    HorizontalMultiBrowseCarousel(
        state = rememberCarouselState { displayPageCount },
        modifier = Modifier.fillMaxWidth().wrapContentHeight().padding(top = 16.dp, bottom = 16.dp),
        preferredItemWidth = itemWidth,
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
    ) { i ->
        Surface(
            modifier = Modifier.height(itemHeight).maskClip(MaterialTheme.shapes.extraLarge),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Page ${i + 1}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DestinationSelect() {
    val options =
        listOf(
            "Save as PDF",
            "LaserJet Pro M404n",
            "OfficeJet 8015",
            "EcoTank ET-2720",
            "PIXMA TR8520",
        )
    var expanded by remember { mutableStateOf(false) }
    var selectedOptionText by remember { mutableStateOf(options[0]) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth().padding(end = 16.dp, bottom = 12.dp),
    ) {
        OutlinedTextField(
            modifier =
                Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, true)
                    .fillMaxWidth(),
            readOnly = true,
            value = selectedOptionText,
            onValueChange = {},
            label = { Text("Destination") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { selectionOption ->
                DropdownMenuItem(
                    text = { Text(selectionOption) },
                    onClick = {
                        selectedOptionText = selectionOption
                        expanded = false
                    },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
        }
    }
}

@Composable
fun Options(modifier: Modifier = Modifier) {
    Column(modifier = modifier.verticalScroll(rememberScrollState()).padding(end = 16.dp)) {
        Text("General")
        Text("Layout")
        Text("Output")
        Text("Finishing")
        Text("Quality")
        Text("Security")
    }
}

@Composable
fun Actions(onCancel: () -> Unit) {
    Row(modifier = Modifier.padding(bottom = 16.dp, end = 16.dp)) {
        OutlinedButton(onClick = onCancel, modifier = Modifier.padding(end = 8.dp)) {
            Text(stringResource(R.string.cancel))
        }
        Button(onClick = {}, enabled = false) { Text(stringResource(R.string.print_button)) }
    }
}
