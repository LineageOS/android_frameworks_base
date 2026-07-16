/*
 * Copyright (C) 2024 The Android Open Source Project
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

@file:Suppress("NOTHING_TO_INLINE", "SuspendCoroutine")
@file:OptIn(UnsafeKairosApi::class)

package com.android.systemui.kairos.util

import com.android.systemui.kairos.UnsafeKairosApi
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.RestrictsSuspension
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine

/** Represents a value that may or may not be present. */
@JvmInline
value class Maybe<out A>
private constructor(@property:UnsafeKairosApi @PublishedApi internal val _value: Any?) {

    @UnsafeKairosApi @PublishedApi internal object MissingValue

    companion object {
        /** Returns a [Maybe] containing [value]. */
        fun <A> present(value: A): Maybe<A> = Maybe(value)

        /** A [Maybe] that is not present. */
        val absent: Maybe<Nothing> = Maybe(MissingValue)
    }
}

/** Returns `true` if this [Maybe] value is [present][Maybe.present]. */
inline fun <A> Maybe<A>.isPresent(): Boolean = _value !== Maybe.MissingValue

/** Returns `true` if this [Maybe] value is [absent][Maybe.absent]. */
inline fun <A> Maybe<A>.isAbsent(): Boolean = !isPresent()

/** Runs [block] with the value present in this [Maybe], if any. */
inline fun <A> Maybe<A>.whenPresent(block: (A) -> Unit) {
    if (_value !== Maybe.MissingValue) {
        @Suppress("UNCHECKED_CAST") block(_value as A)
    }
}

/** Utilities to query [Maybe] instances from within a [maybe] block. */
@RestrictsSuspension
object MaybeScope {
    suspend operator fun <A> Maybe<A>.not(): A = suspendCoroutine { k ->
        whenPresent { k.resume(it) }
    }

    suspend inline fun guard(crossinline block: () -> Boolean): Unit = suspendCoroutine { k ->
        if (block()) k.resume(Unit)
    }
}

/**
 * Returns a [Maybe] value produced by evaluating [block].
 *
 * [block] can use its [MaybeScope] receiver to query other [Maybe] values, automatically cancelling
 * execution of [block] and producing [absent][Maybe.absent] when attempting to query a [Maybe] that
 * is not present.
 *
 * This can be used instead of Kotlin's built-in nullability (`?.` and `?:`) operators when dealing
 * with complex combinations of nullables:
 * ```
 * val aMaybe: Maybe<Any> = ...
 * val bMaybe: Maybe<Any> = ...
 * val result: String = maybe {
 *   val a = !aMaybe
 *   val b = !bMaybe
 *   "Got: $a and $b"
 * }
 * ```
 */
fun <A> maybe(block: suspend MaybeScope.() -> A): Maybe<A> {
    var maybeResult: Maybe<A> = maybeOf()
    val k =
        object : Continuation<A> {
            override val context: CoroutineContext = EmptyCoroutineContext

            override fun resumeWith(result: Result<A>) {
                maybeResult = result.map { maybeOf(it) }.getOrElse { maybeOf() }
            }
        }
    block.startCoroutine(MaybeScope, k)
    return maybeResult
}

/** Returns a [Maybe] containing this value if it is not `null`. */
inline fun <A> (A?).toMaybe(): Maybe<A> = maybe(this)

/** Returns a [Maybe] containing [value] if it is not `null`. */
inline fun <A> maybe(value: A?): Maybe<A> = value?.let { maybeOf(it) } ?: maybeOf()

/** Returns a [Maybe] that is absent. */
fun maybeOf(): Maybe<Nothing> = Maybe.absent

/** Returns a [Maybe] containing [value]. */
fun <A> maybeOf(value: A): Maybe<A> = Maybe.present(value)

/** Returns the value present in this [Maybe], or `null` if not present. */
inline fun <A> Maybe<A>.orNull(): A? = orElse(null)

/**
 * Returns a [Maybe] holding the result of applying [transform] to the value in the original
 * [Maybe].
 */
inline fun <A, B> Maybe<A>.map(transform: (A) -> B): Maybe<B> =
    if (_value === Maybe.MissingValue) {
        Maybe.absent
    } else {
        @Suppress("UNCHECKED_CAST") Maybe.present(transform(_value as A))
    }

/** Returns the result of applying [transform] to the value in the original [Maybe]. */
inline fun <A, B> Maybe<A>.flatMap(transform: (A) -> Maybe<B>): Maybe<B> =
    if (_value === Maybe.MissingValue) {
        Maybe.absent
    } else {
        @Suppress("UNCHECKED_CAST") transform(_value as A)
    }

/** Returns the value present in this [Maybe], or the result of [defaultValue] if not present. */
inline fun <A> Maybe<A>.orElseGet(defaultValue: () -> A): A =
    if (_value === Maybe.MissingValue) {
        defaultValue()
    } else {
        @Suppress("UNCHECKED_CAST")
        _value as A
    }

/**
 * Returns the value present in this [Maybe], or invokes [error] with the message returned from
 * [getMessage].
 */
inline fun <A> Maybe<A>.orError(getMessage: () -> Any): A = orElseGet { error(getMessage()) }

/** Returns the value present in this [Maybe], or [defaultValue] if not present. */
inline fun <A> Maybe<A>.orElse(defaultValue: A): A = orElseGet { defaultValue }

