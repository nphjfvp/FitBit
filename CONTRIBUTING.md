# Contributing to unstrap

Thanks for helping. This page says what a pull request needs to be merged. Most of it is there to protect people's health data, their strap and their battery.

## Start with an issue for big changes

Open an issue and wait for a reply before you write code for any of these:

- Anything that opens a network connection or listens for one
- A new Android permission
- A database version change
- A new command sent to the strap, or a change to an existing one
- A new screen, a new card on Today, or a change to how an existing screen looks
- Removing or renaming something people already use

Bug fixes, small text fixes and tests can go straight to a pull request.

## Branches

- Pull requests go into `main`. It is the only long-lived branch, and releases are tags on it ([releasing.md](docs/releasing.md)).
- One feature or fix per pull request. Two features in one PR get sent back.
- Keep your branch up to date by merging `main` into it.
- Fill in the pull request template. A PR without evidence isn't reviewed.

## Privacy

unstrap has no cloud, no analytics and no trackers, and it only goes online when the user asks. [privacy.md](docs/privacy.md) lists every request and every permission, and why. A pull request must keep that page true:

- No analytics, crash reporting services, ads or trackers.
- No new network request, server or listener without an issue agreed first.
- If a change alters what the app sends, where, or which permissions it needs, update [privacy.md](docs/privacy.md) and the Privacy section of the [README](README.md) in the same PR.
- Tokens, keys and health data never go into logs.

## The strap

The strap's protocol was worked out by static analysis and checked on a real strap. The code is clean-room.

- Don't copy code from Gadgetbridge or any other AGPL or GPL project. Reading another project's notes is fine, copying its code isn't.
- A new strap command needs evidence from a real Helio Strap: the firmware version, the bytes sent and the reply. If you only read it in code, say so and open the PR as a draft.
- A setting or record the strap might not have must not break the rest. An unknown key or group is skipped, not fatal.
- Don't add commands to every connect or every refresh without a reason. Each one costs the strap battery.

## Data

- A database version change needs a migration, the exported schema in `app/schemas/`, and a migration test.
- Backups made by older versions must still restore.
- Anything written to Health Connect needs a stable client record ID, so copying twice doesn't duplicate it and edits and deletes follow.
- Values that feed the scores (weight, height, age, max heart rate) only change when the user means to change them.

## Design

unstrap follows the Halo design. Read the rules for the part you change:

- [workout-rules.md](docs/design/halo/workout-rules.md) for workout screens
- [detail-rules.md](docs/design/halo/detail-rules.md) for tabs and detail pages
- [rewards-settings-rules.md](docs/design/halo/rewards-settings-rules.md) for rewards and settings
- [text-rules.md](docs/design/halo/text-rules.md) and [type.md](docs/design/halo/type.md) for words and type

New features start off, or hidden, unless the issue agreed otherwise. Something that costs battery or adds a card to Today never starts on by itself.

## Words

- Follow [text-rules.md](docs/design/halo/text-rules.md).
- Every new string goes in `values`, `values-es` and `values-zh-rCN`. Say in the PR that the Spanish and Chinese need a native check.
- No English hardcoded in Kotlin. The tests catch most of it.

## Checks

CI runs these on every pull request. Run them before you push:

```bash
./gradlew :protocol:test :app:testDebugUnitTest
```

```bash
./gradlew :app:testDebugUnitTest -PtestLocale=de-DE
```

```bash
./gradlew :app:lintDebug :app:detektDebug :protocol:detektMain
```

```bash
./gradlew :app:verifyRoborazziDebug
```

On a first pull request, CI waits until a maintainer approves it to run.

## Trying it

You need JDK 21 and the Android SDK. Build a demo copy that installs beside the real app and fill it with three weeks of sample data:

```bash
./gradlew :app:installDebug -PdemoApp
```

```bash
adb shell am start -n org.openstrap.app.demo/org.openstrap.app.MainActivity --ez demo_data true
```

## AI tools

Code written with AI tools is welcome. You're answerable for it the same as for code you typed: you have read every line, you ran it, and the evidence in the PR is from a real run.

## License

By contributing you agree your work is released under [MIT](LICENSE-MIT) or [Apache-2.0](LICENSE-APACHE), the same as the rest of unstrap.
