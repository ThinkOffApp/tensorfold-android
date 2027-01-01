# Beta 23 · Expert cache comparison

Update with `adb install -r S26-Beta23.apk`. Enable Diagnostics, tap **Do the test** once and share the profile ZIP. Keep the app open. The [Beta 22](BETA22.md) core stays at 2048 MiB. Two previously missed questions are tested separately from the 12 fresh adaptive cases.

The last check runs 2048, 512, 1024, 1024, 512 and 2048 MiB with a fresh engine and a separate warm-up each time. The 2048 MiB control brackets the run. Each block includes six generation tasks and four Callo decisions. Four additional queries read a shared synthetic service log. Two run before the decisions and two after, testing repeat latency and return to a longer prompt. The probes use different job IDs and a fixed 96-token limit. The first return counter delta includes intervening Callo activity. Battery temperature is in tenths of a degree Celsius, with -999 for unavailable readings. It does not measure chip temperature.

Run `python3 s26/tools/answer22.py LF-beta23.zip`. The analyzer also supports Beta 22. Compare both blocks, output hashes, hit rates and drift before selecting a cache size.
