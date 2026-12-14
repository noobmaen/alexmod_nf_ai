#!/usr/bin/env bash
# Create or refresh the in-repository Python environment used by the
# tournament analysis scripts. Safe to run repeatedly.
set -euo pipefail
cd "$(dirname "$0")"
venv=".venv"
if [[ ! -x "$venv/bin/python" ]]; then
    if ! command -v uv >/dev/null 2>&1; then
        echo "uv is required: https://docs.astral.sh/uv/" >&2
        exit 1
    fi
    uv venv "$venv"
fi
if command -v uv >/dev/null 2>&1; then
    uv pip install --python "$venv/bin/python" -r requirements.txt
else
    "$venv/bin/python" -m pip install -r requirements.txt
fi
echo "ready: $PWD/$venv/bin/python"
