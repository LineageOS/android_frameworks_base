/*
 * Copyright 2026 The Android Open Source Project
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
package android.util.function;

import android.annotation.SuppressLint;

/**
 * Represents a function that accepts a {@code long}-valued argument and an object-valued argument,
 * and produces a result.
 *
 * @param <T> the type of the object-valued argument
 * @param <R> the type of the result
 */
@SuppressLint("UnflaggedApi")
@FunctionalInterface
public interface LongObjFunction<T, R> {
    /**
     * Performs this operation on the given arguments.
     *
     * @param value the first input argument
     * @param t the second input argument
     * @return the operation result
     */
    @SuppressLint("UnflaggedApi")
    R apply(long value, T t);
}
