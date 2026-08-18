#!/usr/bin/env python

#
# Copyright (C) 2024 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#

import random
import sys
import unittest

import os
import tempfile
from xml.etree import ElementTree

from alias_builder import parse_aliases_from_json
from commandline import CommandlineArgs
from fallback_builder import parse_fallback_from_json
from family_builder import parse_family_from_json
from xml_builder import FallbackOrder
from xml_builder import generate_xml
from xml_builder import write_fonts_xml
from xml_builder import write_xml

_SANS_SERIF = parse_family_from_json("""{
  "name": "sans-serif",
  "fonts": [{
    "file": "Roboto-Regular.ttf",
    "supportedAxes": "wght,ital",
    "axes": { "wdth": "100" }
  }]
}""")

_ROBOTO = parse_family_from_json("""{
  "name": "roboto",
  "fonts": [{
    "file": "Roboto-Regular.ttf",
    "supportedAxes": "wght,ital",
    "axes": { "wdth": "100" }
  }]
}""")

_SANS_SERIF_CUSTOM = parse_family_from_json("""{
  "name": "sans-serif",
  "fonts": [{
    "file": "CustomSans-Regular.ttf",
    "supportedAxes": "wght,ital",
    "axes": { "wdth": "100" }
  }]
}""")

_SERIF = parse_family_from_json("""{
  "name": "serif",
  "fonts": [{
    "file": "NotoSerif-Regular.ttf",
    "postScriptName": "NotoSerif",
    "weight": "400",
    "style": "normal"
  }, {
    "file": "NotoSerif-Bold.ttf",
    "weight": "700",
    "style": "normal"
  }, {
    "file": "NotoSerif-Italic.ttf",
    "weight": "400",
    "style": "italic"
  }, {
    "file": "NotoSerif-BoldItalic.ttf",
    "weight": "700",
    "style": "italic"
  }]
}""")

_ROBOTO_FLEX = parse_family_from_json("""{
  "name": "roboto-flex",
  "fonts": [{
    "file": "RobotoFlex-Regular.ttf",
    "supportedAxes": "wght",
    "axes": { "wdth": "100" }
  }]
}""")

_ARABIC = parse_family_from_json("""{
  "lang": "und-Arab",
  "variant": "elegant",
  "fonts": [{
    "file": "NotoNaskhArabic-Regular.ttf",
    "postScriptName": "NotoNaskhArabic",
    "weight": "400",
    "style": "normal"
  }, {
    "file": "NotoNaskhArabic-Bold.ttf",
    "weight": "700",
    "style": "normal"
  }]
}""")

_ARABIC_UI = parse_family_from_json("""{
  "lang": "und-Arab",
  "variant": "compact",
  "fonts": [{
    "file": "NotoNaskhArabicUI-Regular.ttf",
    "postScriptName": "NotoNaskhArabicUI",
    "weight": "400",
    "style": "normal"
  }, {
    "file": "NotoNaskhArabicUI-Bold.ttf",
    "weight": "700",
    "style": "normal"
  }]
}""")

_HANS = parse_family_from_json("""{
 "lang": "zh-Hans",
  "fonts": [{
    "file": "NotoSansCJK-Regular.ttc",
    "postScriptName": "NotoSansCJKJP-Regular",
    "weight": "400",
    "style": "normal",
    "supportedAxes": "wght",
    "axes": { "wght": "400" },
    "index": "2"
  }],
  "id": "NotoSansCJK_zh-Hans"
}""")

_JA = parse_family_from_json("""{
  "lang": "ja",
  "fonts": [{
    "file": "NotoSansCJK-Regular.ttc",
    "postScriptName": "NotoSansCJKJP-Regular",
    "weight": "400",
    "style": "normal",
    "supportedAxes": "wght",
    "axes": { "wght": "400" },
    "index": "0"
  }],
  "id": "NotoSansCJK_ja"
}""")

_JA_HENTAIGANA = parse_family_from_json("""{
  "lang": "ja",
  "priority": 100,
  "fonts": [{
    "file": "NotoSerifHentaigana.ttf",
    "postScriptName": "NotoSerifHentaigana-ExtraLight",
    "supportedAxes": "wght",
    "axes": { "wght": "400" }
  }]
}""")

