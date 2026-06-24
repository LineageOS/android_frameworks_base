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

#include "java/AnnotationProcessor.h"

#include "io/StringStream.h"
#include "test/Test.h"
#include "text/Printer.h"

using ::aapt::io::StringOutputStream;
using ::aapt::text::Printer;
using ::testing::Eq;
using ::testing::HasSubstr;
using ::testing::Not;

namespace aapt {

TEST(AnnotationProcessorTest, EmitsDeprecated) {
  const char* comment =
      "Some comment, and it should contain a marker word, "
      "something that marks this resource as nor needed. "
      "{@deprecated That's the marker! }";

  AnnotationProcessor processor;
  processor.AppendComment(comment);

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@Deprecated"));
}

TEST(AnnotationProcessorTest, EmitsSystemApiAnnotationAndRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@SystemApi This is a system API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.SystemApi"));
  EXPECT_THAT(annotations, Not(HasSubstr("@SystemApi")));
  EXPECT_THAT(annotations, HasSubstr("This is a system API"));
}

TEST(AnnotationProcessorTest, EmitsSystemApiAnnotationParamsAndRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@SystemApi (p1=k1,p2=k2) This is a system API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.SystemApi(p1=k1,p2=k2)"));
  EXPECT_THAT(annotations, Not(HasSubstr("@SystemApi")));
  EXPECT_THAT(annotations, HasSubstr("This is a system API"));
}

TEST(AnnotationProcessorTest, EmitsFlaggedApiAnnotationAndRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@FlaggedApi This is a flagged API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.FlaggedApi"));
  EXPECT_THAT(annotations, Not(HasSubstr("@FlaggedApi")));
  EXPECT_THAT(annotations, HasSubstr("This is a flagged API"));
}

TEST(AnnotationProcessorTest, EmitsFlaggedApiAnnotationParamsAndRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@FlaggedApi (\"android.flags.my_flag\") This is a flagged API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.FlaggedApi(\"android.flags.my_flag\")"));
  EXPECT_THAT(annotations, Not(HasSubstr("@FlaggedApi")));
  EXPECT_THAT(annotations, HasSubstr("This is a flagged API"));
}

TEST(AnnotationProcessorTest, EmitsTestApiAnnotationAndRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@TestApi This is a test API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.TestApi"));
  EXPECT_THAT(annotations, Not(HasSubstr("@TestApi")));
  EXPECT_THAT(annotations, HasSubstr("This is a test API"));
}

TEST(AnnotationProcessorTest, EmitsHideAnnotationAndRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@hide This is an internal API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.Hide"));
  EXPECT_THAT(annotations, Not(HasSubstr("@hide")));
  EXPECT_THAT(annotations, HasSubstr("This is an internal API"));
}

TEST(AnnotationProcessorTest, EmitsDocOnlyAnnotationAndRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@doconly This is a doconly API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.DocOnly"));
  EXPECT_THAT(annotations, Not(HasSubstr("@doconly")));
  EXPECT_THAT(annotations, HasSubstr("This is a doconly API"));
}

TEST(AnnotationProcessorTest, EmitsRemovedAnnotationAndRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@removed This is a removed API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.RemovedFromApi"));
  EXPECT_THAT(annotations, Not(HasSubstr("@removed")));
  EXPECT_THAT(annotations, HasSubstr("This is a removed API"));
}

TEST(AnnotationProcessorTest, EmitsSystemApiRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@SystemApi @hide This is a system API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.SystemApi"));
  EXPECT_THAT(annotations, Not(HasSubstr("@SystemApi")));
  EXPECT_THAT(annotations, Not(HasSubstr("@android.annotation.Hide")));
  EXPECT_THAT(annotations, Not(HasSubstr("@hide")));
  EXPECT_THAT(annotations, HasSubstr("This is a system API"));
}

TEST(AnnotationProcessorTest, EmitsTestApiRemovesFromComment) {
  AnnotationProcessor processor;
  processor.AppendComment("@TestApi @hide This is a test API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, HasSubstr("@android.annotation.TestApi"));
  EXPECT_THAT(annotations, Not(HasSubstr("@TestApi")));
  EXPECT_THAT(annotations, Not(HasSubstr("@android.annotation.Hide")));
  EXPECT_THAT(annotations, Not(HasSubstr("@hide")));
  EXPECT_THAT(annotations, HasSubstr("This is a test API"));
}

TEST(AnnotationProcessorTest, NotEmitSystemApiAnnotation) {
  AnnotationProcessor processor;
  processor.AppendComment("@SystemApi This is a system API");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer, true /* strip_api_annotations */);
  out.Flush();

  EXPECT_THAT(annotations, Not(HasSubstr("@android.annotation.SystemApi")));
  EXPECT_THAT(annotations, Not(HasSubstr("@SystemApi")));
  EXPECT_THAT(annotations, HasSubstr("This is a system API"));
}

TEST(AnnotationProcessorTest, DoNotAddApiAnnotations) {
  AnnotationProcessor processor;
  processor.AppendComment(
      "@SystemApi This is a system API\n"
      "@FlaggedApi This is a flagged API\n"
      "@TestApi This is a test API\n"
      "@deprecated Deprecate me\n", /*add_api_annotations=*/
      false);

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations, Not(HasSubstr("@android.annotation.SystemApi")));
  EXPECT_THAT(annotations, Not(HasSubstr("@android.annotation.FlaggedApi")));
  EXPECT_THAT(annotations, Not(HasSubstr("@android.annotation.TestApi")));
  EXPECT_THAT(annotations, Not(HasSubstr("@Deprecated")));
}

TEST(AnnotationProcessorTest, ExtractsFirstSentence) {
  EXPECT_THAT(AnnotationProcessor::ExtractFirstSentence("This is the only sentence"),
              Eq("This is the only sentence"));
  EXPECT_THAT(AnnotationProcessor::ExtractFirstSentence(
                  "This is the\n  first sentence.  This is the rest of the paragraph."),
              Eq("This is the\n  first sentence."));
  EXPECT_THAT(AnnotationProcessor::ExtractFirstSentence(
                  "This is the first sentence with a {@link android.R.styleable.Theme}."),
              Eq("This is the first sentence with a {@link android.R.styleable.Theme}."));
}

TEST(AnnotationProcessorTest, SanitizesJavadocTermination) {
  AnnotationProcessor processor;
  processor.AppendComment("Comment with Javadoc terminator */ and injected code");
  processor.AppendComment("Comment with Unicode bypass *\\u002f and injected code");
  processor.AppendComment("Comment with Unicode bypass \\u002a/ and injected code");
  processor.AppendComment("Comment with multi-u Unicode bypass *\\uu002f and injected code");
  processor.AppendComment("Comment with adjacent Unicode bypass \\u002a\\u002f and injected code");
  processor.AppendComment(
      "Comment with backslash before Unicode bypass \\\\u002f and injected code");

  std::string annotations;
  StringOutputStream out(&annotations);
  Printer printer(&out);
  processor.Print(&printer);
  out.Flush();

  EXPECT_THAT(annotations,
              Eq("/**\n"
                 " * Comment with Javadoc terminator *&#47; and injected code\n"
                 " * Comment with Unicode bypass *&#92;u002f and injected code\n"
                 " * Comment with Unicode bypass &#92;u002a/ and injected code\n"
                 " * Comment with multi-u Unicode bypass *&#92;uu002f and injected code\n"
                 " * Comment with adjacent Unicode bypass &#92;u002a&#92;u002f and injected code\n"
                 " * Comment with backslash before Unicode bypass \\&#92;u002f and injected code\n"
                 " */\n"));
}

}  // namespace aapt
