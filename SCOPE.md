# Saathi MVP: scope for the investor demo

## Goal
One working build and one ~90 second video. The video shows a person speaking Hinglish to their phone
while Saathi reads the live screen and either guides them or does the task for them inside
apps that already exist. Everything in the video runs for real: no mock-ups of Saathi itself.

The investor should come away believing three things:
1. **It works on real apps**: a real Paytm on a real phone, not a staged screen.
2. **It understands the screen**: the same assistant handles an app it has never seen (a government form).
3. **It is safe**: it never types your PIN, and it asks before it submits or pays.

## Demo scenarios (the video)
| # | Scenario | Mode | App | What it proves |
|---|---|---|---|---|
| 1 | "Mujhe Paytm mein apna balance check karna hai, batao kaise" | **Guide Me** | Real Paytm, real phone | Highlights each tap in turn and speaks the step. Waits for the user to tap. Asks which bank. Tells them to enter the UPI PIN themselves. Stays calm when the bank's server fails. |
| 2 | "Kal Bangalore se Mysore jaana hai" → "Kya aap ye sab bhar sakte hain?" | **Guide → Do** | Real IRCTC in Chrome | Starts by guiding, then takes over on request: picks stations from autocomplete, fixes its own wrong date, searches, reads out trains. Answers a follow-up ("kis train mein seat hai?") by checking classes. |

Both scenarios ran live on a OnePlus (Android 16) on 30 Nov 2026 with no scripting of Saathi's side.
(An earlier draft used a mock government portal. We dropped it for real services. BESCOM/BWSSB bill
lookup was tried, but neither has a usable mobile flow without login and captcha.)

## Architecture (MVP)
```
 ┌──────────── Phone (Android app "Saathi") ────────────┐        ┌────────── Mac "brain" ──────────┐
 │ Floating mic bubble (accessibility overlay)          │  HTTP  │ brain/server.py                 │
 │ AccessibilityService                                 │ ─────► │  • Sarvam STT (saarika, hi-IN)  │
 │   • reads the screen as a compact UI tree            │ adb    │  • claude -p (persistent        │
 │   • taps / types / scrolls / opens apps              │reverse │    stream-json session)         │
 │   • draws highlight ring + caption (Guide Me)        │ ◄───── │  • Sarvam TTS (bulbul, Hinglish)│
 │ Plays Saathi's voice                                 │        │  • event log → video timeline   │
 └──────────────────────────────────────────────────────┘        └─────────────────────────────────┘
```
- **Screen understanding**: the accessibility node tree (text, labels, bounds, clickable/editable),
  not screenshots. It's fast and cheap, and it still works when an app blocks screenshots.
- **Agent loop**: user speaks → STT → Claude gets {utterance, screen tree, history, mode} and returns
  `{say, actions[], wait_for}` → TTS. The phone speaks the line and runs the actions (or highlights the
  target in Guide Me), waits for the screen to settle, then sends the next step.
  The loop ends on `done` or when it needs the user (PIN, confirmation, or a question).
- **Transport**: `adb reverse tcp:8765` over wireless debugging. The phone calls `localhost:8765`.
  No cloud deployment is needed for the demo.

## Safety rules (built into the prompt *and* enforced in code)
- Never type into a PIN, OTP, password or CVV field. The phone refuses `type` on password fields even if the model asks.
- Any final action (submit, pay, send, confirm) needs a spoken "haan" first.
- In Guide Me, Saathi never taps. It only highlights.
- Every action is spoken before it happens ("Ab main naam bhar raha hoon").

## In scope
Android app (Kotlin, no third-party libs) · brain server (Python stdlib) · Sarvam STT/TTS · `claude -p` ·
IRCTC train search in Chrome · Paytm balance flow on a real phone · demo video (intro, screen capture with phone frame, Hinglish +
English subtitles, outro).

## Out of scope for the MVP (say so if an investor asks: it's the roadmap)
On-device / cloud brain (today it runs on a laptop) · iOS · wake word · memory across sessions beyond a
static profile · other Indian languages (Sarvam supports 10, one config change) · Play Store release.

## Known risks
| Risk | Mitigation |
|---|---|
| `claude -p` adds ~3–5s startup | Persistent stream-json session. Batch actions per step (the whole form in one step). Speed up waits in the video edit, and say so. |
| Paytm screens change or block automation | Guide Me needs only the tree to read and highlight. Rehearse on your phone, then lock the script. |
| Recording the balance on screen | Blur the balance in post (on by default). |
| Play Store accessibility policy (post-MVP) | Google restricts AccessibilityService for non-accessibility apps. Saathi's users fit "digital-literacy assistance", but plan for a policy declaration and review. |

## What the first real-device run taught us
- **OEM anti-fraud blocks sideloaded accessibility apps.** ColorOS (`FraudBehaviorDetectManager`) switched
  Saathi off seconds after enabling, until the user changed the phone's fraud-protection setting. Play Store distribution
  with an approved accessibility declaration is a requirement, not a nice-to-have.
- **Banking apps hide their UI from non-assistive services.** Paytm's tree was empty until the service declared
  `android:isAccessibilityTool="true"`. Saathi qualifies (assistive tech for low digital literacy), and that
  declaration is what the Play review checks.
- **Banking apps block screen recording** (`FLAG_SECURE`): Paytm records as black. Demo footage of banking
  flows needs a camera filming the phone.
- **`rootInActiveWindow` is often null** when overlays are up. Read the app window from `getWindows()`.
- **Latency:** persistent `claude -p` session ≈ 1.5–3 s per step (Sonnet), Sarvam STT ≈ 0.6 s, TTS ≈ 0.7 s.
  The IRCTC search (stations + date + search + read-out) took 11 steps / ~70 s with site tips in the prompt, and 17 steps / ~2 min without.

## Timeline
| Step | Output |
|---|---|
| 1. Brain server + Sarvam + Claude loop | `brain/` running locally, tested on recorded audio |
| 2. Android app | Overlay bubble, tree reader, actions, highlight, audio |
| 3. IRCTC flow in Chrome | Scenario 2 end-to-end |
| 4. Your phone + Paytm | Scenario 1 end-to-end, rehearsed |
| 5. Record + edit | `video/saathi-demo.mp4` |
