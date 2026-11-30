"""Find the offset between the brain's clock and a scrcpy recording by locating Saathi's own
TTS clips in the recorded audio (FFT cross-correlation). Usage: python3 video/align.py take2"""
import glob, json, subprocess, sys
from pathlib import Path
import numpy as np

HERE = Path(__file__).parent
TAKE = sys.argv[1] if len(sys.argv) > 1 else "take2"
SR = 16000


def pcm(path):
    raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", str(path), "-ac", "1", "-ar", str(SR),
                          "-f", "s16le", "-"], capture_output=True, check=True).stdout
    return np.frombuffer(raw, np.int16).astype(np.float32)


def events(take):
    log = sorted(glob.glob(str(HERE.parent / "brain/logs/events-*.jsonl")))[-1]
    first = int((HERE / f"raw/{take}.eventline").read_text())
    return [json.loads(l) for l in open(log)][first:]


def main():
    rec = pcm(HERE / f"raw/{TAKE}.mkv")
    start = float((HERE / f"raw/{TAKE}.start").read_text())
    plays = [e for e in events(TAKE) if e["kind"] == "phone_play_start"]
    lags = []
    for e in plays[:6] + plays[-3:]:
        clip = pcm(HERE.parent / "brain/cache" / e["audio"])
        exp = e["t"] - start
        a = int(max(0, (exp - 3) * SR)); seg = rec[a:int((exp + 6) * SR) + len(clip)]
        n = len(seg) + len(clip)
        f = np.fft.irfft(np.fft.rfft(seg, n) * np.conj(np.fft.rfft(clip, n)), n)
        k = int(np.argmax(f[:len(seg)]))
        lags.append((a + k) / SR - exp)
        print(f"{e['audio']} expected {exp:7.2f}s lag {lags[-1]:+.2f}s")
    lag = float(np.median(lags))
    (HERE / "work").mkdir(exist_ok=True)
    json.dump({"start": start, "lag": lag}, open(HERE / f"work/{TAKE}.align.json", "w"))
    print("median lag", round(lag, 3))


if __name__ == "__main__":
    main()
