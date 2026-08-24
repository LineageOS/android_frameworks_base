/*
 * Copyright (C) 2023 The Android Open Source Project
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

@file:OptIn(ExperimentalAnimationGraphicsApi::class)

package com.android.systemui.bouncer.ui.composable

import android.app.AlertDialog
import android.app.Dialog
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi
import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.accessibilityClassName
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isEditable
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.android.compose.PlatformOutlinedButton
import com.android.compose.animation.Easings
import com.android.compose.animation.scene.ContentScope
import com.android.compose.modifiers.thenIf
import com.android.keyguard.PinShapeAdapter
import com.android.systemui.Flags.focusAnythingOnBouncer2
import com.android.systemui.Flags.lazyLoadPinShapeAnimations
import com.android.systemui.bouncer.shared.constants.PinBouncerConstants
import com.android.systemui.bouncer.ui.viewmodel.EntryToken.Digit
import com.android.systemui.bouncer.ui.viewmodel.PinBouncerViewModel
import com.android.systemui.bouncer.ui.viewmodel.PinInputViewModel
import com.android.systemui.res.R
import com.android.systemui.util.icuMessageFormat
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

@Composable
fun ContentScope.PinInputDisplay(viewModel: PinBouncerViewModel, modifier: Modifier = Modifier) {

    if (focusAnythingOnBouncer2()) {
        DisposableEffect(Unit) { onDispose { viewModel.onPinInputFocusChanged(false) } }
    }

    val hintedPinLength: Int? by viewModel.hintedPinLength.collectAsStateWithLifecycle()
    val shapeAnimations = rememberShapeAnimations(viewModel.pinShapes)

    val isPinDisplayBorderVisible by
        viewModel.isPinDisplayBorderVisible.collectAsStateWithLifecycle(initialValue = false)
    val pinInputHeight = dimensionResource(id = R.dimen.keyguard_password_field_height)
    val pinInputWidth = dimensionResource(id = R.dimen.keyguard_password_field_width)
    val context = LocalContext.current
    val accessibilityLabel = stringResource(R.string.keyguard_accessibility_pin_area)
    val enteredPinLength = viewModel.enteredPinLength
    val pinStateDescription =
        if (enteredPinLength > 0) {
            icuMessageFormat(
                context.resources,
                R.string.keyguard_accessibility_pin_entered_digits,
                enteredPinLength,
            )
        } else {
            null
        }
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val pinInputModifier =
        modifier
            .then(
                if (isPinDisplayBorderVisible) {
                    Modifier.size(pinInputWidth, pinInputHeight).pinDisplayFocusBorder(isFocused)
                } else {
                    Modifier
                }
            )
            .semantics {
                contentDescription = accessibilityLabel
                text = AnnotatedString(PinInputBullet.repeat(viewModel.enteredPinLength))
                if (pinStateDescription != null) {
                    stateDescription = pinStateDescription
                }
                accessibilityClassName = TextView::class.qualifiedName!!
                isEditable = false
                password()
            }
            .thenIf(focusAnythingOnBouncer2()) {
                Modifier.focusRequester(focusRequester)
                    .onFocusChanged { viewModel.onPinInputFocusChanged(it.isFocused) }
                    .focusable(interactionSource = interactionSource)
            }

    // Set the focus, so adb can send the key events for testing and the user can type the pin using
    // a phyiscal keyboard.
    if (focusAnythingOnBouncer2()) {
        RequestFocus(focusRequester = focusRequester, viewModel = viewModel)
    }

    // The display comes in two different flavors:
    // 1) hinting: shows a circle (◦) per expected pin input, and dot (●) per entered digit.
    //    This has a fixed width, and uses two distinct types of AVDs to animate the addition and
    //    removal of digits.
    // 2) regular, shows a dot (●) per entered digit.
    //    This grows/shrinks as digits are added deleted. Uses the same type of AVDs to animate the
    //    addition of digits, but simply center-shrinks the dot (●) shape to zero to animate the
    //    removal.
    // Because of all these differences, there are two separate implementations, rather than
    // unifying into a single, more complex implementation.

    // Override the layout direction to LTR because, even in RTL locales, digits are written from
    // left to right.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        when (val length = hintedPinLength) {
            null -> RegularPinInputDisplay(viewModel, shapeAnimations, pinInputModifier)
            else -> HintingPinInputDisplay(viewModel, shapeAnimations, length, pinInputModifier)
        }
    }
}

@Composable
private fun Modifier.pinDisplayFocusBorder(isFocused: Boolean): Modifier {
    val borderRadius = 16.dp
    val borderColor = MaterialTheme.colorScheme.secondary
    val borderWidth by
        animateDpAsState(
            targetValue = if (isFocused) 3.dp else 0.dp,
            animationSpec = tween(durationMillis = 150),
            label = "PinDisplayBorderWidth",
        )

    return drawWithContent {
            drawContent()
            val strokeWidthPx = borderWidth.toPx()
            if (strokeWidthPx > 0f) {
                val radiusPx = borderRadius.toPx()
                drawRoundRect(
                    color = borderColor,
                    topLeft = Offset(strokeWidthPx / 2, strokeWidthPx / 2),
                    size = Size(size.width - strokeWidthPx, size.height - strokeWidthPx),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(width = strokeWidthPx),
                )
            }
        }
        .clip(RoundedCornerShape(borderRadius))
}

/** Represents the state of an individual slot in the hinting PIN input display. */
private sealed interface PinSlotState {
    /** An entered digit represented by a dot (●) using the shape animation at [position]. */
    data class Dot(val position: Int) : PinSlotState

