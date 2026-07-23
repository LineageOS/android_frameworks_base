/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.view.selectiontoolbar;

import android.graphics.Rect;
import android.os.LocaleList;
import android.view.selectiontoolbar.ISelectionToolbarClient;
import android.view.selectiontoolbar.SelectionToolbarRequest;
import android.view.selectiontoolbar.ToolbarMenuItem;
import java.util.List;

/**
 * @hide
 */
oneway interface ISelectionToolbarService {
    void openSession(in SelectionToolbarRequest request, in ISelectionToolbarClient client);
    void updateSession(in ISelectionToolbarClient client, boolean layoutRequired, in List<ToolbarMenuItem> menuItems, in Rect contentRect, int suggestedWidth, in Rect viewPortOnScreen);
    void hideSession(in ISelectionToolbarClient client);
    void closeSession(in ISelectionToolbarClient client);
    void selectTextSession(in ISelectionToolbarClient client, in CharSequence text, int start, int end, in LocaleList locales);
    void clearTextSelectionSession(in ISelectionToolbarClient client);
}
