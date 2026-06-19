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
 * Contains classes to explore data returned through a content provider.
 * <p>
 * If you need to manage data in a private database, use the {@link
 * android.database.sqlite} classes. These classes are used to manage the {@link
 * android.database.Cursor} object returned from a content provider query. Databases
 * are usually created and opened with {@link android.content.Context#openOrCreateDatabase}
 * To make requests through
 * content providers, you can use the {@link android.content.ContentResolver
 * content.ContentResolver} class.
 * <p>All databases are stored on the device in <code>/data/data/&lt;package_name&gt;/databases</code>
 */
package android.database;
