# OpenSky VoiceGuard (Android)

Voice-verified, security-first AI phone assistant inspired by [OpenSky](https://github.com/saadkamal/opensky).

## Key Features
- **Owner Voiceprint Verification (On-Device):** Uses VAD + MFCC + Cosine Similarity so only your enrolled voice can run commands.
- **Zero-Token Local Script Router:** Handles `screenshot`, `torch on/off`, `volume up/down/mute`, `battery`, `time`, `scroll`, `home`, `back`, and `open <app>` locally without spending AI API tokens.
- **Dedicated Security Settings:**
  - **Strict Payment & Banking Lock:** Automatically pauses AI & screen reading inside GPay, PhonePe, Paytm, BHIM, banking apps, and any user-selected protected apps.
  - **Anti-Keylogger & Password Protection:** Never listens to keystroke events and skips/redacts `isPassword` fields, OTPs, and card numbers.
  - **Risky Action Permission Gate + Biometric Lock:** Requires explicit user approval (and fingerprint/PIN) before risky actions.
  - **AES-256 Encrypted Vault:** Stores API keys and voiceprints in `EncryptedSharedPreferences`.
- **Configurable AI API:** Supports Google Gemini, OpenAI / ChatGPT, and OpenRouter.
