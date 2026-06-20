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
 * <p>Contains classes for accessing and publishing data on a device.  It includes three main
 * categories of APIs:</p>
 *
 * <ul>
 *   <dt>Content sharing ({@link android.content})</dt>
 *   <dd>For sharing content between application components. The most important classes are:
 *     <ul>
 *       <li>{@link android.content.ContentProvider} and {@link android.content.ContentResolver}
 *   for managing and publishing persistent data associated with an application.</li>
 *       <li>{@link android.content.Intent} and {@link android.content.IntentFilter}, for delivering
 *   structured messages between different application components&mdash;allowing components to initiate
 *   other components and return results.</li>
 *     </ul>
 *   </dd>
 *
 *   <dt>Package management ({@link android.content.pm})</dt>
 *   <dd>For accessing information about an Android package (an {@code .apk}), including information
 * about its activities, permissions, services, signatures, and providers. The most important class for
 * accessing this information is {@link android.content.pm.PackageManager}.</dd>
 *
 *   <dt>Resource management ({@link android.content.res})</dt>
 *   <dd>For retrieving resource data associated with an application, such as strings, drawables,
 * media, and device configuration details. The most important class for accessing this data is {@link
 * android.content.res.Resources}.</dd>
 * </ul>
 */
package android.content;