    /** An empty slot placeholder represented by a circle (◦). */
    data object Circle : PinSlotState
}

/**
 * A pin input display that shows a placeholder circle (◦) for every digit in the pin not yet
 * entered.
 *
 * Used for auto-confirmed pins of a specific length, see design: http://shortn/_jS8kPzQ7QV
 */
@Composable
private fun HintingPinInputDisplay(
    viewModel: PinBouncerViewModel,
    shapeAnimations: ShapeAnimations,
    hintedPinLength: Int,
    modifier: Modifier = Modifier,
) {
    val pinInput: PinInputViewModel by viewModel.pinInput.collectAsStateWithLifecycle()
    // [ClearAll] marker pointing at the beginning of the current pin input.
    // When a new [ClearAll] token is added to the [pinInput], the clear-all animation is played
    // and the marker is advanced manually to the most recent marker. See LaunchedEffect below.
    var currentClearAll by remember { mutableStateOf(pinInput.mostRecentClearAll()) }
    // The length of the pin currently entered by the user.
    val currentPinLength = pinInput.getDigits(currentClearAll).size

    // The animated vector drawables for each of the [hintedPinLength] slots.
    // The first [currentPinLength] drawables end in a dot (●) shape, the remaining drawables up to
    // [hintedPinLength] end in the circle (◦) shape.
    // This list is re-generated upon each pin entry, it is modelled as a  [MutableStateList] to
    // allow the clear-all animation to replace the shapes asynchronously, see LaunchedEffect below.
    // Note that when a [ClearAll] token is added to the input (and the clear-all animation plays)
    // the [currentPinLength] does not change; the [pinEntrySlots] is remembered until the
    // clear-all animation finishes and the [currentClearAll] state is manually advanced.
    val pinEntrySlots =
        remember(currentPinLength) {
            buildList {
                    repeat(currentPinLength) { add(PinSlotState.Dot(it)) }
                    repeat(hintedPinLength - currentPinLength) { add(PinSlotState.Circle) }
                }
                .toMutableStateList()
        }

    val mostRecentClearAll = pinInput.mostRecentClearAll()
    // Whenever a new [ClearAll] marker is added to the input, the clear-all animation needs to
    // be played.
    LaunchedEffect(mostRecentClearAll) {
        if (currentClearAll == mostRecentClearAll) {
            // Except during the initial composition.
            return@LaunchedEffect
        }

        // Staggered replace of all dot (●) shapes with an animation from dot (●) to circle (◦).
        for (index in 0 until hintedPinLength) {
            if (pinEntrySlots[index] is PinSlotState.Circle) break

            pinEntrySlots[index] = PinSlotState.Circle
            delay(shapeAnimations.dismissStaggerDelay)
        }

        // Once the animation is done, start processing the next pin input again.
        currentClearAll = mostRecentClearAll
    }

    // During the initial composition, do not play the [pinEntryDrawable] animations. This prevents
    // the dot (●) to circle (◦) animation when the empty display becomes first visible, and a
    // superfluous shape to dot (●)  animation after for example device rotation.
    var playAnimation by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { playAnimation = true }

    val dotColor = MaterialTheme.colorScheme.onSurface
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier.height(shapeAnimations.shapeSize),
    ) {
        pinEntrySlots.forEachIndexed { index, slotState ->
            // Key the loop by [index] and [slotState], so that updating a shape drawable at
            // index will play the new animation (by remembering a new [atEnd]).
            key(index, slotState) {
                val loadableAnimation =
                    when (slotState) {
                        is PinSlotState.Circle -> shapeAnimations.dotToCircle
                        is PinSlotState.Dot -> {
                            if (lazyLoadPinShapeAnimations()) {
                                rememberShapeAnimation(
                                    shapeAnimations.getShapeResId(slotState.position)
                                )
                            } else {
                                shapeAnimations.getShapeToDot(slotState.position)
                            }
                        }
                    }
                // [rememberAnimatedVectorPainter] requires a `atEnd` boolean to switch from `false`
                // to `true` for the animation to play. This animation is suppressed when
                // playAnimation is false, always rendering the end-state of the animation.
                var atEnd by remember { mutableStateOf(!playAnimation) }
                LaunchedEffect(Unit) { atEnd = true }

                if (loadableAnimation is LoadableAnimation.Loaded) {
                    Image(
                        painter = rememberAnimatedVectorPainter(loadableAnimation.animation, atEnd),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        colorFilter = ColorFilter.tint(dotColor),
                    )
                } else {
                    Box(Modifier.size(shapeAnimations.shapeSize))
                }
            }
        }
    }
}

