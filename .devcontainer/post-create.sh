#!/usr/bin/env bash
# .devcontainer/post-create.sh
# Runs automatically after the devcontainer is created (postCreateCommand).
# Sets up mise-managed tool versions and shell activation.

set -euo pipefail

echo ""
echo "=== CreditIQ devcontainer setup ==="
echo ""

# 1. Install all tools pinned in .mise.toml
echo "Installing pinned tool versions via mise..."
~/.local/bin/mise install
echo "mise install complete."
echo ""

# 2. Ensure mise activates in all interactive bash sessions
BASHRC="$HOME/.bashrc"
MISE_ACTIVATE='eval "$(~/.local/bin/mise activate bash)"'
if ! grep -q "mise activate" "$BASHRC" 2>/dev/null; then
  echo "$MISE_ACTIVATE" >> "$BASHRC"
  echo "Added mise activation to $BASHRC"
fi

# 3. Bootstrap .env from .env.example if not present
if [ ! -f .env ]; then
  cp .env.example .env
  echo ""
  echo "  Created .env from .env.example"
  echo "  Update OPENROUTER_API_KEY in .env before using LLM features."
fi

echo ""
echo "=== Setup complete ==="
echo ""
echo "Next steps (run these in the devcontainer terminal):"
echo "  make doctor         # validate required local tools"
echo "  make up             # create kind cluster + bootstrap infra"
echo "  make dev SERVICE=all # start Tilt for all services"
echo ""
echo "Or start one service in Tilt:"
echo "  make dev SERVICE=igw"
echo "  make dev SERVICE=publish"
echo "  make dev SERVICE=parser"
echo ""
echo "Then verify:"
echo "  make smoke"
echo "  make check"
echo ""
