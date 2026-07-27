/*
 *  Copyright (C) 2022 The Android Open Source Project
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 *
 */

package com.android.systemui.lifecycle

import android.annotation.SuppressLint
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import androidx.annotation.MainThread
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.Flags
import com.android.systemui.coroutines.newTracingContext
import com.android.systemui.util.Assert
import com.android.systemui.util.Compile
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/**
 * Runs the given [block] every time the [View] becomes attached (or immediately after calling this
 * function, if the view was already attached), automatically canceling the work when the `View`
 * becomes detached.
 *
 * Only use from the UI thread. (Unless you are sure that the view is freshly inflated and not
 * attached to a window, in which case you can pass `assertOnUiThread = false`.)
 *
 * When [block] is run, it is run in the context of a [ViewLifecycleOwner] which the caller can use
 * to launch jobs, with confidence that the jobs will be properly canceled when the view is
 * detached.
 *
 * The [block] may be run multiple times, running once per every time the view is attached. Each
 * time the block is run for a new attachment event, the [ViewLifecycleOwner] provided will be a
 * fresh one.
 *
 * @param coroutineContext An optional [CoroutineContext] to replace the dispatcher [block] is
 *   invoked on.
 * @param block The block of code that should be run when the view becomes attached. It can end up
 *   being invoked multiple times if the view is reattached after being detached.
 * @param assertOnUiThread In general, callers should always be on the UI thread. However, in some
 *   rare cases views are inflated on a background thread. If the caller knows that the view is
 *   freshly inflated, they can choose to skip this assertion.
 * @return A [DisposableHandle] to invoke when the caller of the function destroys its [View] and is
 *   no longer interested in the [block] being run the next time its attached. Calling this is not
 *   optional because it's the only way to make sure that the [View.OnAttachStateChangeListener]
 *   that this logic adds on the [View] is removed. Using this is not *thread-safe* and should only
 *   be used on the main thread.
 */
@MainThread
public fun View.repeatWhenAttached(
    coroutineContext: CoroutineContext = EmptyCoroutineContext,
    assertOnUiThread: Boolean = true,
    block: suspend LifecycleOwner.(View) -> Unit,
): DisposableHandle {
    val view = this
    if (assertOnUiThread) {
        view.assertOnUiThread()
    }
    // The suspend block will run on the app's main thread unless the caller supplies a different
    // dispatcher to use. We don't want it to run on the Dispatchers.Default thread pool as
    // default behavior. Instead, we want it to run on the view's UI thread since the user will
    // presumably want to call view methods that require being called from said UI thread.
    val lifecycleCoroutineContext = MAIN_DISPATCHER_SINGLETON + coroutineContext
    var lifecycleOwner: ViewLifecycleOwner? = null
    val onAttachListener =
        object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (assertOnUiThread) {
                    v.assertOnUiThread()
                }
                lifecycleOwner?.onDestroy()
                lifecycleOwner =
                    createLifecycleOwnerAndRun(
                        view = view,
                        coroutineContext = lifecycleCoroutineContext,
                        block = block,
                        useSeparateThreadUnsafe = !assertOnUiThread || view.isSeparateUiThread(),
                    )
            }

            override fun onViewDetachedFromWindow(v: View) {
                lifecycleOwner?.onDestroy()
                lifecycleOwner = null
            }
        }

    addOnAttachStateChangeListener(onAttachListener)
    if (view.isAttachedToWindow) {
        lifecycleOwner =
            createLifecycleOwnerAndRun(
                view = view,
                coroutineContext = lifecycleCoroutineContext,
                block = block,
                useSeparateThreadUnsafe = !assertOnUiThread || view.isSeparateUiThread(),
            )
    }

    return DisposableHandle {
        if (assertOnUiThread) {
            view.assertOnUiThread()
        }

        lifecycleOwner?.onDestroy()
        lifecycleOwner = null
        view.removeOnAttachStateChangeListener(onAttachListener)
    }
}

/**
 * Runs the given [block] of code in the context of a [ViewLifecycleOwner].
 *
 * @param coroutineContext the [CoroutineContext] used as the dispatcher [block] is invoked on
 * @param block The block of code that should be run
 * @param useSeparateThreadUnsafe In general, callers should always be on the main thread. However,
 *   in some cases, views are inflated on a separate thread. In these rare cases,
 *   useSeparateThreadUnsafe can be set to true to avoid main thread assertions within the
 *   [LifecycleRegistry].
 */