/**
 * A pin input that shows a dot (●) for each entered pin, horizontally centered and growing /
 * shrinking as more digits are entered and deleted.
 *
 * Used for pin input when the pin length is not hinted, see design http://shortn/_wNP7SrBD78
 */
@Composable
private fun RegularPinInputDisplay(
    viewModel: PinBouncerViewModel,
    shapeAnimations: ShapeAnimations,
    modifier: Modifier = Modifier,
) {
    if (viewModel.isSimAreaVisible) {
        SimArea(viewModel = viewModel)
    }

    // Holds all currently [VisiblePinEntry] composables. This cannot be simply derived from
    // `viewModel.pinInput` at composition, since deleting a pin entry needs to play a remove
    // animation, thus the composable to be removed has to remain in the composition until fully
    // disappeared (see `prune` launched effect below)
    val pinInputRow = remember(shapeAnimations) { PinInputRow(shapeAnimations) }

    // Processed `viewModel.pinInput` updates and applies them to [pinDigitShapes]
    LaunchedEffect(viewModel.pinInput, pinInputRow) {
        // Initial setup: capture the most recent [ClearAll] marker and create the visuals for the
        // existing digits (if any) without animation..
        var currentClearAll =
            with(viewModel.pinInput.value) {
                val initialClearAll = mostRecentClearAll()
                pinInputRow.setDigits(getDigits(initialClearAll))
                initialClearAll
            }

        viewModel.pinInput.collect { input ->
            // Process additions and removals of pins within the current input block.
            pinInputRow.updateDigits(input.getDigits(currentClearAll), scope = this@LaunchedEffect)

            val mostRecentClearAll = input.mostRecentClearAll()
            if (currentClearAll != mostRecentClearAll) {
                // A new [ClearAll] token is added to the [input], play the clear-all animation
                pinInputRow.playClearAllAnimation()

                // Animation finished, advance manually to the next marker.
                currentClearAll = mostRecentClearAll
            }
        }
    }

    LaunchedEffect(pinInputRow) {
        // Prunes unused VisiblePinEntries once they are no longer visible.
        snapshotFlow { pinInputRow.hasUnusedEntries() }
            .collect { hasUnusedEntries ->
                if (hasUnusedEntries) {
                    pinInputRow.prune()
                }
            }
    }

    pinInputRow.Content(modifier)
}

