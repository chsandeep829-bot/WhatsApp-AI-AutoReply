# Sandeep AI AutoResponder — Universal Ultimate 2.0 Roadmap

This is a general-purpose product for individual users and businesses. Every installation must have independent preferences and must not contain Sandeep Developments-specific defaults.

## Product invariants
- Preserve notification parsing, duplicate fingerprinting, serialized processing, and one-send behavior.
- No reply cooldown.
- Keep provider key fallback sequential; do not race providers or models.
- Never send a fabricated fallback after an AI failure.
- Keep API keys and admin credentials out of prompts and logs.
- Keep personal and business data local unless a future, explicitly enabled sync feature is added.
- Do not promise phone numbers, usernames, media, or audio that Android/WhatsApp do not expose.

## Foundation implemented in this branch
- Universal Personal / Business profile settings with user-owned profile and business details.
- Business knowledge notes for FAQs, services, prices and policies.
- Auto Detect / Telugu / Hindi / English reply-language preference.
- Prompt-level matching of each incoming message's language, including switching and mixed-language mirroring.
- Friendly / Professional / Casual / Concise personality preference.
- Emergency pause that blocks new automatic replies.
- Memory preference defaults off; actual multi-turn storage/retrieval remains future work.
- Voice preferences are stored, but are not represented as working voice delivery/transcription.
- Removed the Sandeep Developments-specific first-contact greeting.

## Planned feature modules

### AI intelligence
Conversation memory with per-contact opt-in, smart context, correction memory, hallucination protection, confidence checks, clarification prompts, summaries, intent and conversation-stage detection, FAQ learning suggestions, multilingual speech transcription.

### Automation and customer management
Per-contact instructions, labels, blocklist and human handoff; keyword rules, visual IF/THEN builder, schedules, quiet hours and away mode; priority inbox, sentiment / complaint detection and categories; lead tracking, follow-up reminders, quotations and order enquiries; quick reply templates and safe reply approval queue; multiple independent profiles.

### Voice
Speech-to-text for audio explicitly selected by the user or exposed through a supported media integration; text-to-speech previews, voice selection, speed and language controls; WhatsApp audio sending only if a supported Android/WhatsApp send channel becomes available; text fallback.

### Management, privacy and reliability
Analytics, reply history, failure reasons, provider latency, AI testing playground, encrypted backup/restore, privacy center, retention controls, per-contact deletion, system health checks and automation conflict detection.

## Platform limitation
The current app uses NotificationListenerService plus WhatsApp RemoteInput quick-reply. Free-form RemoteInput accepts text; it does not provide an audio-note sending API. Notifications also do not reliably expose the original audio attachment. A preference toggle must never be described as working voice transcription or voice-note sending.

## Release gates
Run debug and release Gradle builds; test one reply per incoming message, duplicate suppression, no cooldown, sequential key fallback, profile isolation, Telugu/Hindi/English/mixed-language switching and emergency pause. Do not publish a release APK until CI and device tests pass.
