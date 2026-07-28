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

package com.android.server.am;

import java.lang.reflect.Field;

/**
 * Reflection utility class containing common helper methods used by Activity Manager mocking tests.
 */
final class AmReflectionUtils {
    private AmReflectionUtils() {
    }

    /**
     * Sets the value of a field on a target object using reflection.
     * Searches up the class hierarchy to locate the field if it is not declared directly on the
     * target's class.
     *
     * @param target    the target object containing the field
     * @param fieldName the name of the field to modify
     * @param value     the value to assign to the field
     * @throws RuntimeException if the field is not found or cannot be accessed
     */
    public static void setField(Object target, String fieldName, Object value) {
        Class<?> clazz = target.getClass();
        while (clazz != null) {
            try {
                Field field = clazz.getDeclaredField(fieldName);
                field.setAccessible(true);
                field.set(target, value);
                return;
            } catch (NoSuchFieldException e) {
                clazz = clazz.getSuperclass();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        throw new RuntimeException(new NoSuchFieldException(
                "Field " + fieldName + " not found on " + target.getClass()));
    }
}
