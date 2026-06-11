#!/usr/bin/env python3

#
# Copyright (C) 2026 The Android Open Source Project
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
"""This script derives the keys used in some of the test cases in SyntheticPasswordTests.java.

Usage: derive_keys.py PERSONALIZATION
E.g.   derive_keys.py fbe-key
"""

import hashlib
import hmac
import sys

p0 = bytes(range(1, 33))
p1 = bytes(range(33, 65))
p0_and_p1 = p0 + p1


def personalized_hash(personalization, data):
  return hashlib.sha512(
      personalization + (b"\0" * (128 - len(personalization))) + data
  ).digest()


def derive_subkey(version, personalization):
  sp = personalized_hash(b"sp-split", p0_and_p1)
  if version <= 3:
    # An unnecessary conversion to hex is present in v3 and earlier.
    sp = bytes(sp.hex().upper(), encoding="ascii")
  if version <= 2:
    return personalized_hash(personalization, sp)

  context = b"android-synthetic-password-personalization-context"
  out_length = 32
  algname = "sha256" if version == 3 else "sha512"

  h = hmac.new(sp, digestmod=algname)
  h.update((1).to_bytes(4, byteorder="big"))  # counter
  h.update(personalization)
  h.update(b"\0")  # separator
  h.update(context)
  h.update((len(context) * 8).to_bytes(4, byteorder="big"))
  h.update((out_length * 8).to_bytes(4, byteorder="big"))
  return h.digest()[:out_length]


personalization = sys.argv[1]
for version in [2, 3, 4]:
  subkey = derive_subkey(version, bytes(personalization, encoding="ascii"))
  print(f"v{version}: {subkey.hex().upper()}")
