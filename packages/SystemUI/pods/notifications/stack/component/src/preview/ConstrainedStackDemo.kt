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

package com.android.systemui.notifications.stack.component.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.compose.modifiers.thenIf
import com.android.systemui.common.ui.compose.EllipsizingRow
import com.android.systemui.common.ui.compose.FillDirection
import com.android.systemui.notifications.stack.component.OverflowColumn
import com.android.systemui.notifications.stack.component.items

/**
 * Interactive Demo Content for the Constrained Notification Stack that is displayed on Lockscreen.
 *
 * Allows developers to visually inspect and interact with the stack using live toggles (item
 * counts; layout params), and enables performance evaluation with integration tests.
 */
@Composable
fun ConstrainedStackDemo(modifier: Modifier = Modifier) {
    val state = remember { DemoState() }
    Column(modifier = modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ConfigPanel(state)
        Column(Modifier.fillMaxSize().testTag("demo-stage")) {
            ExpandableSibling(Modifier.testTag("upper-spacer"))
            Box(Modifier.fillMaxWidth().weight(1f)) {
                ConstrainedNotificationStack(
                    modifier =
                        Modifier.fillMaxWidth()
                            .thenIf(state.fillMaxHeight) { Modifier.fillMaxHeight() }
                            .thenIf(state.layoutAlignBottom) {
                                Modifier.align(alignment = Alignment.BottomStart)
                            },
                    state = state,
                )
            }
            ExpandableSibling(Modifier.testTag("lower-spacer"))
        }
    }
}

data class DemoItem(val key: String, val initial: Char, val title: String)

/** Cockpit for adjusting the levers on this layout and its parents. */
@Composable
private fun ConfigPanel(state: DemoState, modifier: Modifier = Modifier) {
    Column(modifier.testTag("demo-cockpit")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                modifier = Modifier.testTag("text-count").padding(4.dp).widthIn(min = 72.dp),
                text = "Items: ${state.demoItems.size}",
                style = MaterialTheme.typography.labelLarge,
            )
            StepperButton("−", Modifier.testTag("button-count-dec")) {
                state.setCount(state.demoItems.size - 1)
            }
            Slider(
                modifier = Modifier.weight(1f).padding(4.dp),
                value = state.demoItems.size.toFloat(),
                valueRange = ItemsRange.first.toFloat()..ItemsRange.last.toFloat(),
                onValueChange = { state.setCount(it.toInt()) },
            )
            StepperButton("+", Modifier.testTag("button-count-inc")) {
                state.setCount(state.demoItems.size + 1)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(space = 4.dp, alignment = Alignment.Start)
        ) {
            FilterChip(
                modifier = Modifier.testTag("chip-layout-align-bottom"),
                selected = state.layoutAlignBottom,
                onClick = { state.layoutAlignBottom = !state.layoutAlignBottom },
                label = { Text(if (state.layoutAlignBottom) "Layout:Bottom" else "Layout:Top") },
            )
            FilterChip(
                modifier = Modifier.testTag("chip-align-end"),
                selected = state.alignEnd,
                onClick = { state.alignEnd = !state.alignEnd },
                label = { Text(if (state.alignEnd) "End" else "Start") },
            )
            FilterChip(
                modifier = Modifier.testTag("chip-align-bottom"),
                selected = state.alignBottom,
                onClick = { state.alignBottom = !state.alignBottom },
                label = { Text(if (state.alignBottom) "Bottom" else "Top") },
            )
            FilterChip(
                modifier = Modifier.testTag("chip-fill-max-height"),
                selected = state.fillMaxHeight,
                onClick = { state.fillMaxHeight = !state.fillMaxHeight },
                label = { Text(if (state.fillMaxHeight) "FillMaxHeight" else "WrapHeight") },
            )
        }
    }
}

