#!/bin/zsh
# Records the phone screen + Saathi's audio (playback, still audible on the phone).
# Usage: video/record.sh <serial> [take-name]   — stop with Ctrl-C or: pkill -INT -f "scrcpy.*--record"
SERIAL=$1; NAME=${2:-take-$(date +%H%M%S)}
OUT="$(dirname $0)/raw/$NAME.mkv"
python3 -c "import time;print(time.time())" > "${OUT%.mkv}.start"
exec scrcpy -s "$SERIAL" --no-window --no-control --audio-source=playback --audio-dup \
  --video-bit-rate=12M --max-fps=30 --record="$OUT"