private fun createLifecycleOwnerAndRun(
    view: View,
    coroutineContext: CoroutineContext,
    block: suspend LifecycleOwner.(View) -> Unit,
    useSeparateThreadUnsafe: Boolean = false,
): ViewLifecycleOwner {
    return ViewLifecycleOwner(view, useSeparateThreadUnsafe, coroutineContext).apply {
        onCreate()
        if (useSeparateThreadUnsafe) {
            // androidx's lifecycleScope registers the lifecycle observer hardcoding the
            // Main.immediate dispatcher, so from a background thread the registration can be
            // delayed (e.g. while the main thread is busy). If the lifecycle turns to DESTROYED in
            // the meantime we lose the event and the scope is never cancelled, leaking the block
            // (see b/528692876). Launch on the owner's own [coroutineScope] instead.
            // TODO(b/505277472): change sysuiLifecycleScope to support separate threads directly.
            coroutineScope.launch { block(view) }
        } else {
            // TODO(b/370595466): Refactor to support installing CoroutineTracingContext on the
            //                    top-level CoroutineScope used as the lifecycleScope
            lifecycleScope.launch(context = coroutineContext) { block(view) }
        }
    }
}

/**
 * A [LifecycleOwner] for a [View] for exclusive use by the [repeatWhenAttached] extension function.
 *
 * The implementation requires the caller to call [onCreate] and [onDestroy] when the view is
 * attached to or detached from a view hierarchy. After [onCreate] and before [onDestroy] is called,
 * the implementation monitors window state in the following way
 * * If the window is not visible, we are in the [Lifecycle.State.CREATED] state
 * * If the window is visible but not focused, we are in the [Lifecycle.State.STARTED] state
 * * If the window is visible and focused, we are in the [Lifecycle.State.RESUMED] state
 *
 * Or in table format:
 * ```
 * ┌───────────────┬───────────────────┬──────────────┬─────────────────┐
 * │ View attached │ Window Visibility │ Window Focus │ Lifecycle State │
 * ├───────────────┼───────────────────┴──────────────┼─────────────────┤
 * │ Not attached  │                 Any              │       N/A       │
 * ├───────────────┼───────────────────┬──────────────┼─────────────────┤
 * │               │    Not visible    │     Any      │     CREATED     │
 * │               ├───────────────────┼──────────────┼─────────────────┤
 * │   Attached    │                   │   No focus   │     STARTED     │
 * │               │      Visible      ├──────────────┼─────────────────┤
 * │               │                   │  Has focus   │     RESUMED     │
 * └───────────────┴───────────────────┴──────────────┴─────────────────┘
 * ```
 */
public class ViewLifecycleOwner(
    private val view: View,
    private val useSeparateThreadUnsafe: Boolean = false,
    private val coroutineContext: CoroutineContext = EmptyCoroutineContext,
) : LifecycleOwner {

    /**
     * CoroutineScope bound to the thread that drives this owner, torn down deterministically in
     * [onDestroy] on that same thread.
     *
     * Needed because androidx's [lifecycleScope] registers its auto-cancel observer on the main
     * thread ([Dispatchers.Main.immediate]). For an owner driven off the main thread this races:
     * the observer registration can be delayed on the main thread while the [ON_DESTROY] event
     * arrives earlier, so the auto-cancel never fires and the block leaks (see b/528692876).
     */
    internal val coroutineScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + coroutineContext)
    }

    private val windowVisibleListener =
        ViewTreeObserver.OnWindowVisibilityChangeListener { updateState() }
    private val windowFocusListener = ViewTreeObserver.OnWindowFocusChangeListener { updateState() }

    private var observer: ViewTreeObserver? = null

    @SuppressLint("VisibleForTests") // required due to "createUnsafe" usage
    private val registry =
        if (useSeparateThreadUnsafe) {
            LifecycleRegistry.createUnsafe(this)
        } else {
            LifecycleRegistry(this)
        }

    public fun onCreate() {
        registry.currentState = Lifecycle.State.CREATED
        assert(observer == null)
        // ViewTreeObserver on a view actually changes whether the view is attached to Window or
        // not. This can cause a race where we attempt to deregister our listeners on the wrong
        // instance leading to memory leaks.
        observer =
            view.viewTreeObserver.apply {
                addOnWindowVisibilityChangeListener(windowVisibleListener)
                addOnWindowFocusChangeListener(windowFocusListener)
            }
        updateState()
    }

    public fun onDestroy() {
        assert(observer != null)
        observer?.apply {
            removeOnWindowVisibilityChangeListener(windowVisibleListener)
            removeOnWindowFocusChangeListener(windowFocusListener)
        }
        observer = null
        registry.currentState = Lifecycle.State.DESTROYED
        if (useSeparateThreadUnsafe) {
            // Cancel on the owner's own thread; see [coroutineScope] for why we don't rely on
            // lifecycleScope's main-bound auto-cancel.
            coroutineScope.cancel()
        }
    }

    public override val lifecycle: Lifecycle
        get() {
            return registry
        }

    private fun updateState() {
        registry.currentState =
            when {
                view.windowVisibility != View.VISIBLE -> Lifecycle.State.CREATED
                !view.hasWindowFocus() -> Lifecycle.State.STARTED
                else -> Lifecycle.State.RESUMED
            }
    }
}

