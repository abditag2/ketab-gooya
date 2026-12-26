#!/usr/bin/env bash
# Puts the models in app/src/main/assets/models. Run once before building. MODEL_CACHE can point at files already downloaded.
set -euo pipefail
cd "$(dirname "$0")/.."
out=app/src/main/assets/models; mkdir -p "$out"
hf=https://huggingface.co
get() {  # name url sha256
  [ -f "$out/$1" ] && echo "$3  $out/$1" | sha256sum -c --status && return
  for _ in $(seq 20); do curl -fL -C - --connect-timeout 20 -o "$out/$1.part" "$2" && break; sleep 3; done
  echo "$3  $out/$1.part" | sha256sum -c --status || { echo "checksum mismatch: $1" >&2; rm -f "$out/$1.part"; exit 1; }
  mv "$out/$1.part" "$out/$1"
}
while read -r name path sha; do get "$name" "$hf/$path" "$sha"; done < scripts/models.txt
