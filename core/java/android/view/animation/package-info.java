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
 * <p>Provides classes that handle tweened animations.</p>
 * <p>Android provides two mechanisms
 *     that you can use to create simple animations: <strong>tweened
 *         animation</strong>, in which you tell Android to perform a series of simple
 *     transformations (position, size, rotation, and so on) to the content of a
 *     View; and <strong>frame-by-frame animation</strong>, which loads a series of Drawable resources
 *     one after the other. Both animation types can be used in any View object
 *     to provide simple rotating timers, activity icons, and other useful UI elements.
 *     Tweened animation is handled by this package (android.view.animation); frame-by-frame animation is
 *     handled by the {@link android.graphics.drawable.AnimationDrawable} class.
 *     </p>
 *
 * <p>For more information on creating tweened or frame-by-frame animations, read the discussion in the
 * <a href="{@docRoot}guide/topics/graphics/2d-graphics.html#tween-animation">2D Graphics</a>
 * Dev Guide.</p>
 */
package android.view.animation;