@Composable
private fun SimArea(viewModel: PinBouncerViewModel) {
    val isLockedEsim by viewModel.isLockedEsim.collectAsStateWithLifecycle()
    val isSimUnlockingDialogVisible by
        viewModel.isSimUnlockingDialogVisible.collectAsStateWithLifecycle()
    val errorDialogMessage by viewModel.errorDialogMessage.collectAsStateWithLifecycle()
    var unlockDialog: Dialog? by remember { mutableStateOf(null) }
    var errorDialog: Dialog? by remember { mutableStateOf(null) }
    val context = LocalView.current.context

    DisposableEffect(isSimUnlockingDialogVisible) {
        if (isSimUnlockingDialogVisible) {
            val builder =
                AlertDialog.Builder(context).apply {
                    setMessage(context.getString(R.string.kg_sim_unlock_progress_dialog_message))
                    setCancelable(false)
                }
            unlockDialog =
                builder.create().apply {
                    window?.setType(WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG)
                    show()
                    findViewById<TextView>(android.R.id.message)?.gravity = Gravity.CENTER
                }
        } else {
            unlockDialog?.hide()
            unlockDialog = null
        }

        onDispose {
            unlockDialog?.hide()
            unlockDialog = null
        }
    }

    DisposableEffect(errorDialogMessage) {
        if (errorDialogMessage != null) {
            val builder = AlertDialog.Builder(context)
            builder.setMessage(errorDialogMessage)
            builder.setCancelable(false)
            builder.setNeutralButton(R.string.ok, null)
            errorDialog =
                builder.create().apply {
                    window?.setType(WindowManager.LayoutParams.TYPE_KEYGUARD_DIALOG)
                    setOnDismissListener { viewModel.onErrorDialogDismissed() }
                    show()
                }
        } else {
            errorDialog?.hide()
            errorDialog = null
        }

        onDispose {
            errorDialog?.hide()
            errorDialog = null
        }
    }

    Box(modifier = Modifier.padding(bottom = 20.dp)) {
        // If isLockedEsim is null, then we do not show anything.
        if (isLockedEsim == true) {
            PlatformOutlinedButton(onClick = { viewModel.onDisableEsimButtonClicked() }) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_no_sim),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
                    )
                    Text(
                        text = stringResource(R.string.disable_carrier_button_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        } else if (isLockedEsim == false) {
            Image(
                painter = painterResource(id = R.drawable.ic_lockscreen_sim),
                contentDescription = null,
                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
            )
        }
    }
}

private class PinInputRow(val shapeAnimations: ShapeAnimations) {
    private val entries = mutableStateListOf<PinInputEntry>()

    @Composable
    fun Content(modifier: Modifier = Modifier) {

        // Wrap PIN entry in a Box so it is visible to accessibility (even if empty).
        Box(
            modifier = modifier.fillMaxWidth().heightIn(min = shapeAnimations.shapeSize),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.height(shapeAnimations.shapeSize)
                        // Pins overflowing horizontally should still be shown as scrolling.
                        .wrapContentSize(unbounded = true),
            ) {
                entries.forEach { entry -> key(entry.digit) { entry.Content() } }
            }
        }
    }

    /**
     * Replaces all current [PinInputEntry] composables with new instances for each digit.
     *
     * Does not play the entry expansion animation.
     */
    fun setDigits(digits: List<Digit>) {
        entries.clear()
        entries.addAll(digits.map { PinInputEntry(it, shapeAnimations) })
    }

    /**
     * Adds [PinInputEntry] composables for new digits and plays an entry animation, and starts the
     * exit animation for digits not in [updated] anymore.
     *
     * The function return immediately, playing the animations in the background.
     *
     * Removed entries have to be [prune]d once the exit animation completes, [hasUnusedEntries] can
     * be used in a [snapshotFlow] to discover when it's time to do so.
     */
    fun updateDigits(updated: List<Digit>, scope: CoroutineScope) {
        val incoming = updated.minus(entries.map { it.digit }.toSet()).toList()
        val outgoing = entries.filterNot { entry -> updated.any { entry.digit == it } }.toList()

        entries.addAll(
            incoming.map {
                PinInputEntry(it, shapeAnimations).apply { scope.launch { animateAppearance() } }
            }
        )

        outgoing.forEach { entry -> scope.launch { entry.animateRemoval() } }

        entries.sortWith(compareBy { it.digit })
    }

    /**
     * Plays a staggered remove animation, and upon completion removes the [PinInputEntry]
     * composables.
     *
     * This function returns once the animation finished playing and the entries are removed.
     */
    suspend fun playClearAllAnimation() = coroutineScope {
        val entriesToRemove = entries.toList()
        entriesToRemove
            .mapIndexed { index, entry ->
                launch {
                    delay(shapeAnimations.dismissStaggerDelay * index)
                    entry.animateClearAllCollapse()
                }
            }
            .joinAll()

        // Remove all [PinInputEntry] composables for which the staggered remove animation was
        // played. Note that up to now, each PinInputEntry still occupied the full width.
        entries.removeAll(entriesToRemove)
    }

    /**
     * Whether there are [PinInputEntry] that can be removed from the composition since they were
     * fully animated out.
     */
    fun hasUnusedEntries(): Boolean {
        return entries.any { it.isUnused }
    }

    /** Remove all no longer visible [PinInputEntry]s from the composition. */
    fun prune() {
        entries.removeAll { it.isUnused }
    }
}

