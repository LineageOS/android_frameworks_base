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

package com.android.systemui.headline.ui.composable

import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.common.ui.compose.windowinsets.CutoutLocation
import com.android.systemui.common.ui.compose.windowinsets.DisplayCutout
import com.android.systemui.common.ui.compose.windowinsets.LocalDisplayCutout
import com.android.systemui.headline.ui.model.HeadlineFormat
import com.android.systemui.headline.ui.preview.R
import com.android.systemui.headline.ui.viewmodel.FakeHeadlineViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.IconBasedContent
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent.TextItem
import com.android.systemui.headline.ui.viewmodel.HeadlineItemContent.TextBasedContent.TimerItem
import com.android.systemui.headline.ui.viewmodel.HeadlineItemKey.HeadlineChipItemKey
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineBriefItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineItemViewModel.HeadlineChipItemViewModel
import com.android.systemui.headline.ui.viewmodel.HeadlineViewModel
import com.android.systemui.headline.ui.viewmodel.createHeadlineBriefItem
import com.android.systemui.headline.ui.viewmodel.createHeadlineChipItem
import com.android.systemui.headline.ui.viewmodel.fakeHeadlineItems
import com.android.systemui.statusbar.chips.ui.model.Chronometer
import com.android.systemui.statusbar.chips.ui.model.EventTime
import com.android.systemui.statusbar.chips.ui.model.OngoingActivityChipModel
import java.time.Duration

@Composable
@Preview(heightDp = 1000)
private fun HeadlinePreview() {
    // TODO(b/449675581): Use PlatformTheme {} once it works with previews or provide a new
    // PlatformThemeForPreviews {} composable.
    MaterialTheme { HeadlineScreen() }
}

@Composable
fun HeadlineScreen(items: List<HeadlineItemViewModel> = remember { fakeHeadlineItems() }) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // No item selected.
        FakeStaticHeadline(rememberViewModel(list = items), targetIndex = null)

        // First item selected.
        FakeStaticHeadline(rememberViewModel(list = items))

        // First item selected (RTL).
        WithReversedLayoutDirection { FakeStaticHeadline(rememberViewModel(list = items)) }

        // Second item selected.
        FakeStaticHeadline(rememberViewModel(list = items), targetIndex = 1)

        // Last item selected, should fade out on the right and display red icon background
        FakeStaticHeadline(rememberViewModel(list = items), targetIndex = items.lastIndex)

        // Icons and text.
        FakeStaticHeadline(rememberViewModel(list = rememberListWithIconAndTextItem()))

        // Icons and text (RTL).
        WithReversedLayoutDirection {
            FakeStaticHeadline(rememberViewModel(list = rememberListWithIconAndTextItem()))
        }

        // Only icons.
        FakeStaticHeadline(rememberViewModel(list = rememberListWithIconOnlyItem()))

        // Only ImageViews
        FakeStaticHeadline(rememberViewModel(list = rememberListWithImageViewOnlyItem()))

        // Only text.
        FakeStaticHeadline(rememberViewModel(list = rememberListWithTextOnlyItem()))

        // TODO(b/488457771): Support internal resources from previews needed for ShortTimeDelta
        // Only timers.
        FakeStaticHeadline(rememberViewModel(list = rememberListWithTimerOnlyItem()))

        // Long item (has correct max size).
        FakeStaticHeadline(rememberViewModel(list = rememberListWithLongItem()))

        // Long item in RTL, should fade out on the left
        WithReversedLayoutDirection {
            FakeStaticHeadline(rememberViewModel(list = rememberListWithLongItem()))
        }

        // Empty item (has correct minimum size).
        val listWithEmptyItems =
            List(2) {
                HeadlineChipItemViewModel(
                    HeadlineChipItemKey("empty$it"),
                    emptyList(),
                    emptyList(),
                    Expandable.empty(),
                )
            }
        FakeStaticHeadline(rememberViewModel(list = remember { listWithEmptyItems }))

        // Small item at 100% swipe distance, to make sure that the min content width is big enough
        // that we don't have a weird overlap with the camera cutout.
        HeadlineWithTransitionAtProgress(
            items = listWithEmptyItems,
            fromIndex = 0,
            toIndex = 1,
            progress = 0f,
            previewProgress = 1f,
            isInitiatedByUserInput = true,
        )

        // Brief item (is full width with no dots visible).
        FakeStaticHeadline(rememberViewModel(list = rememberListWithBriefItem()))

        // Brief item with short text (is right aligned).
        FakeStaticHeadline(rememberViewModel(list = rememberListWithBriefItem()), targetIndex = 1)

        // Chips shouldn't show brief as dots
        FakeStaticHeadline(rememberViewModel(list = rememberListWithBriefItem()), targetIndex = 2)
    }
}

