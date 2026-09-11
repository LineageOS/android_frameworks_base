/**
 * Copyright (c) 2007, The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app;

import android.app.SearchableInfo;
import android.app.ISearchManagerCallback;
import android.app.IOnSearchEngineRoleAvailabilityChangedListener;
import android.content.ComponentName;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.UserHandle;

/** @hide */
interface ISearchManager {
   SearchableInfo getSearchableInfo(in ComponentName launchActivity);
   List<SearchableInfo> getSearchablesInGlobalSearch();
   List<ResolveInfo> getGlobalSearchActivities();
   @UnsupportedAppUsage
   ComponentName getGlobalSearchActivity();
   ComponentName getWebSearchActivity();
   void launchAssist(int userHandle, in Bundle args);
   @EnforcePermission("MANAGE_DEFAULT_SEARCH_ENGINE")
   void setSearchEngineRoleAvailable(boolean available, int userId);

   @EnforcePermission(anyOf = {"OBSERVE_ROLE_HOLDERS", "MANAGE_ROLE_HOLDERS"})
   boolean isSearchEngineRoleAvailable(int userId);

   @EnforcePermission("MANAGE_ROLE_HOLDERS")
   String getUserSetupSearchEngineRoleHolder(int userId);

   @EnforcePermission("MANAGE_DEFAULT_SEARCH_ENGINE")
   void setUserSetupSearchEngineRoleHolder(String packageName, int userId);

   @EnforcePermission(anyOf = {"OBSERVE_ROLE_HOLDERS", "MANAGE_ROLE_HOLDERS"})
   void addOnSearchEngineRoleAvailabilityChangedListener(in IOnSearchEngineRoleAvailabilityChangedListener listener, int userId);

   @EnforcePermission(anyOf = {"OBSERVE_ROLE_HOLDERS", "MANAGE_ROLE_HOLDERS"})
   void removeOnSearchEngineRoleAvailabilityChangedListener(in IOnSearchEngineRoleAvailabilityChangedListener listener, int userId);
}
