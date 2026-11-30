"""Mix the user's recorded utterances (from brain/logs) into a scrcpy take at the right moments.
Run align.py first. Usage: python3 video/mix_raw.py take2  ->  video/out/saathi-<take>-raw.mp4"""
import json, subprocess, sys
from pathlib import Path
from align import HERE, events

TAKE = sys.argv[1] if len(sys.argv) > 1 else "take2"
al = json.load(open(HERE / f"work/{TAKE}.align.json"))
ev = events(TAKE)
listens = [e for e in ev if e["kind"] == "phone_listen_start"]
utter = [e for e in ev if e["kind"] == "user_audio"]
inputs, filt, labels = ["-i", str(HERE / f"raw/{TAKE}.mkv")], [], ["[0:a]"]
for i, (l, u) in enumerate(zip(listens, utter), 1):
    ms = int((l["t"] - al["start"] + al["lag"]) * 1000)
    inputs += ["-i", str(HERE.parent / "brain/logs" / u["file"])]
    filt.append(f"[{i}:a]aresample=48000,volume=1.6,adelay={ms}|{ms}[u{i}]")
    labels.append(f"[u{i}]")
    print(f"user line {i} at {ms / 1000:6.1f}s: {u['transcript']}")
filt.append("".join(labels) + f"amix=inputs={len(labels)}:normalize=0:duration=first[a]")
(HERE / "out").mkdir(exist_ok=True)
subprocess.run(["ffmpeg", "-loglevel", "error", "-y", *inputs, "-filter_complex", ";".join(filt),
                "-map", "0:v", "-map", "[a]", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k",
                "-movflags", "+faststart", str(HERE / f"out/saathi-{TAKE}-raw.mp4")], check=True)
