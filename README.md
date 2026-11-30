# Saathi · साथी

**A voice-first AI companion that helps people use their smartphone, in their own language.**

> "In India, everything runs on voice." Our apps don't. Saathi bridges that gap.

Millions of people own a smartphone but can't use it independently. Older adults, first-time users and people
who don't read English comfortably get stuck on a banking app, a government portal or a train search, and
wait for their children to help. Saathi lets them just **say what they want**:

- **Guide Me:** Saathi reads the live screen, rings the exact button to tap, and says what to do in Hinglish.
  Then it waits for the user to tap it themselves.
- **Do It For Me:** Saathi taps, types, scrolls and picks options itself, narrating as it goes, and asks
  before anything irreversible.

It works **on top of the apps people already use** (Paytm, IRCTC, Chrome, any app), with no integrations needed.

## Demo

https://github.com/user-attachments/assets/7c297de5-9505-4e7a-bb10-6cca58b5969c

One unscripted take on a real phone, **played at 1.5× speed**. The user speaks Hinglish, and Saathi guides them
through Paytm, keeps the UPI PIN in their hands, handles a bank-server failure, then takes over an IRCTC train search
and checks seat availability.

<sub>The payment-history area of the Paytm screens is blurred for privacy. Black frames are Paytm's PIN screen,
which Android blocks from screen recording.</sub>

📄 **[Pitch deck (PDF, 8 slides)](docs/Saathi-Pitch-Deck.pdf)**

## Snapshots

| | | | |
|:---:|:---:|:---:|:---:|
| <img src="docs/snapshots/01-guide-paytm.png" width="200"> | <img src="docs/snapshots/02-which-bank.png" width="200"> | <img src="docs/snapshots/03-pin-safety.png" width="200"> | <img src="docs/snapshots/04-bank-error.png" width="200"> |
| **Guide Me.** Rings the app to open: *"'Paytm' likha hai, uspe dabaiye."* | **Asks, doesn't assume.** *"Teen bank dikh rahe hain… Kaun sa dekhna hai?"* | **PIN stays with the user.** *"UPI PIN aap khud daaliye. Main PIN nahi dekhta."* | **Calm on failure.** *"Bank ki taraf se dikkat aayi, aapki galti nahi hai."* |
| <img src="docs/snapshots/05-irctc-guide.png" width="200"> | <img src="docs/snapshots/06-autocomplete.png" width="200"> | <img src="docs/snapshots/07-calendar.png" width="200"> | <img src="docs/snapshots/08-seats.png" width="200"> |
| **Any app, any site.** Guides on IRCTC, switched to Hindi. | **"Aap bhar dijiye" → Do It For Me.** Types and picks the station from autocomplete. | **Handles tricky widgets.** Opens the calendar and jumps to December. | **Answers follow-ups.** *"1 Dec ko Sleeper aur 3A full… 2 Dec ko Sleeper mein 59 seat."* |

---

## It works on real apps, on a real phone

From the first live run (OnePlus, Android 16, 30 Nov 2026). The user spoke Hinglish and nothing on Saathi's side was scripted:

