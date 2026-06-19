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
 * Contains the SQLite database management
 * classes that an application would use to manage its own private database.
 * <p>
 * Applications use these classes to manage private databases. If creating a
 * content provider, you will probably have to use these classes to create and
 * manage your own database to store content. See <a
 * href="{@docRoot}guide/topics/providers/content-providers.html">Content Providers</a>
 * to learn the conventions for implementing a content provider. If you are working
 * with data sent to you by a provider, you do not use these SQLite classes, but
 * instead use the generic {@link android.database} classes.
 *
 * <p>The Android SDK and Android emulators both include the
 * <a href="{@docRoot}studio/command-line/sqlite3.html">sqlite3</a> command-line
 * database tool. On your development machine, run the tool from the
 * <code>platform-tools/</code> folder of your SDK. On the emulator, run the tool
 * with adb shell, for example, <code>adb shell sqlite3</code>.
 *
 * <p>The version of SQLite depends on the version of Android. In the past,
 *   SQLite upgrades have been delivered as part of a new API level, but more
 *   recently SQLite may be upgraded within an API level (as with API 34).
 *   Note that patch-level upgrades (e.g. from 3.44.0 to 3.44.3) are not
 *   reported here. If an Android release is not in the table, it uses the
 *   version of SQLite from the next-lower Android release that is listed.
 *   See the following table:
 * <table style="width:auto;">
 *   <tr><th>Android API</th><th>SQLite Version</th></tr>
 *   <tr><td>API 37</td><td>3.50</td></tr>
 *   <tr><td>API 36.1</td><td>3.50</td></tr>
 *   <tr><td>API 35</td><td>3.44</td></tr>
 *   <tr><td>API 34</td><td>3.42</td></tr>
 *   <tr><td>API 34</td><td>3.39</td></tr>
 *   <tr><td>API 33</td><td>3.32</td></tr>
 *   <tr><td>API 32</td><td>3.32</td></tr>
 *   <tr><td>API 31</td><td>3.32</td></tr>
 *   <tr><td>API 30</td><td>3.28</td></tr>
 *   <tr><td>API 28</td><td>3.22</td></tr>
 *   <tr><td>API 27</td><td>3.19</td></tr>
 *   <tr><td>API 26</td><td>3.18</td></tr>
 *   <tr><td>API 24</td><td>3.9</td></tr>
 *   <tr><td>API 21</td><td>3.8</td></tr>
 *   <tr><td>API 11</td><td>3.7</td></tr>
 *   <tr><td>API 8</td><td>3.6</td></tr>
 *   <tr><td>API 3</td><td>3.5</td></tr>
 *   <tr><td>API 1</td><td>3.4</td></tr>
 * </table>
 *
 * <p>Some device manufacturers include different versions of SQLite on their devices.
 *   There are two ways to programmatically determine the version number.
 *
 * <ul>
 *   <li>If available, use the sqlite3 tool, for example:
 *     <code>adb shell sqlite3 --version</code>.</li>
 *   <li>Create and query an in-memory database as shown in the following code sample:
 *     <pre>
 *     String query = "select sqlite_version() AS sqlite_version";
 *     SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(":memory:", null);
 *     Cursor cursor = db.rawQuery(query, null);
 *     String sqliteVersion = "";
 *     try {
 *         if (cursor.moveToNext()) {
 *             sqliteVersion = cursor.getString(0);
 *         }
 *     } finally {
 *         cursor.close();
 *     }</pre>
 *   </li>
 * </ul>
 */
package android.database.sqlite;
