#!/usr/bin/env bash
# Fetches what is not in git: the models (shared with the Android app) and ONNX Runtime. Run once, on a Mac.
set -euo pipefail
cd "$(dirname "$0")/../.."
if [ "$(uname)" = Darwin ]; then  # the sha256sum of macOS does not know the options that scripts/fetch_models.sh uses
  shim=$(mktemp -d)
  printf '#!/bin/sh\nexec shasum -a 256 "$@"\n' > "$shim/sha256sum"
  chmod +x "$shim/sha256sum"
  PATH="$shim:$PATH"
fi
scripts/fetch_models.sh
ios/scripts/fetch_onnxruntime.sh
