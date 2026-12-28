#!/usr/bin/env bash
# Fetches what is not in git: the models (shared with the Android app) and ONNX Runtime. Run once, on a Mac.
set -euo pipefail
cd "$(dirname "$0")/../.."
if ! command -v sha256sum >/dev/null; then  # older macOS has only shasum
  shim=$(mktemp -d)
  printf '#!/bin/sh\nexec shasum -a 256 "$@"\n' > "$shim/sha256sum"
  chmod +x "$shim/sha256sum"
  PATH="$shim:$PATH"
fi
scripts/fetch_models.sh
ios/scripts/fetch_onnxruntime.sh