@Composable
internal fun rememberViewModel(
    list: List<HeadlineItemViewModel>,
    format: HeadlineFormat = HeadlineFormat.CAROUSEL,
    isCameraProtectionActive: Boolean = false,
): FakeHeadlineViewModel {
    val context = LocalContext.current
    val icons = remember(context, list) { mutableMapOf<String, ImageView?>() }
    val iconViewStore: (key: String) -> ImageView? = { key: String ->
        icons.getOrPut(key) {
            val resId =
                when (key) {
                    "timer" -> R.drawable.timer
                    "phone" -> R.drawable.phone
                    "directions_car" -> R.drawable.directions_car
                    "music_note" -> R.drawable.music_note
                    else -> null
                }
            resId?.let {
                ImageView(context).apply {
                    setImageDrawable(
                        ContextCompat.getDrawable(context, it)?.apply {
                            // Test the tint applied by Headline by providing a red icon
                            setTint(Color.Red.toArgb())
                        }
                    )
                }
            }
        }
    }
    val cameraProtectionBounds =
        remember(isCameraProtectionActive) {
            if (isCameraProtectionActive) {
                android.graphics.Rect(0, 0, 84, 84)
            } else {
                null
            }
        }
    return remember(list, format, cameraProtectionBounds) {
        FakeHeadlineViewModel(
            chips = list.filterIsInstance<HeadlineChipItemViewModel>(),
            briefs = list.filterIsInstance<HeadlineBriefItemViewModel>(),
            iconViewStore = iconViewStore,
            format = format,
            cameraProtectionBounds = cameraProtectionBounds,
        )
    }
}

@Composable
fun FakeStaticHeadline(
    viewModel: FakeHeadlineViewModel,
    modifier: Modifier = Modifier,
    targetIndex: Int? = 0,
) {
    WithHeadlineScrim(viewModel, modifier) {
        WithFakeCameraCutout(viewModel) {
            val targetSceneKey =
                remember(targetIndex, viewModel) { viewModel.getCarouselTargetScene(targetIndex) }
            val sceneState = rememberHeadlineCarouselSceneState(viewModel, targetSceneKey)
            Headline(viewModel, sceneState, Modifier)
        }
    }
}

@Composable
fun FakeHeadline(
    viewModel: FakeHeadlineViewModel,
    modifier: Modifier = Modifier,
    sceneState: HeadlineCarouselSceneState = rememberHeadlineCarouselSceneState(viewModel),
) {
    WithHeadlineScrim(viewModel, modifier) {
        WithFakeCameraCutout(viewModel) { Headline(viewModel, sceneState, Modifier) }
    }
}

@Composable
fun FakeHeadline(viewModel: HeadlineViewModel, modifier: Modifier = Modifier) {
    WithHeadlineScrim(viewModel, modifier) {
        WithFakeCameraCutout(viewModel) { Headline(viewModel, Modifier) }
    }
}

@Composable
internal fun WithHeadlineScrim(
    viewModel: HeadlineViewModel,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(modifier.height(40.dp).fillMaxWidth()) {
        Box(
            Modifier.fillMaxSize()
                .drawWithHeadlineScrim(viewModel)
                .background(MaterialTheme.colorScheme.primary)
        )

        content()
    }
}

@Composable
private fun WithFakeCameraCutout(
    viewModel: HeadlineViewModel,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    var mockCutout: DisplayCutout by remember { mutableStateOf(DisplayCutout()) }
    val density = LocalDensity.current
    val cutoutSize: Dp = 24.dp

    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                val posInRoot = coordinates.positionInRoot()
                val cutoutSizePx = with(density) { cutoutSize.toPx() }
                val centerX = posInRoot.x + coordinates.size.width / 2f
                val centerY = posInRoot.y + coordinates.size.height / 2f
                val radius = cutoutSizePx / 2f

                mockCutout =
                    DisplayCutout(
                        left = (centerX - radius).toInt(),
                        top = (centerY - radius).toInt(),
                        right = (centerX + radius).toInt(),
                        bottom = (centerY + radius).toInt(),
                        location = CutoutLocation.CENTER,
                    )
            }
            .drawWithContent {
                drawContent()

                if (viewModel.cameraProtectionBounds != null) {
                    drawCircle(Color.Red, radius = with(density) { (cutoutSize + 4.dp).toPx() / 2 })
                }

                drawCircle(Color.White, radius = with(density) { cutoutSize.toPx() / 2 })
            }
    ) {
        CompositionLocalProvider(LocalDisplayCutout provides { mockCutout }) { content() }
    }
}

