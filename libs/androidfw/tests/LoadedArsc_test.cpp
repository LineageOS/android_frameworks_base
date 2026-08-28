/*
 * Copyright (C) 2016 The Android Open Source Project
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

#include "androidfw/LoadedArsc.h"

#include <android_content_res.h>
#include <flag_macros.h>

#include "android-base/file.h"
#include "androidfw/BigBuffer.h"
#include "androidfw/IDiagnostics.h"
#include "androidfw/ResourceUtils.h"
#include "androidfw/StringPool.h"

#include "TestHelpers.h"
#include "data/basic/R.h"
#include "data/libclient/R.h"
#include "data/overlayable/R.h"
#include "data/sparse/R.h"
#include "data/styles/R.h"
#include "data/system/R.h"

namespace app = com::android::app;
namespace basic = com::android::basic;
namespace libclient = com::android::libclient;
namespace overlayable = com::android::overlayable;
namespace sparse = com::android::sparse;

using ::android::base::ReadFileToString;
using ::testing::Eq;
using ::testing::Ge;
using ::testing::IsNull;
using ::testing::NotNull;
using ::testing::SizeIs;
using ::testing::StrEq;

using PolicyFlags = android::ResTable_overlayable_policy_header::PolicyFlags;

namespace android {

TEST(LoadedArscTest, LoadSinglePackageArsc) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetTestDataPath() + "/styles/styles.apk", "resources.arsc",
                                      &contents));

  auto loaded_arsc = LoadedArsc::Load(reinterpret_cast<const void*>(contents.data()),
                                                                    contents.length());
  ASSERT_THAT(loaded_arsc, NotNull());

  const LoadedPackage* package =
      loaded_arsc->GetPackageById(get_package_id(app::R::string::string_one));
  ASSERT_THAT(package, NotNull());
  EXPECT_THAT(package->GetPackageName(), StrEq("com.android.app"));
  EXPECT_THAT(package->GetPackageId(), Eq(0x7f));

  const uint8_t type_index = get_type_id(app::R::string::string_one) - 1;
  const uint16_t entry_index = get_entry_id(app::R::string::string_one);

  const TypeSpec* type_spec = package->GetTypeSpecByTypeIndex(type_index);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  auto type = type_spec->type_entries[0];
  ASSERT_TRUE(LoadedPackage::GetEntry(type.type, entry_index).has_value());
}

TEST(LoadedArscTest, LoadSharedLibrary) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetTestDataPath() + "/lib_one/lib_one.apk", "resources.arsc",
                                      &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());
  ASSERT_THAT(loaded_arsc, NotNull());

  const auto& packages = loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));
  EXPECT_TRUE(packages[0]->IsDynamic());
  EXPECT_THAT(packages[0]->GetPackageName(), StrEq("com.android.lib_one"));
  EXPECT_THAT(packages[0]->GetPackageId(), Eq(0));

  const auto& dynamic_pkg_map = packages[0]->GetDynamicPackageMap();

  // The library has no dependencies.
  ASSERT_TRUE(dynamic_pkg_map.empty());
}

TEST(LoadedArscTest, LoadAppLinkedAgainstSharedLibrary) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetTestDataPath() + "/libclient/libclient.apk",
                                      "resources.arsc", &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());
  ASSERT_THAT(loaded_arsc, NotNull());

  const auto& packages = loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));
  EXPECT_FALSE(packages[0]->IsDynamic());
  EXPECT_THAT(packages[0]->GetPackageName(), StrEq("com.android.libclient"));
  EXPECT_THAT(packages[0]->GetPackageId(), Eq(0x7f));

  const auto& dynamic_pkg_map = packages[0]->GetDynamicPackageMap();

  // The library has two dependencies.
  ASSERT_THAT(dynamic_pkg_map, SizeIs(2u));
  EXPECT_THAT(dynamic_pkg_map[0].package_name, StrEq("com.android.lib_one"));
  EXPECT_THAT(dynamic_pkg_map[0].package_id, Eq(0x02));

  EXPECT_THAT(dynamic_pkg_map[1].package_name, StrEq("com.android.lib_two"));
  EXPECT_THAT(dynamic_pkg_map[1].package_id, Eq(0x03));
}

TEST(LoadedArscTest, LoadAppAsSharedLibrary) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetTestDataPath() + "/appaslib/appaslib.apk",
                                      "resources.arsc", &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length(),
                                                                   nullptr /* GetFlagValuesFunc */,
                                                                   nullptr /* loaded_idmap */,
                                                                   PROPERTY_DYNAMIC);
  ASSERT_THAT(loaded_arsc, NotNull());

  const auto& packages = loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));
  EXPECT_TRUE(packages[0]->IsDynamic());
  EXPECT_THAT(packages[0]->GetPackageId(), Eq(0x7f));
}

TEST(LoadedArscTest, LoadFeatureSplit) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetTestDataPath() + "/feature/feature.apk", "resources.arsc",
                                      &contents));
  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());
  ASSERT_THAT(loaded_arsc, NotNull());

  const LoadedPackage* package =
      loaded_arsc->GetPackageById(get_package_id(basic::R::string::test3));
  ASSERT_THAT(package, NotNull());

  uint8_t type_index = get_type_id(basic::R::string::test3) - 1;
  uint8_t entry_index = get_entry_id(basic::R::string::test3);

  const TypeSpec* type_spec = package->GetTypeSpecByTypeIndex(type_index);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  auto type_name16 = package->GetTypeStringPool()->stringAt(type_spec->type_spec->id - 1);
  ASSERT_TRUE(type_name16.has_value());
  EXPECT_THAT(util::Utf16ToUtf8(*type_name16), StrEq("string"));

  ASSERT_TRUE(LoadedPackage::GetEntry(type_spec->type_entries[0].type, entry_index).has_value());
}

// AAPT(2) generates resource tables with chunks in a certain order. The rule is that
// a RES_TABLE_TYPE_TYPE with id `i` must always be preceded by a RES_TABLE_TYPE_SPEC_TYPE with
// id `i`. The RES_TABLE_TYPE_SPEC_TYPE does not need to be directly preceding, however.
//
// AAPT(2) generates something like:
//   RES_TABLE_TYPE_SPEC_TYPE id=1
//   RES_TABLE_TYPE_TYPE id=1
//   RES_TABLE_TYPE_SPEC_TYPE id=2
//   RES_TABLE_TYPE_TYPE id=2
//
// But the following is valid too:
//   RES_TABLE_TYPE_SPEC_TYPE id=1
//   RES_TABLE_TYPE_SPEC_TYPE id=2
//   RES_TABLE_TYPE_TYPE id=1
//   RES_TABLE_TYPE_TYPE id=2
//
TEST(LoadedArscTest, LoadOutOfOrderTypeSpecs) {
  std::string contents;
  ASSERT_TRUE(
      ReadFileFromZipToString(GetTestDataPath() + "/out_of_order_types/out_of_order_types.apk",
                              "resources.arsc", &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());
  ASSERT_THAT(loaded_arsc, NotNull());

  ASSERT_THAT(loaded_arsc->GetPackages(), SizeIs(1u));
  const auto& package = loaded_arsc->GetPackages()[0];
  ASSERT_THAT(package, NotNull());

  const TypeSpec* type_spec = package->GetTypeSpecByTypeIndex(0);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  type_spec = package->GetTypeSpecByTypeIndex(1);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));
}

