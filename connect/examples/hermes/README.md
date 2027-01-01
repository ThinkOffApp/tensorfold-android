# Hermes with LocalFrontier Connect

Use [config.yaml](config.yaml) to try a Qwen4 model through an ADB forward. The phone runs inference. Hermes runs tools on the computer where you launch it. Use a disposable project and review the permissions before allowing changes.

## Try a separate profile

1. Select Qwen4 in LocalFrontier. Enable Server mode on a trusted network and wait for GPU validation to finish. Copy the server key from the app.
2. Install Hermes and ADB on your computer. Run `adb devices -l` and choose the phone’s serial. Enable Coder for `qwen4-coder`, or set `model.default` to `qwen4-chat`. Both use the weights selected on the phone. Each request uses its own profile without changing the phone’s chat.
3. From the repository root, run this in Bash. Replace `SERIAL` and enter the phone’s key at the prompt. The subshell keeps the profile and environment separate from your usual session.

```bash
(
  set -e
  umask 077
  serial=SERIAL
  export HERMES_HOME="$(mktemp -d)"
  cp connect/examples/hermes/config.yaml "$HERMES_HOME/config.yaml"
  adb -s "$serial" forward --no-rebind tcp:18765 tcp:8765
  trap 'adb -s "$serial" forward --remove tcp:18765' EXIT
  export OPENAI_BASE_URL=http://127.0.0.1:18765/v1
  read -rsp 'LocalFrontier server key: ' OPENAI_API_KEY
  printf '\n'
  export OPENAI_API_KEY
  printf 'Test profile saved in %s\n' "$HERMES_HOME"
  hermes --reasoning high
)
```

The URL in the environment must match the URL in the file. Use only the phone’s key. Keep the profile private because it can contain conversation history. The forward closes when the subshell exits. If the local port is occupied, change 18765 in the file and the commands together.

Start with a short text question. Then try two independent file reads in one response. Hermes should supply a result for each call before asking the model to continue. Disabling Hermes tool search keeps small test catalogs directly available. It does not limit permissions.

## Limits

Connect publishes the selected profiles at `GET /v1/models`. Hermes can detect `context_length` from each model entry. Leave the manual context override unset. Start a fresh session after changing the phone’s limits. The maximum output and maximum input cannot both be used at once. `default_prompt_tokens` accounts for the default output reservation and the safety margin. `get_info` reports the local project profile under `model`.

## What was verified

Hermes revision `f0d94882e8` resolved this profile against the S26+ running app revision `f35c5c1`. A direct request using the resolved settings confirmed the selected model and returned the requested word. The [graded repair suite](../../../docs/qwen4-validation.md#hermes-wired-harness-setup) runs the agent separately with a temporary profile, a dynamic port and three fixture tools. Its High-effort storage attempt timed out before a patch.
