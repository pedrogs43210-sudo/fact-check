# Fact Check: a private fact-checking overlay for Messenger (Android)

A ✓ bubble appears when Messenger (or WhatsApp) is open. Tap it to pick the messages on screen, or check them all, and a private card slides up with a verdict for each claim (True / Mostly true / Misleading / False / Unverified / Opinion), a short explanation and links to the sources. Long-pressing a message can also bring up a "Fact-check this message" chip.

There's also a **basket**: share one or several screenshots (long scrolling screenshots work) or copied messages to Fact Check, then check them together. In browsers and most other apps you can select text and choose **Fact-check** from the selection menu.

Checks use Claude Haiku 5.5 with web search through your own Anthropic API key, at about 1–2 cents per check. Only the messages you choose are sent. Nothing is read in the background or stored.

## Install (about 15 minutes, once)

1. **Install Android Studio** (free) from developer.android.com/studio.
2. **Open the project:** File › Open › choose the `FactCheck` folder. Wait for "Gradle sync" to finish; it downloads the build tools the first time. If it offers to upgrade the Android Gradle Plugin, you can accept or skip.
3. **Prepare your phone:** Settings › About phone › tap *Build number* 7 times to unlock Developer options. Then Settings › System › Developer options › turn on *USB debugging*.
4. **Connect the phone by USB**, accept the "Allow USB debugging?" prompt, pick your phone in the device menu at the top of Android Studio, and press the green ▶ Run button. The app installs and opens.

## Set up on the phone

1. **API key:** at console.anthropic.com, create an API key and add a few dollars of credit. Paste the key into the app and tap *Save key*. Tap *Run a test check* to confirm it works.
2. **Turn on the overlay:** tap *Accessibility settings* › *Installed apps* (or *Downloaded apps*) › *Fact Check overlay* › on.
   If the switch is greyed out: tap it once, go back to the app, tap *App info* › ⋮ (top right) › *Allow restricted settings*, then try again.
3. Open a chat in Messenger: the ✓ bubble appears on the right. Drag it up or down to move it.

## If it doesn't read Messenger properly

Turn on **Debug mode** in the app, open a Messenger chat, tap the bubble › **Debug** › **Copy all**, and paste that text to Claude. It shows exactly what Messenger exposes to the reader, so the reader can be tuned for your phone.

## Build without Android Studio (optional)

Push this folder to a GitHub repository. The included workflow (`.github/workflows/build.yml`) builds the APK in the cloud. Download it from the run's *Artifacts* section and install it on the phone; you'll need to allow installs from your browser or file manager. Restricted settings (step 2 above) then definitely apply.

## Costs

Haiku 5.5: $0.10 / $0.50 per million input / output tokens, plus web search at $10 per 1,000 searches. In practice about $0.01–0.02 per check, and each result shows its approximate cost. Sonnet 5.5 (the "More thorough" option) costs roughly 10× more.
