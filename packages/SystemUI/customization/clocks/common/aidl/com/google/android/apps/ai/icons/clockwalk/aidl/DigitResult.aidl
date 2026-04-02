package com.google.android.apps.ai.icons.clockwalk.aidl;

import com.google.android.apps.ai.icons.clockwalk.aidl.Kerning;
import android.graphics.RectF;

parcelable DigitResult {
  char character;
  RectF layoutRect;
  RectF drawingRect;
  List<Kerning> kernings;
}