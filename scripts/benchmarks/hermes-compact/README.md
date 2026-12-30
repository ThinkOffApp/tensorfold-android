# Compact Hermes discovery trial

Run from the Android repository root with the Python interpreter from an installed
Hermes environment. Set HERMES_SRC if the checkout lives outside ~/.hermes/hermes-agent.
This experiment uses internal Hermes prompt and deferral APIs. It leaves the normal
profile alone. Each run prints its private temporary directory with request bodies
and the final result. Keep those artifacts local.

Run the scripted regression with no phone or API key.

```sh
python3 scripts/benchmarks/hermes-compact/trial.py
```

For a live trial, export LF_CONNECT_KEY and set LF_CONNECT_URL to the trusted
Connect base URL including /v1. The harness checks /models before starting.

```sh
python3 scripts/benchmarks/hermes-compact/trial.py --live "$LF_CONNECT_URL"
```

Both modes use qwen4-coder at low effort. The fixture exposes read_case directly
and defers check_expression behind Hermes discovery. The grader interprets a
restricted expression syntax over 9,471 inputs. Scripted replies exercise the
Hermes loop and grader only. They supply no evidence of model accuracy or speed.

- compact-coder.md replaces the generated system prompt for this trial.
- core-tools.yaml is a candidate deferral list for the captured coder tool set.
  Hermes replaces its default list when given an explicit list. Newly installed
  tools may need to be added. The trial restricts the available tools to the fixture.
- localfrontier-registry.md is a separate Android chat prompt draft. The Connect
  API does not expose these provider management operations to Hermes.

## Check a real Hermes built-in

With the same interpreter and credentials, compare direct and deferred access to
Hermes's installed `read_file` handler. Each invocation creates a private challenge
file. The dispatcher accepts only that file and the test requires both a successful
read and an exact match on the model's final answer.

```sh
python3 scripts/benchmarks/hermes-compact/builtin.py --live "$LF_CONNECT_URL"
python3 scripts/benchmarks/hermes-compact/builtin.py --live "$LF_CONNECT_URL" --deferred
```

The second run explicitly defers `read_file` in its temporary profile. The phone
receives only the three Hermes discovery and invocation functions. Android chat
permissions and provider settings are independent of these host-side calls.
