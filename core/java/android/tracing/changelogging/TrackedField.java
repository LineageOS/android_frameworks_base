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
package android.tracing.changelogging;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.RetentionPolicy.CLASS;

import android.annotation.Hide;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * Denotes that the annotated field is tracked by the changelogging tool.
 * <p>
 * The changelogging tool instruments access to this field to detect mutations. It also generates
 * code to store these changes and ultimately write them to proto.
 * <p>
 * Example of tracking a simple field:
 * <pre>{@code
 *  class MyTrackedClass {
 *    @TrackedField(proto = WindowStateProto.SIMPLE_FIELD)
 *    int mSimpleField;
 *  }
 * }</pre>
 */
@Hide
@Retention(CLASS)
@Target({FIELD})
public @interface TrackedField {
    /**
     * Transformations that can be applied to tracked fields.
     */
    enum Transform {
        /**
         * No transformation is applied. The field value is tracked directly.
         */
        NONE,
        /**
         * Track the identity hash code of the object (via {@link System#identityHashCode}) instead
         * of the object itself. Used to log references to other objects.
         */
        IDENTITY_HASH,
    }

    /**
     * The proto path where this field should be logged/written.
     * <p>
     * Can be a single field ID or an array of IDs representing a path through nested messages.
     * <p>
     * Required unless {@link #isProtoInlined()} is true.
     */
    long[] proto() default {};

    /**
     * Specifies a transformation to apply to the field before logging/writing.
     */
    Transform transform() default Transform.NONE;

    /**
     * If true, indicates that this object's subfields are inlined within the parent proto, instead
     * of being enclosed in a dedicated proto message.
     * <p>
     * Inlined fields must be objects containing tracked subfields and cannot specify a
     * {@link #proto()} path.
     */
    boolean isProtoInlined() default false;
}
