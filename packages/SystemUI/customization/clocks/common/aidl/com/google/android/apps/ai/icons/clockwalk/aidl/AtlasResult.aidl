package com.google.android.apps.ai.icons.clockwalk.aidl;

import com.google.android.apps.ai.icons.clockwalk.aidl.DigitResult;
import com.google.android.apps.ai.icons.clockwalk.aidl.AtlasType;

parcelable AtlasResult {
  String imageUri;
  int fontSize;
  AtlasType type;
  List<DigitResult> digits;
}