private class PinInputEntry(val digit: Digit, val shapeAnimations: ShapeAnimations) {
    // horizontal space occupied, used to shift contents as individual digits are animated in/out
    private val entryWidth =
        Animatable(shapeAnimations.shapeSize, Dp.VectorConverter, label = "Width of pin ($digit)")
    // intrinsic width and height of the shape, used to collapse the shape during exit animations.
    private val shapeSize =
        Animatable(shapeAnimations.shapeSize, Dp.VectorConverter, label = "Size of pin ($digit)")

    /**
     * Whether the is fully animated out. When `true`, removing this from the composable won't have
     * visual effects.
     */
    val isUnused: Boolean
        get() {
            return entryWidth.targetValue == 0.dp && !entryWidth.isRunning
        }

    /** Animate the shape appearance by growing the entry width from 0.dp to the intrinsic width. */
    suspend fun animateAppearance() = coroutineScope {
        entryWidth.snapTo(0.dp)
        entryWidth.animateTo(shapeAnimations.shapeSize, shapeAnimations.inputShiftAnimationSpec)
    }

    /**
     * Animates shape disappearance by collapsing the shape and occupied horizontal space.
     *
     * Once complete, [isUnused] will return `true`.
     */
    suspend fun animateRemoval() = coroutineScope {
        awaitAll(
            async { entryWidth.animateTo(0.dp, shapeAnimations.inputShiftAnimationSpec) },
            async { shapeSize.animateTo(0.dp, shapeAnimations.deleteShapeSizeAnimationSpec) },
        )
    }

    /** Collapses the shape in place, while still holding on to the horizontal space. */
    suspend fun animateClearAllCollapse() = coroutineScope {
        shapeSize.animateTo(0.dp, shapeAnimations.clearAllShapeSizeAnimationSpec)
    }

    @Composable
    fun Content() {
        val animatedShapeSize by shapeSize.asState()
        val animatedEntryWidth by entryWidth.asState()
        val shape =
            if (lazyLoadPinShapeAnimations()) {
                rememberShapeAnimation(shapeAnimations.getShapeResId(digit.sequenceNumber))
            } else {
                shapeAnimations.getShapeToDot(digit.sequenceNumber)
            }

        val dotColor = MaterialTheme.colorScheme.onSurface
        val shapeHeight = shapeAnimations.shapeSize
        var atEnd by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { atEnd = true }
        if (shape is LoadableAnimation.Loaded) {
            Image(
                painter = rememberAnimatedVectorPainter(shape.animation, atEnd),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.tint(dotColor),
                modifier =
                    Modifier.layout { measurable, _ ->
                        val shapeSizePx = animatedShapeSize.roundToPx()
                        val placeable =
                            measurable.measure(Constraints.fixed(shapeSizePx, shapeSizePx))

                        layout(animatedEntryWidth.roundToPx(), shapeHeight.roundToPx()) {
                            placeable.place(
                                ((animatedEntryWidth - animatedShapeSize) / 2f).roundToPx(),
                                ((shapeHeight - animatedShapeSize) / 2f).roundToPx(),
                            )
                        }
                    },
            )
        } else {
            Box(Modifier.size(shapeAnimations.shapeSize))
        }
    }
}

