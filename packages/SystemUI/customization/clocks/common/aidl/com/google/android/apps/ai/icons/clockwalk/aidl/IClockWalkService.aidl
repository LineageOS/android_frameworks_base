package com.google.android.apps.ai.icons.clockwalk.aidl;

import com.google.android.apps.ai.icons.clockwalk.aidl.ClockGenerationRequest;

interface IClockWalkService {
  /** Generates the atlas images needed to render the requested clock */
  void generateAtlas(in ClockGenerationRequest request);
}