TEST(LoadedArscTest, LoadOverlayable) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetTestDataPath() + "/overlayable/overlayable.apk",
                                      "resources.arsc", &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());

  ASSERT_THAT(loaded_arsc, NotNull());
  const LoadedPackage* package = loaded_arsc->GetPackageById(
      get_package_id(overlayable::R::string::not_overlayable));

  const OverlayableInfo* info = package->GetOverlayableInfo(
      overlayable::R::string::not_overlayable);
  ASSERT_THAT(info, IsNull());

  info = package->GetOverlayableInfo(overlayable::R::string::overlayable1);
  ASSERT_THAT(info, NotNull());
  EXPECT_THAT(info->name, Eq("OverlayableResources1"));
  EXPECT_THAT(info->actor, Eq("overlay://theme"));
  EXPECT_THAT(info->policy_flags, Eq(PolicyFlags::PUBLIC));

  info = package->GetOverlayableInfo(overlayable::R::string::overlayable2);
  ASSERT_THAT(info, NotNull());
  EXPECT_THAT(info->name, Eq("OverlayableResources1"));
  EXPECT_THAT(info->actor, Eq("overlay://theme"));
  EXPECT_THAT(info->policy_flags,
              Eq(PolicyFlags::SYSTEM_PARTITION
                 | PolicyFlags::PRODUCT_PARTITION));

  info = package->GetOverlayableInfo(overlayable::R::string::overlayable3);
  ASSERT_THAT(info, NotNull());
  EXPECT_THAT(info->name, Eq("OverlayableResources2"));
  EXPECT_THAT(info->actor, Eq("overlay://com.android.overlayable"));
  EXPECT_THAT(info->policy_flags,
              Eq(PolicyFlags::VENDOR_PARTITION
                 | PolicyFlags::PRODUCT_PARTITION));

  info = package->GetOverlayableInfo(overlayable::R::string::overlayable4);
  EXPECT_THAT(info->name, Eq("OverlayableResources1"));
  EXPECT_THAT(info->actor, Eq("overlay://theme"));
  ASSERT_THAT(info, NotNull());
  EXPECT_THAT(info->policy_flags, Eq(PolicyFlags::PUBLIC));
}

TEST(LoadedArscTest, ResourceIdentifierIterator) {
  std::string contents;
  ASSERT_TRUE(
      ReadFileFromZipToString(GetTestDataPath() + "/basic/basic.apk", "resources.arsc", &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());
  ASSERT_NE(nullptr, loaded_arsc);

  const std::vector<std::unique_ptr<const LoadedPackage>>& packages = loaded_arsc->GetPackages();
  ASSERT_EQ(1u, packages.size());
  ASSERT_EQ(std::string("com.android.basic"), packages[0]->GetPackageName());

  const auto& loaded_package = packages[0];
  auto iter = loaded_package->begin();
  auto end = loaded_package->end();

  ASSERT_NE(end, iter);
  ASSERT_EQ(0x7f010000u, *iter++);
  ASSERT_EQ(0x7f010001u, *iter++);
  ASSERT_EQ(0x7f020000u, *iter++);
  ASSERT_EQ(0x7f020001u, *iter++);
  ASSERT_EQ(0x7f030000u, *iter++);
  ASSERT_EQ(0x7f030001u, *iter++);
  ASSERT_EQ(0x7f030002u, *iter++);  // note: string without default, excluded by aapt2 dump
  ASSERT_EQ(0x7f040000u, *iter++);
  ASSERT_EQ(0x7f040001u, *iter++);
  ASSERT_EQ(0x7f040002u, *iter++);
  ASSERT_EQ(0x7f040003u, *iter++);
  ASSERT_EQ(0x7f040004u, *iter++);
  ASSERT_EQ(0x7f040005u, *iter++);
  ASSERT_EQ(0x7f040006u, *iter++);
  ASSERT_EQ(0x7f040007u, *iter++);
  ASSERT_EQ(0x7f040008u, *iter++);
  ASSERT_EQ(0x7f040009u, *iter++);
  ASSERT_EQ(0x7f04000au, *iter++);
  ASSERT_EQ(0x7f04000bu, *iter++);
  ASSERT_EQ(0x7f04000cu, *iter++);
  ASSERT_EQ(0x7f04000du, *iter++);
  ASSERT_EQ(0x7f050000u, *iter++);
  ASSERT_EQ(0x7f050001u, *iter++);
  ASSERT_EQ(0x7f060000u, *iter++);
  ASSERT_EQ(0x7f070000u, *iter++);
  ASSERT_EQ(0x7f070001u, *iter++);
  ASSERT_EQ(0x7f070002u, *iter++);
  ASSERT_EQ(0x7f070003u, *iter++);
  ASSERT_EQ(end, iter);
}

TEST(LoadedArscTest, GetOverlayableMap) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetTestDataPath() + "/overlayable/overlayable.apk",
                                      "resources.arsc", &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());
  ASSERT_NE(nullptr, loaded_arsc);

  const std::vector<std::unique_ptr<const LoadedPackage>>& packages = loaded_arsc->GetPackages();
  ASSERT_EQ(1u, packages.size());
  ASSERT_EQ(std::string("com.android.overlayable"), packages[0]->GetPackageName());

  const auto map = packages[0]->GetOverlayableMap();
  ASSERT_EQ(3, map.size());
  ASSERT_EQ(map.at("OverlayableResources1"), "overlay://theme");
  ASSERT_EQ(map.at("OverlayableResources2"), "overlay://com.android.overlayable");
  ASSERT_EQ(map.at("OverlayableResources3"), "");
}

TEST(LoadedArscTest, LoadCustomLoader) {
  auto asset = AssetsProvider::CreateAssetFromFile(GetTestDataPath() + "/loader/resources.arsc");
  ASSERT_THAT(asset, NotNull());

  const StringPiece data(
      reinterpret_cast<const char*>(asset->getBuffer(true /*wordAligned*/)),
      asset->getLength());

  std::unique_ptr<const LoadedArsc> loaded_arsc =
      LoadedArsc::Load(data.data(), data.length(), nullptr, nullptr, PROPERTY_LOADER);
  ASSERT_THAT(loaded_arsc, NotNull());

  const LoadedPackage* package =
      loaded_arsc->GetPackageById(get_package_id(overlayable::R::string::overlayable11));
  ASSERT_THAT(package, NotNull());
  EXPECT_THAT(package->GetPackageName(), StrEq("com.android.loader"));
  EXPECT_THAT(package->GetPackageId(), Eq(0x7f));

  const uint8_t type_index = get_type_id(overlayable::R::string::overlayable11) - 1;
  const uint16_t entry_index = get_entry_id(overlayable::R::string::overlayable11);

  const TypeSpec* type_spec = package->GetTypeSpecByTypeIndex(type_index);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  auto type = type_spec->type_entries[0];
  ASSERT_TRUE(LoadedPackage::GetEntry(type.type, entry_index).has_value());
}

// structs with size fields (like Res_value, ResTable_entry) should be
// backwards and forwards compatible (aka checking the size field against
// sizeof(Res_value) might not be backwards compatible.
// TEST(LoadedArscTest, LoadingShouldBeForwardsAndBackwardsCompatible) { ASSERT_TRUE(false); }

class LoadedArscParameterizedTest :
    public testing::TestWithParam<std::string> {
};

TEST_P(LoadedArscParameterizedTest, LoadSparseEntryApp) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetParam(), "resources.arsc", &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());
  ASSERT_THAT(loaded_arsc, NotNull());

  const LoadedPackage* package =
      loaded_arsc->GetPackageById(get_package_id(sparse::R::integer::foo_9));
  ASSERT_THAT(package, NotNull());

  const uint8_t type_index = get_type_id(sparse::R::integer::foo_9) - 1;
  const uint16_t entry_index = get_entry_id(sparse::R::integer::foo_9);

  const TypeSpec* type_spec = package->GetTypeSpecByTypeIndex(type_index);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  auto type = type_spec->type_entries[0];
  ASSERT_TRUE(LoadedPackage::GetEntry(type.type, entry_index).has_value());
}

