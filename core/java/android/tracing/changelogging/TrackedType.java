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

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.CLASS;

import android.annotation.Hide;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * Denotes that the annotated class/interface is a type tracked by the changelogging tool.
 * <p>
 * Tracked types can have tracked fields and can be part of a hierarchy of tracked types.
 * <p>
 * The changelogging tool generates code to:
 * <ul>
 * <li>Store changes to the tracked fields and/or parent class.</li>
 * <li>Ultimately write the changes to proto.</li>
 * </ul>
 * <p>
 * Example:
 * <pre>{@code
 *  @TrackedType
 *  class MyTrackedClass {
 *      @TrackedField(proto = MyProto.FIELD)
 *      int mField;
 *  }
 * }</pre>
 */
@Hide
@Retention(CLASS)
@Target({TYPE})
public @interface TrackedType {
    /**
     * The proto path used as the entry point for a polymorphic hierarchy.
     * <p>
     * Can be a single field ID or an array of IDs representing a path through nested messages.
     */
    long[] entryPointProto() default {};

    /**
     * The proto path to the parent class's proto representation, if this class extends
     * another tracked class.
     * <p>
     * Can be a single field ID or an array of IDs representing a path through nested messages.
     * <p>
     * Must be empty if {@link #isParentProtoInlined()} is true.
     */
    long[] parentProto() default {};

    /**
     * Specifies the proto path where the tracked object's identity hash
     * ({@link System#identityHashCode}) should be written.
     * <p>
     * Can be a single field ID or an array of IDs representing a path through nested messages.
     * <p>
     * If the path is empty (default), the identity hash is not written into the proto.
     */
    long[] identityHashProto() default {};

    /**
     * If true, indicates that the parent class's proto is inlined within this class's proto.
     */
    boolean isParentProtoInlined() default false;

    /**
     * If true, indicates that the annotated class/interface is part of a polymorphic hierarchy.
     */
    boolean isPolymorphic() default false;
}
