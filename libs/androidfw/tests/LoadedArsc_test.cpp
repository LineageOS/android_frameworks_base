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

#include "android-base/file.h"
#include "androidfw/ResourceUtils.h"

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


INSTANTIATE_TEST_SUITE_P(
        FrameWorkResourcesLoadedArscTests,
        LoadedArscParameterizedTest,
        ::testing::Values(
          base::GetExecutableDirectory() + "/tests/data/sparse/sparse.apk",
          base::GetExecutableDirectory() + "/FrameworkResourcesSparseTestApp.apk"
        ));

}  // namespace android
