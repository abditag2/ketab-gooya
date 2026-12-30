#!/usr/bin/env bash
# Runs the server on this computer, on http://127.0.0.1:8765. The first time it fetches the models and builds the maker.
# `./run.sh test.py` tries it all instead, with the sample book.
# Needs: Java 17 or newer, Python 3.10 or newer, about 1 GB of disk. Settings: see server/server.py.
set -euo pipefail
cd "$(dirname "$0")"
if [ -z "${JAVA_HOME:-}" ] && ! command -v java >/dev/null; then
  [ -x "$HOME/Android/jdk/bin/java" ] && export JAVA_HOME="$HOME/Android/jdk" || { echo "Java 17 is missing: sudo apt install openjdk-17-jdk-headless" >&2; exit 1; }
fi
[ -f ../app/src/main/assets/models/pocket_tokens.json ] || ../scripts/fetch_models.sh
[ -x maker/build/install/maker/bin/maker ] || ../gradlew -q --no-daemon -p maker installDist  # after a change of the code: remove maker/build
[ -d .venv ] || python3 -m venv .venv
.venv/bin/pip install -q --disable-pip-version-check -r server/requirements.txt
umask 077
[ $# -eq 0 ] || exec .venv/bin/python "$1"
# The computer does not fall asleep by itself while the server runs; closing the lid still sends it to sleep.
if command -v systemd-inhibit >/dev/null; then
  exec systemd-inhibit --what=sleep:idle --who="Ketab Gooya" --why="Making audiobooks" .venv/bin/python server/server.py
fi
exec .venv/bin/python server/server.py
