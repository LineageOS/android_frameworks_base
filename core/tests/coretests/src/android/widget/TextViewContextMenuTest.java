/*
 * Copyright (C) 2023 The Android Open Source Project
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

package android.widget;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyChar;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.app.PendingIntent;
import android.app.RemoteAction;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.TestableContext;
import android.text.Selection;
import android.text.Spannable;
import android.view.ActionMode;
import android.view.ContextMenu;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.textclassifier.TextClassification;
import android.view.textclassifier.TextClassifier;
import android.view.textclassifier.TextSelection;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.verification.VerificationMode;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * TextViewTest tests {@link TextView}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class TextViewContextMenuTest {
    private static final String INTENT_ACTION_MOCK_ACTION_TEXT_CLASSIFICATION =
            "android.text.coretest.textclassifiation";
    private static final String ACTION_TITLE = "ACTION_TITLE";
    private static final String ACTION_DESCRIPTION = "ACTION_DESCRIPTION";

    // Setup MenuItem mock with chaining.
    private MenuItem newMockMenuItem() {
        MenuItem mockItem = mock(MenuItem.class);
        when(mockItem.setAlphabeticShortcut(anyChar())).thenReturn(mockItem);
        when(mockItem.setAlphabeticShortcut(anyChar(), anyInt())).thenReturn(mockItem);
        when(mockItem.setOnMenuItemClickListener(any())).thenReturn(mockItem);
        when(mockItem.setEnabled(anyBoolean())).thenReturn(mockItem);
        when(mockItem.setIcon(any())).thenReturn(mockItem);
        when(mockItem.setIntent(any())).thenReturn(mockItem);
        when(mockItem.setContentDescription(any())).thenReturn(mockItem);
        return mockItem;
    }

    private RemoteAction createRemoteAction(Context context) {
        Intent intent = new Intent(INTENT_ACTION_MOCK_ACTION_TEXT_CLASSIFICATION)
                .setPackage(context.getPackageName());
        PendingIntent pIntent = PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_MUTABLE);
        return new RemoteAction(
                Icon.createWithResource(context, android.R.drawable.btn_star),
                ACTION_TITLE, ACTION_DESCRIPTION, pIntent);
    }

    private SelectionActionModeHelper mMockHelper;

    @ClassRule public static final SetFlagsRule.ClassRule SET_FLAGS_CLASS_RULE =
            new SetFlagsRule.ClassRule();
    @Rule public final SetFlagsRule mSetFlagsRule = SET_FLAGS_CLASS_RULE.createSetFlagsRule();
    @Rule public final TestableContext mContext =
            spy(new TestableContext(getInstrumentation().getContext()));
    private @Mock PackageManager mPackageManager;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);
        mMockHelper = mock(SelectionActionModeHelper.class);
        mContext.setMockPackageManager(mPackageManager);
    }

    @Test
    public void testNoMenuInteraction_noTextClassification() {
        when(mMockHelper.getTextClassification()).thenReturn(null);
        ContextMenu menu = mock(ContextMenu.class);
        EditText et = new EditText(mContext);
        Editor.AssistantCallbackHelper cbh =
                et.getEditorForTesting().new AssistantCallbackHelper(mMockHelper);
        cbh.updateAssistMenuItems(menu, null);
        verifyNoMoreInteractions(menu);
    }

    @Test
    public void testAddMenuForTextClassification() {
        // Setup
        RemoteAction action = createRemoteAction(mContext);
        TextClassification classification = new TextClassification.Builder()
                .addAction(action).build();
        when(mMockHelper.getTextClassification()).thenReturn(classification);

        ContextMenu menu = mock(ContextMenu.class);
        MenuItem mockMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), anyInt(), anyInt(), any())).thenReturn(mockMenuItem);

        // Execute
        EditText et = new EditText(mContext);
        Editor.AssistantCallbackHelper cbh =
                et.getEditorForTesting().new AssistantCallbackHelper(mMockHelper);
        cbh.updateAssistMenuItems(menu, null);

        // Verify
        ArgumentCaptor<Integer> idCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<CharSequence> titleCaptor = ArgumentCaptor.forClass(CharSequence.class);

        verify(menu, times(1)).add(anyInt(), idCaptor.capture(), anyInt(), titleCaptor.capture());

        assertThat(idCaptor.getValue()).isEqualTo(TextView.ID_ASSIST);
        assertThat(titleCaptor.getValue().toString()).isEqualTo(ACTION_TITLE);
        verify(mockMenuItem, times(1)).setContentDescription(eq(ACTION_DESCRIPTION));
    }

    @Test
    public void testAddMenuForLegacyTextClassification() {
        // Setup
        Intent intent = new Intent(INTENT_ACTION_MOCK_ACTION_TEXT_CLASSIFICATION)
                .setPackage(mContext.getPackageName());
        TextClassification classification = new TextClassification.Builder()
                .setIcon(mContext.getResources().getDrawable(android.R.drawable.star_on))
                .setLabel(ACTION_TITLE)
                .setIntent(intent)
                .build();
        when(mMockHelper.getTextClassification()).thenReturn(classification);

        ContextMenu menu = mock(ContextMenu.class);
        MenuItem mockMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), anyInt(), anyInt(), any())).thenReturn(mockMenuItem);

        // Execute
        EditText et = new EditText(mContext);
        Editor.AssistantCallbackHelper cbh =
                et.getEditorForTesting().new AssistantCallbackHelper(mMockHelper);
        cbh.updateAssistMenuItems(menu, null);

        // Verify
        ArgumentCaptor<Integer> idCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<CharSequence> titleCaptor = ArgumentCaptor.forClass(CharSequence.class);

        verify(menu, times(1)).add(anyInt(), idCaptor.capture(), anyInt(), titleCaptor.capture());

        assertThat(idCaptor.getValue()).isEqualTo(TextView.ID_ASSIST);
        assertThat(titleCaptor.getValue().toString()).isEqualTo(ACTION_TITLE);
    }

    @Test
    public void testAdjustIconSpaces() {
        GradientDrawable gd = new GradientDrawable();
        gd.setSize(128, 256);

        // Setup mocks
        ContextMenu menu = mock(ContextMenu.class);

        MenuItem mockIconMenu = newMockMenuItem();
        when(mockIconMenu.getIcon()).thenReturn(gd);

        MenuItem mockNoIconMenu = newMockMenuItem();
        when(mockNoIconMenu.getIcon()).thenReturn(null);

        MenuItem mockNoIconMenu2 = newMockMenuItem();
        when(mockNoIconMenu2.getIcon()).thenReturn(null);

        when(menu.size()).thenReturn(3);
        when(menu.getItem(0)).thenReturn(mockIconMenu);
        when(menu.getItem(1)).thenReturn(mockNoIconMenu);
        when(menu.getItem(2)).thenReturn(mockNoIconMenu2);

        // Execute the test method
        EditText et = new EditText(mContext);
        Editor editor = et.getEditorForTesting();
        editor.adjustIconSpacing(menu);

        // Verify
        ArgumentCaptor<Drawable> drawableCaptor = ArgumentCaptor.forClass(Drawable.class);
        verify(mockNoIconMenu).setIcon(drawableCaptor.capture());

        Drawable paddingDrawable = drawableCaptor.getValue();
        assertThat(paddingDrawable).isNotNull();
        assertThat(paddingDrawable.getIntrinsicWidth()).isEqualTo(128);
        assertThat(paddingDrawable.getIntrinsicHeight()).isEqualTo(256);

        ArgumentCaptor<Drawable> drawableCaptor2 = ArgumentCaptor.forClass(Drawable.class);
        verify(mockNoIconMenu2).setIcon(drawableCaptor2.capture());

        Drawable paddingDrawable2 = drawableCaptor2.getValue();
        assertThat(paddingDrawable2).isSameInstanceAs(paddingDrawable);
    }

    @Test
    public void testAdjustIconSpacesNoIconCase() {
        // Setup mocks
        ContextMenu menu = mock(ContextMenu.class);

        MenuItem mockNoIconMenu = newMockMenuItem();
        when(mockNoIconMenu.getIcon()).thenReturn(null);

        MenuItem mockNoIconMenu2 = newMockMenuItem();
        when(mockNoIconMenu2.getIcon()).thenReturn(null);

        when(menu.size()).thenReturn(2);
        when(menu.getItem(0)).thenReturn(mockNoIconMenu);
        when(menu.getItem(1)).thenReturn(mockNoIconMenu2);

        // Execute the test method
        EditText et = new EditText(mContext);
        Editor editor = et.getEditorForTesting();
        editor.adjustIconSpacing(menu);

        // Verify
        verify(mockNoIconMenu, times(0)).setIcon(any());
        verify(mockNoIconMenu2, times(0)).setIcon(any());
    }

    private interface EditTextSetup {
        void run(EditText et);
    }

    private void verifyMenuItemNotAdded(EditTextSetup setup, int id, VerificationMode times) {
        ContextMenu menu = mock(ContextMenu.class);
        MenuItem mockMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(mockMenuItem);
        EditText et = spy(new EditText(mContext));
        setup.run(et);
        Editor editor = new Editor(et);
        editor.setTextContextMenuItems(menu);
        verify(menu, times).add(anyInt(), eq(id), anyInt(), anyInt());
    }

    @Test
    public void testContextMenuUndoNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canUndo(),
                TextView.ID_UNDO, never());
    }

    @Test
    public void testContextMenuUndoAddedWhenAvailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(true).when(spy).canUndo(), TextView.ID_UNDO,
                times(1));
    }

    @Test
    public void testContextMenuRedoNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canRedo(), TextView.ID_REDO,
                never());
    }

    @Test
    public void testContextMenuRedoAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(true).when(spy).canRedo(), TextView.ID_REDO,
                times(1));
    }

    @Test
    public void testContextMenuCutNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canCut(), TextView.ID_CUT,
                never());
    }

    @Test
    public void testContextMenuCutAddedWhenAvailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(true).when(spy).canCut(), TextView.ID_CUT,
                times(1));
    }

    @Test
    public void testContextMenuCopyNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canCopy(), TextView.ID_COPY,
                never());
    }

    @Test
    public void testContextMenuCopyAddedWhenAvailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(true).when(spy).canCopy(), TextView.ID_COPY,
                times(1));
    }

    @Test
    public void testContextMenuPasteNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canPaste(), TextView.ID_PASTE,
                never());
    }

    @Test
    public void testContextMenuPasteAddedWhenAvailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(true).when(spy).canPaste(), TextView.ID_PASTE,
                times(1));
    }

    @Test
    public void testContextMenuPasteAsPlaintextNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canPasteAsPlainText(),
                        TextView.ID_PASTE_AS_PLAIN_TEXT, never());
    }

    @Test
    public void testContextMenuPasteAsPlaintextAddedWhenAvailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(true).when(spy).canPasteAsPlainText(),
                        TextView.ID_PASTE_AS_PLAIN_TEXT, times(1));
    }

    @Test
    public void testContextMenuSelectAllNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canSelectAllText(),
                        TextView.ID_SELECT_ALL, never());
    }

    @Test
    public void testContextMenuSelectAllAddedWhenAvailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(true).when(spy).canSelectAllText(),
                        TextView.ID_SELECT_ALL, times(1));
    }

    @Test
    public void testContextMenuShareNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canShare(), TextView.ID_SHARE,
                never());
    }

    @Test
    public void testContextMenuShareAddedWhenAvailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(true).when(spy).canShare(), TextView.ID_SHARE,
                times(1));
    }

    @Test
    public void testContextMenuAutofillNotAddedWhenUnavailable() {
        verifyMenuItemNotAdded((spy) -> doReturn(false).when(spy).canRequestAutofill(),
                TextView.ID_AUTOFILL, never());
    }

    @Test
    public void testContextMenuAutofillNotAddedWhenUnavailableBecauseTextSelected() {
        verifyMenuItemNotAdded((spy) -> {
            doReturn(true).when(spy).canRequestAutofill();
            doReturn("test").when(spy).getSelectedText();
        }, TextView.ID_AUTOFILL, never());
    }

    private ResolveInfo createFakeResolveInfo() {
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.activityInfo = new ActivityInfo();
        resolveInfo.activityInfo.applicationInfo = new ApplicationInfo();
        resolveInfo.activityInfo.applicationInfo.packageName = "com.example.fake";
        resolveInfo.activityInfo.name = "FakeActivity";
        return resolveInfo;
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotAddedWhenNoTextSelected() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("");
                },
                android.R.id.lookUpText,
                never());
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotAddedWhenTextIsBlank() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("   ");
                    et.onTextContextMenuItem(TextView.ID_SELECT_ALL);
                },
                android.R.id.lookUpText,
                never());
    }


    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotAddedWhenNoIntentHandlers() {
        doReturn(true).when(mContext).canStartActivityForResult();

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("test");
                    et.onTextContextMenuItem(TextView.ID_SELECT_ALL);
                },
                android.R.id.lookUpText,
                never());
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemVisibleWhenAvailable() {
        doReturn(true).when(mContext).canStartActivityForResult();
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        when(mPackageManager.resolveActivity(intentCaptor.capture(), anyInt()))
                .thenReturn(createFakeResolveInfo());

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("test");
                    et.onTextContextMenuItem(TextView.ID_SELECT_ALL);
                },
                android.R.id.lookUpText,
                times(1));

        verify(mPackageManager, times(1)).resolveActivity(any(Intent.class), anyInt());
        Intent capturedIntent = intentCaptor.getValue();
        assertThat(capturedIntent.getAction()).isEqualTo(Intent.ACTION_LOOK_UP_TEXT);
        assertThat(capturedIntent.getType()).isEqualTo("text/plain");
        assertThat(capturedIntent.getPackage()).isNull();
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemStartsActivityWithIntent() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt()))
                .thenReturn(createFakeResolveInfo());
        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        doNothing().when(mContext).startActivity(any());

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("test");
                    et.onTextContextMenuItem(TextView.ID_SELECT_ALL);

                    et.onTextContextMenuItem(android.R.id.lookUpText);
                },
                android.R.id.lookUpText,
                times(1));

        verify(mContext).startActivity(intentCaptor.capture());
        Intent capturedIntent = intentCaptor.getValue();
        assertThat(capturedIntent.getAction()).isEqualTo(Intent.ACTION_LOOK_UP_TEXT);
        assertThat(capturedIntent.getType()).isEqualTo("text/plain");
        assertThat(capturedIntent.getPackage()).isNull();
        assertThat(capturedIntent.getStringExtra(Intent.EXTRA_TEXT)).isEqualTo("test");
    }

    @Test
    @DisableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotAddedWhenFlagDisabled() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("test");
                    et.onTextContextMenuItem(TextView.ID_SELECT_ALL);
                },
                android.R.id.lookUpText,
                never());
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotAddedWhenDeviceNotProvisioned() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("test");
                    et.onTextContextMenuItem(TextView.ID_SELECT_ALL);
                    doReturn(false).when(et).isDeviceProvisioned();
                },
                android.R.id.lookUpText,
                never());
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotAddedWhenCanNotStartActivity() {
        doReturn(false).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("test");
                    et.onTextContextMenuItem(TextView.ID_SELECT_ALL);
                },
                android.R.id.lookUpText,
                never());
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotAddedForPassword() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        verifyMenuItemNotAdded(
                (et) -> {
                    et.setTextIsSelectable(true);
                    et.setText("test");
                    et.setTransformationMethod(
                            android.text.method.PasswordTransformationMethod.getInstance());
                    et.onTextContextMenuItem(TextView.ID_SELECT_ALL);
                },
                android.R.id.lookUpText,
                never());
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemVisibleInActionMode() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test");
        et.onTextContextMenuItem(TextView.ID_SELECT_ALL);

        ArgumentCaptor<ActionMode.Callback> callbackCaptor =
                ArgumentCaptor.forClass(ActionMode.Callback.class);
        doReturn(mock(ActionMode.class))
                .when(et)
                .startActionMode(callbackCaptor.capture(), anyInt());

        Editor editor = et.getEditorForTesting();
        editor.startActionModeInternal(Editor.TextActionMode.SELECTION);

        ActionMode.Callback capturedCallback = callbackCaptor.getValue();
        assertThat(capturedCallback).isNotNull();

        ActionMode mode = mock(ActionMode.class);
        Menu menu = mock(Menu.class);
        MenuItem mockMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(mockMenuItem);

        capturedCallback.onCreateActionMode(mode, menu);

        verify(menu, times(1)).add(anyInt(), eq(android.R.id.lookUpText), anyInt(), anyInt());
    }

    @Test
    @DisableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotVisibleInActionModeWhenFlagDisabled() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test");
        et.onTextContextMenuItem(TextView.ID_SELECT_ALL);

        ArgumentCaptor<ActionMode.Callback> callbackCaptor =
                ArgumentCaptor.forClass(ActionMode.Callback.class);
        doReturn(mock(ActionMode.class))
                .when(et)
                .startActionMode(callbackCaptor.capture(), anyInt());

        Editor editor = et.getEditorForTesting();
        editor.startActionModeInternal(Editor.TextActionMode.SELECTION);

        ActionMode.Callback capturedCallback = callbackCaptor.getValue();
        assertThat(capturedCallback).isNotNull();

        ActionMode mode = mock(ActionMode.class);
        Menu menu = mock(Menu.class);
        MenuItem mockMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(mockMenuItem);

        capturedCallback.onCreateActionMode(mode, menu);

        verify(menu, never()).add(anyInt(), eq(android.R.id.lookUpText), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemNotVisibleInActionModeForPassword() {
        doReturn(true).when(mContext).canStartActivityForResult();
        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(createFakeResolveInfo());

        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test");
        et.setTransformationMethod(
                android.text.method.PasswordTransformationMethod.getInstance());
        et.onTextContextMenuItem(TextView.ID_SELECT_ALL);

        ArgumentCaptor<ActionMode.Callback> callbackCaptor =
                ArgumentCaptor.forClass(ActionMode.Callback.class);
        doReturn(mock(ActionMode.class))
                .when(et)
                .startActionMode(callbackCaptor.capture(), anyInt());

        Editor editor = et.getEditorForTesting();
        editor.startActionModeInternal(Editor.TextActionMode.SELECTION);

        ActionMode.Callback capturedCallback = callbackCaptor.getValue();
        assertThat(capturedCallback).isNotNull();

        ActionMode mode = mock(ActionMode.class);
        Menu menu = mock(Menu.class);
        MenuItem mockMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(mockMenuItem);

        capturedCallback.onCreateActionMode(mode, menu);

        verify(menu, never()).add(anyInt(), eq(android.R.id.lookUpText), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemUsesDynamicIcon() {
        doReturn(true).when(mContext).canStartActivityForResult();

        ResolveInfo resolveInfo = spy(createFakeResolveInfo());
        resolveInfo.activityInfo.packageName = "com.example.fake";
        Drawable mockIcon = mock(Drawable.class);
        doReturn(mockIcon).when(resolveInfo).loadIcon(any());

        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(resolveInfo);

        ContextMenu menu = mock(ContextMenu.class);
        MenuItem mockDefaultMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(mockDefaultMenuItem);

        MenuItem mockLookUpMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), eq(android.R.id.lookUpText), anyInt(), anyInt()))
                .thenReturn(mockLookUpMenuItem);

        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test");
        et.onTextContextMenuItem(TextView.ID_SELECT_ALL);

        Editor editor = new Editor(et);
        editor.setTextContextMenuItems(menu);

        verify(menu, times(1)).add(anyInt(), eq(android.R.id.lookUpText), anyInt(), anyInt());
        verify(mockLookUpMenuItem).setIcon(mockIcon);
    }

    @Test
    @EnableFlags(android.widget.flags.Flags.FLAG_ENABLE_CONTEXT_MENU_LOOK_UP)
    public void testLookUpMenuItemUsesFallbackIconWhenResolverActivity() {
        doReturn(true).when(mContext).canStartActivityForResult();

        ResolveInfo resolveInfo = spy(createFakeResolveInfo());
        resolveInfo.activityInfo.packageName = "android";

        when(mPackageManager.resolveActivity(any(), anyInt())).thenReturn(resolveInfo);

        ContextMenu menu = mock(ContextMenu.class);
        MenuItem mockDefaultMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(mockDefaultMenuItem);

        MenuItem mockLookUpMenuItem = newMockMenuItem();
        when(menu.add(anyInt(), eq(android.R.id.lookUpText), anyInt(), anyInt()))
                .thenReturn(mockLookUpMenuItem);

        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test");
        et.onTextContextMenuItem(TextView.ID_SELECT_ALL);

        Editor editor = new Editor(et);
        editor.setTextContextMenuItems(menu);

        verify(menu, times(1)).add(anyInt(), eq(android.R.id.lookUpText), anyInt(), anyInt());
        verify(resolveInfo, never()).loadIcon(any());
        verify(mockLookUpMenuItem).setIcon(any());
    }

    @Test
    @EnableFlags({
            android.permission.flags.Flags.FLAG_SYSTEM_SELECTION_TOOLBAR_SESSION_ENABLED,
            android.view.flags.Flags.FLAG_FORWARD_TEXT_SELECTION_TO_SYSTEMUI
    })
    public void testUpdateActionModeTextSelection_forwardsSelection_whenFlagEnabled() {
        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test text");
        // Select "text" (start=5, end=9)
        et.setSelection(5, 9);

        ActionMode mockActionMode = mock(ActionMode.class);
        ArgumentCaptor<ActionMode.Callback> callbackCaptor =
                ArgumentCaptor.forClass(ActionMode.Callback.class);
        doReturn(mockActionMode)
                .when(et)
                .startActionMode(callbackCaptor.capture(), anyInt());

        Editor editor = et.getEditorForTesting();
        editor.startActionModeInternal(Editor.TextActionMode.SELECTION);

        // Act
        callbackCaptor.getValue().onPrepareActionMode(
                mockActionMode, mock(android.view.Menu.class));

        // Assert
        verify(mockActionMode).setTextSelection(
                eq("test text"),
                eq(5),
                eq(9),
                eq(et.getTextLocales())
        );
    }

    @Test
    @DisableFlags(android.view.flags.Flags.FLAG_FORWARD_TEXT_SELECTION_TO_SYSTEMUI)
    public void testUpdateActionModeTextSelection_doesNotForwardSelection_whenFlagDisabled() {
        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test text");
        et.setSelection(5, 9);

        ActionMode mockActionMode = mock(ActionMode.class);
        ArgumentCaptor<ActionMode.Callback> callbackCaptor =
                ArgumentCaptor.forClass(ActionMode.Callback.class);
        doReturn(mockActionMode)
                .when(et)
                .startActionMode(callbackCaptor.capture(), anyInt());

        Editor editor = et.getEditorForTesting();
        editor.startActionModeInternal(Editor.TextActionMode.SELECTION);

        // Act
        callbackCaptor.getValue().onPrepareActionMode(
                mockActionMode, mock(android.view.Menu.class));

        // Assert
        verify(mockActionMode, never()).setTextSelection(any(), anyInt(), anyInt(), any());
    }

    @Test
    @EnableFlags({
            android.permission.flags.Flags.FLAG_SYSTEM_SELECTION_TOOLBAR_SESSION_ENABLED,
            android.view.flags.Flags.FLAG_FORWARD_TEXT_SELECTION_TO_SYSTEMUI
    })
    public void testDestroyActionMode_clearsSelection_whenFlagEnabled() {
        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test");

        ActionMode mockActionMode = mock(ActionMode.class);
        ArgumentCaptor<ActionMode.Callback> callbackCaptor =
                ArgumentCaptor.forClass(ActionMode.Callback.class);
        doReturn(mockActionMode)
                .when(et)
                .startActionMode(callbackCaptor.capture(), anyInt());

        Editor editor = et.getEditorForTesting();
        editor.startActionModeInternal(Editor.TextActionMode.SELECTION);

        // Act
        callbackCaptor.getValue().onDestroyActionMode(mockActionMode);

        // Assert
        verify(mockActionMode).clearTextSelection();
    }

    @Test
    public void testStartSelectionActionModeAsync_classifyOnly_whenAdjustSelectionFalse()
            throws InterruptedException {
        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test text");
        et.setSelection(0, 4);

        TextClassifier mockTextClassifier = mock(TextClassifier.class);
        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(invocation -> {
            latch.countDown();
            return new TextClassification.Builder().build();
        })
                .when(mockTextClassifier)
                .classifyText(any(TextClassification.Request.class));
        et.setTextClassifier(mockTextClassifier);

        Editor editor = et.getEditorForTesting();
        editor.startSelectionActionModeAsync(false /* adjustSelection */);
        latch.await(5, TimeUnit.SECONDS);

        verify(mockTextClassifier, never()).suggestSelection(any());
        verify(mockTextClassifier).classifyText(any());
    }

    @Test
    public void testStartSelectionActionModeAsync_adjustsSelection_whenAdjustSelectionTrue()
            throws InterruptedException {
        EditText et = spy(new EditText(mContext));
        et.setTextIsSelectable(true);
        et.setText("test text");
        et.setSelection(0, 4);

        TextClassifier mockTextClassifier = mock(TextClassifier.class);
        ArgumentCaptor<TextSelection.Request> requestCaptor =
                ArgumentCaptor.forClass(TextSelection.Request.class);
        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(invocation -> {
            latch.countDown();
            return new TextSelection.Builder(0, 4).build();
        })
                .when(mockTextClassifier)
                .suggestSelection(requestCaptor.capture());
        et.setTextClassifier(mockTextClassifier);

        Editor editor = et.getEditorForTesting();
        editor.startSelectionActionModeAsync(true /* adjustSelection */);
        latch.await(5, TimeUnit.SECONDS);

        verify(mockTextClassifier).suggestSelection(any());
        verify(mockTextClassifier).classifyText(any());
    }

    @Test
    @EnableFlags({android.permission.flags.Flags.FLAG_SYSTEM_SELECTION_TOOLBAR_SESSION_ENABLED,
            android.view.flags.Flags.FLAG_FORWARD_TEXT_SELECTION_TO_SYSTEMUI})
    public void testCustomTextClassifier_skipsRemoteTextSelectionInActionMode()
            throws InterruptedException {
        ActionMode mode = mock(ActionMode.class);
        Menu menu = mock(Menu.class);
        when(mode.getType()).thenReturn(ActionMode.TYPE_FLOATING);

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<ActionMode.Callback> callbackRef = new AtomicReference<>();
        FrameLayout parent = new FrameLayout(mContext) {
            @Override
            public ActionMode startActionModeForChild(View originalView,
                    ActionMode.Callback callback, int type) {
                callbackRef.set(callback);
                callback.onCreateActionMode(mode, menu);
                callback.onPrepareActionMode(mode, menu);
                latch.countDown();
                return mode;
            }
        };

        TextView textView = new TextView(mContext);
        parent.addView(textView);
        textView.setText("Hello world");
        textView.setTextIsSelectable(true);
        Selection.setSelection((Spannable) textView.getText(), 0, 5);

        TextClassifier customClassifier = mock(TextClassifier.class);
        when(customClassifier.classifyText(any()))
                .thenReturn(new TextClassification.Builder().build());
        textView.setTextClassifier(customClassifier);

        Editor editor = textView.getEditorForTesting();
        editor.startSelectionActionModeAsync(false);
        latch.await(5, TimeUnit.SECONDS);

        verify(mode, never()).setTextSelection(any(), anyInt(), anyInt(), any());
        if (callbackRef.get() != null) {
            callbackRef.get().onDestroyActionMode(mode);
        }
    }

    @Test
    @EnableFlags({android.permission.flags.Flags.FLAG_SYSTEM_SELECTION_TOOLBAR_SESSION_ENABLED,
            android.view.flags.Flags.FLAG_FORWARD_TEXT_SELECTION_TO_SYSTEMUI})
    public void testDefaultTextClassifier_forwardsRemoteTextSelectionInActionMode() {
        ActionMode mode = mock(ActionMode.class);
        Menu menu = mock(Menu.class);
        when(mode.getType()).thenReturn(ActionMode.TYPE_FLOATING);

        AtomicReference<ActionMode.Callback> callbackRef = new AtomicReference<>();
        FrameLayout parent = new FrameLayout(mContext) {
            @Override
            public ActionMode startActionModeForChild(View originalView,
                    ActionMode.Callback callback, int type) {
                callbackRef.set(callback);
                callback.onCreateActionMode(mode, menu);
                callback.onPrepareActionMode(mode, menu);
                return mode;
            }
        };

        TextView textView = new TextView(mContext);
        parent.addView(textView);
        textView.setText("Hello world");
        textView.setTextIsSelectable(true);
        Selection.setSelection((Spannable) textView.getText(), 0, 5);
        textView.setTextClassifier(null);

        Editor editor = textView.getEditorForTesting();
        editor.startSelectionActionModeAsync(false);

        verify(mode).setTextSelection(any(), anyInt(), anyInt(), any());
        if (callbackRef.get() != null) {
            callbackRef.get().onDestroyActionMode(mode);
        }
    }
}