/**
 * Returns a [Maybe] that contains the present in the original [Maybe], only if it satisfies
 * [predicate].
 */
inline fun <A> Maybe<A>.filter(predicate: (A) -> Boolean): Maybe<A> =
    if (_value === Maybe.MissingValue) {
        this
    } else {
        @Suppress("UNCHECKED_CAST") if (predicate(_value as A)) this else Maybe.absent
    }

/** Returns a [List] containing all values that are present in this [Iterable]. */
fun <A> Iterable<Maybe<A>>.filterPresent(): List<A> = asSequence().filterPresent().toList()

/** Returns a [List] containing all values that are present in this [Sequence]. */
fun <A> Sequence<Maybe<A>>.filterPresent(): Sequence<A> =
    filter { it._value !== Maybe.MissingValue }
        .map {
            @Suppress("UNCHECKED_CAST")
            it._value as A
        }

// Align

/**
 * Returns a [Maybe] containing the result of applying the values present in the original [Maybe]
 * and other, applied to [transform] as a [These].
 */
inline fun <A, B, C> Maybe<A>.alignWith(other: Maybe<B>, transform: (These<A, B>) -> C): Maybe<C> =
    if (_value === Maybe.MissingValue) {
        if (other._value === Maybe.MissingValue) {
            Maybe.absent
        } else {
            @Suppress("UNCHECKED_CAST") maybeOf(transform(These.second(other._value as B)))
        }
    } else {
        @Suppress("UNCHECKED_CAST") val a = _value as A
        if (other._value === Maybe.MissingValue) {
            maybeOf(transform(These.first(a)))
        } else {
            @Suppress("UNCHECKED_CAST") maybeOf(transform(These.both(a, other._value as B)))
        }
    }

// Alt

/** Returns a [Maybe] containing the value present in the original [Maybe], or [other]. */
infix fun <A> Maybe<A>.orElseMaybe(other: Maybe<A>): Maybe<A> = orElseGetMaybe { other }

/**
 * Returns a [Maybe] containing the value present in the original [Maybe], or the result of [other].
 */
inline fun <A> Maybe<A>.orElseGetMaybe(other: () -> Maybe<A>): Maybe<A> =
    if (_value === Maybe.MissingValue) other() else this

// Apply

/**
 * Returns a [Maybe] containing the value present in [argMaybe] applied to the function present in
 * the original [Maybe].
 */
fun <A, B> Maybe<(A) -> B>.apply(argMaybe: Maybe<A>): Maybe<B> = flatMap { f ->
    argMaybe.map { a -> f(a) }
}

/**
 * Returns a [Maybe] containing the result of applying [transform] to the values present in the
 * original [Maybe] and [other].
 */
inline fun <A, B, C> Maybe<A>.zipWith(other: Maybe<B>, transform: (A, B) -> C) = flatMap { a ->
    other.map { b -> transform(a, b) }
}

// Bind

/**
 * Returns a [Maybe] containing the value present in the [Maybe] present in the original [Maybe].
 */
fun <A> Maybe<Maybe<A>>.flatten(): Maybe<A> = flatMap { it }

// Semigroup

/**
 * Returns a [Maybe] containing the result of applying the values present in the original [Maybe]
 * and other, applied to [transform].
 */
fun <A> Maybe<A>.mergeWith(other: Maybe<A>, transform: (A, A) -> A): Maybe<A> =
    alignWith(other) { it.merge(transform) }

/**
 * Returns a list containing only the present results of applying [transform] to each element in the
 * original iterable.
 */
inline fun <A, B> Iterable<A>.mapMaybe(transform: (A) -> Maybe<B>): List<B> = buildList {
    for (a in this@mapMaybe) {
        transform(a).whenPresent { add(it) }
    }
}

/**
 * Returns a sequence containing only the present results of applying [transform] to each element in
 * the original sequence.
 */
fun <A, B> Sequence<A>.mapMaybe(transform: (A) -> Maybe<B>): Sequence<B> =
    map(transform).filterPresent()

/**
 * Returns a map with values of only the present results of applying [transform] to each entry in
 * the original map.
 */
inline fun <K, A, B> Map<K, A>.mapMaybeValues(transform: (Map.Entry<K, A>) -> Maybe<B>): Map<K, B> =
    buildMap {
        for (entry in this@mapMaybeValues) {
            transform(entry).whenPresent { put(entry.key, it) }
        }
    }

/** Returns a map with all non-present values filtered out. */
fun <K, A> Map<K, Maybe<A>>.filterPresentValues(): Map<K, A> =
    asSequence().mapMaybe { (key, mValue) -> mValue.map { key to it } }.toMap()

/**
 * Returns a pair of [Maybes][Maybe] that contain the [Pair.first] and [Pair.second] values present
 * in the original [Maybe].
 */
fun <A, B> Maybe<Pair<A, B>>.splitPair(): Pair<Maybe<A>, Maybe<B>> =
    map { it.first } to map { it.second }

/** Returns the value associated with [key] in this map as a [Maybe]. */
fun <K, V> Map<K, V>.getMaybe(key: K): Maybe<V> {
    val value = get(key)
    if (value == null && !containsKey(key)) {
        return maybeOf()
    } else {
        @Suppress("UNCHECKED_CAST")
        return maybeOf(value as V)
    }
}
