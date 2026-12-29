# Llama Chat with Connect

Use Node.js 20 or newer. Start LocalFrontier Server mode and forward the phone's port to this computer. From the repository root run

```sh
adb -s SERIAL forward --no-rebind tcp:18765 tcp:8765
npm install --prefix build/llama-chat --ignore-scripts @ggml-org/llama-chat@0.5.0
node connect/examples/llama-chat/serve.mjs build/llama-chat/node_modules/@ggml-org/llama-chat/dist
```

Open http://127.0.0.1:18766 and enter the Server mode key when prompted. The adapter serves the static app on loopback, forwards the browser's bearer header and translates model metadata for the UI's single-model view. The first profile is Coder when enabled. Each profile is also addressable by ID through the OpenAI endpoint. The adapter does not implement llama-server model management, tokenization or a local shell.

Stop the adapter with Ctrl+C. Remove the forward with `adb -s SERIAL forward --remove tcp:18765` when no other client needs it.
