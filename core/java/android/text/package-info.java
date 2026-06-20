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
 * <p>Provides classes used to render or track text and text spans on the screen.</p>
 * <p>You can use these classes to design your own widgets that manage text, 
 * to handle arbitrary text spans for changes, or to handle drawing yourself 
 * for an existing widget.</p>
 * <p>The Span&hellip; interfaces and classes are used to create or manage spans of 
 * text in a View item. You can use these to style the text or background, or to
 * listen for changes. If creating your own widget, extend DynamicLayout, to manages 
 * the actual wrapping and drawing of your text.  
 */
package android.text;
