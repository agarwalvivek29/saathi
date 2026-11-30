"""Sarvam speech: STT (saarika) and TTS (bulbul). Stdlib only."""
import base64, hashlib, json, os, urllib.request, uuid
from pathlib import Path

CACHE = Path(__file__).parent / "cache"
CACHE.mkdir(exist_ok=True)


def _key():
    k = os.environ.get("SARVAM_API_KEY")
    if not k:
        raise RuntimeError("SARVAM_API_KEY not set (saathi/.env)")
    return k


def stt(wav_bytes: bytes, lang: str = None) -> str:
    lang = lang or os.environ.get("SAATHI_STT_LANG", "hi-IN")
    model = os.environ.get("SAATHI_STT_MODEL", "saarika:v2.5")
    boundary = uuid.uuid4().hex
    parts = []
    for name, val in (("model", model), ("language_code", lang)):
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{val}\r\n'.encode())
    parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="a.wav"\r\n'
                 f'Content-Type: audio/wav\r\n\r\n'.encode() + wav_bytes + b"\r\n")
    parts.append(f"--{boundary}--\r\n".encode())
    req = urllib.request.Request("https://api.sarvam.ai/speech-to-text", data=b"".join(parts), method="POST",
                                 headers={"api-subscription-key": _key(),
                                          "Content-Type": f"multipart/form-data; boundary={boundary}"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read()).get("transcript", "").strip()


def tts(text: str) -> Path:
    """Returns path to a cached wav for text."""
    voice = os.environ.get("SAATHI_VOICE", "shubh_enhi_ads")
    model = os.environ.get("SAATHI_TTS_MODEL", "bulbul:v4-flash")
    lang = os.environ.get("SAATHI_TTS_LANG", "hi-IN")
    pace = float(os.environ.get("SAATHI_PACE", "1.1"))
    h = hashlib.sha1(f"{text}|{voice}|{model}|{lang}|{pace}".encode()).hexdigest()[:16]
    out = CACHE / f"{h}.wav"
    if out.exists():
        return out
    body = json.dumps({"text": text, "language_code": lang, "model": model, "speaker": voice, "pace": pace,
                       "speech_sample_rate": 24000, "output_audio_codec": "wav"}).encode()
    req = urllib.request.Request("https://api.sarvam.ai/text-to-speech", data=body, method="POST",
                                 headers={"api-subscription-key": _key(), "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as r:
        res = json.loads(r.read())
    out.write_bytes(base64.b64decode("".join(res["audios"])))
    return out
