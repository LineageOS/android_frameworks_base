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

package com.android.systemui.qs.panels.ui.compose.infinitegrid

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.android.compose.lifecycle.LaunchedEffectWithLifecycle
import com.android.compose.modifiers.thenIf
import com.android.systemui.common.ui.compose.gestures.detectDragGesturesByPointerType
import com.android.systemui.common.ui.compose.gestures.detectEagerTapGestures
import com.android.systemui.common.ui.icons.DragHandle
import com.android.systemui.qs.panels.shared.flags.QsImmediateMouseDrag
import com.android.systemui.qs.panels.shared.model.QsShadeComponent
import com.android.systemui.qs.panels.shared.model.labelRes
import com.android.systemui.qs.panels.ui.viewmodel.EditModeLayoutTabViewModel
import com.android.systemui.res.R
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** Implementation of the [EditModeLayoutTabImpl] composer */
class EditModeLayoutTabImpl @Inject constructor() : EditModeLayoutTab {
    @Composable
    override fun Content(
        viewmodel: EditModeLayoutTabViewModel,
        brightness: @Composable () -> Unit,
        tilesGrid: @Composable () -> Unit,
        media: @Composable () -> Unit,
        modifier: Modifier,
    ) {
        EditLayoutTabImpl(
            viewmodel = viewmodel,
            brightness = brightness,
            tilesGrid = tilesGrid,
            media = media,
            modifier = modifier,
        )
    }

    @Composable
    override fun DragShadow(
        viewmodel: EditModeLayoutTabViewModel,
        brightness: @Composable (() -> Unit),
        tilesGrid: @Composable (() -> Unit),
        media: @Composable (() -> Unit),
        modifier: Modifier,
    ) {
        DragShadowImpl(
            viewmodel = viewmodel,
            brightness = brightness,
            tilesGrid = tilesGrid,
            media = media,
            modifier = modifier,
        )
    }
}

@Composable
private fun EditLayoutTabImpl(
    viewmodel: EditModeLayoutTabViewModel,
    brightness: @Composable () -> Unit,
    tilesGrid: @Composable () -> Unit,
    media: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var columnOffsetInRoot by remember { mutableIntStateOf(0) }

    DragEventListener(listState, viewmodel) { columnOffsetInRoot }

    val components = viewmodel.components.elements
    LazyColumn(
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier =
            modifier.fillMaxSize().onLayoutRectChanged { columnOffsetInRoot = it.positionInRoot.y },
    ) {
        items(count = components.size, key = { index -> components[index] }) { index ->
            val component = components[index]
            val isDragged by remember {
                derivedStateOf { viewmodel.dragState?.component == component }
            }
            val isSelectedForMove = viewmodel.selectedComponentForMove == component
            val isAnySelectedForMove = viewmodel.selectedComponentForMove != null

            val contentAlpha by
                animateFloatAsState(
                    if (isDragged) {
                        0f
                    } else if (isAnySelectedForMove && !isSelectedForMove) 0.4f else 1f
                )

            // Only show resizing handle when idle
            val showHandle = viewmodel.dragState == null && !isAnySelectedForMove
            val showBorder = !isDragged && (!isAnySelectedForMove || isSelectedForMove)
            val backgroundAlpha by
                animateFloatAsState(
                    if (isSelectedForMove) {
                        DraggedContainerBackgroundAlpha
                    } else {
                        ContainerBackgroundAlpha
                    }
                )

            val selectActionLabel = stringResource(R.string.accessibility_qs_edit_select)
            val unselectActionLabel = stringResource(R.string.accessibility_qs_edit_unselect)
            val placeComponentLabel = stringResource(R.string.tap_to_position_component)
            val contentDescription = stringResource(component.labelRes)

            DraggableContainer(
                viewmodel = viewmodel,
                component = component,
                showBorder = showBorder,
                showHandle = showHandle,
                isDraggingEnabled = true,
                isImmediateMouseDragEnabled = QsImmediateMouseDrag.isEnabled,
                offsetInRoot = {
                    listState.layoutInfo.findItem(component)?.let { info ->
                        info.offset + columnOffsetInRoot
                    }
                },
                isPlacementEnabled = viewmodel.dragState == null,
                backgroundAlpha = { backgroundAlpha },
                modifier =
                    Modifier.animateItem().qsShadeComponentsTag(component).semantics(
                        mergeDescendants = true
                    ) {
                        this.contentDescription = contentDescription
                        collectionItemInfo =
                            CollectionItemInfo(
                                rowIndex = index,
                                rowSpan = 1,
                                columnIndex = 0,
                                columnSpan = 1,
                            )

                        val actions = mutableListOf<CustomAccessibilityAction>()

                        if (isAnySelectedForMove) {
                            if (isSelectedForMove) {
                                actions.add(
                                    CustomAccessibilityAction(unselectActionLabel) {
                                        viewmodel.onEndMove(component)
                                        true
                                    }
                                )
                            } else {
                                actions.add(
                                    CustomAccessibilityAction(placeComponentLabel) {
                                        viewmodel.onEndMove(component)
                                        true
                                    }
                                )
                            }
                        } else {
                            actions.add(
                                CustomAccessibilityAction(selectActionLabel) {
                                    viewmodel.onStartMove(component)
                                    true
                                }
                            )
                        }
                        customActions = actions
                    },
            ) {
                Box(Modifier.graphicsLayer { alpha = contentAlpha }.clearAndSetSemantics {}) {
                    Component(component, brightness, tilesGrid, media)
                }
            }
        }
    }
}

