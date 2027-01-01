# Beta 22 · Expert cache sizing on TensorFold and Callo

Install the same-signed lab update with `adb install -r S26-Beta22.apk`. Enable Diagnostics and tap **Do the test** once. Keep the app open and share the profile ZIP. Existing results have separate share entries.

Normal chat tries a brief answer first on eligible simple first turns. The full agent handles handoffs and active MCP sessions. Code-only JavaScript retains completion stopping without the added prompt. For A/B/C questions the Callo reasoning setting now enables adaptive retries by default. A rejected fast result or winning conditional probability below 0.90 triggers one 16-token retry. An explicit saved off setting stays off. The authenticated API still honors explicit budgets.

Fast and deliberate calls now keep separate exact 59-token checkpoints using the two existing state buffers. The lab checks reuse, evaluates 12 fresh questions and measures queue wait under short and longer generations. Access remains serialized at request boundaries. The first 39 checks retain the 2 GiB expert allocation. They include 76 matched turns, 24 route probes and 12 paired budget comparisons.

## Isolated cache test

Check 40 reloads the engine inside the same app at 1024, 2048, 1536, 1536, 2048 and 1024 MiB. Each block verifies the allocated slots and bytes, times load plus one warm-up separately, then runs two identical rounds of three generation prompts and four Callo decisions per block. All cache prompts use a 96-token cap. Reversing the order balances linear drift. File-system caches and temperature can carry over. No default size change is made before measuring.

Run `python3 s26/tools/answer22.py LF-beta22.zip`. Compare first-token delay, total latency, generated tokens, decode time, cache counter deltas, PSS, available RAM, thermal status and decision time. Check outputs before comparing elapsed time. Two blocks per size are exploratory. For an interrupted run inspect lab.txt directly.
