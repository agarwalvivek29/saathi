"""Persistent `claude -p` session (stream-json) acting as Saathi's planner."""
import json, os, re, subprocess, threading, time
from pathlib import Path

HERE = Path(__file__).parent


def system_prompt() -> str:
    profile = (HERE / "profile.json").read_text()
    return (HERE / "prompt.md").read_text().replace("{PROFILE}", profile)


class ClaudeSession:
    def __init__(self):
        model = os.environ.get("SAATHI_MODEL", "sonnet")
        args = ["claude", "-p", "--input-format", "stream-json", "--output-format", "stream-json", "--verbose",
                "--model", model, "--tools", "", "--strict-mcp-config", "--setting-sources", "",
                "--no-session-persistence", "--system-prompt", system_prompt()]
        self.p = subprocess.Popen(args, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                  text=True, bufsize=1, cwd="/tmp")
        self.lock = threading.Lock()
        self.turns = 0

    def ask(self, content: str) -> str:
        with self.lock:
            self.turns += 1
            self.p.stdin.write(json.dumps({"type": "user", "message": {"role": "user", "content": content}}) + "\n")
            self.p.stdin.flush()
            for line in self.p.stdout:
                try:
                    m = json.loads(line)
                except ValueError:
                    continue
                if m.get("type") == "result":
                    return m.get("result") or ""
            raise RuntimeError("claude process exited")

    def close(self):
        try:
            self.p.stdin.close()
            self.p.terminate()
        except Exception:
            pass


class Pool:
    """Keeps one pre-warmed session ready so a new task starts instantly."""

    def __init__(self):
        self.spare = None
        self.active = None
        self._lock = threading.Lock()
        self._warm()

    def _warm(self):
        def go():
            s = ClaudeSession()
            with self._lock:
                self.spare = s
        threading.Thread(target=go, daemon=True).start()

    def new(self):
        for _ in range(100):
            with self._lock:
                if self.spare:
                    s, self.spare = self.spare, None
                    break
            time.sleep(0.05)
        else:
            s = ClaudeSession()
        if self.active:
            self.active.close()
        self.active = s
        self._warm()
        return s

    def current(self):
        return self.active or self.new()


def parse(text: str) -> dict:
    m = re.search(r"\{.*\}", text, re.S)
    if not m:
        raise ValueError(f"no JSON in: {text[:200]}")
    d = json.loads(m.group(0))
    d.setdefault("actions", [])
    d.setdefault("next", "done")
    d.setdefault("say", "")
    d.setdefault("speak", d["say"])
    d.setdefault("en", "")
    return d


def step(session: ClaudeSession, event: str, screen: dict, results=None, heard=None) -> dict:
    lines = []
    if heard is not None:
        lines.append(f'USER SAID: "{heard}"')
    lines.append(f"EVENT: {event}")
    if results:
        lines.append("ACTION RESULTS: " + json.dumps(results, ensure_ascii=False))
    lines.append(f"SCREEN (app: {screen.get('package', '?')}):\n{screen.get('tree', '')}")
    msg = "\n".join(lines)
    out = session.ask(msg)
    try:
        return parse(out)
    except (ValueError, json.JSONDecodeError):
        return parse(session.ask("Reply again with ONLY the JSON object, nothing else."))
