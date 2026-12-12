<!--
Thanks for helping. Before you send this:
- The base branch is main.
- Big changes start with an issue. CONTRIBUTING.md says which ones.
- Fill in every section. Write "None" where something doesn't apply.
-->

Closes #

## Summary

What changes for someone using unstrap, in a few lines. Name any screen, setting, permission or strap command it adds or changes.

## Evidence

Before and after screenshots for anything on screen. Say where you ran it: emulator or phone, and the Android version.

If it talks to the strap: the strap's firmware, what was sent, and what came back. Code you read in another app doesn't count as tested. If it hasn't been on a strap yet, open this PR as a draft.

## Checks

- [ ] `./gradlew :protocol:test :app:testDebugUnitTest`
- [ ] `./gradlew :app:testDebugUnitTest -PtestLocale=de-DE`
- [ ] `./gradlew :app:lintDebug :app:detektDebug :protocol:detektMain`
- [ ] `./gradlew :app:verifyRoborazziDebug` passes, or the PR includes new screenshots recorded with `recordRoborazziDebug` because the change is meant to look different
- [ ] New strings are in English, Spanish and Simplified Chinese
- [ ] Tests for the new behaviour, not only the happy path

**Not checked:** what you didn't try (a real phone, a strap, a language, a screen size).

## Merge danger

**Door:** two-way (a revert undoes it all) or one-way (a database version, a permission, records written to Health Connect or anything else outside the app stays after a revert).

**Blast radius:** one feature, the whole app, or the strap.
