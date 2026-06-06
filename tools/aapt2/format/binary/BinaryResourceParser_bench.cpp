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
#include <algorithm>
#include <random>
#include <vector>

#include "ResourceTable.h"
#include "benchmark/benchmark.h"
#include "format/binary/BinaryResourceParser.h"
#include "format/binary/TableFlattener.h"
#include "test/Builders.h"
#include "test/Context.h"

namespace aapt {
namespace {

// Generates the flattened binary data once per benchmark run
std::string GenerateData(IAaptContext* context, int num_items, bool randomized) {
  std::vector<uint32_t> ids(num_items);
  std::iota(ids.begin(), ids.end(), 0x7f010000);

  if (randomized) {
    std::mt19937 g(42);
    std::shuffle(ids.begin(), ids.end(), g);
  }

  test::ResourceTableBuilder builder;
  for (int i = 0; i < num_items; i++) {
    builder.AddString("com.app.test:string/string_" + std::to_string(i), ResourceId(ids[i]),
                      "value");
  }

  android::BigBuffer buffer(1024);
  TableFlattener({}, &buffer).Consume(context, builder.Build().get());
  return buffer.to_string();
}

static void BM_ParseSequential(benchmark::State& state) {
  auto context = test::ContextBuilder().Build();
  std::string content = GenerateData(context.get(), state.range(0), false);

  for (auto _ : state) {
    ResourceTable out_table;
    BinaryResourceParser parser(context->GetDiagnostics(), &out_table, {}, content.data(),
                                content.size());
    parser.Parse();
  }
}
BENCHMARK(BM_ParseSequential)->RangeMultiplier(10)->Range(100, 10000);

static void BM_ParseRandomized(benchmark::State& state) {
  auto context = test::ContextBuilder().Build();
  std::string content = GenerateData(context.get(), state.range(0), true);

  for (auto _ : state) {
    ResourceTable out_table;
    BinaryResourceParser parser(context->GetDiagnostics(), &out_table, {}, content.data(),
                                content.size());
    parser.Parse();
  }
}
BENCHMARK(BM_ParseRandomized)->RangeMultiplier(10)->Range(100, 10000);

}  // namespace
}  // namespace aapt
