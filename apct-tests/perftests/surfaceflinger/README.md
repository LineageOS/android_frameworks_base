## SurfaceFlinger performance tests

### Example to run
Use `atest`
```
atest SurfaceFlingerPerfTests:SurfaceFlingerPerfTest -- \
      --module-arg SurfaceFlingerPerfTests:instrumentation-arg:kill-bg:=true
```

Example with `capture-perfetto-per-run` enabled:
Use `atest`
```bash
atest SurfaceFlingerPerfTests:SurfaceFlingerPerfTest -- \
      --module-arg SurfaceFlingerPerfTests:instrumentation-arg:capture-perfetto-per-run:=true
```

Test arguments
- kill-bg
    * boolean: Kill background process before running test.
- iterations
    * int: Number of iterations to run each test. Default is 7.
- profiling-duration-ms
    * int: Duration in milliseconds to run profiling for each iteration. Default is 5000.
- cv-threshold
    * double: Coefficient of Variation (CV) acceptance threshold. Default is 0.01 (1%).
- capture-perfetto-per-run
    * boolean: Capture Perfetto trace for each simpleperf run. Default is false. **Note:** This may introduce extra noise/variance to the measured performance metrics, potentially causing the test to fail the `cv-threshold` check.


### Post-processing Simpleperf Profiles

After running the test, TradeFed automatically pulls the `simpleperf` data files (`.data`) to the host. You can then use the `convert_atest_perf.py` script to convert these `.data` files into `pprof`-compatible `.profile` files, which include debug symbols if available.