_HANS_SERIF = parse_family_from_json("""{
  "lang": "zh-Hans",
  "fonts": [{
    "file": "NotoSerifCJK-Regular.ttc",
    "postScriptName": "NotoSerifCJKjp-Regular",
    "weight": "400",
    "style": "normal",
    "index": "2"
  }],
  "fallbackFor": "serif",
  "target": "NotoSansCJK_zh-Hans"
}""")

_JA_SERIF = parse_family_from_json("""{
  "lang": "ja",
  "fonts": [{
    "file": "NotoSerifCJK-Regular.ttc",
    "postScriptName": "NotoSerifCJKjp-Regular",
    "weight": "400",
    "style": "normal",
    "index": "0"
  }],
  "fallbackFor": "serif",
  "target": "NotoSansCJK_ja"
}""")

_FALLBACK = parse_fallback_from_json("""[
  { "lang": "und-Arab" },
  { "lang": "zh-Hans" },
  { "lang": "ja" }
]""")

_ALIASES = parse_aliases_from_json("""[
  {
    "name": "sans-serif-thin",
    "to" : "sans-serif",
    "weight": 100
  }
]""")


class FallbackOrderTest(unittest.TestCase):

  def test_fallback_order(self):
    order = FallbackOrder(_FALLBACK)

    # Arabic and Arabic UI are prioritized over Simplified Chinese
    self.assertTrue(order(_ARABIC) < order(_HANS))
    self.assertTrue(order(_ARABIC_UI) < order(_HANS))

    # Simplified Chinese is prioritized over Japanese
    self.assertTrue(order(_HANS) < order(_JA))

  def test_fallback_order_variant(self):
    order = FallbackOrder(_FALLBACK)

    # Arabic is prioritize over Arabic UI
    self.assertTrue(order(_ARABIC) < order(_ARABIC_UI))

  def test_fallback_order_unknown_priority(self):
    order = FallbackOrder(parse_fallback_from_json("""[
      { "lang": "zh-Hans" }
    ]"""))

    self.assertRaises(AssertionError, order, _ARABIC)

  def test_fallback_order_id_and_lang(self):
    order = FallbackOrder(_FALLBACK)

    # If both ID and lang matches the fallback, the ID is used.
    self.assertTrue(order(_HANS) < order(_JA))


