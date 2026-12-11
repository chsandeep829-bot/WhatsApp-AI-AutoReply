# WhatsApp AI AutoReply

Native Android utility that prepares automatic replies through notification quick-reply actions for WhatsApp and WhatsApp Business.

## Features
- In-app explanation before opening Android Notification Access settings.
- Supports WhatsApp (`com.whatsapp`) and WhatsApp Business (`com.whatsapp.w4b`).
- Rule-based fallback reply works without an AI key.
- Optional Gemini, Groq, OpenAI, and OpenRouter providers.
- Fetches current provider model catalogs when the user taps Refresh models; manual model ID entry is also available.
- API keys encrypted at rest using Android Keystore AES-GCM.
- Reply cooldown to reduce repeated messages. AI mode is off by default.

## Build an APK
GitHub Actions builds a debug APK on every push to `main` and on manual dispatch.
1. Open the repository's **Actions** tab.
2. Select **Build Android APK**.
3. Wait for the run to complete.
4. Download the `WhatsApp-AI-AutoReply-debug` artifact.

## First launch
1. Open the app and read the notification-access explanation.
2. Tap Grant notification access and enable the app in Android Settings.
3. Return, enable Auto responder, set a fallback message, and save.
4. Optional: enable AI, choose a provider, open its official key page, enter your own key, refresh models, select a model, and save.

## Official API key pages
- Gemini: https://aistudio.google.com/app/apikey
- Groq: https://console.groq.com/keys
- OpenAI: https://platform.openai.com/api-keys
- OpenRouter: https://openrouter.ai/settings/keys

## Privacy
- Notification access is powerful: the service can read notifications visible to it. Grant only if you understand this.
- AI is opt-in. When enabled, the incoming message and sender display name are sent directly from this device to the selected provider over HTTPS. This project does not receive the message.
- Provider API use may incur charges. Check the provider's current pricing and terms.
- API keys are encrypted on-device with an Android Keystore AES-GCM key. Never commit API keys to GitHub.
- Avoid auto-replies for sensitive or urgent conversations.
- The app can reply only if WhatsApp exposes a compatible notification direct-reply action. This may not be present for every notification or device.
- This is an independent project and is not affiliated with WhatsApp or Meta.

## Build requirements
JDK 17 and Gradle 8.11.1. Run `gradle assembleDebug` locally.
