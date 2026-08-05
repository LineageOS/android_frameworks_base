/*
 * Copyright (C) 2015 The Android Open Source Project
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

#include "androidfw/ConfigDescription.h"
#include "androidfw/StringPiece.h"

#include "android-base/logging.h"
#include "android-base/stringprintf.h"

#include "gtest/gtest.h"

#include <string>

using ::android::base::StringPrintf;

namespace android {

static ::testing::AssertionResult TestParse(StringPiece input,
                                            ConfigDescription* config = nullptr) {
  if (ConfigDescription::Parse(input, config)) {
    return ::testing::AssertionSuccess() << input << " was successfully parsed";
  }
  return ::testing::AssertionFailure() << input << " could not be parsed";
}

TEST(ConfigDescriptionTest, ParseFailWhenQualifiersAreOutOfOrder) {
  EXPECT_FALSE(TestParse("en-sw600dp-ldrtl"));
  EXPECT_FALSE(TestParse("land-en"));
  EXPECT_FALSE(TestParse("hdpi-320dpi"));
}

TEST(ConfigDescriptionTest, ParseFailWhenQualifiersAreNotMatched) {
  EXPECT_FALSE(TestParse("en-sw600dp-ILLEGAL"));
}

TEST(ConfigDescriptionTest, ParseFailWhenQualifiersHaveTrailingDash) {
  EXPECT_FALSE(TestParse("en-sw600dp-land-"));
}

TEST(ConfigDescriptionTest, ParseBasicQualifiers) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("", &config));
  EXPECT_EQ(std::string(""), config.toString().c_str());

  EXPECT_TRUE(TestParse("fr-land", &config));
  EXPECT_EQ(std::string("fr-land"), config.toString().c_str());

  EXPECT_TRUE(
      TestParse("mcc310-pl-sw720dp-normal-long-port-night-"
                "xhdpi-keyssoft-qwerty-navexposed-nonav",
                &config));
  EXPECT_EQ(std::string("mcc310-pl-sw720dp-normal-long-port-night-"
                        "xhdpi-keyssoft-qwerty-navexposed-nonav-v13"),
            config.toString().c_str());
}

TEST(ConfigDescriptionTest, ParseLocales) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("en-rUS", &config));
  EXPECT_EQ(std::string("en-rUS"), config.toString().c_str());
}

TEST(ConfigDescriptionTest, ParseQualifierAddedInApi13) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("sw600dp", &config));
  EXPECT_EQ(std::string("sw600dp-v13"), config.toString().c_str());

  EXPECT_TRUE(TestParse("sw600dp-v8", &config));
  EXPECT_EQ(std::string("sw600dp-v13"), config.toString().c_str());
}

TEST(ConfigDescriptionTest, ParseCarAttribute) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("car", &config));
  EXPECT_EQ(android::ResTable_config::UI_MODE_TYPE_CAR, config.uiMode);
}

TEST(ConfigDescriptionTest, TestParsingRoundQualifier) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("round", &config));
  EXPECT_EQ(android::ResTable_config::SCREENROUND_YES,
            config.screenLayout2 & android::ResTable_config::MASK_SCREENROUND);
  EXPECT_EQ(SDK_MARSHMALLOW, config.sdkVersion);
  EXPECT_EQ(std::string("round-v23"), config.toString().c_str());

  EXPECT_TRUE(TestParse("notround", &config));
  EXPECT_EQ(android::ResTable_config::SCREENROUND_NO,
            config.screenLayout2 & android::ResTable_config::MASK_SCREENROUND);
  EXPECT_EQ(SDK_MARSHMALLOW, config.sdkVersion);
  EXPECT_EQ(std::string("notround-v23"), config.toString().c_str());
}

TEST(ConfigDescriptionTest, TestWideColorGamutQualifier) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("widecg", &config));
  EXPECT_EQ(android::ResTable_config::WIDE_COLOR_GAMUT_YES,
            config.colorMode & android::ResTable_config::MASK_WIDE_COLOR_GAMUT);
  EXPECT_EQ(SDK_O, config.sdkVersion);
  EXPECT_EQ(std::string("widecg-v26"), config.toString().c_str());

  EXPECT_TRUE(TestParse("nowidecg", &config));
  EXPECT_EQ(android::ResTable_config::WIDE_COLOR_GAMUT_NO,
            config.colorMode & android::ResTable_config::MASK_WIDE_COLOR_GAMUT);
  EXPECT_EQ(SDK_O, config.sdkVersion);
  EXPECT_EQ(std::string("nowidecg-v26"), config.toString().c_str());
}

TEST(ConfigDescriptionTest, TestHdrQualifier) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("highdr", &config));
  EXPECT_EQ(android::ResTable_config::HDR_YES,
            config.colorMode & android::ResTable_config::MASK_HDR);
  EXPECT_EQ(SDK_O, config.sdkVersion);
  EXPECT_EQ(std::string("highdr-v26"), config.toString().c_str());

  EXPECT_TRUE(TestParse("lowdr", &config));
  EXPECT_EQ(android::ResTable_config::HDR_NO,
            config.colorMode & android::ResTable_config::MASK_HDR);
  EXPECT_EQ(SDK_O, config.sdkVersion);
  EXPECT_EQ(std::string("lowdr-v26"), config.toString().c_str());
}

TEST(ConfigDescriptionTest, ParseVrAttribute) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("vrheadset", &config));
  EXPECT_EQ(android::ResTable_config::UI_MODE_TYPE_VR_HEADSET, config.uiMode);
  EXPECT_EQ(SDK_O, config.sdkVersion);
  EXPECT_EQ(std::string("vrheadset-v26"), config.toString().c_str());
}

static inline ConfigDescription ParseConfigOrDie(android::StringPiece str) {
  ConfigDescription config;
  CHECK(ConfigDescription::Parse(str, &config)) << "invalid configuration: " << str;
  return config;
}

TEST(ConfigDescriptionTest, RangeQualifiersDoNotConflict) {
  EXPECT_FALSE(ParseConfigOrDie("large").ConflictsWith(ParseConfigOrDie("normal-land")));
  EXPECT_FALSE(ParseConfigOrDie("long-hdpi").ConflictsWith(ParseConfigOrDie("xhdpi")));
  EXPECT_FALSE(ParseConfigOrDie("sw600dp").ConflictsWith(ParseConfigOrDie("sw700dp")));
  EXPECT_FALSE(ParseConfigOrDie("v11").ConflictsWith(ParseConfigOrDie("v21")));
  EXPECT_FALSE(ParseConfigOrDie("h600dp").ConflictsWith(ParseConfigOrDie("h300dp")));
  EXPECT_FALSE(ParseConfigOrDie("w400dp").ConflictsWith(ParseConfigOrDie("w300dp")));
  EXPECT_FALSE(ParseConfigOrDie("600x400").ConflictsWith(ParseConfigOrDie("300x200")));
}

TEST(ConfigDescriptionTest, DominatesIdenticalConfigurations) {
  EXPECT_TRUE(ParseConfigOrDie("en-rUS").Dominates(ParseConfigOrDie("en-rUS")));
}

TEST(ConfigDescriptionTest, DominatesFailsOnDifferentLocales) {
  EXPECT_FALSE(ParseConfigOrDie("en-rUS").Dominates(ParseConfigOrDie("en-rGB")));
  EXPECT_FALSE(ParseConfigOrDie("en-rUS").Dominates(ParseConfigOrDie("fr-rFR")));
}

TEST(ConfigDescriptionTest, DominatesFailsOnDifferentMcc) {
  EXPECT_FALSE(ParseConfigOrDie("mcc310").Dominates(ParseConfigOrDie("mcc311")));
}

TEST(ConfigDescriptionTest, DominatesFailsOnDifferentMnc) {
  EXPECT_FALSE(ParseConfigOrDie("mnc11").Dominates(ParseConfigOrDie("mnc12")));
}

TEST(ConfigDescriptionTest, DefaultConfigDominatesWhenMccMncLocaleMatch) {
  EXPECT_TRUE(ConfigDescription().Dominates(ParseConfigOrDie("hdpi")));
  EXPECT_TRUE(ConfigDescription().Dominates(ParseConfigOrDie("land")));
}

TEST(ConfigDescriptionTest, DefaultConfigFailsToDominateWhenMccMncLocaleDiffer) {
  EXPECT_FALSE(ConfigDescription().Dominates(ParseConfigOrDie("en-rUS")));
  EXPECT_FALSE(ConfigDescription().Dominates(ParseConfigOrDie("mcc310")));
  EXPECT_FALSE(ConfigDescription().Dominates(ParseConfigOrDie("mnc11")));
}

TEST(ConfigDescriptionTest, TestGrammaticalGenderQualifier) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("feminine", &config));
  EXPECT_EQ(android::ResTable_config::GRAMMATICAL_GENDER_FEMININE, config.grammaticalInflection);
  EXPECT_EQ(SDK_U, config.sdkVersion);
  EXPECT_EQ(std::string("feminine-v34"), config.toString().c_str());

  EXPECT_TRUE(TestParse("masculine", &config));
  EXPECT_EQ(android::ResTable_config::GRAMMATICAL_GENDER_MASCULINE, config.grammaticalInflection);
  EXPECT_EQ(SDK_U, config.sdkVersion);
  EXPECT_EQ(std::string("masculine-v34"), config.toString().c_str());

  EXPECT_TRUE(TestParse("neuter", &config));
  EXPECT_EQ(android::ResTable_config::GRAMMATICAL_GENDER_NEUTER, config.grammaticalInflection);
  EXPECT_EQ(SDK_U, config.sdkVersion);
  EXPECT_EQ(std::string("neuter-v34"), config.toString().c_str());
}

TEST(ConfigDescriptionTest, ParseInvalidVersionQualifier) {
  ConfigDescription config;
  EXPECT_FALSE(TestParse("-v34"));
  EXPECT_FALSE(TestParse("v0.3"));
  EXPECT_FALSE(TestParse("v3x"));
  EXPECT_FALSE(TestParse("v34."));
  EXPECT_FALSE(TestParse("v34.x"));
  EXPECT_FALSE(TestParse("v34.1x"));
  EXPECT_FALSE(TestParse("v3x.1"));
  EXPECT_FALSE(TestParse("v34.1.1"));
  EXPECT_FALSE(TestParse("v.37"));
  EXPECT_FALSE(TestParse("300x200-v"));
  EXPECT_FALSE(TestParse("300x200-v0.3"));
  EXPECT_FALSE(TestParse("300x200-v3x"));
  EXPECT_FALSE(TestParse("300x200-v34."));
  EXPECT_FALSE(TestParse("300x200-v34.x"));
  EXPECT_FALSE(TestParse("300x200-v34.1x"));
  EXPECT_FALSE(TestParse("300x200-v3x.1"));
  EXPECT_FALSE(TestParse("300x200-v34.1.1"));
  EXPECT_FALSE(TestParse("300x200-v.37"));
}

TEST(ConfigDescriptionTest, ParseValidVersionQualifier) {
  ConfigDescription config;
  EXPECT_TRUE(TestParse("v34", &config));
  EXPECT_EQ(34, config.sdkVersion);
  EXPECT_EQ(0, config.minorVersion);
  EXPECT_STREQ("v34", config.toString());

  EXPECT_TRUE(TestParse("v0", &config));
  EXPECT_EQ(0, config.sdkVersion);
  EXPECT_EQ(0, config.minorVersion);
  EXPECT_STREQ("", config.toString());

  EXPECT_TRUE(TestParse("v34.0", &config));
  EXPECT_EQ(34, config.sdkVersion);
  EXPECT_EQ(0, config.minorVersion);
  EXPECT_STREQ("v34", config.toString());

  EXPECT_TRUE(TestParse("v19876", &config));
  EXPECT_EQ(19876, config.sdkVersion);
  EXPECT_EQ(0, config.minorVersion);
  EXPECT_STREQ("v19876", config.toString());

  EXPECT_TRUE(TestParse("v19876.000", &config));
  EXPECT_EQ(19876, config.sdkVersion);
  EXPECT_EQ(0, config.minorVersion);
  EXPECT_STREQ("v19876", config.toString());

  EXPECT_TRUE(TestParse("v19876.23450", &config));
  EXPECT_EQ(19876, config.sdkVersion);
  EXPECT_EQ(23450, config.minorVersion);
  EXPECT_STREQ("v19876.23450", config.toString());

  EXPECT_TRUE(TestParse("v019876.023450", &config));
  EXPECT_EQ(19876, config.sdkVersion);
  EXPECT_EQ(23450, config.minorVersion);
  EXPECT_STREQ("v19876.23450", config.toString());

  EXPECT_TRUE(TestParse("v34.1", &config));
  EXPECT_EQ(34, config.sdkVersion);
  EXPECT_EQ(1, config.minorVersion);
  EXPECT_STREQ("v34.1", config.toString());
}

}  // namespace android