/** Layout under test. */
@Composable
private fun ConstrainedNotificationStack(state: DemoState, modifier: Modifier = Modifier) {
    val demoItems = state.demoItems
    OverflowColumn(
        modifier =
            modifier
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp),
                )
                .padding(4.dp),
        verticalArrangement =
            Arrangement.spacedBy(
                space = 4.dp,
                alignment = if (state.alignBottom) Alignment.Bottom else Alignment.Top,
            ),
        horizontalAlignment = if (state.alignEnd) Alignment.End else Alignment.Start,
    ) {
        items(
            items = state.demoItems,
            key = { item -> item.key },
            content = { item ->
                DemoCard(
                    modifier = Modifier.testTag("item-${item.key}"),
                    title = item.title,
                    letter = item.initial,
                    onRemove = { state.remove(item.key) },
                )
            },
        )
        overflow(height = 40.dp) { foldIndex ->
            val shelvedItems = demoItems.slice(foldIndex until demoItems.size)
            Shelf(shelvedItems, alignToEnd = state.alignEnd)
        }
    }
}

@Composable
private fun Shelf(items: List<DemoItem>, alignToEnd: Boolean) {
    EllipsizingRow(
        spacing = 1.dp,
        fillDirection = if (alignToEnd) FillDirection.FromEnd else FillDirection.FromStart,
        overflowColor = MaterialTheme.colorScheme.primary,
        modifier =
            Modifier.testTag("shelf")
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(8.dp),
    ) {
        items.forEach { item ->
            item(key = item.key) {
                LetterAvatar(
                    modifier = Modifier.size(28.dp).testTag("minimized-item-${item.key}"),
                    letter = item.initial,
                )
            }
        }
    }
}

@Composable
private fun DemoCard(
    title: String,
    letter: Char,
    modifier: Modifier = Modifier,
    onRemove: () -> Unit = {},
) {
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LetterAvatar(modifier = Modifier.size(40.dp), letter = letter)
        Spacer(Modifier.width(12.dp))
        Text(
            modifier = Modifier.weight(1f),
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        RemoveButton(modifier = Modifier.testTag("button-remove-item"), onClick = onRemove)
    }
}

@Composable
private fun RemoveButton(modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    IconButton(onClick = onClick, modifier = modifier.size(28.dp)) {
        Icon(
            imageVector = CloseIcon,
            contentDescription = "Remove item",
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun LetterAvatar(letter: Char, modifier: Modifier = Modifier) {
    Box(
        modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = letter.uppercase(),
            color = MaterialTheme.colorScheme.onPrimary,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun StepperButton(symbol: String, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.size(28.dp).clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(symbol, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Dummy Box which can abruptly change its height to simulate other Lockscreen content changes. */
@Composable
private fun ExpandableSibling(modifier: Modifier = Modifier) {
    var isExpanded by remember { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxWidth()
            .height(if (isExpanded) 200.dp else 50.dp)
            .border(
                width = 2.dp,
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable { isExpanded = !isExpanded },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (isExpanded) "Tap to Shrink" else "Tap to Grow",
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Number of items that can be set by the [ConfigPanel]. */
private val ItemsRange = 0..30

/** @see ConfigPanel */
private class DemoState {

    val demoItems = mutableStateListOf<DemoItem>()
    private var serial = 0
    var fillMaxHeight by mutableStateOf(false)
    var layoutAlignBottom by mutableStateOf(false)
    var alignBottom by mutableStateOf(false)
    var alignEnd by mutableStateOf(false)

    init {
        setCount(2)
    }

    /** Sets the desired [target] count and mutates the [demoItems] accordingly: */
    fun setCount(target: Int) {
        val clamped = target.coerceIn(ItemsRange)
        // Decreasing the count removes the last item.
        while (demoItems.size > clamped) demoItems.removeLast()
        // Raising the count appends items with fresh serials; a removed item is never resurrected.
        while (demoItems.size < clamped) demoItems.add(Fakes.fakeItem(serial++))
    }

    /** Removes all elements matching the given [key]. */
    fun remove(key: String) {
        demoItems.removeAll { it.key == key }
    }
}
