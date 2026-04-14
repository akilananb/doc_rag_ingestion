---
description: "Run make doctor, build a todo list of missing tools, and install each dependency step by step. Use when setting up the CreditIQ dev environment for the first time or after a fresh clone."
agent: agent
tools: [execute, agent, todo]
argument-hint: "optional: platform hint e.g. 'macOS arm64' or 'Windows WSL'"
---

You are setting up the CreditIQ local development environment.
Follow every step below in order. Do not skip steps.

## Step 1 — Run the doctor

Run `make doctor` in the terminal and capture the output.

## Step 2 — Build the todo list

Parse the doctor output. For every `[MISSING]` line, create a todo item.
Also add a final "Verify all tools" item.

Use #manage_todo_list to write the full list with status `not-started` before
doing any installation work.

If the doctor output shows no missing tools, tell the user everything is already
installed and stop here.

## Step 3 — Install each missing tool

Work through the todo list one item at a time:

1. Mark the current item `in-progress` with #manage_todo_list.
2. Run the install command for that tool (see the install commands below).
3. Verify the install with the verification command.
4. If verification passes, mark the item `completed` with #manage_todo_list.
5. If it fails, show the error output clearly and ask the user whether to retry or skip before continuing.

### Install commands by tool

**podman**
- macOS: `brew install podman` then `podman machine init && podman machine start`
  If brew is unavailable: direct download from https://podman.io/docs/installation
- Windows: install Podman Desktop from https://podman.io/docs/installation

**kind**
```bash
# macOS/Linux arm64
curl -Lo ~/.local/bin/kind \
  https://kind.sigs.k8s.io/dl/v0.23.0/kind-linux-arm64
chmod +x ~/.local/bin/kind
```
For amd64 replace `arm64` with `amd64`. On macOS arm64 use `kind-darwin-arm64`.

**kubectl**
```bash
# macOS
brew install kubectl
# or direct binary (replace VERSION/ARCH as needed)
KUBECTL_VERSION=$(curl -Ls https://dl.k8s.io/release/stable.txt)
curl -Lo ~/.local/bin/kubectl \
  "https://dl.k8s.io/release/${KUBECTL_VERSION}/bin/darwin/arm64/kubectl"
chmod +x ~/.local/bin/kubectl
```

**helm**
```bash
curl -fsSL https://get.helm.sh/helm-v3.15.4-darwin-arm64.tar.gz \
  | tar -xzf - --strip-components=1 -C ~/.local/bin darwin-arm64/helm
chmod +x ~/.local/bin/helm
```
Adjust platform segment (`darwin-arm64`, `linux-amd64`, etc.) to match the OS.

**tilt**
```bash
curl -fsSL \
  https://github.com/tilt-dev/tilt/releases/download/v0.37.1/tilt.0.37.1.mac.arm64.tar.gz \
  | tar -xzf - -C ~/.local/bin tilt
chmod +x ~/.local/bin/tilt
```

**mirrord**
```bash
curl -fsSL \
  https://raw.githubusercontent.com/metalbear-co/mirrord/main/scripts/install.sh \
  | MIRRORD_INSTALL_DIR="$HOME/.local/bin" bash
```

**python** / **python3**
- macOS: `brew install python` or install via mise: `mise install python`
- Windows: https://www.python.org/downloads/

**make**
- macOS: `xcode-select --install` (includes make) or `brew install make`
- Windows: install via Git Bash / WSL2 / Chocolatey (`choco install make`)

### PATH reminder
`~/.local/bin` must be on PATH. If tools are installed there but still not found,
run the following and then re-open the terminal:
```bash
echo 'export PATH="$HOME/.local/bin:$PATH"' >> ~/.zshrc && source ~/.zshrc
```

## Step 4 — Verify all tools

Mark the "Verify all tools" todo `in-progress`, then run `make doctor` again.

- If all lines show `[OK]`, mark it `completed` and tell the user setup is complete.
- If any are still `[MISSING]`, show the remaining list with a clear next action.

## Step 5 — Suggest next steps

Once all tools are installed, print:

```
Setup complete. Recommended next steps:
  make up          # create kind cluster + deploy infra
  make forward     # port-forward infra to localhost (separate terminal)
  make dev         # start Tilt dev loop
  make check       # run tests
```