TEST_P(LoadedArscParameterizedTest, FindSparseEntryApp) {
  std::string contents;
  ASSERT_TRUE(ReadFileFromZipToString(GetParam(), "resources.arsc", &contents));

  std::unique_ptr<const LoadedArsc> loaded_arsc = LoadedArsc::Load(contents.data(),
                                                                   contents.length());
  ASSERT_THAT(loaded_arsc, NotNull());

  const LoadedPackage* package =
      loaded_arsc->GetPackageById(get_package_id(sparse::R::string::only_land));
  ASSERT_THAT(package, NotNull());

  const uint8_t type_index = get_type_id(sparse::R::string::only_land) - 1;

  const TypeSpec* type_spec = package->GetTypeSpecByTypeIndex(type_index);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  // Type Entry with default orientation is not sparse encoded because the ratio of
  // populated entries to total entries is above threshold.
  // Only find out default locale because Soong build system will introduce pseudo
  // locales for the apk generated at runtime.
  auto type_entry_default = std::find_if(
    type_spec->type_entries.begin(), type_spec->type_entries.end(),
    [] (const TypeSpec::TypeEntry& x) { return x.config.orientation == 0 &&
                                               x.config.locale == 0; });
  ASSERT_NE(type_entry_default, type_spec->type_entries.end());
  ASSERT_EQ(type_entry_default->type->flags & ResTable_type::FLAG_SPARSE, 0);

  // Type Entry with land orientation is sparse encoded as expected.
  // Only find out default locale because Soong build system will introduce pseudo
  // locales for the apk generated at runtime.
  auto type_entry_land = std::find_if(
    type_spec->type_entries.begin(), type_spec->type_entries.end(),
    [](const TypeSpec::TypeEntry& x) { return x.config.orientation ==
                                              ResTable_config::ORIENTATION_LAND &&
                                              x.config.locale == 0; });
  ASSERT_NE(type_entry_land, type_spec->type_entries.end());
  ASSERT_NE(type_entry_land->type->flags & ResTable_type::FLAG_SPARSE, 0);

  // Test fetching a resource with only sparsely encoded configs by name.
  auto id = package->FindEntryByName(u"string", u"only_land");
  ASSERT_EQ(id.value(), fix_package_id(sparse::R::string::only_land, 0));
}

TEST(LoadedArscTest, LoadArscWithInvalidPackageId) {
  struct {
    ResTable_header table_header;
    ResTable_package package_header;
  } __attribute__((packed)) data = {};

  data.table_header.header.type = htods(RES_TABLE_TYPE);
  data.table_header.header.headerSize = htods(sizeof(data.table_header));
  data.table_header.header.size = htodl(sizeof(data));
  data.table_header.packageCount = htodl(1);

  data.package_header.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  data.package_header.header.headerSize = htods(sizeof(data.package_header));
  data.package_header.header.size = htodl(sizeof(data.package_header));
  data.package_header.id = htodl(256); // Invalid ID (> 255)
  data.package_header.typeStrings = htodl(sizeof(data.package_header));
  data.package_header.keyStrings = htodl(sizeof(data.package_header));

  auto loaded_arsc = LoadedArsc::Load(&data, sizeof(data));
  ASSERT_THAT(loaded_arsc, IsNull())
      << "Expected to fail loading but got " << loaded_arsc->GetPackages().size()
      << " packages, first ID " << loaded_arsc->GetPackages().at(0)->GetPackageId();
}

TEST(LoadedArscTest, LoadArscWithEntryComplexValidationMismatch) {
  struct {
    ResTable_header table_header;
    ResTable_package package_header;
    ResTable_typeSpec type_spec_header;
    uint32_t config_mask;
    ResTable_type type_header;
    uint32_t offset;
    ResTable_entry entry;
  } __attribute__((packed)) data = {};

  data.table_header.header.type = htods(RES_TABLE_TYPE);
  data.table_header.header.headerSize = htods(sizeof(data.table_header));
  data.table_header.header.size = htodl(sizeof(data));
  data.table_header.packageCount = htodl(1);

  data.package_header.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  data.package_header.header.headerSize = htods(sizeof(data.package_header));
  data.package_header.header.size = htodl(sizeof(data.package_header) +
                                          sizeof(data.type_spec_header) +
                                          sizeof(data.config_mask) +
                                          sizeof(data.type_header) +
                                          sizeof(data.offset) +
                                          sizeof(data.entry));
  data.package_header.id = htodl(127);
  data.package_header.typeStrings = htodl(sizeof(data.package_header));
  data.package_header.keyStrings = htodl(sizeof(data.package_header));

  data.type_spec_header.header.type = htods(RES_TABLE_TYPE_SPEC_TYPE);
  data.type_spec_header.header.headerSize = htods(sizeof(data.type_spec_header));
  data.type_spec_header.header.size = htodl(sizeof(data.type_spec_header) +
                                            sizeof(data.config_mask));
  data.type_spec_header.id = 1;
  data.type_spec_header.entryCount = htodl(1);
  data.config_mask = 0;

  data.type_header.header.type = htods(RES_TABLE_TYPE_TYPE);
  data.type_header.header.headerSize = htods(sizeof(data.type_header));
  data.type_header.header.size = htodl(sizeof(data.type_header) +
                                       sizeof(data.offset) +
                                       sizeof(data.entry));
  data.type_header.id = 1;
  data.type_header.entryCount = htodl(1);
  data.type_header.entriesStart = htodl(sizeof(data.type_header) + sizeof(data.offset));

  data.offset = 0;

  // Configure the entry with size = 16 (sizeof(ResTable_map_entry)), but with FLAG_COMPLEX = 0.
  // Since is_complex() is false, this is a simple entry and requires a Res_value following it.
  // The chunk has no room for Res_value, so validation must fail.
  data.entry.full.size = htods(sizeof(ResTable_map_entry));
  data.entry.full.flags = 0; // FLAG_COMPLEX is not set

  auto loaded_arsc = LoadedArsc::Load(&data, sizeof(data));
  ASSERT_THAT(loaded_arsc, NotNull());

  const auto& packages = loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));
  const TypeSpec* type_spec = packages[0]->GetTypeSpecByTypeIndex(0);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  auto entry = LoadedPackage::GetEntry(type_spec->type_entries[0].type, 0);
  EXPECT_FALSE(entry.has_value());
}

