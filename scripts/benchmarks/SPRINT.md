# Angel phone sprint

Use the installed lab app with Server mode enabled and the chosen weights downloaded and GPU checked. Keep keys private. To enable Server mode on a debug install with ADB, run the following from this directory. This restarts the app if Server mode was off. Choose a new key file path.

    python3 enable-lab-server.py SERIAL ~/phone.key

On Angel, configure both A57s with Python 3 and PyYAML. This checks the authenticated model IDs, backs up the profile and adds aliases to the active Hermes home. The default model stays selected. In Hermes use `/model lfm3-coder` for galaxy1 or `/model minicpm5-coder` for galaxy2. These are endpoint aliases for the installed models. Only Qwen4 has a separate Coder profile.

    python3 hermes-phones.py /tmp/a57-benchmark-key ~/.hermes/galaxy2.key

Start one S26+ session on Angel. Screen runs in the foreground detached from its display. Use another terminal to attach. The grader needs SSH access to miryam with the rootless Podman image already present. Install Pygments for syntax highlighting.

    ANDROID_SERIAL=192.168.4.26:42153 S26_KEY_FILE=/tmp/qwen-benchmark-key HUMANEVAL_DATA=/tmp/emmanuel-humaneval.jsonl.gz sh sprint.sh
    screen -x localfrontier-benchmark

Use Ctrl-A then 0 for prompts and grades, 1 for Connect and engine logs, 2 for battery and CPU, 3 for results. Ctrl-A then d detaches. After completion use `screen -S localfrontier-benchmark -X quit` before another run. Keep the printed private directory for requests, answers, grading logs and results. The five selected cases are a smoke sample. Exit zero means grading finished, even if a solution failed.