class XmlBuilderTest(unittest.TestCase):

  def test_no_duplicate_families(self):
    self.assertRaises(
        AssertionError,
        generate_xml,
        fallback=_FALLBACK,
        aliases=[],
        families=[_SANS_SERIF, _ROBOTO_FLEX, _ROBOTO_FLEX],
    )

  def test_mandatory_sans_serif(self):
    self.assertRaises(
        AssertionError,
        generate_xml,
        fallback=_FALLBACK,
        aliases=[],
        families=[_ARABIC, _ARABIC_UI, _HANS, _JA],
    )

  def test_missing_fallback_target(self):
    # serif family is necessary for fallback.
    self.assertRaises(
        AssertionError,
        generate_xml,
        fallback=_FALLBACK,
        aliases=[],
        families=[_SANS_SERIF, _HANS_SERIF],
    )

    # target family is necessary for fallback.
    self.assertRaises(
        AssertionError,
        generate_xml,
        fallback=_FALLBACK,
        aliases=[],
        families=[_SANS_SERIF, _SERIF, _HANS_SERIF],
    )

  def test_missing_alias_target(self):
    self.assertRaises(
        AssertionError,
        generate_xml,
        fallback=_FALLBACK,
        aliases=parse_aliases_from_json("""[{
        "name": "serif-thin",
        "to" : "serif",
        "weight": 100
      }]"""),
        families=[_SANS_SERIF, _HANS_SERIF],
    )

  def test_duplicated_alias(self):
    self.assertRaises(
        AssertionError,
        generate_xml,
        fallback=_FALLBACK,
        aliases=parse_aliases_from_json("""[{
        "name": "serif-thin",
        "to" : "serif",
        "weight": 100
      },{
        "name": "serif-thin",
        "to" : "serif",
        "weight": 100
      }]"""),
        families=[_SANS_SERIF, _SERIF, _HANS_SERIF],
    )

  def test_same_priority(self):
    self.assertRaises(
        AssertionError,
        generate_xml,
        fallback=_FALLBACK,
        aliases=[],
        families=[_SANS_SERIF, _JA, _JA],
    )

  def test_generate_xml(self):
    xml = generate_xml(
        fallback=_FALLBACK,
        aliases=_ALIASES,
        families=[
            _SANS_SERIF,
            _SERIF,
            _ARABIC,
            _ARABIC_UI,
            _HANS,
            _HANS_SERIF,
            _JA,
            _JA_SERIF,
            _JA_HENTAIGANA,
        ],
    )

    self.expect_xml(xml)

  def test_generate_xml_reordered(self):
    families = [
        _SANS_SERIF,
        _SERIF,
        _ARABIC,
        _ARABIC_UI,
        _HANS,
        _HANS_SERIF,
        _JA,
        _JA_SERIF,
        _JA_HENTAIGANA,
    ]

    for i in range(0, 10):
      random.shuffle(families)
      xml = generate_xml(
          fallback=_FALLBACK, aliases=_ALIASES, families=families
      )

      self.expect_xml(xml)

  def expect_xml(self, xml):
    self.assertEqual("sans-serif", xml.families[0].name)  # _SANS_SERIF
    self.assertEqual("serif", xml.families[1].name)  # _SERIF
    self.assertEqual("und-Arab", xml.families[2].lang)  # __ARABIC
    self.assertEqual("elegant", xml.families[2].variant)
    self.assertEqual("und-Arab", xml.families[3].lang)  # _ARABIC_UI
    self.assertEqual("zh-Hans", xml.families[4].lang)  # _HANS (_HANS_SERIF)
    self.assertEqual(2, len(xml.families[4].fonts))
    self.assertEqual("serif", xml.families[4].fonts[1].fallback_for)
    self.assertEqual("ja", xml.families[5].lang)  # _HANS (_HANS_SERIF)
    self.assertEqual("serif", xml.families[5].fonts[1].fallback_for)

  def test_generate_xml_with_roboto(self):
    xml = generate_xml(
        fallback=_FALLBACK,
        aliases=_ALIASES,
        families=[
            _SANS_SERIF_CUSTOM,
            _SERIF,
            _ROBOTO,
            _ARABIC,
            _ARABIC_UI,
            _HANS,
            _HANS_SERIF,
            _JA,
            _JA_SERIF,
            _JA_HENTAIGANA,
        ],
    )
    self.assertEqual("roboto", xml.families[0].name)
    self.assertEqual("sans-serif", xml.families[1].name)
    self.assertEqual("serif", xml.families[2].name)

  def test_generate_xml_with_roboto_and_sans_serif_is_roboto(self):
    xml = generate_xml(
        fallback=_FALLBACK,
        aliases=_ALIASES,
        families=[
            _SANS_SERIF,
            _SERIF,
            _ROBOTO,
            _ARABIC,
            _ARABIC_UI,
            _HANS,
            _HANS_SERIF,
            _JA,
            _JA_SERIF,
            _JA_HENTAIGANA,
        ],
    )
    self.assertEqual("sans-serif", xml.families[0].name)
    self.assertTrue(any(f.name == "roboto" for f in xml.families))

  def test_write_fonts_xml(self):
    xml = generate_xml(
        fallback=_FALLBACK,
        aliases=_ALIASES,
        families=[
            _SANS_SERIF,
            _SERIF,
            _ROBOTO_FLEX,
        ],
    )

    with tempfile.TemporaryDirectory() as tmpdir:
      outfile = os.path.join(tmpdir, "fonts.xml")
      write_fonts_xml(outfile, xml)

      self.assertTrue(os.path.exists(outfile))

      tree = ElementTree.parse(outfile)
      root = tree.getroot()

      self.assertEqual(root.tag, "familyset")
      self.assertEqual(root.attrib.get("version"), "23")

      families = root.findall("family")
      self.assertEqual(len(families), 3)

      # Verify _SANS_SERIF expansion (Roboto-Regular.ttf, wght,ital)
      sans_serif_family = families[0]
      self.assertEqual(sans_serif_family.attrib.get("name"), "sans-serif")
      fonts = sans_serif_family.findall("font")
      self.assertEqual(len(fonts), 18)

      expected_weights = [100, 200, 300, 400, 500, 600, 700, 800, 900]
      for i, style in enumerate(["normal", "italic"]):
        for j, weight in enumerate(expected_weights):
          font = fonts[i * 9 + j]
          self.assertEqual(font.attrib.get("weight"), str(weight))
          self.assertEqual(font.attrib.get("style"), style)
          self.assertIsNone(font.attrib.get("supportedAxes"))
          self.assertEqual(font.text.strip(), "Roboto-Regular.ttf")

          axes = font.findall("axis")
          self.assertEqual(len(axes), 3)
          self.assertEqual(axes[0].attrib.get("tag"), "ital")
          self.assertEqual(axes[0].attrib.get("stylevalue"), "1" if style == "italic" else "0")
          self.assertEqual(axes[1].attrib.get("tag"), "wdth")
          self.assertEqual(axes[1].attrib.get("stylevalue"), "100.0")
          self.assertEqual(axes[2].attrib.get("tag"), "wght")
          self.assertEqual(axes[2].attrib.get("stylevalue"), str(weight))

      # Verify _SERIF (non-variable)
      serif_family = families[1]
      self.assertEqual(serif_family.attrib.get("name"), "serif")
      serif_fonts = serif_family.findall("font")
      self.assertEqual(len(serif_fonts), 4)
      self.assertEqual(serif_fonts[0].attrib.get("weight"), "400")
      self.assertEqual(serif_fonts[0].attrib.get("style"), "normal")
      self.assertIsNone(serif_fonts[0].attrib.get("supportedAxes"))
      self.assertEqual(serif_fonts[0].text.strip(), "NotoSerif-Regular.ttf")

      # Verify _ROBOTO_FLEX expansion (RobotoFlex-Regular.ttf, wght)
      roboto_flex_family = families[2]
      self.assertEqual(roboto_flex_family.attrib.get("name"), "roboto-flex")
      rf_fonts = roboto_flex_family.findall("font")
      self.assertEqual(len(rf_fonts), 9)

      for j, weight in enumerate(expected_weights):
        font = rf_fonts[j]
        self.assertEqual(font.attrib.get("weight"), str(weight))
        self.assertEqual(font.attrib.get("style"), "normal")
        self.assertIsNone(font.attrib.get("supportedAxes"))
        self.assertEqual(font.text.strip(), "RobotoFlex-Regular.ttf")

        axes = font.findall("axis")
        self.assertEqual(len(axes), 2)
        self.assertEqual(axes[0].attrib.get("tag"), "wdth")
        self.assertEqual(axes[0].attrib.get("stylevalue"), "100.0")
        self.assertEqual(axes[1].attrib.get("tag"), "wght")
        self.assertEqual(axes[1].attrib.get("stylevalue"), str(weight))

  def test_write_xml_preload(self):
    sans_serif_preload = parse_family_from_json("""{
      "name": "sans-serif",
      "preload": "always",
      "fonts": [{ "file": "Roboto-Regular.ttf", "weight": 400, "style": "normal" }]
    }""")
    serif_no_preload = parse_family_from_json("""{
      "name": "serif",
      "preload": "locale",
      "fonts": [{ "file": "NotoSerif-Regular.ttf", "weight": 400, "style": "normal" }]
    }""")
    serif_none_preload = parse_family_from_json("""{
      "name": "serif-none",
      "preload": "none",
      "fonts": [{ "file": "NotoSerif-Regular.ttf", "weight": 400, "style": "normal" }]
    }""")

    xml = generate_xml(
        fallback=_FALLBACK,
        aliases=[],
        families=[sans_serif_preload, serif_no_preload, serif_none_preload],
    )

    with tempfile.TemporaryDirectory() as tmpdir:
      outfile = os.path.join(tmpdir, "fonts.xml")
      write_xml(outfile, xml)

      self.assertTrue(os.path.exists(outfile))

      tree = ElementTree.parse(outfile)
      root = tree.getroot()

      families = root.findall("family")
      self.assertEqual(len(families), 3)

      # sans-serif has preload="always"
      self.assertEqual(families[0].attrib.get("preload"), "always")

      # serif has no preload attribute (default "locale" is omitted)
      self.assertIsNone(families[1].attrib.get("preload"))

      # serif-none has preload="none"
      self.assertEqual(families[2].attrib.get("preload"), "none")


if __name__ == "__main__":
  unittest.main(verbosity=2)