TEST(LoadedArscTest, LoadArscWithComplexEntrySizeTooSmallFails) {
  struct {
    ResTable_header table_header;
    ResTable_package package_header;
    ResTable_typeSpec type_spec_header;
    uint32_t config_mask;
    ResTable_type type_header;
    uint32_t offset;
    struct {
      ResTable_entry entry;
      Res_value value;
    } __attribute__((packed)) entry_with_value;
  } __attribute__((packed)) data = {};

  data.table_header.header.type = htods(RES_TABLE_TYPE);
  data.table_header.header.headerSize = htods(sizeof(data.table_header));
  data.table_header.header.size = htodl(sizeof(data));
  data.table_header.packageCount = htodl(1);

  data.package_header.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  data.package_header.header.headerSize = htods(sizeof(data.package_header));
  data.package_header.header.size = htodl(sizeof(data.package_header) +
                                          sizeof(data.type_spec_header) +
                                          sizeof(data.config_mask) +
                                          sizeof(data.type_header) +
                                          sizeof(data.offset) +
                                          sizeof(data.entry_with_value));
  data.package_header.id = htodl(127);
  data.package_header.typeStrings = htodl(sizeof(data.package_header));
  data.package_header.keyStrings = htodl(sizeof(data.package_header));

  data.type_spec_header.header.type = htods(RES_TABLE_TYPE_SPEC_TYPE);
  data.type_spec_header.header.headerSize = htods(sizeof(data.type_spec_header));
  data.type_spec_header.header.size = htodl(sizeof(data.type_spec_header) +
                                            sizeof(data.config_mask));
  data.type_spec_header.id = 1;
  data.type_spec_header.entryCount = htodl(1);
  data.config_mask = 0;

  data.type_header.header.type = htods(RES_TABLE_TYPE_TYPE);
  data.type_header.header.headerSize = htods(sizeof(data.type_header));
  data.type_header.header.size = htodl(sizeof(data.type_header) +
                                       sizeof(data.offset) +
                                       sizeof(data.entry_with_value));
  data.type_header.id = 1;
  data.type_header.entryCount = htodl(1);
  data.type_header.entriesStart = htodl(sizeof(data.type_header) + sizeof(data.offset));

  data.offset = 0;

  // Configure the entry with size = 8 (sizeof(ResTable_entry)), but with FLAG_COMPLEX = 1.
  // Since is_complex() is true, it is a map entry and must have
  // size >= sizeof(ResTable_map_entry) (16).
  // Even though there is a Res_value after offset 8, validation must fail
  // because entry_size < 16.
  data.entry_with_value.entry.full.size = htods(sizeof(ResTable_entry));
  data.entry_with_value.entry.full.flags = htods(ResTable_entry::FLAG_COMPLEX);
  data.entry_with_value.value.size = htods(sizeof(Res_value));

  auto loaded_arsc = LoadedArsc::Load(&data, sizeof(data));
  ASSERT_THAT(loaded_arsc, NotNull());

  const auto& packages = loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));
  const TypeSpec* type_spec = packages[0]->GetTypeSpecByTypeIndex(0);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  auto entry = LoadedPackage::GetEntry(type_spec->type_entries[0].type, 0);
  EXPECT_FALSE(entry.has_value());
}

TEST(LoadedArscTest, LoadArscWithSparseAndOffset16ValidationMismatch) {
  struct {
    ResTable_header table_header;
    ResTable_package package_header;
    ResTable_type type_header;
    uint16_t offsets[2];
  } __attribute__((packed)) data = {};

  data.table_header.header.type = htods(RES_TABLE_TYPE);
  data.table_header.header.headerSize = htods(sizeof(data.table_header));
  data.table_header.header.size = htodl(sizeof(data));
  data.table_header.packageCount = htodl(1);

  data.package_header.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  data.package_header.header.headerSize = htods(sizeof(data.package_header));
  data.package_header.header.size = htodl(sizeof(data.package_header) +
                                          sizeof(data.type_header) +
                                          sizeof(data.offsets));
  data.package_header.id = htodl(127);
  data.package_header.typeStrings = htodl(sizeof(data.package_header));
  data.package_header.keyStrings = htodl(sizeof(data.package_header));

  data.type_header.header.type = htods(RES_TABLE_TYPE_TYPE);
  data.type_header.header.headerSize = htods(sizeof(data.type_header));
  data.type_header.header.size = htodl(sizeof(data.type_header) + sizeof(data.offsets));
  data.type_header.id = 1;
  data.type_header.entryCount = htodl(2);
  data.type_header.entriesStart = htodl(sizeof(data.type_header) + sizeof(data.offsets));
  data.type_header.flags = ResTable_type::FLAG_SPARSE | ResTable_type::FLAG_OFFSET16;

  auto loaded_arsc = LoadedArsc::Load(&data, sizeof(data));
  ASSERT_THAT(loaded_arsc, IsNull())
      << "Expected to fail loading due to sparse/offset16 size mismatch";
}

TEST(LoadedArscTest, LoadArscWithSparseAndOffset16BothSetFails) {
  struct {
    ResTable_header table_header;
    ResTable_package package_header;
    ResTable_type type_header;
  } __attribute__((packed)) data = {};

  data.table_header.header.type = htods(RES_TABLE_TYPE);
  data.table_header.header.headerSize = htods(sizeof(data.table_header));
  data.table_header.header.size = htodl(sizeof(data));
  data.table_header.packageCount = htodl(1);

  data.package_header.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  data.package_header.header.headerSize = htods(sizeof(data.package_header));
  data.package_header.header.size = htodl(sizeof(data.package_header) +
                                          sizeof(data.type_header));
  data.package_header.id = htodl(127);
  data.package_header.typeStrings = htodl(sizeof(data.package_header));
  data.package_header.keyStrings = htodl(sizeof(data.package_header));

  data.type_header.header.type = htods(RES_TABLE_TYPE_TYPE);
  data.type_header.header.headerSize = htods(sizeof(data.type_header));
  data.type_header.header.size = htodl(sizeof(data.type_header));
  data.type_header.id = 1;
  data.type_header.entryCount = htodl(0);
  data.type_header.entriesStart = htodl(sizeof(data.type_header));
  data.type_header.flags = ResTable_type::FLAG_SPARSE | ResTable_type::FLAG_OFFSET16;

  auto loaded_arsc = LoadedArsc::Load(&data, sizeof(data));
  ASSERT_THAT(loaded_arsc, IsNull())
      << "Expected to fail loading because both FLAG_SPARSE and FLAG_OFFSET16 are set";
}

TEST(LoadedArscTest, LoadArscWithCompactAndComplexBothSetFails) {
  struct {
    ResTable_header table_header;
    ResTable_package package_header;
    ResTable_typeSpec type_spec_header;
    uint32_t config_mask;
    ResTable_type type_header;
    uint32_t offset;
    ResTable_entry entry;
  } __attribute__((packed)) data = {};

  data.table_header.header.type = htods(RES_TABLE_TYPE);
  data.table_header.header.headerSize = htods(sizeof(data.table_header));
  data.table_header.header.size = htodl(sizeof(data));
  data.table_header.packageCount = htodl(1);

  data.package_header.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  data.package_header.header.headerSize = htods(sizeof(data.package_header));
  data.package_header.header.size = htodl(sizeof(data.package_header) +
                                          sizeof(data.type_spec_header) +
                                          sizeof(data.config_mask) +
                                          sizeof(data.type_header) +
                                          sizeof(data.offset) +
                                          sizeof(data.entry));
  data.package_header.id = htodl(127);
  data.package_header.typeStrings = htodl(sizeof(data.package_header));
  data.package_header.keyStrings = htodl(sizeof(data.package_header));

  data.type_spec_header.header.type = htods(RES_TABLE_TYPE_SPEC_TYPE);
  data.type_spec_header.header.headerSize = htods(sizeof(data.type_spec_header));
  data.type_spec_header.header.size = htodl(sizeof(data.type_spec_header) +
                                            sizeof(data.config_mask));
  data.type_spec_header.id = 1;
  data.type_spec_header.entryCount = htodl(1);
  data.config_mask = 0;

  data.type_header.header.type = htods(RES_TABLE_TYPE_TYPE);
  data.type_header.header.headerSize = htods(sizeof(data.type_header));
  data.type_header.header.size = htodl(sizeof(data.type_header) +
                                       sizeof(data.offset) +
                                       sizeof(data.entry));
  data.type_header.id = 1;
  data.type_header.entryCount = htodl(1);
  data.type_header.entriesStart = htodl(sizeof(data.type_header) + sizeof(data.offset));

  data.offset = 0;

  // Configure the entry with both FLAG_COMPACT and FLAG_COMPLEX set.
  data.entry.compact.key = htods(0);
  data.entry.compact.flags = htods(ResTable_entry::FLAG_COMPACT | ResTable_entry::FLAG_COMPLEX);
  data.entry.compact.data = htodl(0);

  auto loaded_arsc = LoadedArsc::Load(&data, sizeof(data));
  ASSERT_THAT(loaded_arsc, NotNull());

  const auto& packages = loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));
  const TypeSpec* type_spec = packages[0]->GetTypeSpecByTypeIndex(0);
  ASSERT_THAT(type_spec, NotNull());
  ASSERT_THAT(type_spec->type_entries.size(), Ge(1u));

  auto entry = LoadedPackage::GetEntry(type_spec->type_entries[0].type, 0);
  EXPECT_FALSE(entry.has_value());
}