@Composable
private fun DragShadowImpl(
    viewmodel: EditModeLayoutTabViewModel,
    brightness: @Composable () -> Unit,
    tilesGrid: @Composable () -> Unit,
    media: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val drag = updateTransition(viewmodel.dragState)
    val alpha by drag.animateFloat { if (it != null) 1f else 0f }
    val animatedOffset by drag.componentVerticalOffset()
    var offsetInRoot by remember { mutableIntStateOf(0) }

    // Always compose the Box to get the offset in root on the first frame that a shadow appears
    Box(modifier = modifier.onLayoutRectChanged { offsetInRoot = it.positionInRoot.y }) {
        (drag.currentState ?: drag.targetState)?.let { dragState ->
            DraggableContainer(
                viewmodel = viewmodel,
                component = dragState.component,
                showBorder = true,
                showHandle = false,
                isImmediateMouseDragEnabled = QsImmediateMouseDrag.isEnabled,
                backgroundAlpha = { DraggedContainerBackgroundAlpha },
                modifier =
                    Modifier.graphicsLayer {
                        val relativeOffset = animatedOffset - offsetInRoot
                        translationY = relativeOffset.toFloat()
                        this.alpha = alpha
                    },
            ) {
                Component(dragState.component, brightness, tilesGrid, media)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalCoroutinesApi::class)
private fun DragEventListener(
    listState: LazyListState,
    viewmodel: EditModeLayoutTabViewModel,
    listOffsetInRoot: () -> Int,
) {
    LaunchedEffectWithLifecycle(listState, viewmodel) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo }
            .flatMapLatest { itemInfos ->
                snapshotFlow { viewmodel.dragState }
                    .filterNotNull()
                    .map { dragState ->
                        val relativeOffset = dragState.offset - listOffsetInRoot()

                        // Find the height of the dragged component and use the center of it as a
                        // threshold to trigger a move
                        val draggedComponentHeight =
                            itemInfos.find { it.key == dragState.component }?.size ?: 0
                        val targetOffset = relativeOffset + draggedComponentHeight / 2

                        val target =
                            itemInfos.firstOrNull {
                                // Find first item that includes the offset
                                targetOffset >= it.offset && targetOffset < it.offset + it.size
                            }

                        // Returns the pair of source to target components
                        dragState.component to (target?.key as? QsShadeComponent)
                    }
            }
            .distinctUntilChanged()
            .collect { (source, target) -> viewmodel.onMove(source, target) }
    }
}

@Composable
private fun Component(
    component: QsShadeComponent,
    brightness: @Composable () -> Unit,
    tilesGrid: @Composable () -> Unit,
    media: @Composable () -> Unit,
) {
    when (component) {
        QsShadeComponent.BRIGHTNESS -> brightness()
        QsShadeComponent.MEDIA -> media()
        QsShadeComponent.TILES_GRID -> tilesGrid()
    }
}

@Composable
private fun DraggableContainer(
    viewmodel: EditModeLayoutTabViewModel,
    component: QsShadeComponent,
    showBorder: Boolean,
    showHandle: Boolean,
    modifier: Modifier = Modifier,
    offsetInRoot: () -> Int? = { null },
    isDraggingEnabled: Boolean = false,
    isImmediateMouseDragEnabled: Boolean = false,
    isPlacementEnabled: Boolean = false,
    backgroundAlpha: () -> Float = { ContainerBackgroundAlpha },
    content: @Composable BoxScope.() -> Unit,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val currentViewModel by rememberUpdatedState(viewmodel)

    val container: @Composable () -> Unit =
        @Composable {
            val interactionSource = remember { MutableInteractionSource() }
            Container(
                color = primaryColor,
                showBorder = showBorder,
                backgroundAlpha = backgroundAlpha,
                modifier =
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(ContainerGridRadiusDp))
                        .thenIf(isDraggingEnabled) {
                            Modifier.pointerInput(Unit) {
                                fun onDragStartAction(offset: Offset) {
                                    offsetInRoot()?.let { rootOffset ->
                                        currentViewModel.onDragStart(component, rootOffset)
                                    }
                                }
                                fun onDragAction(change: PointerInputChange, dragAmount: Offset) {
                                    offsetInRoot()?.let { rootOffset ->
                                        currentViewModel.onDrag(
                                            dragAmount = dragAmount.y.roundToInt(),
                                            idleOffset = rootOffset,
                                        )
                                    }
                                }
                                val onDragEndAction = currentViewModel::onDragEnd

                                if (isImmediateMouseDragEnabled) {
                                    detectDragGesturesByPointerType(
                                        onDragStart = { offset, _ -> onDragStartAction(offset) },
                                        onDrag = ::onDragAction,
                                        onDragEnd = onDragEndAction,
                                        onDragCancel = onDragEndAction,
                                    )
                                } else {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = ::onDragStartAction,
                                        onDrag = ::onDragAction,
                                        onDragEnd = onDragEndAction,
                                        onDragCancel = onDragEndAction,
                                    )
                                }
                            }
                        }
                        .thenIf(isPlacementEnabled) {
                            Modifier.hoverable(interactionSource)
                                .indication(
                                    interactionSource,
                                    ripple(
                                        focusRingShape = RoundedCornerShape(ContainerGridRadiusDp)
                                    ),
                                )
                                .keyboardShortcuts(component, currentViewModel, interactionSource)
                                .pointerInput(Unit) {
                                    detectEagerTapGestures(
                                        interactionSource = interactionSource,
                                        doubleTapEnabled = {
                                            currentViewModel.selectedComponentForMove == null
                                        },
                                        onDoubleTap = { currentViewModel.onStartMove(component) },
                                        onTap = { currentViewModel.onEndMove(component) },
                                    )
                                }
                        },
                content = content,
            )
        }

    val handle: @Composable () -> Unit =
        @Composable {
            Handle(
                color = primaryColor,
                showHandle = showHandle,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier =
                    Modifier.thenIf(isDraggingEnabled) {
                        Modifier.pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = {
                                    offsetInRoot()?.let { offset ->
                                        currentViewModel.onDragStart(component, offset)
                                    }
                                },
                                onDrag = { _, dragAmount ->
                                    offsetInRoot()?.let { offset ->
                                        currentViewModel.onDrag(
                                            dragAmount = dragAmount.y.roundToInt(),
                                            idleOffset = offset,
                                        )
                                    }
                                },
                                onDragEnd = currentViewModel::onDragEnd,
                                onDragCancel = currentViewModel::onDragEnd,
                            )
                        }
                    },
            )
        }

    // The draggable handle should be centered on the bottom border of the container.
    // This is done by calculating the total height of the layout as the height of the container +
    // half the height of the handle. The handle is then placed at the bottom, centered horizontally
    Layout(contents = listOf(container, handle), modifier = modifier) { measurables, constraints ->
        check(measurables.size == 2) { "The list passed to Layout.contents should have 2 contents" }
        check(measurables[0].size == 1) { "The container should emit exactly one node" }
        check(measurables[1].size == 1) { "The handle should emit exactly one node" }

        val contentPlaceable = measurables[0][0].measure(constraints)
        val handlePlaceable = measurables[1][0].measure(constraints)
        val width = contentPlaceable.width
        val height = contentPlaceable.height + handlePlaceable.height / 2
        layout(width, height) {
            contentPlaceable.placeRelative(0, 0)
            handlePlaceable.placeRelative(
                (width - handlePlaceable.width) / 2,
                height - handlePlaceable.height,
            )
        }
    }
}

