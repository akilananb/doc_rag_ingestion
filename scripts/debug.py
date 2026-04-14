#!/usr/bin/env python3
import os
import shlex
import subprocess
import sys

namespace = os.environ.get("MIRRORD_NAMESPACE", "creditiq-dev")
target = os.environ.get("MIRRORD_TARGET", "deployment/ingestiongatewayservice")
command = os.environ.get("MIRRORD_CMD", "").strip()

if not command:
    print("MIRRORD_CMD is required", file=sys.stderr)
    sys.exit(1)

cmd = [
    "mirrord",
    "exec",
    "-f",
    ".mirrord/default.json",
    "-n",
    namespace,
    "-t",
    target,
    "--",
]
cmd.extend(shlex.split(command))

print("+", " ".join(cmd))
subprocess.run(cmd, check=True)