| User says | Saathi does |
|---|---|
| *"Mujhe apne Paytm se account ka balance check karna hai."* | **Guide Me.** Rings Paytm, then "Balance & History". Sees three banks and asks *"Kaun sa dekhna hai?"* |
| *"Mujhe BOB ka dekhna hai."* | Rings "Check Balance" under BOB, then: *"Ab UPI PIN aap khud daaliye. Main PIN nahi dekhta."* |
| *(the bank's server errors out, twice)* | *"Bank ki taraf se dikkat aayi, aapki galti nahi hai."* Rings "Okay, got it". |
| *"Kal Bangalore se Mysore jaana hai."* | Opens **IRCTC**, switches it to Hindi, starts guiding: *"'से' wale dibbe mein Bengaluru likhiye."* |
| *"Kya aap ye sab bhar sakte hain?"* | **Switches to Do It For Me.** Picks KSR Bengaluru and Mysuru Jn from autocomplete, opens the calendar, jumps to December, picks the 1st, searches, and reads out *"Kaveri Express 3:55, Tirupati Express 4:30."* |
| *"Kis train mein seat available hai, kaun si class mein?"* | Checks Sleeper and 3A on Kaveri Express: *"1 Dec ko dono full hain. 2 Dec ko Sleeper mein 59, 3A mein 5 seat."* |

On an earlier run it noticed it had searched for *today* instead of tomorrow, said so, and fixed the date itself.

---

## How it works

```mermaid
flowchart LR
    user(["🗣️ User speaks<br/>Hinglish"])
    phoneIn["📱 Saathi app<br/>records the voice<br/>+ reads the screen<br/>as a UI tree"]

    subgraph brain["💻 Brain · brain/server.py"]
        stt["1 · Sarvam STT<br/>hears Hinglish<br/>~0.6 s"]
        llm["2 · Claude<br/>decides the next step<br/>~1.5–3 s"]
        tts["3 · Sarvam TTS<br/>speaks Hinglish<br/>~0.7 s"]
    end

    phoneOut["📱 Saathi app<br/>speaks + shows captions,<br/>then taps · types · scrolls<br/>or rings the target"]

    user --> phoneIn -->|"voice + screen"| stt --> llm --> tts -->|"voice + actions"| phoneOut
    loop(["↻ screen settles,<br/>look again until<br/>the task is done"])
    phoneOut -.-> loop

    classDef phone fill:#FFF8F0,stroke:#FF8A00,color:#1B1F3B
    classDef brainNode fill:#1B1F3B,stroke:#FF8A00,color:#FFF8F0
    class phoneIn,phoneOut phone
    class stt,llm,tts brainNode
```
<sub>The phone reaches the brain over HTTP (`adb reverse` in the MVP). Timings are measured from the live run.</sub>

1. The user taps **स** and speaks. The phone records 16 kHz audio and stops on silence.
2. The phone sends the audio plus the current **screen as text**: the accessibility tree, flattened to
   `[id] Class "text" {hint} @(x,y) click edit …` lines. It works on apps that block screenshots, and it is cheap
   and fast.
3. The brain transcribes (Sarvam), asks Claude for the next move, and voices the reply (Sarvam).
   Claude answers with strict JSON:
   ```json
   {"mode":"do","say":"Mysuru chun liya. Ab kal ki tareekh kholta hoon.",
    "speak":"मैसूरु चुन लिया। अब कल की तारीख़ खोलता हूँ।","en":"Picked Mysuru. Opening tomorrow's date.",
    "actions":[{"type":"tap","id":13},{"type":"tap","id":17}],"next":"continue"}
   ```
4. The phone speaks the line while running the actions (taps get a visible ripple, typing is progressive so
   autocomplete fires). Then it waits for the screen to settle and loops.
   `next` decides what follows: `continue` (look again), `wait_user` (Guide Me: wait for the user's tap),
   `listen` (Saathi asked a question), or `done`.

**Latency per step:** STT ≈ 0.6 s, Claude ≈ 1.5–3 s (one session kept warm, no CLI startup per turn),
TTS ≈ 0.7 s.

### Safety, enforced in two places
| Rule | Prompt | Code (phone) |
|---|---|---|
| Never type a PIN, OTP, password or CVV, and never ask for one | ✅ | `type` on `isPassword` or PIN/OTP-labelled fields is refused |
| Ask "…kar doon?" before submit, pay or send | ✅ | |
| Guide Me never taps for you | ✅ | |
| Never read a bank balance aloud | ✅ | |
| Every action is narrated as it happens | ✅ | captions + tap ripples |

---

## Repo layout

```
brain/                 Python (stdlib only) server: the loop
  server.py            /turn (audio|text + screen → reply + voice), /audio, /event, /reset
  agent.py             persistent `claude -p --input-format stream-json` sessions, pre-warmed
  sarvam.py            Sarvam STT + TTS (cached by text)
  prompt.md            Saathi's persona, modes, safety rules, output schema, per-site tips
  profile.json         the user's saved details (fill in your own; demo persona by default)
android/               Kotlin app, no third-party libraries
  SaathiService.kt     accessibility service: loop, actions, gestures, audio playback
  Tree.kt              accessibility tree → compact text
  Overlay.kt           floating button, highlight ring, tap ripple, caption card
  MicService.kt        foreground mic service + silence-detecting recorder
  MainActivity.kt      setup screen
video/                 demo recording helpers (recordings themselves are not in git)
  record.sh            scrcpy: screen + Saathi's audio, still audible on the phone
  align.py             finds the brain↔video clock offset by locating Saathi's TTS in the recording
  mix_raw.py           drops the user's recorded voice into the take at the right moments
docs/                  pitch deck, README snapshots
SCOPE.md               MVP scope, demo plan, risks, and lessons from the first real-device run
```

---

## Run it

**You need:** macOS/Linux with Python 3.9+, the [Claude Code](https://claude.com/claude-code) CLI (logged in), a
[Sarvam AI](https://www.sarvam.ai) API key, the Android SDK (or Android Studio), and an Android 10+ phone with USB or
wireless debugging.

```bash
# 1. Brain
cp .env.example .env              # put your SARVAM_API_KEY in it
python3 brain/server.py           # → "Saathi brain on :8765"

# 2. App
cd android && ./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb reverse tcp:8765 tcp:8765     # the phone reaches the brain at 127.0.0.1:8765
```

On the phone, open **Saathi**, then:
1. **Allow microphone.**
2. **Turn on Saathi in Accessibility.** Enable it by hand; many OEMs block enabling it over adb.
3. **Start Saathi.** The orange **स** button appears.

Tap it and speak: *"Kal Bangalore se Mysore ki trains dikha do."* Long-press **स** to reset.

**Rehearse without speaking** (sends text straight into the loop):
```bash
adb shell am broadcast -a com.saathi.SAY -p com.saathi.app --es text "'paytm mein balance kaise dekhun'" --ez new true
```

**Config (`.env`):** `SAATHI_MODEL` (default `sonnet`), `SAATHI_VOICE` (`shubh_enhi_ads`), `SAATHI_PACE` (`1.1`),
`SAATHI_STT_LANG` (`hi-IN`). Every turn is logged to `brain/logs/events-*.jsonl`, and the last screen Saathi saw is in
`brain/logs/last_screen.txt`.

### Recording a demo
```bash
video/record.sh <adb-serial> take1     # Ctrl-C to stop
python3 video/align.py take1           # brain clock ↔ video offset
python3 video/mix_raw.py take1         # → video/out/saathi-take1-raw.mp4 with the user's voice mixed in
```

### Gotchas we hit on real phones
- **ColorOS / OxygenOS anti-fraud** can switch a sideloaded accessibility service off seconds after you enable it.
  Check the phone's fraud-protection setting. In production this is why Saathi must ship through the Play Store.
- **Banking apps hide their UI from non-assistive services.** Saathi declares `isAccessibilityTool="true"`, which it
  needs in order to read Paytm.
- **Banking apps block screen recording** (Paytm records as black). Film the phone with a camera for those parts.
- **Reinstalling can switch the accessibility service off.** Re-enable it after `adb install -r`.

---

## Roadmap
- **Brain in the cloud** (today it runs on a laptop over `adb reverse`), with on-device wake word and VAD.
- **More languages.** Sarvam covers 10+ Indian languages, and it's a config change.
- **Memory** of the user's details and past tasks, with consent and on-device storage.
- **Play Store release** with an accessibility-tool declaration. Pilots with senior-citizen groups and CSC centres.
- **Family mode:** a child can see what Saathi did, and approve sensitive steps remotely.

---

<sub>Built as an investor MVP. Demo persona and utility details in `profile.json` are placeholders, so fill in your own.
Saathi never stores or reads PINs, OTPs or passwords.</sub>