@Composable
private fun Container(
    color: Color,
    showBorder: Boolean,
    backgroundAlpha: () -> Float,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val borderAlpha by animateFloatAsState(if (showBorder) 1f else 0f)
    Box(
        contentAlignment = Alignment.Center,
        modifier =
            modifier
                .drawBehind {
                    drawRoundRect(
                        color,
                        cornerRadius = CornerRadius(ContainerGridRadiusDp.toPx()),
                        alpha = backgroundAlpha(),
                    )

                    // Offset the border by half the width of the stroke to keep it from
                    // drawing
                    // outside the composable's bounds
                    val offsetPx = BorderWidth.toPx()
                    drawRoundRect(
                        size = Size(size.width - offsetPx, size.height - offsetPx),
                        topLeft = Offset(offsetPx / 2, offsetPx / 2),
                        color = color,
                        alpha = borderAlpha,
                        cornerRadius = CornerRadius(ContainerGridRadiusDp.toPx()),
                        style = Stroke(width = BorderWidth.toPx()),
                    )
                }
                .padding(8.dp),
        content = content,
    )
}

@Composable
private fun Handle(
    color: Color,
    showHandle: Boolean,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    val handleAlpha by animateFloatAsState(if (showHandle) 1f else 0f)
    Box(
        modifier
            .graphicsLayer { alpha = handleAlpha }
            .width(40.dp)
            .height(16.dp)
            .drawBehind {
                drawRoundRect(color = color, cornerRadius = CornerRadius(size.minDimension / 2))
            }
    ) {
        Icon(
            DragHandle,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

/**
 * Returns the vertical offset in pixels for the dragged component.
 *
 * When a drag is active, it returns the manual offset from the gesture. When a drag is released, it
 * animates from the last manual offset to the idle position.
 *
 * Important: This offset is relative to the layout tab
 */
@Composable
private fun Transition<EditModeLayoutTabViewModel.DragState?>.componentVerticalOffset():
    State<Int> {
    val animatable = remember { Animatable(0, Int.VectorConverter) }
    val target = targetState
    LaunchedEffect(target) {
        val currentDragState = currentState

        // When a drag is still active, snap to the offset
        if (target != null) {
            animatable.snapTo(target.offset)
        } else if (currentDragState != null) {
            // When the drag is released, snap to the last offset and animate to the idle position
            animatable.snapTo(currentDragState.offset)
            animatable.animateTo(currentDragState.idleOffset)
        }
    }
    return animatable.asState()
}

private fun Modifier.keyboardShortcuts(
    component: QsShadeComponent,
    viewmodel: EditModeLayoutTabViewModel,
    interactionSource: MutableInteractionSource,
): Modifier {
    return focusable(interactionSource = interactionSource).onKeyEvent {
        if (it.type != KeyEventType.KeyUp) {
            false
        } else {
            when (it.key) {
                Key.M -> {
                    if (viewmodel.selectedComponentForMove == component) {
                        viewmodel.onEndMove(component)
                    } else if (viewmodel.selectedComponentForMove == null) {
                        viewmodel.onStartMove(component)
                    }
                    true
                }
                Key.Enter,
                Key.NumPadEnter -> {
                    if (viewmodel.selectedComponentForMove != null) {
                        viewmodel.onEndMove(component)
                        true
                    } else {
                        false
                    }
                }
                Key.Escape -> {
                    if (viewmodel.selectedComponentForMove != null) {
                        viewmodel.cancelMove()
                        true
                    } else {
                        false
                    }
                }
                else -> false
            }
        }
    }
}

private fun LazyListLayoutInfo.findItem(component: QsShadeComponent): LazyListItemInfo? {
    return visibleItemsInfo.find { it.key == component }
}

private val ContainerGridRadiusDp = 28.dp
private const val ContainerBackgroundAlpha = .15f
private const val DraggedContainerBackgroundAlpha = .5f
private val BorderWidth = 2.dp
