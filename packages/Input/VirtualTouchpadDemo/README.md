# Virtual Touchpad Demo App

Standalone demo application to showcase and verify the multi-touch capabilities of the `VirtualTouchpad` API.

## Overview
This app provides a touch-sensitive surface that translates physical screen touches into `VirtualTouchEvent` batches sent to a virtual touchpad device. It is designed to verify:
- Cursor movement and clicking.
- Multi-finger synchronized gestures (scrolling, zooming).
- Correct interpretation of movement speed and contact pressure.

## Installation
Build the demo app using Soong and install it via `adb`:

```bash
m VirtualTouchpadDemo
adb install -r $OUT/system/app/VirtualTouchpadDemo/VirtualTouchpadDemo.apk
```

## How to use
1. **Launch the App**: Open "Virtual Touchpad Demo" from your app drawer.
2. **Setup Split Screen (Recommended)**:
   - To see the virtual cursor in action, launch **Google Maps** (the best app for testing all gestures).
   - Enter **Split Screen mode** with the Demo app on one side and Google Maps on the other.
   - Touching the Demo app's surface will now drive a virtual mouse cursor in Google Maps.
3. **Gestures**:
   - **Move**: Drag one finger to move the mouse pointer.
   - **Scroll**: Drag two fingers simultaneously to pan around the map.
   - **Zoom**: Use a two-finger pinch gesture to zoom in and out of the map.

## Implementation Details
- **Unbuffered Dispatch**: Uses `requestUnbufferedDispatch` on the touch surface to minimize latency.
- **Atomic Batching**: Groups all active pointers into a single `sendTouchEvents` call per frame to ensure the kernel processes them as a single synchronized movement.
