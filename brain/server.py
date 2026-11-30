"""Saathi brain: phone <-> (Sarvam STT, claude -p, Sarvam TTS). Run: python3 brain/server.py"""
import base64, json, os, shutil, sys, time, traceback
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from pathlib import Path

HERE = Path(__file__).parent
ROOT = HERE.parent


def load_env():
    for f in (ROOT / ".env", Path.home() / "bite-studio" / ".env"):
        if f.exists():
            for line in f.read_text().splitlines():
                if "=" in line and not line.strip().startswith("#"):
                    k, v = line.split("=", 1)
                    os.environ.setdefault(k.strip(), v.strip().strip('"').strip("'"))


load_env()
sys.path.insert(0, str(HERE))
import agent, sarvam  # noqa: E402

PORT = int(os.environ.get("SAATHI_PORT", "8765"))
LOGS = HERE / "logs"
LOGS.mkdir(exist_ok=True)
LOG = LOGS / f"events-{time.strftime('%Y%m%d')}.jsonl"
pool = agent.Pool()


def log(kind, **kw):
    rec = {"t": round(time.time(), 3), "kind": kind, **kw}
    with LOG.open("a") as f:
        f.write(json.dumps(rec, ensure_ascii=False) + "\n")
    print(f"[{time.strftime('%H:%M:%S')}] {kind}: " + json.dumps(kw, ensure_ascii=False)[:300], flush=True)


def wav_dur(p: Path) -> float:
    b = p.read_bytes()
    try:
        rate = int.from_bytes(b[24:28], "little")
        bps = int.from_bytes(b[28:32], "little")
        i = b.find(b"data")
        return round(int.from_bytes(b[i + 4:i + 8], "little") / bps, 3) if i > 0 and bps else len(b) / rate / 2
    except Exception:
        return 0.0


def handle_turn(req: dict) -> dict:
    t0 = time.time()
    heard = req.get("text")
    if req.get("audio_b64"):
        wav = base64.b64decode(req["audio_b64"])
        f = LOGS / f"user-{int(t0 * 1000)}.wav"
        f.write_bytes(wav)
        heard = sarvam.stt(wav)
        log("user_audio", file=f.name, dur=wav_dur(f), transcript=heard, t_stt=round(time.time() - t0, 2))
        if not heard:
            return {"heard": "", "say": "Maaf kijiye, sunai nahi diya. Phir se boliye?", "next": "listen",
                    "actions": [], "audio_url": "/audio/" + sarvam.tts("माफ़ कीजिए, सुनाई नहीं दिया। फिर से बोलिए?").name}
    event = req.get("event", "user_spoke")
    session = pool.new() if req.get("new_task") else pool.current()
    ev_text = {"user_spoke": "the user spoke (see USER SAID)",
               "step": "your actions ran; this is the new screen",
               "user_acted": "the user did something themselves; this is the new screen"}.get(event, event)
    (LOGS / "last_screen.txt").write_text(json.dumps(req.get("screen", {}), ensure_ascii=False, indent=1))
    t1 = time.time()
    d = agent.step(session, ev_text, req.get("screen", {}), req.get("results"), heard)
    t2 = time.time()
    audio = sarvam.tts(d["speak"]) if d.get("speak") else None
    t3 = time.time()
    d["heard"] = heard or ""
    if audio:
        d["audio_url"] = "/audio/" + audio.name
    log("saathi", event=event, heard=heard, mode=d.get("mode"), say=d["say"], en=d.get("en"),
        actions=d["actions"], next=d["next"], audio=audio.name if audio else None,
        dur=wav_dur(audio) if audio else 0, t_llm=round(t2 - t1, 2), t_tts=round(t3 - t2, 2),
        pkg=req.get("screen", {}).get("package"))
    return d


class H(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def _send(self, code, body, ctype="application/json"):
        if isinstance(body, (dict, list)):
            body = json.dumps(body, ensure_ascii=False).encode()
        elif isinstance(body, str):
            body = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _body(self):
        n = int(self.headers.get("Content-Length", 0))
        return self.rfile.read(n) if n else b""

    def do_GET(self):
        path = self.path.split("?")[0]
        if path == "/health":
            return self._send(200, {"ok": True})
        if path.startswith("/audio/"):
            f = sarvam.CACHE / Path(path).name
            return self._send(200, f.read_bytes(), "audio/wav") if f.exists() else self._send(404, "no")
        return self._send(404, "not found", "text/plain")

    def do_POST(self):
        path = self.path.split("?")[0]
        try:
            if path == "/turn":
                return self._send(200, handle_turn(json.loads(self._body())))
            if path == "/event":
                d = json.loads(self._body())
                log("phone_" + d.pop("kind", "event"), **d)
                return self._send(200, {"ok": True})
            if path == "/reset":
                pool.new()
                return self._send(200, {"ok": True})
        except Exception as e:
            traceback.print_exc()
            return self._send(500, {"error": str(e)})
        return self._send(404, {"error": "not found"})


if __name__ == "__main__":
    if not shutil.which("claude"):
        sys.exit("claude CLI not found")
    print(f"Saathi brain on :{PORT}  (model={os.environ.get('SAATHI_MODEL', 'sonnet')})", flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
