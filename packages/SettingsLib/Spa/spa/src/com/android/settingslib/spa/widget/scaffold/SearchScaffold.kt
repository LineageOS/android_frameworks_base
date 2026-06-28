/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.settingslib.spa.widget.scaffold

import androidx.activity.compose.BackHandler
import androidx.appcompat.R
import androidx.compose.foundation.focusable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.android.settingslib.flags.Flags.enableFocusRings
import com.android.settingslib.spa.framework.compose.contentDescription
import com.android.settingslib.spa.framework.compose.hideKeyboardAction
import com.android.settingslib.spa.framework.compose.horizontalValues
import com.android.settingslib.spa.framework.theme.SettingsOpacity
import com.android.settingslib.spa.framework.theme.SettingsShape
import com.android.settingslib.spa.framework.theme.SettingsTheme
import com.android.settingslib.spa.framework.theme.settingsBackground
import com.android.settingslib.spa.widget.preference.Preference
import com.android.settingslib.spa.widget.preference.PreferenceModel

/**
 * A [Scaffold] which content is can be full screen, and with a search feature built-in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScaffold(
    title: String,
    isFirstLayerPageWhenEmbedded: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (bottomPadding: Dp, searchQuery: () -> String) -> Unit,
) {
    ActivityTitle(title)
    var isSearchMode by rememberSaveable { mutableStateOf(false) }
    val viewModel: SearchScaffoldViewModel = viewModel()
    var hasFocused by remember { mutableStateOf(false) }
    LaunchedEffect(isSearchMode) {
        if (!isSearchMode) hasFocused = false
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            SearchableTopAppBar(
                title = title,
                isFirstLayerPageWhenEmbedded = isFirstLayerPageWhenEmbedded,
                actions = actions,
                scrollBehavior = scrollBehavior,
                isSearchMode = isSearchMode,
                onSearchModeChange = { isSearchMode = it },
                searchState = viewModel.searchState,
                shouldRequestFocus = !hasFocused,
                onFocusRequested = { hasFocused = true },
            )
        },
        containerColor = MaterialTheme.colorScheme.settingsBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { paddingValues ->
        Box(
            Modifier
                .padding(paddingValues.horizontalValues())
                .padding(top = paddingValues.calculateTopPadding())
                .focusable()
                .fillMaxSize()
        ) {
            content(paddingValues.calculateBottomPadding()) {
                if (isSearchMode) viewModel.searchState.text.toString() else ""}
        }
    }
}

internal class SearchScaffoldViewModel : ViewModel() {
    // Put in view model because TextFieldValue has not default Saver for rememberSaveable.
    val searchState = TextFieldState()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchableTopAppBar(
    title: String,
    isFirstLayerPageWhenEmbedded: Boolean,
    actions: @Composable RowScope.() -> Unit,
    scrollBehavior: TopAppBarScrollBehavior,
    isSearchMode: Boolean,
    onSearchModeChange: (Boolean) -> Unit,
    searchState: TextFieldState,
    shouldRequestFocus: Boolean,
    onFocusRequested: () -> Unit,
) {
    if (isSearchMode) {
        SearchTopAppBar(
            state = searchState,
            onClose = { onSearchModeChange(false) },
            actions = actions,
            shouldRequestFocus = shouldRequestFocus,
            onFocusRequested = onFocusRequested,
        )
    } else {
        SettingsTopAppBar(title, scrollBehavior, isFirstLayerPageWhenEmbedded) {
            SearchAction {
                scrollBehavior.collapse()
                onSearchModeChange(true)
            }
            actions()
        }
    }
}

@Composable
private fun SearchTopAppBar(
    state: TextFieldState, // Changed from query: TextFieldValue
    onClose: () -> Unit,
    shouldRequestFocus: Boolean,
    onFocusRequested: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    CustomizedTopAppBarWithTitleScalable(
        title = {
            SearchBox(
                state = state,
                shouldRequestFocus = shouldRequestFocus,
                onFocusRequested = onFocusRequested,
            )
        },
        navigationIcon = { CollapseAction(onClose) },
        actions = {
            if (state.text.isNotEmpty()) {
                ClearAction { state.clearText() }
            }
            actions()
        },
    )
    BackHandler { onClose() }
}

@Composable
private fun SearchBox(
    state: TextFieldState,
    shouldRequestFocus: Boolean,
    onFocusRequested: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val textStyle = MaterialTheme.typography.bodyLarge
    val hideKeyboardAction = hideKeyboardAction()
    val interactionSource = remember { MutableInteractionSource() }

    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val isResumed = lifecycleState == Lifecycle.State.RESUMED
    val activeIndication = if (enableFocusRings()) {
        ripple(
            focusRingShape = SettingsShape.CornerMedium,
            enableFocusIndication = true,
            enablePressIndication = false,
        )
    } else {
        null
    }
    TextField(
        state = state,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .contentDescription(stringResource(R.string.abc_search_hint))
            .then(
                if (activeIndication != null) {
                    Modifier.indication(interactionSource, activeIndication)
                } else {
                    Modifier
                }
            ),
        interactionSource = interactionSource,
        textStyle = textStyle,
        placeholder = {
            Text(
                text = stringResource(R.string.abc_search_hint),
                modifier = Modifier
                    .alpha(SettingsOpacity.Hint)
                    .clearAndSetSemantics {},
                style = textStyle,
            )
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { hideKeyboardAction() },
        lineLimits = TextFieldLineLimits.SingleLine,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )

    LaunchedEffect(focusRequester, isResumed, shouldRequestFocus) {
        if (isResumed && shouldRequestFocus) {
            focusRequester.requestFocus()
            onFocusRequested()
        }
    }
}

@Preview
@Composable
private fun SearchTopAppBarPreview() {
    SettingsTheme {
        SearchTopAppBar(
            state = TextFieldState(),
            onClose = {},
            shouldRequestFocus = false,
            onFocusRequested = {},
        )
    }
}

@Preview
@Composable
private fun SearchScaffoldPreview() {
    SettingsTheme {
        SearchScaffold(title = "App notifications") { _, _ ->
            Column {
                Preference(object : PreferenceModel {
                    override val title = "Item 1"
                })
                Preference(object : PreferenceModel {
                    override val title = "Item 2"
                })
            }
        }
    }
}
