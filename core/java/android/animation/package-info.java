/*
 * Copyright (C) 2008 The Android Open Source Project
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

/**
 * <p>
 * These classes provide functionality for the property animation system, which allows you 
 * to animate object properties of any type. <code>int</code>, <code>float</code>, and hexadecimal
 * color values are supported by default. You can animate any other type by telling the system how
 * to calculate the values for that given type with a custom {@link android.animation.TypeEvaluator}.
 * </p>
 *
 * <p>For more information, see the
 * <a href="{@docRoot}guide/topics/graphics/prop-animation.html">Animation</a> guide.</p>
 * {@more}
 *
 * <p>
 * You can set many different types of interpolators (contained in {@link android.view.animation}),
 * specify {@link android.animation.Keyframe keyframes}, or group animations to play sequentially
 * or simultaneously (with {@link android.animation.AnimatorSet}) to further control your animation
 * behaviors.</p>
 */
package android.animation;
