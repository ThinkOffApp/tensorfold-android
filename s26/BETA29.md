# Beta 29 · Live quick answers

Install with `adb install -r S26-Beta29.apk` over the same-signed lab package. Existing model files and preferences stay in place. Settings → Model → **Callo quick answers** and **Callo reasoning** default on. The diagnostics switch controls the test suite independently.

## Try in chat

- Ask “Given status=201 retries=2, return retries. Digits only.” The literal reader returns 2 without a model call.
- Paste a test summary, then put “How many tests failed?” on the last line of the same message. The reader recognizes selected pytest, Cargo, Gradle and tests=… failed=… summaries. Multiple matching summaries defer to the agent.
- For a configured MCP test tool, ask “Run the tests and return only the failed count.” Approve the call as usual. After a successful call, a matching summary can satisfy the request without another model pass. The original tool result stays in history. Truncated results and ambiguous fields go to the agent.
- In a fresh standard Qwen4 chat without MCP, ask “I have 5 boxes of 6 balls and 3 extra. How many in total?” Callo selects among three candidate expressions. A local evaluator checks operands and computes the result. A wrong choice can still yield a wrong answer. If Callo abstains, a specialized expression prompt precedes full fallback. A valid expression followed by a numeric equality is recomputed locally.
- For three supplied patch options, paste the log and a question such as “Which patch fixes this?” followed by A., B., C. on separate lines and “Reply with one letter only.” Callo can select a letter for short inputs after removing TRACE lines. Chat never applies a patch or runs a command via this shortcut.
- A first-turn request for only a complete JavaScript function uses the compact coding prompt and stops at a recognized function end.

The arithmetic and patch selectors retry uncertain choices once with eight thinking tokens when reasoning is enabled and space permits. Existing yes/no and standard A/B/C routing retains its 16-token retry. General quick answers require a plain first turn without MCP, history or attached context. Self-contained pasted output and matching MCP result extraction have separate eligibility checks.

## Measure

Select **Diagnostics → Do the test** and share the Beta 29 ZIP. The 312-trial matrix from Beta 28 remains. The latest short-answer arm now runs the live policy including zero-inference answers. The hybrid repair arm uses the shared parser and Callo selector. The compact HumanEval arm uses the live code policy. Fixed shell fixtures and JavaScript sandbox execution remain diagnostics-only. The lab measures local workflows, excluding MCP network and approval time.

Run `python3 s26/tools/work28.py RESULTS.zip` for the paired audit. Both Beta 28 and Beta 29 archives are supported.