private sealed interface LoadableAnimation {
    data object NotLoaded : LoadableAnimation

    data class Loaded(val animation: AnimatedImageVector) : LoadableAnimation
}

/** Animated Vector Drawables used to render the pin input. */
private class ShapeAnimations(
    /** Width and height for all the animation images listed here. */
    val shapeSize: Dp,
    /** Transitions from the dot (●) to the circle (◦). Used for the hinting pin input only. */
    val dotToCircle: LoadableAnimation,
    /** Resource IDs for animations transitioning from nothing via a shape to the dot (●). */
    val shapes: List<Int>,
    /** Each of the animations transition from nothing via a shape to the dot (●). */
    private val shapesToDot: List<LoadableAnimation>? = null,
) {
    /**
     * Returns a transition from nothing via shape to the dot (●)., specific to the input position.
     */
    @Deprecated("Use getShapeResId when lazyLoadPinShapeAnimations is enabled")
    fun getShapeToDot(position: Int): LoadableAnimation {
        val list = shapesToDot ?: error("shapesToDot not initialized")
        return list[position.mod(list.size)]
    }

    /** Returns the animation resource ID specific to the input [position]. */
    fun getShapeResId(position: Int): Int {
        return shapes[position.mod(shapes.size)]
    }

    // spec: http://shortn/_DEhE3Xl2bi
    val dismissStaggerDelay = 33.milliseconds
    val inputShiftAnimationSpec = tween<Dp>(durationMillis = 250, easing = Easings.Standard)
    val deleteShapeSizeAnimationSpec =
        tween<Dp>(durationMillis = 200, easing = Easings.StandardDecelerate)
    val clearAllShapeSizeAnimationSpec = tween<Dp>(durationMillis = 450, easing = Easings.Legacy)
}

@Composable
private fun ContentScope.rememberShapeAnimations(pinShapes: PinShapeAdapter): ShapeAnimations {
    val dotToCircle: LoadableAnimation = rememberShapeAnimation(PinBouncerConstants.pinDotAvd)
    val shapesToDot: List<LoadableAnimation>? =
        if (!lazyLoadPinShapeAnimations()) {
            pinShapes.shapes.map { rememberShapeAnimation(it) }
        } else {
            null
        }
    val shapeSize = dimensionResource(R.dimen.password_shape_size)

    return remember(dotToCircle, pinShapes.shapes, shapesToDot, shapeSize) {
        ShapeAnimations(shapeSize, dotToCircle, pinShapes.shapes, shapesToDot)
    }
}

/**
 * Returns a [LoadableAnimation] for the given [resourceId].
 *
 * The returned animation will either be loaded or not loaded, depending on the current transition
 * state. If the transition into the bouncer has ended and the scene is idle, it will load the
 * animation (which is an expensive operation) and remember it until the resource ID changes or the
 * function leaves the composition.
 *
 * If the transition isn't idle yet (still transitioning), either a previously-loaded animation or
 * the [LoadableAnimation.NotLoaded] will be returned. Once the animation is loaded, it will
 * continue to be returned, even if a transition (to leave the bouncer) starts.
 */
@Composable
private fun ContentScope.rememberShapeAnimation(@DrawableRes resourceId: Int): LoadableAnimation {
    var loadableAnimation: LoadableAnimation by
        remember(resourceId) { mutableStateOf(LoadableAnimation.NotLoaded) }

    if (loadableAnimation is LoadableAnimation.NotLoaded && layoutState.isIdle()) {
        loadableAnimation =
            LoadableAnimation.Loaded(AnimatedImageVector.animatedVectorResource(resourceId))
    }

    return loadableAnimation
}

@Composable
private fun rememberShapeAnimation(@DrawableRes resourceId: Int): LoadableAnimation {
    val animation = AnimatedImageVector.animatedVectorResource(resourceId)
    return remember(animation) { LoadableAnimation.Loaded(animation) }
}

@Composable
private fun RequestFocus(focusRequester: FocusRequester, viewModel: PinBouncerViewModel) {
    val isPinInputFocusRequested = viewModel.isPinInputFocusRequested
    LaunchedEffect(isPinInputFocusRequested) {
        if (isPinInputFocusRequested) {
            focusRequester.requestFocus()
        }
    }
}
