/*
 * Copyright 2026 The Android Open Source Project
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

#pragma once

#include <map>
#include <string>
#include <utility>
#include <vector>

#include "androidfw/ConfigDescription.h"
#include "cmd/Util.h"

namespace aapt {

struct IAaptContext;
class ResourceTable;
class ResourceEntry;
class ResourceConfigValue;
class Value;
struct FeatureFlagAttribute;

// FlaggedBagVersioner splits and version-splits bag resources (styles and arrays) that
// contain read/write flagged elements.
class FlaggedBagVersioner {
 public:
  explicit FlaggedBagVersioner(const FeatureFlagValues& feature_flag_values)
      : feature_flag_values_(feature_flag_values) {
  }

  bool Process(IAaptContext* context, ResourceTable* table);

 private:
  void ProcessEntry(ResourceTable* table, ResourceEntry* entry);
  void FilterAndStripFlaggedElements(Value* value) const;
  bool IsFlagEnabled(const FeatureFlagAttribute& flag) const;

  const FeatureFlagValues& feature_flag_values_;
  std::vector<ResourceConfigValue*> sorted_values_;
  std::vector<std::unique_ptr<ResourceConfigValue>> versions_to_add_;
};

}  // namespace aapt
