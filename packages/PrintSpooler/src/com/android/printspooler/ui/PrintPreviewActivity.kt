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
import android.print.IPrintDocumentAdapter
import android.print.PrintJobInfo
import android.print.PrintManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.printspooler.R
import com.android.printspooler.flags.Flags
import com.android.printspooler.model.MutexFileProvider
import com.android.printspooler.model.PrintSpoolerProvider
import com.android.printspooler.model.PrintSpoolerService
import com.android.printspooler.model.RemotePrintDocument
import java.io.IOException

@RequiresFlag(Flags.FLAG_NEW_PRINT_PREVIEW)
class PrintPreviewActivity : ComponentActivity() {

    private lateinit var spoolerProvider: PrintSpoolerProvider
    private lateinit var printJob: PrintJobInfo

    private val viewModel: PrintPreviewViewModel by viewModels {
        val documentAdapter =
            IPrintDocumentAdapter.Stub.asInterface(
                intent.extras?.getBinder(PrintManager.EXTRA_PRINT_DOCUMENT_ADAPTER)
            )
                ?: throw IllegalArgumentException(
                    PrintManager.EXTRA_PRINT_DOCUMENT_ADAPTER + " cannot be null"
                )
        val fileProvider =
            try {
                MutexFileProvider(
                    PrintSpoolerService.generateFileForPrintJob(application, printJob.id)
                )
            } catch (ioe: IOException) {
                throw IllegalStateException("Cannot create print job file", ioe)
            }
        val deathObserver = RemotePrintDocument.RemoteAdapterDeathObserver {
            spoolerProvider.spooler?.setPrintJobState(
                printJob.id,
                PrintJobInfo.STATE_CANCELED,
                null,
            )
            finish()
        }

        PrintPreviewViewModel.provideFactory(
            application,
            documentAdapter,
            fileProvider,
            deathObserver,
        )
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Initialize lateinit properties before accessing viewModel to ensure that they are
        // available during viewModel initialization.
        printJob =
            intent.extras?.getParcelable(PrintManager.EXTRA_PRINT_JOB, PrintJobInfo::class.java)
                ?: throw IllegalArgumentException(PrintManager.EXTRA_PRINT_JOB + " cannot be null")
        spoolerProvider = providerFactory(this) {}

        viewModel.setDocumentTitle(printJob.label)

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val windowSizeClass = calculateWindowSizeClass(this)
            val isWide = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact

            LifecycleStartEffect(Unit) {
                viewModel.ensureDocumentStarted()
                onStopOrDispose {}
            }

            MaterialTheme {
                PrintPreviewScreen(
                    uiState = uiState,
                    isWide = isWide,
                    onCancel = {
                        spoolerProvider.spooler?.setPrintJobState(
                            printJob.id,
                            PrintJobInfo.STATE_CANCELED,
                            null,
                        )
                        finish()
                    },
                )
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
fun PrintPreviewScreen(uiState: PrintUiState, isWide: Boolean, onCancel: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(
            modifier = Modifier.widthIn(max = 960.dp).padding(top = 48.dp).fillMaxSize(),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(start = 16.dp)) {
                TitleBar(title = uiState.title)

                if (isWide) {
                    Row(modifier = Modifier.fillMaxSize().testTag("DualColumnLayout")) {
                        Box(modifier = Modifier.weight(2f).testTag("PagesBox")) {
                            Pages(pageCount = uiState.pageCount, isVertical = true)
                        }
                        Column(
                            modifier =
                                Modifier.weight(3f).padding(start = 16.dp).testTag("OptionsColumn")
                        ) {
                            DestinationSelect()
                            Options(modifier = Modifier.weight(1f))
                            Actions(onCancel = onCancel)
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize().testTag("SingleColumnLayout")) {
                        Pages(pageCount = uiState.pageCount, isVertical = false)
                        Spacer(modifier = Modifier.height(24.dp))
                        DestinationSelect()
                        Options(modifier = Modifier.weight(1f))
                        Actions(onCancel = onCancel)
                    }
                }
            }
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
fun Pages(pageCount: Int, isVertical: Boolean = false) {
    val displayPageCount = if (pageCount > 0) pageCount else 5 // 5 as placeholder for development.
    val pageRatio = 8.5f / 11f // US Letter aspect ratio

    if (isVertical) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(displayPageCount) { i ->
                // In column, width is constrained; calculate height from aspect ratio
                PageItem(i, modifier = Modifier.fillMaxWidth().aspectRatio(pageRatio))
            }
        }
    } else {
        LazyRow(
            modifier =
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .height(240.dp)
                    .padding(vertical = 16.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(displayPageCount) { i ->
                // In row, height is constrained; calculate width from aspect ratio
                PageItem(i, modifier = Modifier.fillMaxHeight().aspectRatio(pageRatio))
            }
        }
    }
}

@Composable
private fun PageItem(i: Int, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "Page ${i + 1}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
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
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OptionGroup("General")
        OptionGroup("Layout")
        OptionGroup("Output")
        OptionGroup("Finishing")
        OptionGroup("Quality")
        OptionGroup("Security")
    }
}

@Composable
fun OptionGroup(title: String) {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            (1..3).forEach { i ->
                Text(
                    text = "$title Option $i",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
fun Actions(onCancel: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp, end = 16.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        OutlinedButton(onClick = onCancel, modifier = Modifier.padding(end = 8.dp)) {
            Text(stringResource(R.string.cancel))
        }
        Button(onClick = {}, enabled = false) { Text(stringResource(R.string.print_button)) }
    }
}
