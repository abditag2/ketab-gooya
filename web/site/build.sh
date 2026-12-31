#!/bin/sh
# Vercel runs this. It puts the page in dist/, with the address of the server from the setting SERVER, so that the address is not in git.
set -e
[ -n "$SERVER" ] || { echo "Set SERVER to the address of the computer that makes the books, such as https://ketab.my-net.ts.net" >&2; exit 1; }
rm -rf dist && mkdir dist
cp index.html app.js style.css robots.txt icon.svg vazirmatn.woff2 vazirmatn-bold.woff2 landing.js window.js voice.mp3 dist/
printf 'window.SERVER = "%s";\n' "${SERVER%/}" > dist/config.js
