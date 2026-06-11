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

package com.android.test.ipcrendering;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.OvalShape;
import android.os.Bundle;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.AttachedSurfaceControl;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;
import android.view.SurfaceControl.TransactionStats;

public class IPCVriActivity extends Activity {
    private int mFrame = 0;
    private boolean mIsStatic = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mFrame = getIntent().getIntExtra("frame", -1);
        if (mFrame != -1) {
            mIsStatic = true;
        } else {
            mFrame = 0;
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.TOP | Gravity.START);
        content.setFitsSystemWindows(true);
        content.setBackgroundColor(Color.WHITE);
        content.setPadding(0, 0, 0, 0);

        // 0. Large Frame Counter
        final TextView largeFrameText = new TextView(this);
        largeFrameText.setTextSize(40);
        largeFrameText.setTextColor(Color.BLACK);
        largeFrameText.setGravity(Gravity.CENTER_HORIZONTAL);
        largeFrameText.setText("Frame: " + mFrame);
        content.addView(largeFrameText,
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));

        // 1. Bitmaps
        addLabel(content, "Hardware, Ashmem, Heap Bitmaps:");
        LinearLayout bitmapRow = new LinearLayout(this);
        bitmapRow.setOrientation(LinearLayout.HORIZONTAL);
        bitmapRow.setGravity(Gravity.START);

        Bitmap fractal = createFractalBitmap(256, 256);

        int padding = 10;

        // Helper to add bitmap
        java.util.function.BiConsumer<Bitmap, String> addBitmap = (bitmap, desc) -> {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bitmap);
            iv.setContentDescription(desc);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(256, 256);
            params.setMargins(padding, padding, padding, padding);
            bitmapRow.addView(iv, params);
        };

        // Hardware Bitmap
        Bitmap hwBitmap = fractal.copy(Bitmap.Config.HARDWARE, false);
        addBitmap.accept(hwBitmap, "HardwareBitmap");

        // Ashmem (PixelStorageType::Ashmem)
        addBitmap.accept(fractal.asShared(), "AshmemBitmap");

        // Heap (PixelStorageType::Heap)
        addBitmap.accept(fractal.copy(Bitmap.Config.ARGB_8888, false), "HeapBitmap");

        content.addView(bitmapRow);

        // 2. Oval
        addLabel(content, "ShapeDrawable:");
        final View ovalView = new View(this) {
            private final ShapeDrawable mOvalDrawable = new ShapeDrawable(new OvalShape());
            {
                mOvalDrawable.getPaint().setColor(Color.RED);
            }
            @Override
            protected void onDraw(Canvas canvas) {
                // Shrink the oval bounds to allow room for movement within the 256x256 view
                mOvalDrawable.setBounds(0, 0, 150, 150);
                float offset = (float) Math.sin(mFrame * 0.03) * 50;
                canvas.save();
                // Center (53, 53) and then apply horizontal offset
                canvas.translate(53 + offset, 53);
                mOvalDrawable.draw(canvas);
                canvas.restore();
            }
        };
        content.addView(ovalView, new LinearLayout.LayoutParams(256, 256));

        // 3. Star
        addLabel(content, "VectorDrawable:");
        final View starView = new View(this) {
            private final Drawable mStar = getDrawable(R.drawable.ic_star);
            {
                mStar.setTint(Color.BLUE);
            }
            @Override
            protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.rotate(mFrame * 1.5f, getWidth() / 2f, getHeight() / 2f);
                mStar.setBounds(0, 0, getWidth(), getHeight());
                mStar.draw(canvas);
                canvas.restore();
            }
        };
        content.addView(starView, new LinearLayout.LayoutParams(256, 256));

        // 4. Shader
        addLabel(content, "Shader:");
        final View shaderView = new View(this) {
            private final Paint mPaint = new Paint();
            private RuntimeShader mShader;

            @Override
            protected void onDraw(Canvas canvas) {
                if (mShader == null) {
                    String agsl = "uniform float2 resolution;"
                            + "uniform float time;"
                            + "half4 main(float2 fragCoord) {"
                            + "    float2 p = (2.0 * fragCoord - resolution.xy) / "
                            + "min(resolution.y, resolution.x);"
                            + "    float3 finalColor = float3(0.0);"
                            + "    for (float i = 0.0; i < 3.0; i++) {"
                            + "        p = fract(p * 1.5) - 0.5;"
                            + "        float d = length(p) * exp(-length(p));"
                            + "        float3 col = 0.5 + 0.5 * cos(time + p.xyx + float3(0, 2, "
                            + "4));"
                            + "        d = sin(d * 8. + time) / 8.;"
                            + "        d = abs(d);"
                            + "        d = pow(0.01 / d, 1.2);"
                            + "        finalColor += col * d;"
                            + "    }"
                            + "    return half4(finalColor, 1.0);"
                            + "}";
                    mShader = new RuntimeShader(agsl);
                }
                mShader.setFloatUniform("resolution", getWidth(), getHeight());
                mShader.setFloatUniform("time", mFrame * 0.0048f);
                mPaint.setShader(mShader);
                canvas.drawRect(0, 0, getWidth(), getHeight(), mPaint);
            }
        };
        content.addView(shaderView, new LinearLayout.LayoutParams(256, 256));

        // 5. Hardware Layer
        addLabel(content, "Hardware Layer:");
        FrameLayout frameLayout = new FrameLayout(this);
        frameLayout.setLayoutParams(new LinearLayout.LayoutParams(256, 256));
        content.addView(frameLayout);

        TextView backgroundText = new TextView(this);
        backgroundText.setText("Hardware Layer\nHardware Layer\nHardware Layer");
        backgroundText.setTextSize(14);
        backgroundText.setGravity(Gravity.CENTER);
        frameLayout.addView(backgroundText, new FrameLayout.LayoutParams(256, 256));

        final View animatedLayer = new View(this) {
            private final RenderNode mLayerNode = RenderNode.create("sublayer", null);

            {
                mLayerNode.setLayerType(View.LAYER_TYPE_HARDWARE);
                mLayerNode.setPosition(0, 0, 100, 100);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                mLayerNode.setAlpha(0.5f + 0.5f * (float) Math.sin(mFrame * 0.015));
                Canvas lc = mLayerNode.beginRecording(100, 100);
                lc.drawColor(Color.rgb(100, 150, 255));
                Paint p = new Paint();
                p.setColor(Color.BLACK);
                p.setTextSize(20);
                lc.drawText("F: " + mFrame, 10, 50, p);
                mLayerNode.endRecording();
                canvas.save();
                float tx = 80 + (float) Math.cos(mFrame * 0.03) * 50;
                canvas.translate(tx, 80);
                canvas.drawRenderNode(mLayerNode);
                canvas.restore();
            }
        };
        frameLayout.addView(animatedLayer, new FrameLayout.LayoutParams(256, 256));

        // 6. SurfaceView Section
        addLabel(content, "SurfaceView:");
        final SurfaceView sv = new SurfaceView(this);
        sv.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                drawSurface(sv);
            }
            @Override
            public void surfaceChanged(SurfaceHolder h, int f, int w, int h1) {
                drawSurface(sv);
            }
            @Override
            public void surfaceDestroyed(SurfaceHolder h) {}
        });
        content.addView(sv, new LinearLayout.LayoutParams(256, 256));

        setContentView(content);

        content.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                content.getViewTreeObserver().removeOnPreDrawListener(this);
                AttachedSurfaceControl asc = content.getRootSurfaceControl();
                if (asc != null) {
                    SurfaceControl.Transaction t = new SurfaceControl.Transaction();
                    t.addTransactionCompletedListener(getMainExecutor(), (stats) -> {
                        boolean oopr = android.graphics.HardwareRenderer.isOoprEnabled();
                        largeFrameText.setContentDescription(oopr ? "RENDERED_OOPR" : "RENDERED_NON_OOPR");
                    });
                    asc.applyTransactionOnDraw(t);
                }
                return true;
            }
        });

        if (!mIsStatic) {
            Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    mFrame++;
                    largeFrameText.setText("Frame: " + mFrame);
                    ovalView.invalidate();
                    starView.invalidate();
                    shaderView.invalidate();
                    animatedLayer.invalidate();
                    drawSurface(sv);
                    Choreographer.getInstance().postFrameCallback(this);
                }
            });
        }
    }

    private void drawSurface(SurfaceView sv) {
        SurfaceHolder holder = sv.getHolder();
        Canvas c = holder.lockCanvas();
        if (c == null)
            return;
        c.drawColor(0xFFB0E0E6, PorterDuff.Mode.SRC);
        Paint paint = new Paint();
        paint.setAntiAlias(true);
        paint.setColor(0xFFE55B13);
        c.drawRect(0, 0, 128, 128, paint);

        Paint circlePaint = new Paint();
        circlePaint.setAntiAlias(true);
        circlePaint.setColor(0xFF556B2F);
        c.drawCircle(192, 192, 64, circlePaint);

        Paint p = new Paint();
        p.setAntiAlias(true);
        p.setColor(Color.BLACK);
        p.setTextSize(20);
        c.drawText("Frame: " + mFrame, 10, 50, p);
        holder.unlockCanvasAndPost(c);
    }

    private void addLabel(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setPadding(0, 5, 0, 0);
        parent.addView(tv);
    }

    private Bitmap createFractalBitmap(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; ++y) {
            for (int x = 0; x < width; ++x) {
                float real = (x - width / 2.0f) * 4.0f / width;
                float imag = (y - height / 2.0f) * 4.0f / height;
                float cr = real, ci = imag;
                int n;
                for (n = 0; n < 255; n++) {
                    float nr = real * real - imag * imag + cr;
                    float ni = 2 * real * imag + ci;
                    if (nr * nr + ni * ni > 4.0f)
                        break;
                    real = nr;
                    imag = ni;
                }
                int r = (int) (Math.sin(n * 0.1) * 127 + 128);
                int g = (int) (Math.sin(n * 0.2) * 127 + 128);
                int b = (int) (Math.sin(n * 0.3) * 127 + 128);
                pixels[y * width + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
            }
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        return bitmap;
    }
}
