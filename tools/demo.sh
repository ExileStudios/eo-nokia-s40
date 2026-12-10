#!/bin/sh
# The showcase capture and video: scripts/demo.keys on the main phone and scripts/townie.keys on a second emulated
# phone, against a local EO Verity server; then video/eo-nokia-s40-demo.mp4 and the README screenshots.
#
#   SERVER_ROOT=/path/to/server-root FREEJ2ME_CLASSES=/path/to/freej2me/classes sh tools/demo.sh
#
# SERVER_ROOT: your own copy of a Verity server (Windows build; started and stopped by tools/server_*.ps1), set to
# 127.0.0.1 on the port the JAR's EO-Server names. Both accounts (pocket, townie) must exist: the first run of
# each phone online creates them. Their saved places then stay fixed: the first run keeps a copy of the database
# (data/endless_db.demo.sqlite) and every run starts from it.
set -e
cd "$(dirname "$0")/.."
: "${SERVER_ROOT:?set SERVER_ROOT to the local test server's folder}"
mkdir -p work video
python tools/keyscript.py scripts/demo.keys >work/demo.txt
python tools/keyscript.py scripts/townie.keys >work/townie.txt

ps() { powershell.exe -NoProfile -ExecutionPolicy Bypass -File "$@"; }
ps tools/server_stop.ps1 -Root "$SERVER_ROOT"
DB="$SERVER_ROOT/data/endless_db.sqlite"
[ -f "$SERVER_ROOT/data/endless_db.demo.sqlite" ] || cp "$DB" "$SERVER_ROOT/data/endless_db.demo.sqlite"
cp "$SERVER_ROOT/data/endless_db.demo.sqlite" "$DB"
ps tools/server_start.ps1 -Root "$SERVER_ROOT"
sleep 2

rm -rf work/shots
sh tools/capture.sh work/townie.txt - work/shots-townie 240x320 \
  --prop EO-Account=townie --prop EO-Password=townie40 >work/townie.log 2>&1 &
TOWNIE=$!
sh tools/capture.sh work/demo.txt work/demo work/shots >work/demo.log 2>&1 || true
wait $TOWNIE || true
ps tools/server_stop.ps1 -Root "$SERVER_ROOT"
tail -1 work/demo.log

python tools/video.py work/demo work/demo.txt video/eo-nokia-s40-demo.mp4
