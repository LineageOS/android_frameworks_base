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

#include "compile/XmlIdCollector.h"

#include <algorithm>
#include <vector>

#include "ResourceUtils.h"
#include "ResourceValues.h"
#include "text/Unicode.h"
#include "trace/TraceBuffer.h"
#include "xml/XmlDom.h"

namespace aapt {

namespace {

struct IdCollector : public xml::Visitor {
 public:
  using xml::Visitor::Visit;

  explicit IdCollector(std::vector<SourcedResourceName>* out_symbols,
                       android::SourcePathDiagnostics* source_diag)
      : out_symbols_(out_symbols), source_diag_(source_diag) {
  }

  void Visit(xml::Element* element) override {
    for (xml::Attribute& attr : element->attributes) {
      ResourceNameRef name;
      bool create = false;
      if (ResourceUtils::ParseReference(attr.value, &name, &create, nullptr)) {
        if (create && name.type.type == ResourceType::kId) {
          if (!text::IsValidResourceEntryName(name.entry)) {
            source_diag_->Error(android::DiagMessage(element->line_number)
                                << "id '" << name << "' has an invalid entry name");
          } else {
            out_symbols_->emplace_back(name.ToResourceName(), element->line_number);
          }
        }
      }
    }

    xml::Visitor::Visit(element);
  }

 private:
  std::vector<SourcedResourceName>* out_symbols_;
  android::SourcePathDiagnostics* source_diag_;
};

}  // namespace

bool XmlIdCollector::Consume(IAaptContext* context, xml::XmlResource* xmlRes) {
  TRACE_CALL();
  xmlRes->file.exported_symbols.clear();
  // Pre-allocate to avoid small reallocations during DOM traversal
  xmlRes->file.exported_symbols.reserve(64);

  android::SourcePathDiagnostics source_diag(xmlRes->file.source, context->GetDiagnostics());
  IdCollector collector(&xmlRes->file.exported_symbols, &source_diag);
  xmlRes->root->Accept(&collector);

  auto& symbols = xmlRes->file.exported_symbols;

  // Sort the collected symbols so we can remove duplicates. This is O(N log N).
  std::sort(symbols.begin(), symbols.end(),
            [](const auto& a, const auto& b) { return a.name < b.name; });

  // Move any duplicate IDs to the end of the vector.
  auto new_end = std::unique(symbols.begin(), symbols.end(),
                             [](const auto& a, const auto& b) { return a.name == b.name; });

  // Erase the leftover duplicate elements from the end of the vector.
  symbols.erase(new_end, symbols.end());

  return !source_diag.HadError();
}

}  // namespace aapt
