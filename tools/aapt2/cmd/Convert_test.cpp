/*
 * Copyright (C) 2018 The Android Open Source Project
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

#include "Convert.h"

#include "LoadedApk.h"
#include "format/Archive.h"
#include "test/Builders.h"
#include "test/Common.h"
#include "test/Test.h"
#include "ziparchive/zip_archive.h"

using testing::AnyOfArray;
using testing::Eq;
using testing::IsNull;
using testing::Ne;
using testing::Not;
using testing::NotNull;
using testing::SizeIs;

namespace aapt {
using namespace aapt::test;

using ConvertTest = CommandTestFixture;

TEST_F(ConvertTest, RemoveRawXmlStrings) {
  StdErrDiagnostics diag;
  const std::string compiled_files_dir = GetTestPath("compiled");
  ASSERT_TRUE(CompileFile(GetTestPath("res/xml/test.xml"), R"(<Item AgentCode="007"/>)",
                          compiled_files_dir, &diag));

  const std::string out_apk = GetTestPath("out.apk");
  std::vector<std::string> link_args = {
      "--manifest", GetDefaultManifest(),
      "-o", out_apk,
      "--keep-raw-values",
      "--proto-format"
  };

  ASSERT_TRUE(Link(link_args, compiled_files_dir, &diag));
  const std::string out_convert_apk = GetTestPath("out_convert.apk");
  std::vector<android::StringPiece> convert_args = {
      "-o", out_convert_apk,
      "--output-format", "binary",
      out_apk,
  };
  ASSERT_THAT(ConvertCommand().Execute(convert_args, &std::cerr), Eq(0));

  // Load the binary xml tree
  android::ResXMLTree tree;
  std::unique_ptr<LoadedApk> apk = LoadedApk::LoadApkFromPath(out_convert_apk, &diag);

  std::unique_ptr<io::IData> data = OpenFileAsData(apk.get(), "res/xml/test.xml");
  ASSERT_THAT(data, Ne(nullptr));

  AssertLoadXml(apk.get(), data.get(), &tree);

  // Check that the raw string index has not been assigned
  EXPECT_THAT(tree.getAttributeValueStringID(0), Eq(-1));
}

TEST_F(ConvertTest, KeepRawXmlStrings) {
  StdErrDiagnostics diag;
  const std::string compiled_files_dir = GetTestPath("compiled");
  ASSERT_TRUE(CompileFile(GetTestPath("res/xml/test.xml"), R"(<Item AgentCode="007"/>)",
                          compiled_files_dir, &diag));

  const std::string out_apk = GetTestPath("out.apk");
  std::vector<std::string> link_args = {
      "--manifest", GetDefaultManifest(),
      "-o", out_apk,
      "--keep-raw-values",
      "--proto-format"
  };

  ASSERT_TRUE(Link(link_args, compiled_files_dir, &diag));

  const std::string out_convert_apk = GetTestPath("out_convert.apk");
  std::vector<android::StringPiece> convert_args = {
      "-o", out_convert_apk,
      "--output-format", "binary",
      "--keep-raw-values",
      out_apk,
  };
  ASSERT_THAT(ConvertCommand().Execute(convert_args, &std::cerr), Eq(0));

  // Load the binary xml tree
  android::ResXMLTree tree;
  std::unique_ptr<LoadedApk> apk = LoadedApk::LoadApkFromPath(out_convert_apk, &diag);

  std::unique_ptr<io::IData> data = OpenFileAsData(apk.get(), "res/xml/test.xml");
  ASSERT_THAT(data, Ne(nullptr));

  AssertLoadXml(apk.get(), data.get(), &tree);

  // Check that the raw string index has been set to the correct string pool entry
  int32_t raw_index = tree.getAttributeValueStringID(0);
  ASSERT_THAT(raw_index, Ne(-1));
  EXPECT_THAT(android::util::GetString(tree.getStrings(), static_cast<size_t>(raw_index)),
              Eq("007"));
}

TEST_F(ConvertTest, ConvertWithOthroughput) {
  StdErrDiagnostics diag;
  std::string content(500, 'a');
  const std::string compiled_files_dir = GetTestPath("compiled");
  ASSERT_TRUE(CompileFile(GetTestPath("res/xml/test.xml"), R"(<Item AgentCode="007"/>)",
                          compiled_files_dir, &diag));

  const std::string out_apk = GetTestPath("out.apk");
  std::vector<std::string> link_args = {"--manifest", GetDefaultManifest(), "-o",
                                        out_apk,      "-Othroughput",       "--proto-format"};

  ASSERT_TRUE(Link(link_args, compiled_files_dir, &diag));

  // Verify the linked APK has min compression
  {
    std::unique_ptr<LoadedApk> apk = LoadedApk::LoadApkFromPath(out_apk, &diag);
    ASSERT_THAT(apk, Ne(nullptr));
    io::IFile* file = apk->GetFileCollection()->FindFile("res/xml/test.xml");
    ASSERT_THAT(file, Ne(nullptr));
    EXPECT_TRUE(file->WasCompressed());
    EXPECT_TRUE(file->UsesMinCompression());
  }

  const std::string out_convert_apk = GetTestPath("out_convert.apk");
  std::vector<android::StringPiece> convert_args = {
      "-o", out_convert_apk, "-Othroughput", "--output-format", "binary", out_apk,
  };
  ASSERT_THAT(ConvertCommand().Execute(convert_args, &std::cerr), Eq(0));

  // Verify that using -Othroughput enables min compression
  {
    std::unique_ptr<LoadedApk> apk = LoadedApk::LoadApkFromPath(out_convert_apk, &diag);
    ASSERT_THAT(apk, Ne(nullptr));
    io::IFile* file = apk->GetFileCollection()->FindFile("res/xml/test.xml");
    ASSERT_THAT(file, Ne(nullptr));
    EXPECT_TRUE(file->WasCompressed());
    EXPECT_TRUE(file->UsesMinCompression());
  }

  convert_args = {
      "-o", out_convert_apk, "--output-format", "binary", out_apk,
  };
  ASSERT_THAT(ConvertCommand().Execute(convert_args, &std::cerr), Eq(0));

  // Verify that without -Othroughput the apk is maximally compressed
  {
    std::unique_ptr<LoadedApk> apk = LoadedApk::LoadApkFromPath(out_convert_apk, &diag);
    ASSERT_THAT(apk, Ne(nullptr));
    io::IFile* file = apk->GetFileCollection()->FindFile("res/xml/test.xml");
    ASSERT_THAT(file, Ne(nullptr));
    EXPECT_TRUE(file->WasCompressed());
    EXPECT_TRUE(file->UsesMaxCompression());
  }
}

TEST_F(ConvertTest, DuplicateEntriesWrittenOnce) {
  StdErrDiagnostics diag;
  const std::string apk_path =
      file::BuildPath({android::base::GetExecutableDirectory(),
                       "integration-tests", "ConvertTest", "duplicate_entries.apk"});

  const std::string out_convert_apk = GetTestPath("out_convert.apk");
  std::vector<android::StringPiece> convert_args = {
      "-o", out_convert_apk,
      "--output-format", "proto",
      apk_path
  };
  ASSERT_THAT(ConvertCommand().Execute(convert_args, &std::cerr), Eq(0));

  ZipArchiveHandle handle;
  ASSERT_THAT(OpenArchive(out_convert_apk.c_str(), &handle), Eq(0));

  void* cookie = nullptr;

  int32_t result = StartIteration(handle, &cookie, "res/theme/10", "");

  // If this is -5, that means we've found a duplicate entry and this test has failed
  EXPECT_THAT(result, Eq(0));

  // But if read succeeds, verify only one res/theme/10 entry
  int count = 0;

  // Can't pass nullptrs into Next()
  std::string zip_name;
  ZipEntry64 zip_data;

  while ((result = Next(cookie, &zip_data, &zip_name)) == 0) {
    count++;
  }

  EndIteration(cookie);

  EXPECT_THAT(count, Eq(1));
}

TEST_F(ConvertTest, ConvertWithResourceNameCollapsing) {
  StdErrDiagnostics diag;
  const std::string compiled_files_dir = GetTestPath("compiled");
  ASSERT_TRUE(CompileFile(GetTestPath("res/values/values.xml"),
                          R"(<resources>
                               <string name="first">string</string>
                               <string name="second">string</string>
                               <string name="third">another string</string>

                               <bool name="bool1">true</bool>
                               <bool name="bool2">true</bool>
                               <bool name="bool3">true</bool>

                               <integer name="int1">10</integer>
                               <integer name="int2">10</integer>
                             </resources>)",
                          compiled_files_dir, &diag));
  std::string resource_config_path = GetTestPath("resource-config");
  WriteFile(resource_config_path, "integer/int1#no_collapse\ninteger/int2#no_collapse");

  const std::string proto_apk = GetTestPath("proto.apk");
  std::vector<std::string> link_args = {
      "--proto-format", "--manifest", GetDefaultManifest(kDefaultPackageName), "-o", proto_apk,
  };
  ASSERT_TRUE(Link(link_args, compiled_files_dir, &diag));

  const std::string binary_apk = GetTestPath("binary.apk");
  std::vector<android::StringPiece> convert_args = {"-o",
                                                    binary_apk,
                                                    "--output-format",
                                                    "binary",
                                                    "--collapse-resource-names",
                                                    "--deduplicate-entry-values",
                                                    "--resources-config-path",
                                                    resource_config_path,
                                                    proto_apk};
  ASSERT_THAT(ConvertCommand().Execute(convert_args, &std::cerr), Eq(0));

  std::unique_ptr<LoadedApk> apk = LoadedApk::LoadApkFromPath(binary_apk, &diag);
  for (const auto& package : apk->GetResourceTable()->packages) {
    for (const auto& type : package->types) {
      switch (type->named_type.type) {
        case ResourceType::kBool:
          EXPECT_THAT(type->entries, SizeIs(3));
          for (const auto& entry : type->entries) {
            auto value = ValueCast<BinaryPrimitive>(entry->FindValue({})->value.get())->value;
            EXPECT_THAT(value.data, Eq(0xffffffffu));
          }
          break;
        case ResourceType::kString:
          EXPECT_THAT(type->entries, SizeIs(3));
          for (const auto& entry : type->entries) {
            auto value = ValueCast<String>(entry->FindValue({})->value.get())->value;
            EXPECT_THAT(entry->name, Not(AnyOfArray({"first", "second", "third"})));
            EXPECT_THAT(*value, AnyOfArray({"string", "another string"}));
          }
          break;
        case ResourceType::kInteger:
          EXPECT_THAT(type->entries, SizeIs(2));
          for (const auto& entry : type->entries) {
            auto value = ValueCast<BinaryPrimitive>(entry->FindValue({})->value.get())->value;
            EXPECT_THAT(entry->name, AnyOfArray({"int1", "int2"}));
            EXPECT_THAT(value.data, Eq(10));
          }
          break;
        default:
          break;
      }
    }
  }
}

TEST_F(ConvertTest, ConvertProtoApkWithNamelessReference) {
  StdErrDiagnostics diag;
  const std::string compiled_files_dir = GetTestPath("compiled");

  // 1. Compile a simple XML resource mapping a style to a reference attribute
  ASSERT_TRUE(CompileFile(GetTestPath("res/values/values.xml"),
                          R"(<resources>
                               <attr name="my_attr" format="reference" />
                               <string name="target_val">hello</string>
                               <style name="MyTheme">
                                 <item name="my_attr">@string/target_val</item>
                               </style>
                             </resources>)",
                          compiled_files_dir, &diag));

  // 2. Link the compiled XML into a protobuf-format APK
  const std::string proto_apk = GetTestPath("proto.apk");
  std::vector<std::string> link_args = {
      "--proto-format",
      "--manifest", GetDefaultManifest(kDefaultPackageName),
      "-o", proto_apk,
  };
  ASSERT_TRUE(Link(link_args, compiled_files_dir, &diag));

  // 3. Load the proto-format APK in-memory
  std::unique_ptr<LoadedApk> apk = LoadedApk::LoadApkFromPath(proto_apk, &diag);
  ASSERT_THAT(apk, NotNull());

  // 4. Locate and manually strip/remove the name of the reference value in the style
  ResourceTable* table = apk->GetResourceTable();
  std::optional<ResourceTable::SearchResult> result =
      table->FindResource(ParseNameOrDie("com.aapt.command.test:style/MyTheme"));
  ASSERT_TRUE(result);

  Value* val = result.value().entry->values[0]->value.get();
  Style* style = ValueCast<Style>(val);
  ASSERT_THAT(style, NotNull());
  ASSERT_EQ(1u, style->entries.size());

  Reference* reference = ValueCast<Reference>(style->entries[0].value.get());
  ASSERT_THAT(reference, NotNull());
  EXPECT_TRUE(reference->name.has_value());
  EXPECT_EQ(reference->name.value().entry, "target_val");

  // Override reference to simulate R8 assigning invalid empty-entry name
  // on an external resource!
  reference->id = ResourceId(0x01010000); // android:attr/layout_width
  reference->name = ResourceName("com.aapt.command.test", ResourceType::kStyle, "");

  // 5. Serialize the modified in-memory LoadedApk back to a proto APK on disk
  const std::string modified_proto_apk = GetTestPath("modified_proto.apk");
  std::unique_ptr<IArchiveWriter> proto_writer =
      CreateZipFileArchiveWriter(&diag, modified_proto_apk);
  ASSERT_THAT(proto_writer, NotNull());

  std::unique_ptr<IAaptContext> context =
      test::ContextBuilder().SetCompilationPackage(kDefaultPackageName).Build();
  ASSERT_EQ(
      0, Convert(context.get(), apk.get(), proto_writer.get(), ApkFormat::kProto, {}, {}, false));
  proto_writer.reset(); // Close the archive

  // 6. Verify that loading the modified proto APK back yields a nameless reference
  std::unique_ptr<LoadedApk> loaded_proto_apk =
      LoadedApk::LoadApkFromPath(modified_proto_apk, &diag);
  ASSERT_THAT(loaded_proto_apk, NotNull());

  const ResourceTable* proto_table = loaded_proto_apk->GetResourceTable();
  std::optional<ResourceTable::SearchResult> proto_result =
      proto_table->FindResource(ParseNameOrDie("com.aapt.command.test:style/MyTheme"));
  ASSERT_TRUE(proto_result);

  Value* proto_val = proto_result.value().entry->values[0]->value.get();
  Style* proto_style = ValueCast<Style>(proto_val);
  ASSERT_THAT(proto_style, NotNull());
  ASSERT_EQ(1u, proto_style->entries.size());

  Reference* proto_ref = ValueCast<Reference>(proto_style->entries[0].value.get());
  ASSERT_THAT(proto_ref, NotNull());

  // Confirm that inside the protobuf APK, the reference is 100% nameless!
  EXPECT_FALSE(proto_ref->name.has_value());

  // 7. Convert the modified nameless proto APK to standard binary format APK
  // using ConvertCommand!
  const std::string binary_apk = GetTestPath("binary.apk");
  std::vector<android::StringPiece> convert_args = {
      "-o", binary_apk,
      "--output-format", "binary",
      modified_proto_apk,
  };
  ASSERT_THAT(ConvertCommand().Execute(convert_args, &std::cerr), Eq(0));

  // 8. Load final binary APK and verify dynamic Resource ID mapping resolves!
  std::unique_ptr<LoadedApk> final_binary_apk = LoadedApk::LoadApkFromPath(binary_apk, &diag);
  ASSERT_THAT(final_binary_apk, NotNull());

  const ResourceTable* final_table = final_binary_apk->GetResourceTable();
  std::optional<ResourceTable::SearchResult> final_result =
      final_table->FindResource(ParseNameOrDie("com.aapt.command.test:style/MyTheme"));
  ASSERT_TRUE(final_result);

  Value* final_val = final_result.value().entry->values[0]->value.get();
  Style* final_style = ValueCast<Style>(final_val);
  ASSERT_THAT(final_style, NotNull());
  ASSERT_EQ(1u, final_style->entries.size());

  Reference* final_ref = ValueCast<Reference>(final_style->entries[0].value.get());
  ASSERT_THAT(final_ref, NotNull());

  // Confirm that it maps and resolves successfully to the correct framework resource ID!
  EXPECT_TRUE(final_ref->id.has_value());
  EXPECT_EQ(0x01010000u, final_ref->id.value().id);
}

}  // namespace aapt
