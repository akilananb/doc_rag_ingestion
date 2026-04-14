#!/usr/bin/env python3
import shutil
import subprocess
import sys

TOOLS = [
    ("podman", "podman --version"),
    ("kind", "kind --version"),
    ("kubectl", "kubectl version --client"),
    ("helm", "helm version --short"),
    ("tilt", "tilt version"),
    ("mirrord", "mirrord --version"),
    ("python", "python --version"),
    ("make", "make --version"),
]


def run(cmd: str) -> str:
    out = subprocess.run(cmd.split(), capture_output=True, text=True)
    if out.returncode != 0:
        return "not available"
    return (out.stdout or out.stderr).strip().splitlines()[0]


def main() -> int:
    missing = []
    print("CreditIQ doctor report")
    print("---------------------")
    for binary, version_cmd in TOOLS:
        path = shutil.which(binary)
        if path is None:
            missing.append(binary)
            print(f"[MISSING] {binary}")
            continue
        print(f"[OK] {binary}: {run(version_cmd)}")

    print("\nWindows note:")
    print("- Use WSL or Git Bash for Makefile targets that depend on POSIX shell syntax.")

    if missing:
        print("\nMissing tools:", ", ".join(missing), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
