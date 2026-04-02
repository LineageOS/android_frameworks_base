package com.google.android.apps.ai.icons.clockwalk.aidl;

import com.google.android.apps.ai.icons.clockwalk.aidl.IClockGenerationCallback;

parcelable ClockGenerationRequest {
  String userPrompt;
  IClockGenerationCallback callback;
}