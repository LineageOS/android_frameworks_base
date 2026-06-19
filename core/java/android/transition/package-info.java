/*
 * Copyright (C) 2012 The Android Open Source Project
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
 * <p>The classes in this package enable "scenes & transitions" functionality for
 * view hiearchies.</p>
 *
 * <p>A <b>Scene</b> is an encapsulation of the state of a view hierarchy,
 * including the views in that hierarchy and the various values (layout-related
 * and otherwise) that those views have. A scene can be defined by a layout hierarchy
 * directly or by code which sets up the scene dynamically as it is entered.</p>
 *
 * <p>A <b>Transition</b> is a mechanism to automatically animate changes that occur
 * when a new scene is entered. Some transition capabilities are automatic. That
 * is, entering a scene may cause animations to run which fade out views that
 * go away, changeBounds and resize existing views that change, and fade in views that
 * become visible. There are additional transitions that can animate other
 * attributes, such as color changes, and which can optionally be specified
 * to take place during particular scene changes. Finally, developers can
 * define their own Transition subclasses which monitor particular property
 * changes and which run custom animations when those properties change values.</p>
 *
 * <p><b>TransitionManager</b> is used to specify custom transitions for particular
 * scene changes, and to cause scene changes with specific transitions to
 * take place.</p>
 */
package android.transition;
