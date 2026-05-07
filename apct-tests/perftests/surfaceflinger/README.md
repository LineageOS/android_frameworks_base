## SurfaceFlinger performance tests

### Precondition
To reduce the variance of the test, if `perf-setup.sh` (platform_testing/scripts/perf-setup)
is available, it is better to use the following instructions to lock CPU and GPU frequencies.
```
m perf-setup
PERF_SETUP_PATH=/data/local/tmp/perf-setup.sh
adb push $OUT/$PERF_SETUP_PATH $PERF_SETUP_PATH
adb shell chmod +x $PERF_SETUP_PATH
adb shell $PERF_SETUP_PATH
```

### Example to run
Use `atest`
```
atest SurfaceFlingerPerfTests:SurfaceFlingerPerfTest -- \
      --module-arg SurfaceFlingerPerfTests:instrumentation-arg:kill-bg:=true
```
Use `am instrument`
```
adb shell am instrument -w -r -e class android.surfaceflinger.SurfaceFlingerPerfTest \
          -e kill-bg true \
          com.android.perftests.surfaceflinger/androidx.test.runner.AndroidJUnitRunner
```
* `kill-bg` is optional.

Test arguments
- kill-bg
    * boolean: Kill background process before running test.
- iterations
    * int: Number of iterations to run each test. Default is 7.
- profiling-duration-ms
    * int: Duration in milliseconds to run profiling for each iteration. Default is 5000.
- cv-threshold
    * double: Coefficient of Variation (CV) acceptance threshold. Default is 0.01 (1%).

- profiling-sampling
    * int: The interval (0=trace each method, default is 10) of sample profiling in microseconds.
