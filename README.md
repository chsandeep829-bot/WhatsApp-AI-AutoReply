# WhatsApp AI AutoReply

A native Android app for WhatsApp and WhatsApp Business notification quick replies.

## Features
- Native Kotlin + Jetpack Compose interface with a three-line navigation drawer.
- WhatsApp and WhatsApp Business notification listener.
- One reply per normalized incoming sender/message fingerprint.
- Uses exactly one selected AI model request at a time.
- Multiple API keys per provider with sequential failover: key 1, then key 2, etc.
- Keys that return quota-exhausted or authentication errors are paused until the next local day; temporary service/network failures move to the next saved key for that message.
- The first successful key is remembered as the preferred key for future messages.
- Provider-specific API key vaults encrypted with Android Keystore AES-GCM.
- API key input is masked and cleared after saving; saved keys are not displayed in the UI.
- Gemini, Groq, OpenAI and OpenRouter support.
- Rule-based fallback reply if AI is off or all saved keys fail.
- AI mode is off by default.

## Add multiple Groq keys
Choose Groq in the app, paste a JSON object into the masked API-key field, then tap **Save API keys securely**:

```json
{
  "groqKeys": [
    "YOUR_GROQ_API_KEY_1",
    "YOUR_GROQ_API_KEY_2"
  ]
}
```

For other providers, use `geminiKeys`, `openaiKeys`, or `openrouterKeys`. You can also paste one key per line. Keys are encrypted locally and are not uploaded to this project's servers.

The app sends one request at a time. If a key is exhausted or invalid, it is skipped and the next saved key is tried. Only one successful AI result is sent as a WhatsApp reply. A provider may apply the same quota to several keys belonging to the same project/account; separate keys do not automatically increase quota. Follow each provider's terms and quota rules.

## Build APK with GitHub Actions
Every push to `main` builds debug and release APK artifacts. The release artifact is unsigned unless signing variables are configured. Open the repository's Actions tab and download artifacts from the latest successful run.

## Build a signed release in Termux
A local Android SDK must already be installed and configured. JDK 17, Gradle 8.11.1, and Android SDK platform/build-tools 35 are required.

```bash
pkg update -y
pkg install git openjdk-17 gradle -y
git clone https://github.com/chsandeep829-bot/WhatsApp-AI-AutoReply.git
cd WhatsApp-AI-AutoReply

export ANDROID_HOME="$HOME/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
echo "sdk.dir=$ANDROID_HOME" > local.properties

keytool -genkeypair -v -keystore release-keystore.jks -alias whatsappautoreply -keyalg RSA -keysize 2048 -validity 10000

export RELEASE_STORE_FILE="$PWD/release-keystore.jks"
read -s -p "Keystore password: " RELEASE_STORE_PASSWORD; echo
export RELEASE_STORE_PASSWORD
export RELEASE_KEY_ALIAS="whatsappautoreply"
read -s -p "Key password: " RELEASE_KEY_PASSWORD; echo
export RELEASE_KEY_PASSWORD

gradle --no-daemon assembleRelease
```

Signed APK: `app/build/outputs/apk/release/app-release.apk`

Keep the keystore and passwords safe. Never upload them or API keys to GitHub. Gradle alone is not enough; Termux also needs a working Android SDK.

## Privacy and limitations
- Notification access lets the app read notifications visible to it.
- When AI is enabled, sender name and message text are sent directly from the phone to the chosen AI provider over HTTPS.
- Keys are encrypted locally using Android Keystore AES-GCM.
- Replies work only when WhatsApp exposes a compatible notification quick-reply action.
- Test with a trusted contact before enabling automation. Avoid auto-replies for sensitive or urgent messages.
- This independent project is not affiliated with WhatsApp or Meta.
