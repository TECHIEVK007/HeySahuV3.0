# Permissions and foreground services

Source of truth: app/src/main/AndroidManifest.xml and the merged release manifest. Runtime explanations below are literal source strings.
No release permission declaration has been submitted to Play.

| Declared permission | Purpose / request timing |
|---|---|
| android.permission.RECORD_AUDIO | Runtime request during onboarding or a user-initiated voice start. Wake detection, ASR and VAD run locally. |
| android.permission.INTERNET | Configured cloud chat and future model downloads. No runtime prompt. |
| android.permission.ACCESS_NETWORK_STATE | Validated-network routing and WorkManager network constraints. |
| android.permission.FOREGROUND_SERVICE | User-visible listening and future long model downloads. |
| android.permission.FOREGROUND_SERVICE_MICROPHONE | WakeService is non-exported, type microphone; started from visible user interaction after permission checks. |
| android.permission.FOREGROUND_SERVICE_DATA_SYNC | WorkManager SystemForegroundService type dataSync for model downloads, currently disabled by hosting placeholders. |
| android.permission.POST_NOTIFICATIONS | Runtime request on Android 13+. Listening notification has Stop; download notification shows progress. Denial does not prevent continuing onboarding. |
| android.permission.VIBRATE | Brief haptic feedback on a detected wake word. |
| android.permission.READ_CONTACTS | Runtime, first contact-dependent call/message action. Local contact matching; ACTION_DIAL/ACTION_SENDTO leaves final action to the user. |
| android.permission.READ_CALENDAR | Runtime, Plan my day. Reads calendar events locally. |
| com.android.alarm.permission.SET_ALARM | Normal permission for alarm/timer intents. |

The merged manifest may add AndroidX permissions (e.g. WAKE_LOCK, RECEIVE_BOOT_COMPLETED and permission-protected WorkManager components).
Record the exact merged permission inventory in release-validation.md after the build. These support scheduled-work execution and recovery;
they do not grant a boot-time microphone exemption. No CALL_PHONE, SEND_SMS, READ_SMS, location, camera, contacts-write or calendar-write permission is declared by app source.

## Exact user-facing explanations

Onboarding Microphone:
> So I can hear “Hey Sahu” and what you say. Audio is processed on this phone and not stored.

Onboarding Notifications:
> Shows when I'm listening, with a Stop button. Optional.

Onboarding after denial:
> You can continue without these permissions. Allow microphone access before testing wake words. Notifications may also be blocked in Android's notification or channel settings.

Home microphone gate:
> Microphone: Sahu listens for “Hey Sahu” or “Sahana”. Detection runs entirely on this phone. Audio is not recorded, stored, or sent anywhere.

Home notification explanation:
> Notifications: while Sahu is listening, a notification stays visible with a Stop button. You can turn listening off from there or with the mic button at any time.

Home denial:
> Microphone access was denied. If Android doesn't ask again, allow it in Settings › Permissions.

Contacts (the verb is call or message):
> I need access to your contacts to find people to $verb.

Calendar:
> I need to read your calendar to plan your day.

The device-action permission dialog appends “It stays on this phone.” to the local-read explanation.
This describes the tool read, not a guarantee that names/events typed or spoken into a later cloud chat will be redacted.
The denial dialog says “Without it Sahu can't do that.”, repeats the reason, and offers Android application settings.

## Service declaration and acceptance tests still required

WakeService keeps one microphone stream for wake/ASR turns. Notification action Stop stops the service. Foreground startup errors are handled.
Android may show foreground-service/task-manager indicators when notification permission is denied. Follow-up listening is separately configurable.
Model downloads use WorkManager with unmetered networking by default, progress and cancellation. Long-running foreground work must be tested
against current platform quotas and restrictions once hosting is configured.

Play foreground-service declarations need a real-device demonstration/video for microphone and any enabled data-sync use.
Test notification denial, permanent microphone denial, leaving/re-entering onboarding, background restrictions, OEM battery guidance and service Stop.

## Exact merged release permission inventory

- `ai.sahu.heysahu.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`
- `android.permission.ACCESS_NETWORK_STATE`
- `android.permission.FOREGROUND_SERVICE`
- `android.permission.FOREGROUND_SERVICE_DATA_SYNC`
- `android.permission.FOREGROUND_SERVICE_MICROPHONE`
- `android.permission.INTERNET`
- `android.permission.POST_NOTIFICATIONS`
- `android.permission.READ_CALENDAR`
- `android.permission.READ_CONTACTS`
- `android.permission.RECEIVE_BOOT_COMPLETED`
- `android.permission.RECORD_AUDIO`
- `android.permission.VIBRATE`
- `android.permission.WAKE_LOCK`
- `com.android.alarm.permission.SET_ALARM`

AndroidX adds WAKE_LOCK and RECEIVE_BOOT_COMPLETED for WorkManager and the app-scoped signature permission
DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION for protected dynamic receiver registration. These do not add runtime
prompts and do not authorize boot-time microphone startup.