/**
 * Runs the given [block] in a new coroutine when `this` [View]'s Window's [WindowLifecycleState] is
 * at least at [state] (or immediately after calling this function if the window is already at least
 * at [state]), automatically canceling the work when the window is no longer at least at that
 * state.
 *
 * [block] may be run multiple times, running once per every time this` [View]'s Window's
 * [WindowLifecycleState] becomes at least at [state].
 */
public suspend fun View.repeatOnWindowLifecycle(
    state: WindowLifecycleState,
    block: suspend CoroutineScope.() -> Unit,
): Nothing {
    when (state) {
        WindowLifecycleState.ATTACHED -> repeatWhenAttachedToWindow(block = block)
        WindowLifecycleState.VISIBLE -> repeatWhenWindowIsVisible(block)
        WindowLifecycleState.FOCUSED -> repeatWhenWindowHasFocus(block)
    }
}

/**
 * Runs the given [block] every time the [View] becomes attached (or immediately after calling this
 * function, if the view was already attached), automatically canceling the work when the view
 * becomes detached.
 *
 * Only use from the UI thread. (Unless you are sure that the view was added to the window from a
 * different thread, in which case you can pass `assertOnUiThread = false`.)
 *
 * [block] may be run multiple times, running once per every time the view is attached.
 */
@MainThread
public suspend fun View.repeatWhenAttachedToWindow(
    assertOnUiThread: Boolean = true,
    block: suspend CoroutineScope.() -> Unit,
): Nothing {
    if (assertOnUiThread) {
        assertOnUiThread()
    }
    isAttached.collectLatest { if (it) coroutineScope { block() } }
    awaitCancellation() // satisfies return type of Nothing
}

/**
 * Runs the given [block] every time the [Window] this [View] is attached to becomes visible (or
 * immediately after calling this function, if the window is already visible), automatically
 * canceling the work when the window becomes invisible.
 *
 * Only use from the main thread.
 *
 * [block] may be run multiple times, running once per every time the window becomes visible.
 */
@MainThread
public suspend fun View.repeatWhenWindowIsVisible(
    block: suspend CoroutineScope.() -> Unit
): Nothing {
    Assert.isMainThread()
    isWindowVisible.collectLatest { if (it) coroutineScope { block() } }
    awaitCancellation() // satisfies return type of Nothing
}

/**
 * Runs the given [block] every time the [Window] this [View] is attached to has focus (or
 * immediately after calling this function, if the window is already focused), automatically
 * canceling the work when the window loses focus.
 *
 * Only use from the main thread.
 *
 * [block] may be run multiple times, running once per every time the window is focused.
 */
@MainThread
public suspend fun View.repeatWhenWindowHasFocus(
    block: suspend CoroutineScope.() -> Unit
): Nothing {
    Assert.isMainThread()
    isWindowFocused.collectLatest { if (it) coroutineScope { block() } }
    awaitCancellation() // satisfies return type of Nothing
}

/** Lifecycle states for a [View]'s interaction with a [android.view.Window]. */
public enum class WindowLifecycleState {
    /** Indicates that the [View] is attached to a [android.view.Window]. */
    ATTACHED,
    /**
     * Indicates that the [View] is attached to a [android.view.Window], and the window is visible.
     */
    VISIBLE,
    /**
     * Indicates that the [View] is attached to a [android.view.Window], and the window is visible
     * and focused.
     */
    FOCUSED,
}

private fun View.assertOnUiThread() {
    val h = this.handler
    if (h != null) {
        check(Looper.myLooper() == h.looper) { "Expected to be called on the view's UI thread" }
    } else {
        Assert.isMainThread()
    }
}

private fun View.isSeparateUiThread(): Boolean {
    val h = this.handler
    return h != null && h.looper != Looper.getMainLooper()
}

private val View.isAttached
    get() = conflatedCallbackFlow {
        val onAttachListener =
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    Assert.isMainThread()
                    trySend(true)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    trySend(false)
                }
            }
        addOnAttachStateChangeListener(onAttachListener)
        trySend(isAttachedToWindow)
        awaitClose { removeOnAttachStateChangeListener(onAttachListener) }
    }