namespace {

// Helper structures and generator for synthetic RES_TABLE_BY_NAME_MAP_TYPE ARSC chunks.
// Synthetic in-memory chunk generation allows isolated parser fuzzing, boundary condition
// validation (zero entries, max caps, duplicate IDs, malformed chunks, out-of-bounds indices),
// and strict lifetime verification without depending on full external APK linker artifacts.
struct ByNameEntry {
  uint32_t compile_time_id;
  std::string name;
};

struct ByNameTarget {
  std::string target_package;
  std::vector<ByNameEntry> entries;
};

struct LoadedArscWithBuffer {
  std::unique_ptr<uint8_t[]> buffer;
  std::unique_ptr<const LoadedArsc> loaded_arsc;
};

LoadedArscWithBuffer BuildAndLoadArscWithByNameMaps(
    const std::vector<ByNameTarget>& targets) {
  NoOpDiagnostics diag;
  StringPool key_pool;
  std::vector<std::pair<size_t, std::vector<std::pair<uint32_t, size_t>>>> target_indices;

  for (const auto& target : targets) {
    size_t target_idx = key_pool.MakeRef(target.target_package).index();
    std::vector<std::pair<uint32_t, size_t>> entry_indices;
    for (const auto& entry : target.entries) {
      size_t name_idx = key_pool.MakeRef(entry.name).index();
      entry_indices.emplace_back(entry.compile_time_id, name_idx);
    }
    target_indices.emplace_back(target_idx, std::move(entry_indices));
  }

  BigBuffer key_pool_buffer(1024);
  StringPool::FlattenUtf8(&key_pool_buffer, key_pool, &diag);

  StringPool type_pool;
  BigBuffer type_pool_buffer(1024);
  StringPool::FlattenUtf8(&type_pool_buffer, type_pool, &diag);

  size_t package_header_size = sizeof(ResTable_package);
  size_t type_strings_offset = package_header_size;
  size_t key_strings_offset = type_strings_offset + type_pool_buffer.size();

  BigBuffer by_name_chunks(1024);
  for (const auto& [target_str_idx, entries] : target_indices) {
    ResTable_by_name_map_header chunk_header = {};
    chunk_header.header.type = htods(RES_TABLE_BY_NAME_MAP_TYPE);
    chunk_header.header.headerSize = htods(sizeof(ResTable_by_name_map_header));
    chunk_header.header.size = htodl(sizeof(ResTable_by_name_map_header) +
                                     entries.size() * sizeof(ResTable_by_name_map_entry));
    chunk_header.targetPackageKeyPoolRef.index = htodl(target_str_idx);
    chunk_header.count = htodl(entries.size());

    ResTable_by_name_map_header* h = by_name_chunks.NextBlock<ResTable_by_name_map_header>();
    *h = chunk_header;

    for (const auto& [res_id, name_idx] : entries) {
      ResTable_by_name_map_entry* e = by_name_chunks.NextBlock<ResTable_by_name_map_entry>();
      e->compileTimeResId = htodl(res_id);
      e->nameKeyPoolRef.index = htodl(name_idx);
    }
  }

  size_t package_size = key_strings_offset + key_pool_buffer.size() + by_name_chunks.size();

  ResTable_package pkg = {};
  pkg.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  pkg.header.headerSize = htods(sizeof(ResTable_package));
  pkg.header.size = htodl(package_size);
  pkg.id = htodl(0x7f);
  pkg.typeStrings = htodl(type_strings_offset);
  pkg.keyStrings = htodl(key_strings_offset);

  ResTable_header table = {};
  table.header.type = htods(RES_TABLE_TYPE);
  table.header.headerSize = htods(sizeof(ResTable_header));
  table.header.size = htodl(sizeof(ResTable_header) + package_size);
  table.packageCount = htodl(1);

  BigBuffer total_buffer(2048);
  *total_buffer.NextBlock<ResTable_header>() = table;
  *total_buffer.NextBlock<ResTable_package>() = pkg;
  total_buffer.AppendBuffer(std::move(type_pool_buffer));
  total_buffer.AppendBuffer(std::move(key_pool_buffer));
  total_buffer.AppendBuffer(std::move(by_name_chunks));

  auto data = util::Copy(total_buffer);
  auto loaded_arsc = LoadedArsc::Load(data.get(), total_buffer.size());
  return LoadedArscWithBuffer{
      .buffer = std::move(data),
      .loaded_arsc = std::move(loaded_arsc),
  };
}

}  // namespace

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapFlagDisabledSkipped,
    REQUIRES_FLAGS_DISABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameTarget> targets = {
      {"android", {{0x0104000a, "string/ok"}, {0x0104000b, "string/cancel"}}}};
  auto result = BuildAndLoadArscWithByNameMaps(targets);
  ASSERT_THAT(result.loaded_arsc, NotNull());

  const auto& packages = result.loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));

  const auto& by_name_maps = packages[0]->GetByNameIdMaps();
  EXPECT_THAT(by_name_maps, SizeIs(0u));
  EXPECT_THAT(packages[0]->GetByNameMapForPackage("android"), IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapSingleTarget,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameTarget> targets = {
      {"android", {{0x0104000a, "string/ok"}, {0x0104000b, "string/cancel"}}}};
  auto result = BuildAndLoadArscWithByNameMaps(targets);
  ASSERT_THAT(result.loaded_arsc, NotNull());

  const auto& packages = result.loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));

  const auto& by_name_maps = packages[0]->GetByNameIdMaps();
  ASSERT_THAT(by_name_maps, SizeIs(1u));
  EXPECT_EQ(by_name_maps[0].first, "android");
  EXPECT_THAT(by_name_maps[0].second, SizeIs(2u));

  const auto* android_map = packages[0]->GetByNameMapForPackage("android");
  ASSERT_THAT(android_map, NotNull());
  ASSERT_THAT(*android_map, SizeIs(2u));
  EXPECT_THAT(android_map->at(0x0104000a), StrEq("string/ok"));
  EXPECT_THAT(android_map->at(0x0104000b), StrEq("string/cancel"));
  EXPECT_THAT(packages[0]->GetByNameMapForPackage("non.existent.pkg"), IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapZeroEntriesValid,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameTarget> targets = {
      {"android", {}}};
  auto result = BuildAndLoadArscWithByNameMaps(targets);
  ASSERT_THAT(result.loaded_arsc, NotNull());

  const auto& packages = result.loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));

  const auto& by_name_maps = packages[0]->GetByNameIdMaps();
  ASSERT_THAT(by_name_maps, SizeIs(1u));
  EXPECT_EQ(by_name_maps[0].first, "android");
  EXPECT_THAT(by_name_maps[0].second, SizeIs(0u));

  const auto* android_map = packages[0]->GetByNameMapForPackage("android");
  ASSERT_THAT(android_map, NotNull());
  EXPECT_THAT(*android_map, SizeIs(0u));
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapMultipleTargets,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameTarget> targets = {
      {"android", {{0x0104000a, "string/ok"}, {0x0104000b, "string/cancel"}}},
      {"com.example.lib1", {{0x02040001, "color/accent"}}},
      {"com.example.lib2", {{0x03040001, "dimen/padding"}, {0x03040002, "dimen/margin"}}}};
  auto result = BuildAndLoadArscWithByNameMaps(targets);
  ASSERT_THAT(result.loaded_arsc, NotNull());

  const auto& packages = result.loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));

  const auto& by_name_maps = packages[0]->GetByNameIdMaps();
  ASSERT_THAT(by_name_maps, SizeIs(3u));

  const auto* android_map = packages[0]->GetByNameMapForPackage("android");
  ASSERT_THAT(android_map, NotNull());
  EXPECT_THAT(android_map->at(0x0104000a), StrEq("string/ok"));
  EXPECT_THAT(android_map->at(0x0104000b), StrEq("string/cancel"));

  const auto* lib1_map = packages[0]->GetByNameMapForPackage("com.example.lib1");
  ASSERT_THAT(lib1_map, NotNull());
  EXPECT_THAT(lib1_map->at(0x02040001), StrEq("color/accent"));

  const auto* lib2_map = packages[0]->GetByNameMapForPackage("com.example.lib2");
  ASSERT_THAT(lib2_map, NotNull());
  EXPECT_THAT(lib2_map->at(0x03040001), StrEq("dimen/padding"));
  EXPECT_THAT(lib2_map->at(0x03040002), StrEq("dimen/margin"));
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapMaxTargetsLimit,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameTarget> targets_10 = {
      {"pkg1", {{0x01040001, "string/res1"}}},
      {"pkg2", {{0x02040001, "string/res2"}}},
      {"pkg3", {{0x03040001, "string/res3"}}},
      {"pkg4", {{0x04040001, "string/res4"}}},
      {"pkg5", {{0x05040001, "string/res5"}}},
      {"pkg6", {{0x06040001, "string/res6"}}},
      {"pkg7", {{0x07040001, "string/res7"}}},
      {"pkg8", {{0x08040001, "string/res8"}}},
      {"pkg9", {{0x09040001, "string/res9"}}},
      {"pkg10", {{0x0a040001, "string/res10"}}}};
  auto res_10 = BuildAndLoadArscWithByNameMaps(targets_10);
  ASSERT_THAT(res_10.loaded_arsc, NotNull());
  EXPECT_THAT(res_10.loaded_arsc->GetPackages()[0]->GetByNameIdMaps(), SizeIs(10u));

  std::vector<ByNameTarget> targets_11 = targets_10;
  targets_11.push_back({"pkg11", {{0x0b040001, "string/res11"}}});
  auto res_11 = BuildAndLoadArscWithByNameMaps(targets_11);
  EXPECT_THAT(res_11.loaded_arsc, IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapMaxEntriesLimit,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameEntry> entries_4096;
  entries_4096.reserve(4096);
  for (uint32_t i = 0; i < 4096; ++i) {
    entries_4096.push_back({0x01040000 + i, "string/res_" + std::to_string(i)});
  }
  std::vector<ByNameTarget> targets_4096 = {{"android", entries_4096}};
  auto res_4096 = BuildAndLoadArscWithByNameMaps(targets_4096);
  ASSERT_THAT(res_4096.loaded_arsc, NotNull());
  const auto* android_map =
      res_4096.loaded_arsc->GetPackages()[0]->GetByNameMapForPackage("android");
  ASSERT_THAT(android_map, NotNull());
  EXPECT_THAT(*android_map, SizeIs(4096u));

  std::vector<ByNameEntry> entries_4097 = entries_4096;
  entries_4097.push_back({0x01040000 + 4096, "string/res_4096"});
  std::vector<ByNameTarget> targets_4097 = {{"android", entries_4097}};
  auto res_4097 = BuildAndLoadArscWithByNameMaps(targets_4097);
  EXPECT_THAT(res_4097.loaded_arsc, IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapMultipleChunksSameTargetMerged,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  NoOpDiagnostics diag;
  StringPool key_pool;
  size_t target_idx = key_pool.MakeRef("android").index();
  size_t res1_idx = key_pool.MakeRef("string/res1").index();
  size_t res2_idx = key_pool.MakeRef("string/res2").index();
  size_t res3_idx = key_pool.MakeRef("string/res3").index();
  size_t res4_idx = key_pool.MakeRef("string/res4").index();

  BigBuffer key_pool_buffer(1024);
  StringPool::FlattenUtf8(&key_pool_buffer, key_pool, &diag);

  StringPool type_pool;
  BigBuffer type_pool_buffer(1024);
  StringPool::FlattenUtf8(&type_pool_buffer, type_pool, &diag);

  size_t package_header_size = sizeof(ResTable_package);
  size_t type_strings_offset = package_header_size;
  size_t key_strings_offset = type_strings_offset + type_pool_buffer.size();

  BigBuffer by_name_chunks(1024);

  // Chunk 1 for target "android": res1 and res2
  ResTable_by_name_map_header chunk1_header = {};
  chunk1_header.header.type = htods(RES_TABLE_BY_NAME_MAP_TYPE);
  chunk1_header.header.headerSize = htods(sizeof(ResTable_by_name_map_header));
  chunk1_header.header.size = htodl(sizeof(ResTable_by_name_map_header) +
                                    2 * sizeof(ResTable_by_name_map_entry));
  chunk1_header.targetPackageKeyPoolRef.index = htodl(target_idx);
  chunk1_header.count = htodl(2);
  *by_name_chunks.NextBlock<ResTable_by_name_map_header>() = chunk1_header;

  ResTable_by_name_map_entry e1 = {};
  e1.compileTimeResId = htodl(0x01040001);
  e1.nameKeyPoolRef.index = htodl(res1_idx);
  *by_name_chunks.NextBlock<ResTable_by_name_map_entry>() = e1;

  ResTable_by_name_map_entry e2 = {};
  e2.compileTimeResId = htodl(0x01040002);
  e2.nameKeyPoolRef.index = htodl(res2_idx);
  *by_name_chunks.NextBlock<ResTable_by_name_map_entry>() = e2;

  // Chunk 2 for target "android": res3 and res4
  ResTable_by_name_map_header chunk2_header = {};
  chunk2_header.header.type = htods(RES_TABLE_BY_NAME_MAP_TYPE);
  chunk2_header.header.headerSize = htods(sizeof(ResTable_by_name_map_header));
  chunk2_header.header.size = htodl(sizeof(ResTable_by_name_map_header) +
                                    2 * sizeof(ResTable_by_name_map_entry));
  chunk2_header.targetPackageKeyPoolRef.index = htodl(target_idx);
  chunk2_header.count = htodl(2);
  *by_name_chunks.NextBlock<ResTable_by_name_map_header>() = chunk2_header;

  ResTable_by_name_map_entry e3 = {};
  e3.compileTimeResId = htodl(0x01040003);
  e3.nameKeyPoolRef.index = htodl(res3_idx);
  *by_name_chunks.NextBlock<ResTable_by_name_map_entry>() = e3;

  ResTable_by_name_map_entry e4 = {};
  e4.compileTimeResId = htodl(0x01040004);
  e4.nameKeyPoolRef.index = htodl(res4_idx);
  *by_name_chunks.NextBlock<ResTable_by_name_map_entry>() = e4;

  size_t package_size = key_strings_offset + key_pool_buffer.size() + by_name_chunks.size();

  ResTable_package pkg = {};
  pkg.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  pkg.header.headerSize = htods(sizeof(ResTable_package));
  pkg.header.size = htodl(package_size);
  pkg.id = htodl(0x7f);
  pkg.typeStrings = htodl(type_strings_offset);
  pkg.keyStrings = htodl(key_strings_offset);

  ResTable_header table = {};
  table.header.type = htods(RES_TABLE_TYPE);
  table.header.headerSize = htods(sizeof(ResTable_header));
  table.header.size = htodl(sizeof(ResTable_header) + package_size);
  table.packageCount = htodl(1);

  BigBuffer total_buffer(2048);
  *total_buffer.NextBlock<ResTable_header>() = table;
  *total_buffer.NextBlock<ResTable_package>() = pkg;
  total_buffer.AppendBuffer(std::move(type_pool_buffer));
  total_buffer.AppendBuffer(std::move(key_pool_buffer));
  total_buffer.AppendBuffer(std::move(by_name_chunks));

  auto data = util::Copy(total_buffer);
  auto loaded_arsc = LoadedArsc::Load(data.get(), total_buffer.size());
  ASSERT_THAT(loaded_arsc, NotNull());

  const auto& packages = loaded_arsc->GetPackages();
  ASSERT_THAT(packages, SizeIs(1u));

  const auto& by_name_maps = packages[0]->GetByNameIdMaps();
  ASSERT_THAT(by_name_maps, SizeIs(1u));
  EXPECT_EQ(by_name_maps[0].first, "android");

  const auto* android_map = packages[0]->GetByNameMapForPackage("android");
  ASSERT_THAT(android_map, NotNull());
  ASSERT_THAT(*android_map, SizeIs(4u));
  EXPECT_THAT(android_map->at(0x01040001), StrEq("string/res1"));
  EXPECT_THAT(android_map->at(0x01040002), StrEq("string/res2"));
  EXPECT_THAT(android_map->at(0x01040003), StrEq("string/res3"));
  EXPECT_THAT(android_map->at(0x01040004), StrEq("string/res4"));
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapMultipleChunksExceedMaxEntriesRejected,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  NoOpDiagnostics diag;
  StringPool key_pool;
  size_t target_idx = key_pool.MakeRef("android").index();
  size_t name_idx = key_pool.MakeRef("string/res").index();

  BigBuffer key_pool_buffer(1024);
  StringPool::FlattenUtf8(&key_pool_buffer, key_pool, &diag);

  StringPool type_pool;
  BigBuffer type_pool_buffer(1024);
  StringPool::FlattenUtf8(&type_pool_buffer, type_pool, &diag);

  size_t package_header_size = sizeof(ResTable_package);
  size_t type_strings_offset = package_header_size;
  size_t key_strings_offset = type_strings_offset + type_pool_buffer.size();

  BigBuffer by_name_chunks(4096);

  // Chunk 1: 3000 entries
  constexpr size_t kChunk1Count = 3000;
  ResTable_by_name_map_header chunk1_header = {};
  chunk1_header.header.type = htods(RES_TABLE_BY_NAME_MAP_TYPE);
  chunk1_header.header.headerSize = htods(sizeof(ResTable_by_name_map_header));
  chunk1_header.header.size = htodl(sizeof(ResTable_by_name_map_header) +
                                    kChunk1Count * sizeof(ResTable_by_name_map_entry));
  chunk1_header.targetPackageKeyPoolRef.index = htodl(target_idx);
  chunk1_header.count = htodl(kChunk1Count);
  *by_name_chunks.NextBlock<ResTable_by_name_map_header>() = chunk1_header;
  for (uint32_t i = 0; i < kChunk1Count; ++i) {
    ResTable_by_name_map_entry e = {};
    e.compileTimeResId = htodl(0x01040000 + i);
    e.nameKeyPoolRef.index = htodl(name_idx);
    *by_name_chunks.NextBlock<ResTable_by_name_map_entry>() = e;
  }

  // Chunk 2: 1097 entries (3000 + 1097 = 4097 > 4096)
  constexpr size_t kChunk2Count = 1097;
  ResTable_by_name_map_header chunk2_header = {};
  chunk2_header.header.type = htods(RES_TABLE_BY_NAME_MAP_TYPE);
  chunk2_header.header.headerSize = htods(sizeof(ResTable_by_name_map_header));
  chunk2_header.header.size = htodl(sizeof(ResTable_by_name_map_header) +
                                    kChunk2Count * sizeof(ResTable_by_name_map_entry));
  chunk2_header.targetPackageKeyPoolRef.index = htodl(target_idx);
  chunk2_header.count = htodl(kChunk2Count);
  *by_name_chunks.NextBlock<ResTable_by_name_map_header>() = chunk2_header;
  for (uint32_t i = 0; i < kChunk2Count; ++i) {
    ResTable_by_name_map_entry e = {};
    e.compileTimeResId = htodl(0x01040000 + kChunk1Count + i);
    e.nameKeyPoolRef.index = htodl(name_idx);
    *by_name_chunks.NextBlock<ResTable_by_name_map_entry>() = e;
  }

  size_t package_size = key_strings_offset + key_pool_buffer.size() + by_name_chunks.size();

  ResTable_package pkg = {};
  pkg.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  pkg.header.headerSize = htods(sizeof(ResTable_package));
  pkg.header.size = htodl(package_size);
  pkg.id = htodl(0x7f);
  pkg.typeStrings = htodl(type_strings_offset);
  pkg.keyStrings = htodl(key_strings_offset);

  ResTable_header table = {};
  table.header.type = htods(RES_TABLE_TYPE);
  table.header.headerSize = htods(sizeof(ResTable_header));
  table.header.size = htodl(sizeof(ResTable_header) + package_size);
  table.packageCount = htodl(1);

  BigBuffer total_buffer(4096);
  *total_buffer.NextBlock<ResTable_header>() = table;
  *total_buffer.NextBlock<ResTable_package>() = pkg;
  total_buffer.AppendBuffer(std::move(type_pool_buffer));
  total_buffer.AppendBuffer(std::move(key_pool_buffer));
  total_buffer.AppendBuffer(std::move(by_name_chunks));

  auto data = util::Copy(total_buffer);
  auto loaded_arsc = LoadedArsc::Load(data.get(), total_buffer.size());
  EXPECT_THAT(loaded_arsc, IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapDuplicateCompileTimeIdRejected,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameTarget> targets = {
      {"android", {{0x0104000a, "string/ok"}, {0x0104000a, "string/duplicate"}}}};
  auto result = BuildAndLoadArscWithByNameMaps(targets);
  EXPECT_THAT(result.loaded_arsc, IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapInvalidTargetStringIndexRejected,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  NoOpDiagnostics diag;
  StringPool key_pool;
  key_pool.MakeRef("android");
  BigBuffer key_pool_buffer(1024);
  StringPool::FlattenUtf8(&key_pool_buffer, key_pool, &diag);

  StringPool type_pool;
  BigBuffer type_pool_buffer(1024);
  StringPool::FlattenUtf8(&type_pool_buffer, type_pool, &diag);

  size_t package_header_size = sizeof(ResTable_package);
  size_t type_strings_offset = package_header_size;
  size_t key_strings_offset = type_strings_offset + type_pool_buffer.size();

  BigBuffer by_name_chunks(1024);
  ResTable_by_name_map_header chunk_header = {};
  chunk_header.header.type = htods(RES_TABLE_BY_NAME_MAP_TYPE);
  chunk_header.header.headerSize = htods(sizeof(ResTable_by_name_map_header));
  chunk_header.header.size = htodl(sizeof(ResTable_by_name_map_header)
                                   + sizeof(ResTable_by_name_map_entry));
  chunk_header.targetPackageKeyPoolRef.index = htodl(999);  // Out of bounds
  chunk_header.count = htodl(1);
  *by_name_chunks.NextBlock<ResTable_by_name_map_header>() = chunk_header;

  ResTable_by_name_map_entry entry = {};
  entry.compileTimeResId = htodl(0x01040001);
  entry.nameKeyPoolRef.index = htodl(0);
  *by_name_chunks.NextBlock<ResTable_by_name_map_entry>() = entry;

  size_t package_size = key_strings_offset + key_pool_buffer.size() + by_name_chunks.size();

  ResTable_package pkg = {};
  pkg.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  pkg.header.headerSize = htods(sizeof(ResTable_package));
  pkg.header.size = htodl(package_size);
  pkg.id = htodl(0x7f);
  pkg.typeStrings = htodl(type_strings_offset);
  pkg.keyStrings = htodl(key_strings_offset);

  ResTable_header table = {};
  table.header.type = htods(RES_TABLE_TYPE);
  table.header.headerSize = htods(sizeof(ResTable_header));
  table.header.size = htodl(sizeof(ResTable_header) + package_size);
  table.packageCount = htodl(1);

  BigBuffer total_buffer(2048);
  *total_buffer.NextBlock<ResTable_header>() = table;
  *total_buffer.NextBlock<ResTable_package>() = pkg;
  total_buffer.AppendBuffer(std::move(type_pool_buffer));
  total_buffer.AppendBuffer(std::move(key_pool_buffer));
  total_buffer.AppendBuffer(std::move(by_name_chunks));

  auto data = util::Copy(total_buffer);
  auto loaded_arsc = LoadedArsc::Load(data.get(), total_buffer.size());
  EXPECT_THAT(loaded_arsc, IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapEmptyTargetPackageNameRejected,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameTarget> targets = {
      {"", {{0x01040001, "string/res1"}}}};
  auto result = BuildAndLoadArscWithByNameMaps(targets);
  EXPECT_THAT(result.loaded_arsc, IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapInvalidNameStringIndexRejected,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  NoOpDiagnostics diag;
  StringPool key_pool;
  key_pool.MakeRef("android");
  BigBuffer key_pool_buffer(1024);
  StringPool::FlattenUtf8(&key_pool_buffer, key_pool, &diag);

  StringPool type_pool;
  BigBuffer type_pool_buffer(1024);
  StringPool::FlattenUtf8(&type_pool_buffer, type_pool, &diag);

  size_t package_header_size = sizeof(ResTable_package);
  size_t type_strings_offset = package_header_size;
  size_t key_strings_offset = type_strings_offset + type_pool_buffer.size();

  BigBuffer by_name_chunks(1024);
  ResTable_by_name_map_header chunk_header = {};
  chunk_header.header.type = htods(RES_TABLE_BY_NAME_MAP_TYPE);
  chunk_header.header.headerSize = htods(sizeof(ResTable_by_name_map_header));
  chunk_header.header.size = htodl(sizeof(ResTable_by_name_map_header)
                                   + sizeof(ResTable_by_name_map_entry));
  chunk_header.targetPackageKeyPoolRef.index = htodl(0);
  chunk_header.count = htodl(1);
  *by_name_chunks.NextBlock<ResTable_by_name_map_header>() = chunk_header;

  ResTable_by_name_map_entry entry = {};
  entry.compileTimeResId = htodl(0x01040001);
  entry.nameKeyPoolRef.index = htodl(999);  // Out of bounds
  *by_name_chunks.NextBlock<ResTable_by_name_map_entry>() = entry;

  size_t package_size = key_strings_offset + key_pool_buffer.size() + by_name_chunks.size();

  ResTable_package pkg = {};
  pkg.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  pkg.header.headerSize = htods(sizeof(ResTable_package));
  pkg.header.size = htodl(package_size);
  pkg.id = htodl(0x7f);
  pkg.typeStrings = htodl(type_strings_offset);
  pkg.keyStrings = htodl(key_strings_offset);

  ResTable_header table = {};
  table.header.type = htods(RES_TABLE_TYPE);
  table.header.headerSize = htods(sizeof(ResTable_header));
  table.header.size = htodl(sizeof(ResTable_header) + package_size);
  table.packageCount = htodl(1);

  BigBuffer total_buffer(2048);
  *total_buffer.NextBlock<ResTable_header>() = table;
  *total_buffer.NextBlock<ResTable_package>() = pkg;
  total_buffer.AppendBuffer(std::move(type_pool_buffer));
  total_buffer.AppendBuffer(std::move(key_pool_buffer));
  total_buffer.AppendBuffer(std::move(by_name_chunks));

  auto data = util::Copy(total_buffer);
  auto loaded_arsc = LoadedArsc::Load(data.get(), total_buffer.size());
  EXPECT_THAT(loaded_arsc, IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapEmptyResourceNameRejected,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  std::vector<ByNameTarget> targets = {
      {"android", {{0x01040001, ""}}}};
  auto result = BuildAndLoadArscWithByNameMaps(targets);
  EXPECT_THAT(result.loaded_arsc, IsNull());
}

TEST_WITH_FLAGS(
    LoadedArscTest,
    LoadByNameMapMalformedChunkTooSmallRejected,
    REQUIRES_FLAGS_ENABLED(
        ACONFIG_FLAG(android::content::res, generate_external_resource_idmaps))) {
  NoOpDiagnostics diag;
  StringPool key_pool;
  key_pool.MakeRef("android");
  key_pool.MakeRef("string/ok");
  BigBuffer key_pool_buffer(1024);
  StringPool::FlattenUtf8(&key_pool_buffer, key_pool, &diag);

  StringPool type_pool;
  BigBuffer type_pool_buffer(1024);
  StringPool::FlattenUtf8(&type_pool_buffer, type_pool, &diag);

  size_t package_header_size = sizeof(ResTable_package);
  size_t type_strings_offset = package_header_size;
  size_t key_strings_offset = type_strings_offset + type_pool_buffer.size();

  BigBuffer by_name_chunks(1024);
  ResTable_by_name_map_header chunk_header = {};
  chunk_header.header.type = htods(RES_TABLE_BY_NAME_MAP_TYPE);
  chunk_header.header.headerSize = htods(sizeof(ResTable_by_name_map_header));
  chunk_header.header.size = htodl(sizeof(ResTable_by_name_map_header));
  chunk_header.targetPackageKeyPoolRef.index = htodl(0);
  chunk_header.count = htodl(5);
  *by_name_chunks.NextBlock<ResTable_by_name_map_header>() = chunk_header;

  size_t package_size = key_strings_offset + key_pool_buffer.size() + by_name_chunks.size();

  ResTable_package pkg = {};
  pkg.header.type = htods(RES_TABLE_PACKAGE_TYPE);
  pkg.header.headerSize = htods(sizeof(ResTable_package));
  pkg.header.size = htodl(package_size);
  pkg.id = htodl(0x7f);
  pkg.typeStrings = htodl(type_strings_offset);
  pkg.keyStrings = htodl(key_strings_offset);

  ResTable_header table = {};
  table.header.type = htods(RES_TABLE_TYPE);
  table.header.headerSize = htods(sizeof(ResTable_header));
  table.header.size = htodl(sizeof(ResTable_header) + package_size);
  table.packageCount = htodl(1);

  BigBuffer total_buffer(2048);
  *total_buffer.NextBlock<ResTable_header>() = table;
  *total_buffer.NextBlock<ResTable_package>() = pkg;
  total_buffer.AppendBuffer(std::move(type_pool_buffer));
  total_buffer.AppendBuffer(std::move(key_pool_buffer));
  total_buffer.AppendBuffer(std::move(by_name_chunks));

  auto data = util::Copy(total_buffer);
  auto loaded_arsc = LoadedArsc::Load(data.get(), total_buffer.size());
  EXPECT_THAT(loaded_arsc, IsNull());
}




INSTANTIATE_TEST_SUITE_P(
        FrameWorkResourcesLoadedArscTests,
        LoadedArscParameterizedTest,
        ::testing::Values(
          base::GetExecutableDirectory() + "/tests/data/sparse/sparse.apk",
          base::GetExecutableDirectory() + "/FrameworkResourcesSparseTestApp.apk"
        ));

}  // namespace android