@Composable
internal fun WithReversedLayoutDirection(content: @Composable () -> Unit) {
    val layoutDirection =
        when (LocalLayoutDirection.current) {
            LayoutDirection.Ltr -> LayoutDirection.Rtl
            LayoutDirection.Rtl -> LayoutDirection.Ltr
        }
    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection, content = content)
}

@Composable
private fun rememberListWithIconAndTextItem(): List<HeadlineItemViewModel> {
    return remember {
        buildList {
            add(
                HeadlineChipItemViewModel(
                    HeadlineChipItemKey("icons"),
                    listOf(
                        IconBasedContent.IconItem(
                            Icon.Resource(
                                R.drawable.directions_car,
                                ContentDescription.Loaded(null),
                            )
                        ),
                        TextItem(Text.Loaded("4:42")),
                    ),
                    listOf(
                        TextItem(Text.Loaded("3 min")),
                        IconBasedContent.IconItem(
                            Icon.Resource(
                                R.drawable.directions_car,
                                ContentDescription.Loaded(null),
                            )
                        ),
                    ),
                    Expandable.empty(),
                )
            )
        }
    }
}

@Composable
private fun rememberListWithIconOnlyItem(): List<HeadlineItemViewModel> {
    return remember {
        buildList {
            val icons =
                listOf(
                        R.drawable.timer,
                        R.drawable.music_note,
                        R.drawable.phone,
                        R.drawable.directions_car,
                    )
                    .map {
                        IconBasedContent.IconItem(
                            Icon.Resource(it, ContentDescription.Loaded(null))
                        )
                    }
            add(
                HeadlineChipItemViewModel(
                    HeadlineChipItemKey("icons"),
                    icons.take(2),
                    icons.takeLast(2),
                    Expandable.empty(),
                )
            )
        }
    }
}

@Composable
private fun rememberListWithImageViewOnlyItem(): List<HeadlineItemViewModel> {
    return remember {
        buildList {
            val icons =
                listOf("timer", "music_note", "phone", "directions_car").map {
                    IconBasedContent.ImageViewItem(
                        iconKey = it,
                        contentDescription = ContentDescription.Loaded(null),
                    )
                }
            add(
                HeadlineChipItemViewModel(
                    HeadlineChipItemKey("icons"),
                    icons.take(2),
                    icons.takeLast(2),
                    Expandable.empty(),
                )
            )
        }
    }
}

@Composable
private fun rememberListWithTextOnlyItem(): List<HeadlineChipItemViewModel> {
    return remember {
        listOf(
            HeadlineChipItemViewModel(
                HeadlineChipItemKey("texts"),
                listOf("1", "2", "3").map { TextItem(Text.Loaded(it)) },
                listOf("c", "b", "a").map { TextItem(Text.Loaded(it)) },
                Expandable.empty(),
            )
        )
    }
}

@Composable
private fun rememberListWithTimerOnlyItem(): List<HeadlineChipItemViewModel> {
    return remember {
        listOf(
            HeadlineChipItemViewModel(
                HeadlineChipItemKey("timers"),
                listOf(
                    TimerItem(
                        timer =
                            OngoingActivityChipModel.Content.Timer(
                                value = Chronometer.Running(EventTime.ElapsedRealtime(100L)),
                                timeSource = FakeSystemClock(),
                            )
                    )
                ),
                listOf(
                    TimerItem(
                        timer =
                            OngoingActivityChipModel.Content.Timer(
                                value = Chronometer.Paused(Duration.ofSeconds(15)),
                                timeSource = FakeSystemClock(),
                            )
                    )
                ),
                Expandable.empty(),
            )
        )
    }
}

@Composable
private fun rememberListWithLongItem(): List<HeadlineItemViewModel> {
    return remember {
        buildList {
            add(
                HeadlineChipItemViewModel(
                    key = HeadlineChipItemKey("long"),
                    startContents =
                        listOf(TextItem(Text.Loaded("A very very very loooooong text"))),
                    endContents = listOf(TextItem(Text.Loaded("A very very very loooooong text"))),
                    Expandable.empty(),
                )
            )

            add(
                HeadlineChipItemViewModel(
                    HeadlineChipItemKey("empty"),
                    emptyList(),
                    emptyList(),
                    Expandable.empty(),
                )
            )
        }
    }
}

/** List with alternating brief and chip items. */
@Composable
fun rememberListWithBriefItem(): List<HeadlineItemViewModel> {
    return remember {
        buildList {
            add(createHeadlineBriefItem())
            add(createHeadlineChipItem())
            add(
                createHeadlineBriefItem(
                    key = "second_brief",
                    icon = R.drawable.directions_car,
                    text = "Ok",
                )
            )
            add(
                HeadlineChipItemViewModel(
                    HeadlineChipItemKey("empty"),
                    emptyList(),
                    emptyList(),
                    Expandable.empty(),
                )
            )
        }
    }
}