private val View.currentViewTreeObserver: Flow<ViewTreeObserver?>
    get() = isAttached.map { if (it) viewTreeObserver else null }

private val View.isWindowVisible
    get() =
        currentViewTreeObserver.flatMapLatestConflated { vto ->
            vto?.isWindowVisible?.onStart { emit(windowVisibility == View.VISIBLE) } ?: emptyFlow()
        }

private val View.isWindowFocused
    get() =
        currentViewTreeObserver.flatMapLatestConflated { vto ->
            vto?.isWindowFocused?.onStart { emit(hasWindowFocus()) } ?: emptyFlow()
        }

private val ViewTreeObserver.isWindowFocused
    get() = conflatedCallbackFlow {
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { trySend(it) }
        addOnWindowFocusChangeListener(listener)
        awaitClose { removeOnWindowFocusChangeListener(listener) }
    }

private val ViewTreeObserver.isWindowVisible
    get() = conflatedCallbackFlow {
        val listener =
            ViewTreeObserver.OnWindowVisibilityChangeListener { v -> trySend(v == View.VISIBLE) }
        addOnWindowVisibilityChangeListener(listener)
        awaitClose { removeOnWindowVisibilityChangeListener(listener) }
    }

/**
 * Even though there is only has one usage of `Dispatchers.Main` in this file, we cache it in a
 * top-level property so that we do not unnecessarily create new `CoroutineContext` objects for
 * tracing on each call to [repeatWhenAttached]. It is okay to reuse a single instance of the
 * tracing context because it is copied for its children.
 *
 * Also, ideally, we would use the injected `@Main CoroutineDispatcher`, but [repeatWhenAttached] is
 * an extension function, and plumbing dagger-injected instances for static usage has little
 * benefit.
 */
private val MAIN_DISPATCHER_SINGLETON by lazy {
    // If Dispatchers.Main has been replaced by a test dispatcher (e.g. via Dispatchers.setMain),
    // stay on Main to respect the test's clock/Looper.
    val mainName = Dispatchers.Main.javaClass.name
    val isTest =
        Compile.IS_DEBUG &&
            (mainName.contains("kotlinx.coroutines.test") || mainName.contains("Unconfined"))

    if (isTest || !Flags.useAndroidUiDispatcher()) {
        Dispatchers.Main
    } else {
        AndroidUiDispatcher.Main
    } + newTracingContext("RepeatWhenAttached")
}

/**
 * Calls [repeatOnLifecycle] if on the main thread, otherwise falls back to
 * [coroutineScope]. [repeatOnLifecycle] is not thread-safe and crashes when
 * observed from a non-main thread because it accesses [LifecycleRegistry]'s
 * non-thread-safe observer list.
 *
 * A plain [coroutineScope] is sufficient for [Lifecycle.State.CREATED] because
 * [ViewLifecycleOwner] never drops below CREATED while the view is attached —
 * it only transitions to DESTROYED on detach, at which point [repeatWhenAttached]
 * cancels the entire scope anyway. So the restart-on-reenter behavior of
 * [repeatOnLifecycle] is unreachable and [coroutineScope] provides identical
 * cancel-on-detach semantics.
 *
 * For [Lifecycle.State.STARTED], using [coroutineScope] means the block will
 * keep running even when the window becomes invisible (where [repeatOnLifecycle]
 * would cancel and restart it). This is an acceptable tradeoff since the
 * alternative is crashing on a background thread.
 *
 * [Lifecycle.State.RESUMED] is not supported off the main thread because the
 * block would silently lose restart-on-focus-change semantics, which is a more
 * meaningful behavioral difference.
 */
public suspend inline fun LifecycleOwner.repeatOnLifecycleIfOnMainThread(
    state: Lifecycle.State,
    crossinline block: suspend CoroutineScope.() -> Unit,
) {
    if (Looper.getMainLooper() == Looper.myLooper()) {
        repeatOnLifecycle(state) { block() }
    } else {
        check(state == Lifecycle.State.CREATED || state == Lifecycle.State.STARTED) {
            "repeatOnLifecycleIfOnMainThread called off the main thread with" +
                " state=$state. Only CREATED or STARTED are supported off the main thread."
        }
        coroutineScope { block() }
    }
}

private const val DEFAULT_TRACE_NAME = "repeatWhenAttached"
private const val CURRENT_CLASS_NAME = "com.android.systemui.lifecycle.RepeatWhenAttachedKt"
private const val JAVA_ADAPTER_CLASS_NAME = "com.android.systemui.util.kotlin.JavaAdapterKt"
