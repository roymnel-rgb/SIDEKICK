# Sidekick

A daily sidekick for a forgetful memory: say a reminder to your watch the second you think of it, and
it nags every device until you mark it done. No server, no subscription, no accounts.

```
 Wear OS watch  <--Bluetooth (free)-->  Android phone  <--Syncthing folder (free)-->  Linux laptop
   speak it, alarms                      hub, alarms                                    CLI + daemon
```

Every device keeps a full copy and fires its own alarms, so a dead phone, no signal or a switched-off
laptop never causes a missed reminder; devices simply catch up when they next meet.

## What is verified, and what is not

| Part | Status |
|---|---|
| `core/` shared brain (phrase parser, recurrence, merge/sync, nagging) | Built and tested: 94 checks pass |
| `desktop/` Linux command-line app and daemon | Built and smoke-tested |
| `android-common/`, `phone/`, `wear/` | Written, **never compiled or run** (no Android toolchain was available) |

Expect a few compile errors and some tuning when you first open the Android parts in Android Studio.

## Build and try the Linux side (needs only a JDK 17+)

```
./build.sh
java -jar build/dist/sidekick.jar add "remind me to take my pills after dinner"
java -jar build/dist/sidekick.jar list
java -jar build/dist/sidekick.jar daemon      # alerts and nags until you run: done N
```

Optional: `notify-send` (desktop pop-ups) and `spd-say` (speaks the reminder aloud).

## Syncing with no server

1. Install Syncthing on the laptop and the phone (Syncthing-Fork on Android).
2. Share one folder between them: `~/Sync/sidekick` on Linux, `Sync/sidekick` in the phone's storage.
3. Add `*.tmp` to the folder's ignore patterns.
4. In the phone app tap "Link Linux laptop" and allow All-files access.

Each device writes only its own `reminders-<device>.json`, so Syncthing can never create conflicting copies.

## Android / Wear OS

Open this folder in Android Studio. The phone and watch apps **must keep the same `applicationId`
(`app.sidekick`) and be signed with the same key**, or the watch and phone will not link.
Needs a Wear OS 3+ watch (Galaxy Watch 4 or newer, Pixel Watch).

On the watch, assign a hardware-button shortcut to the "Remember" app. Pressing it opens straight into
listening. Two quick buzzes = saved with a time; three = saved but it needs a time; one long = try again.

## How phrases are understood (offline, free)

"call the pharmacy at 4" -> next 4 o'clock still ahead. "after dinner" -> 7 PM. "every night at 9",
"every tuesday and friday at 7am", "every 2 hours", "in half an hour", "tomorrow morning at 8".
Anything with no time is kept in an inbox and the app nudges hourly until you give it one.
Vague times (dinner, morning, bedtime...) are defaults in `PhraseParser.java`; change them to suit you.

## Not built yet

Spoken answers ("what's next today?"), a watch tile/complication, a Linux GUI, and optional AI phrasing help.
