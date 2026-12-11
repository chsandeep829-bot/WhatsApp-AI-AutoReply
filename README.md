# WhatsApp AI AutoReply

Native Android utility that prepares automatic replies through notification quick-reply actions for WhatsApp and WhatsApp Business.

## Features
- In-app explanation before opening Android Notification Access settings.
- Supports WhatsApp (`com.whatsapp`) and WhatsApp Business (`com.whatsapp.w4b`).
- Rule-based fallback reply works without an AI key.
- Optional Gemini, Groq, OpenAI, and OpenRouter providers.
- Fetches the selected provider's current model catalog.
- Can race up to 11 loaded models for the first valid AI response; only one winning response is sent to WhatsApp.
- Duplicate notification text is normalized and claimed synchronously before processing to prevent repeat replies.
- Shows the model that won the most recent race and its response time.
- API keys encrypted at rest using Android Keystore AES-GCM.
- AI mode is off by default.
- Premium adaptive launcher icon.

## Build APK with GitHub Actions
Every push to `main` builds:
- `WhatsApp-AI-AutoReply-debug` — debug APK artifact.
- `WhatsApp-AI-AutoReply-release-unsigned` — release APK artifact (unsigned unless signing variables are configured).

Open the repository's **Actions** tab, select **Build Android APK**, open the latest successful run, and download the artifact you need.

## Build a signed release in Termux
A local Android SDK must already be installed and configured. JDK 17, Gradle 8.11.1, and Android SDK platform/build-tools 35 are required.

```bash
pkg update -y
pkg install git openjdk-17 gradle -y
git clone https://github.com/chsandeep829-bot/WhatsApp-AI-AutoReply.git
cd WhatsApp-AI-AutoReply

# Set this to the real Android SDK path on your device.
export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
echo "sdk.dir=$ANDROID_HOME" > local.properties

# Create your own signing key once. Keep this keystore safe.
keytool -genkeypair -v -keystore release-keystore.jks -alias whatsappautoreply -keyalg RSA -keysize 2048 -validity 10000

export RELEASE_STORE_FILE="$PWD/release-keystore.jks"
read -s -p "Keystore password: " RELEASE_STORE_PASSWORD; echo
export RELEASE_STORE_PASSWORD
export RELEASE_KEY_ALIAS="whatsappautoreply"
read -s -p "Key password: " RELEASE_KEY_PASSWORD; echo
export RELEASE_KEY_PASSWORD

gradle --no-daemon assembleRelease
```

The signed APK is created at:
`app/build/outputs/apk/release/app-release.apk`

Do not upload your keystore or passwords to GitHub. If Termux does not have an Android SDK installed, use the GitHub Actions build instead; Gradle alone is not enough to compile an Android app.

## First launch
1. Open the app and read the notification-access explanation.
2. Tap Grant notification access and enable the app in Android Settings.
3. Return, enable Auto responder, set a fallback message, and save.
4. Optional: enable AI, choose a provider, enter your own key, refresh models, and save. The first valid response from up to 11 loaded models wins; other generated responses are discarded.

## Official API key pages
- Gemini: https://aistudio.google.com/app/apikey
- Groq: https://console.groq.com/keys
- OpenAI: https://platform.openai.com/api-keys
- OpenRouter: https://openrouter.ai/settings/keys

## Privacy and costs
- Notification access is powerful: the service can read notifications visible to it. Grant only if you understand this.
- AI is opt-in. When enabled, the incoming message and sender display name are sent directly from this device to the selected provider over HTTPS. This project does not receive the message.
- Racing 11 models can generate up to 11 billable API requests for one incoming message. Check the provider's pricing and rate limits; consider loading fewer models if cost matters.
- API keys are encrypted on-device with an Android Keystore AES-GCM key. Never commit API keys to GitHub.
- Avoid auto-replies for sensitive or urgent conversations.
- The app can reply only if WhatsApp exposes a compatible notification direct-reply action. This may not be present for every notification or device.
- Duplicate suppression uses a per-message cooldown; identical messages from the same sender during that cooldown will not trigger another reply.
- This is an independent project and is not affiliated with WhatsApp or Meta.
