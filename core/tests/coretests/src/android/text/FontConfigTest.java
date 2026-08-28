/*
 * Copyright (C) 2026 The Android Open Source Project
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

package android.text;

import static com.google.common.truth.Truth.assertThat;

import android.graphics.fonts.FontStyle;
import android.os.LocaleList;
import android.text.internal.SystemFont;
import android.text.internal.SystemFontConfig;
import android.text.internal.SystemFontFamily;
import android.text.internal.SystemFontFamilyAlias;
import android.text.internal.SystemFontFamilyLocaleFallback;
import android.text.internal.SystemNamedFamilyList;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.List;
import java.util.Locale;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class FontConfigTest {

    @Test
    public void font_fromSystemFont_and_toSystemFont() {
        SystemFont systemFont = new SystemFont();
        systemFont.filePath = "/system/fonts/Roboto-Regular.ttf";
        systemFont.originalPath = "/system/fonts/Original-Roboto.ttf";
        systemFont.postScriptName = "Roboto-Regular";
        systemFont.weight = 400;
        systemFont.slant = FontStyle.FONT_SLANT_UPRIGHT;
        systemFont.index = 0;
        systemFont.fontVariationSettings = "'wght' 400";
        systemFont.fontFamilyName = "roboto";
        systemFont.varTypeAxes = SystemFont.VAR_TYPE_AXES_WGHT;

        FontConfig.Font font = new FontConfig.Font(systemFont);
        assertThat(font.getFile()).isEqualTo(new File("/system/fonts/Roboto-Regular.ttf"));
        assertThat(font.getOriginalFile()).isEqualTo(new File("/system/fonts/Original-Roboto.ttf"));
        assertThat(font.getPostScriptName()).isEqualTo("Roboto-Regular");
        assertThat(font.getStyle().getWeight()).isEqualTo(400);
        assertThat(font.getStyle().getSlant()).isEqualTo(FontStyle.FONT_SLANT_UPRIGHT);
        assertThat(font.getTtcIndex()).isEqualTo(0);
        assertThat(font.getFontVariationSettings()).isEqualTo("'wght' 400");
        assertThat(font.getFontFamilyName()).isEqualTo("roboto");
        assertThat(font.getVarTypeAxes()).isEqualTo(FontConfig.Font.VAR_TYPE_AXES_WGHT);

        SystemFont converted = font.toSystemFont();
        assertThat(converted.filePath).isEqualTo(systemFont.filePath);
        assertThat(converted.originalPath).isEqualTo(systemFont.originalPath);
        assertThat(converted.postScriptName).isEqualTo(systemFont.postScriptName);
        assertThat(converted.weight).isEqualTo(systemFont.weight);
        assertThat(converted.slant).isEqualTo(systemFont.slant);
        assertThat(converted.index).isEqualTo(systemFont.index);
        assertThat(converted.fontVariationSettings).isEqualTo(systemFont.fontVariationSettings);
        assertThat(converted.fontFamilyName).isEqualTo(systemFont.fontFamilyName);
        assertThat(converted.varTypeAxes).isEqualTo(systemFont.varTypeAxes);
    }

    @Test
    public void font_nullOriginalFileAndFamilyName() {
        SystemFont systemFont = new SystemFont();
        systemFont.filePath = "/system/fonts/Roboto-Regular.ttf";
        systemFont.originalPath = "";
        systemFont.postScriptName = "Roboto-Regular";
        systemFont.weight = 400;
        systemFont.slant = FontStyle.FONT_SLANT_UPRIGHT;
        systemFont.index = 0;
        systemFont.fontVariationSettings = "";
        systemFont.fontFamilyName = "";
        systemFont.varTypeAxes = SystemFont.VAR_TYPE_AXES_NONE;

        FontConfig.Font font = new FontConfig.Font(systemFont);
        assertThat(font.getOriginalFile()).isNull();
        assertThat(font.getFontFamilyName()).isNull();

        SystemFont converted = font.toSystemFont();
        assertThat(converted.originalPath).isEmpty();
        assertThat(converted.fontFamilyName).isEmpty();
    }

    @Test
    public void alias_fromSystemFontFamilyAlias_and_toSystemFontFamilyAlias() {
        SystemFontFamilyAlias systemAlias = new SystemFontFamilyAlias();
        systemAlias.name = "sans-serif-medium";
        systemAlias.toName = "sans-serif";
        systemAlias.weight = 500;

        FontConfig.Alias alias = new FontConfig.Alias(systemAlias);
        assertThat(alias.getName()).isEqualTo("sans-serif-medium");
        assertThat(alias.getOriginal()).isEqualTo("sans-serif");
        assertThat(alias.getWeight()).isEqualTo(500);

        SystemFontFamilyAlias converted = alias.toSystemFontFamilyAlias();
        assertThat(converted.name).isEqualTo(systemAlias.name);
        assertThat(converted.toName).isEqualTo(systemAlias.toName);
        assertThat(converted.weight).isEqualTo(systemAlias.weight);
    }

    @Test
    public void fontFamily_fromSystemFontFamily_and_toSystemFontFamily() {
        SystemFont systemFont = new SystemFont();
        systemFont.filePath = "/system/fonts/NotoSansCJK-Regular.ttc";
        systemFont.originalPath = "";
        systemFont.postScriptName = "NotoSansCJK-Regular";
        systemFont.weight = 400;
        systemFont.slant = FontStyle.FONT_SLANT_UPRIGHT;
        systemFont.index = 0;
        systemFont.fontVariationSettings = "";
        systemFont.fontFamilyName = "";
        systemFont.varTypeAxes = SystemFont.VAR_TYPE_AXES_NONE;

        SystemFontFamily systemFamily = new SystemFontFamily();
        systemFamily.fonts = List.of(systemFont);
        systemFamily.localeList = "ja-JP,zh-CN";
        systemFamily.variant = SystemFontFamily.VARIANT_DEFAULT;
        systemFamily.preloadStrategy = SystemFontFamily.PRELOAD_STRATEGY_LOCALE;

        FontConfig.FontFamily fontFamily = new FontConfig.FontFamily(systemFamily);
        assertThat(fontFamily.getFontList()).hasSize(1);
        assertThat(fontFamily.getFontList().get(0).getPostScriptName())
                .isEqualTo("NotoSansCJK-Regular");
        assertThat(fontFamily.getLocaleList())
                .isEqualTo(LocaleList.forLanguageTags("ja-JP,zh-CN"));
        assertThat(fontFamily.getVariant()).isEqualTo(FontConfig.FontFamily.VARIANT_DEFAULT);
        assertThat(fontFamily.getPreloadStrategy())
                .isEqualTo(FontConfig.FontFamily.PRELOAD_STRATEGY_LOCALE);

        SystemFontFamily converted = fontFamily.toSystemFontFamily();
        assertThat(converted.fonts).hasSize(1);
        assertThat(converted.fonts.get(0).postScriptName).isEqualTo("NotoSansCJK-Regular");
        assertThat(converted.localeList).isEqualTo("ja-JP,zh-CN");
        assertThat(converted.variant).isEqualTo(SystemFontFamily.VARIANT_DEFAULT);
        assertThat(converted.preloadStrategy).isEqualTo(SystemFontFamily.PRELOAD_STRATEGY_LOCALE);
    }

    @Test
    public void namedFamilyList_fromSystemNamedFamilyList_and_toSystemNamedFamilyList() {
        SystemFont systemFont = new SystemFont();
        systemFont.filePath = "/system/fonts/Roboto-Regular.ttf";
        systemFont.originalPath = "";
        systemFont.postScriptName = "Roboto-Regular";
        systemFont.weight = 400;
        systemFont.slant = FontStyle.FONT_SLANT_UPRIGHT;
        systemFont.index = 0;
        systemFont.fontVariationSettings = "";
        systemFont.fontFamilyName = "";
        systemFont.varTypeAxes = SystemFont.VAR_TYPE_AXES_NONE;

        SystemFontFamily systemFamily = new SystemFontFamily();
        systemFamily.fonts = List.of(systemFont);
        systemFamily.localeList = "";
        systemFamily.variant = SystemFontFamily.VARIANT_DEFAULT;
        systemFamily.preloadStrategy = SystemFontFamily.PRELOAD_STRATEGY_ALWAYS;

        SystemNamedFamilyList systemNamedFamilyList = new SystemNamedFamilyList();
        systemNamedFamilyList.name = "sans-serif";
        systemNamedFamilyList.fallback = "serif";
        systemNamedFamilyList.families = List.of(systemFamily);

        FontConfig.NamedFamilyList namedFamilyList =
                new FontConfig.NamedFamilyList(systemNamedFamilyList);
        assertThat(namedFamilyList.getName()).isEqualTo("sans-serif");
        assertThat(namedFamilyList.getFallback()).isEqualTo("serif");
        assertThat(namedFamilyList.getFamilies()).hasSize(1);

        SystemNamedFamilyList converted = namedFamilyList.toSystemNamedFamilyList();
        assertThat(converted.name).isEqualTo("sans-serif");
        assertThat(converted.fallback).isEqualTo("serif");
        assertThat(converted.families).hasSize(1);
    }

    @Test
    public void localeFallback_fromSystemLocaleFallback_and_toSystemLocaleFallback() {
        SystemFont systemFont = new SystemFont();
        systemFont.filePath = "/system/fonts/CustomFont.ttf";
        systemFont.originalPath = "";
        systemFont.postScriptName = "CustomFont";
        systemFont.weight = 400;
        systemFont.slant = FontStyle.FONT_SLANT_UPRIGHT;
        systemFont.index = 0;
        systemFont.fontVariationSettings = "";
        systemFont.fontFamilyName = "";
        systemFont.varTypeAxes = SystemFont.VAR_TYPE_AXES_NONE;

        SystemFontFamily systemFamily = new SystemFontFamily();
        systemFamily.fonts = List.of(systemFont);
        systemFamily.localeList = "ja-JP";
        systemFamily.variant = SystemFontFamily.VARIANT_DEFAULT;
        systemFamily.preloadStrategy = SystemFontFamily.PRELOAD_STRATEGY_NONE;

        SystemFontFamilyLocaleFallback systemFallback = new SystemFontFamilyLocaleFallback();
        systemFallback.locale = "ja-JP";
        systemFallback.operation = SystemFontFamilyLocaleFallback.OPERATION_APPEND;
        systemFallback.family = systemFamily;

        FontConfig.Customization.LocaleFallback localeFallback =
                new FontConfig.Customization.LocaleFallback(systemFallback);
        assertThat(localeFallback.getLocale()).isEqualTo(Locale.forLanguageTag("ja-JP"));
        assertThat(localeFallback.getOperation())
                .isEqualTo(FontConfig.Customization.LocaleFallback.OPERATION_APPEND);
        assertThat(localeFallback.getFamily().getFontList()).hasSize(1);
        assertThat(localeFallback.getFamily().getFontList().get(0).getPostScriptName())
                .isEqualTo("CustomFont");

        SystemFontFamilyLocaleFallback converted =
                localeFallback.toSystemFontFamilyLocaleFallback();
        assertThat(converted.locale).isEqualTo("ja-JP");
        assertThat(converted.operation).isEqualTo(SystemFontFamilyLocaleFallback.OPERATION_APPEND);
        assertThat(converted.family.fonts).hasSize(1);
        assertThat(converted.family.fonts.get(0).postScriptName).isEqualTo("CustomFont");
    }

    @Test
    public void fontConfig_fromSystemFontConfig_and_toSystemFontConfig() {
        SystemFont systemFont = new SystemFont();
        systemFont.filePath = "/system/fonts/Roboto-Regular.ttf";
        systemFont.originalPath = "";
        systemFont.postScriptName = "Roboto-Regular";
        systemFont.weight = 400;
        systemFont.slant = FontStyle.FONT_SLANT_UPRIGHT;
        systemFont.index = 0;
        systemFont.fontVariationSettings = "";
        systemFont.fontFamilyName = "";
        systemFont.varTypeAxes = SystemFont.VAR_TYPE_AXES_NONE;

        SystemFontFamily systemFamily = new SystemFontFamily();
        systemFamily.fonts = List.of(systemFont);
        systemFamily.localeList = "en-US";
        systemFamily.variant = SystemFontFamily.VARIANT_DEFAULT;
        systemFamily.preloadStrategy = SystemFontFamily.PRELOAD_STRATEGY_ALWAYS;

        SystemFontFamilyAlias systemAlias = new SystemFontFamilyAlias();
        systemAlias.name = "sans-serif-thin";
        systemAlias.toName = "sans-serif";
        systemAlias.weight = 100;

        SystemNamedFamilyList systemNamedFamilyList = new SystemNamedFamilyList();
        systemNamedFamilyList.name = "sans-serif";
        systemNamedFamilyList.fallback = "";
        systemNamedFamilyList.families = List.of(systemFamily);

        SystemFontFamilyLocaleFallback systemFallback = new SystemFontFamilyLocaleFallback();
        systemFallback.locale = "ja-JP";
        systemFallback.operation = SystemFontFamilyLocaleFallback.OPERATION_PREPEND;
        systemFallback.family = systemFamily;

        SystemFontConfig systemFontConfig = new SystemFontConfig();
        systemFontConfig.families = List.of(systemFamily);
        systemFontConfig.aliases = List.of(systemAlias);
        systemFontConfig.namedFamilyLists = List.of(systemNamedFamilyList);
        systemFontConfig.localeFallbackCustomizations = List.of(systemFallback);
        systemFontConfig.lastModifiedTimeMillis = 123456789L;
        systemFontConfig.configVersion = 42;

        FontConfig fontConfig = new FontConfig(systemFontConfig);
        assertThat(fontConfig.getFontFamilies()).hasSize(1);
        assertThat(fontConfig.getAliases()).hasSize(1);
        assertThat(fontConfig.getNamedFamilyLists()).hasSize(1);
        assertThat(fontConfig.getLocaleFallbackCustomizations()).hasSize(1);
        assertThat(fontConfig.getLastModifiedTimeMillis()).isEqualTo(123456789L);
        assertThat(fontConfig.getConfigVersion()).isEqualTo(42);

        SystemFontConfig converted = fontConfig.toSystemFontConfig();
        assertThat(converted.families).hasSize(1);
        assertThat(converted.aliases).hasSize(1);
        assertThat(converted.namedFamilyLists).hasSize(1);
        assertThat(converted.localeFallbackCustomizations).hasSize(1);
        assertThat(converted.lastModifiedTimeMillis).isEqualTo(123456789L);
        assertThat(converted.configVersion).isEqualTo(42);
    }

    @Test
    public void fontConfig_emptySystemFontConfig() {
        SystemFontConfig systemFontConfig = new SystemFontConfig();
        FontConfig fontConfig = new FontConfig(systemFontConfig);
        assertThat(fontConfig.getFontFamilies()).isEmpty();
        assertThat(fontConfig.getAliases()).isEmpty();
        assertThat(fontConfig.getNamedFamilyLists()).isEmpty();
        assertThat(fontConfig.getLocaleFallbackCustomizations()).isEmpty();
        assertThat(fontConfig.getLastModifiedTimeMillis()).isEqualTo(0L);
        assertThat(fontConfig.getConfigVersion()).isEqualTo(0);

        SystemFontConfig converted = fontConfig.toSystemFontConfig();
        assertThat(converted.families).isEmpty();
        assertThat(converted.aliases).isEmpty();
        assertThat(converted.namedFamilyLists).isEmpty();
        assertThat(converted.localeFallbackCustomizations).isEmpty();
    }

    @Test
    public void constantsMatch() {
        assertThat(FontConfig.Font.VAR_TYPE_AXES_NONE).isEqualTo(SystemFont.VAR_TYPE_AXES_NONE);
        assertThat(FontConfig.Font.VAR_TYPE_AXES_WGHT).isEqualTo(SystemFont.VAR_TYPE_AXES_WGHT);
        assertThat(FontConfig.Font.VAR_TYPE_AXES_ITAL).isEqualTo(SystemFont.VAR_TYPE_AXES_ITAL);

        assertThat(FontConfig.FontFamily.PRELOAD_STRATEGY_LOCALE)
                .isEqualTo(SystemFontFamily.PRELOAD_STRATEGY_LOCALE);
        assertThat(FontConfig.FontFamily.PRELOAD_STRATEGY_ALWAYS)
                .isEqualTo(SystemFontFamily.PRELOAD_STRATEGY_ALWAYS);
        assertThat(FontConfig.FontFamily.PRELOAD_STRATEGY_NONE)
                .isEqualTo(SystemFontFamily.PRELOAD_STRATEGY_NONE);

        assertThat(FontConfig.FontFamily.VARIANT_DEFAULT)
                .isEqualTo(SystemFontFamily.VARIANT_DEFAULT);
        assertThat(FontConfig.FontFamily.VARIANT_COMPACT)
                .isEqualTo(SystemFontFamily.VARIANT_COMPACT);
        assertThat(FontConfig.FontFamily.VARIANT_ELEGANT)
                .isEqualTo(SystemFontFamily.VARIANT_ELEGANT);

        assertThat(FontConfig.Customization.LocaleFallback.OPERATION_PREPEND)
                .isEqualTo(SystemFontFamilyLocaleFallback.OPERATION_PREPEND);
        assertThat(FontConfig.Customization.LocaleFallback.OPERATION_APPEND)
                .isEqualTo(SystemFontFamilyLocaleFallback.OPERATION_APPEND);
        assertThat(FontConfig.Customization.LocaleFallback.OPERATION_REPLACE)
                .isEqualTo(SystemFontFamilyLocaleFallback.OPERATION_REPLACE);
    }
}
