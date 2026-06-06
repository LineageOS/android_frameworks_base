/*
* Copyright (C) 2025 The Android Open Source Project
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

#include <cstdint>

namespace com {
namespace android {
namespace flagged {

struct R {
  struct xml {
    enum : uint32_t {
      flagged = 0x80020000,
    };
  };
  struct style {
    enum : uint32_t {
      flagged_style = 0x80010000,
    };
  };
};

}  // namespace flagged
}  // namespace android
}  // namespace com