# Lab 13 on the S26+

Install with `adb install -r S26-Lab13.apk` over the same-signed Lab 12 app. Version code 26 keeps com.thinkoff.tensorfold.lab and the existing packed Qwen4 files. Choose **Settings → Cold · Lab 13 test** for comparison with the previous cold pass. Keep the app open and use **Share ZIP** when finished. Room runs have a separate report. Keep partial reports if the pass stops.

The 18 phases use [Lab 12](LAB12.md) admission and pressure checks. The expert budget stays at 2 GiB until the 819 MiB trim drill. Expect 294 decision records plus one per full recheck. Analyze from the repository root with the same host setup as Lab 12.

```sh
sh s26/host/test11
python3 -B s26/tools/analyze11.py LF-Lab13-cold-profile.zip >cold13.csv
```

## What changed

- The full-question warmup populates a second exact-token checkpoint. Each verification must reuse 59 tokens. The compact slot still checks all 87 tokens. This adds roughly 63 MiB of retained memory during routing. The first trace warmup after storage releases the extra slot. Compare combined routing latency including rechecks, especially p95, and minimum available memory.
- Four fixed prompts run in ten paired blocks. Control goes first in even blocks, direct Vulkan reads first in odd blocks. The analyzer checks all 80 score records and reports read counts, retries and signed time differences. Positive values favor direct reads. The sign test assumes independent blocks. Cache history and thermal changes can violate this assumption. Confirm across separate runs before changing the default.
- Three main-model prompts each allow up to 512 tokens before the trim drill. The report records first callback latency, generated tokens, decode time, prefix reuse and thermal status. Aggregate throughput divides total token intervals by total decode seconds. For full-length responses compare the first and last 256-token windows. Early EOS shortens the sample. First callback includes prompt processing and callback delivery.
- The analyzer compares layer fingerprints across reversed probe order, counts changed expert sets and reports winning tokens. In the Lab 12 cold run, the two Hexagon final-token paths first differed in hidden values at layer 0 for cases 7, 9 and 14. Expert membership first differed at layers 7, 12 and 26 respectively. Across those cases 50 of 160 layer/lane comparisons changed membership. Vulkan had zero changes. Fingerprints repeated exactly in reverse order and winning tokens stayed fixed. This points to a difference before expert selection. It does not identify the responsible operation. Keep the existing scoring path while investigating.
