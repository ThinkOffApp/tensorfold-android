# S26 Inference Lab 9

Install over the matching Lab 8 package using adb install -r S26-Lab9.apk. Select **Settings → Cold · full matrix**, leave the app in the foreground within normal operating limits, then use **Share ZIP**. Room uses the same settings and a separate report. Export before repeating the same condition.

The Lab 8 engine and Hexagon skeleton are unchanged. The eight visits now use 1024, 2048, 1536, 2048, 2048, 1536, 2048 and 1024 MiB. There are 512 measured requests and 24 warmups. See [Lab 8](LAB8.md) for the three switch bits and rotation.

For the 38-token fixture only, requested slot 7 runs variant 6 to keep the separate final step. Slots 1 and 3 retain direct scoring under normal thermal dispatch. Slots 4 and 5 force Vulkan with threshold 240 for the suffix, holding expert overlap constant and toggling direct scoring. Compare their mass difference against slots 0 and 1. The GPU pair can narrow down backend dependence but cannot establish the cause. Other fixtures retain all eight combinations. This is a diagnostic workaround specific to the test fixture.

Score drift beyond 0.01, changed top tokens, wrong labels, mass below 0.10 and missing optimization coverage exclude individual observations. A bad reference excludes its dependent comparisons. Structural failures such as lost chat state still invalidate the block. Phone medians include only available baseline and guarded pairs. Check excluded counts even when structural failures are zero.

Run python3 s26/tools/analyze.py LF-Lab9-cold-profile.zip > cold.csv for stable thermal comparisons. requestedVariant identifies the schedule slot and variant the actual switches. gpuPairMassDelta is diagnostic even when the baseline gate excludes a row. Use analyze8.py for previous reports.
