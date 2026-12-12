# Releasing unstrap

`main` is the only long-lived branch. A release is a `vX.Y.Z` tag: pushing one makes CI ([android.yml](../.github/workflows/android.yml)) run the checks, build the signed APK and publish the GitHub release, and the app's update check then offers it. Nothing is ever merged back.

## Versions

- A patch (3.1.3) for fixes and small features with no database change.
- A minor (3.2.0) for bigger features or a database change.
- The version only has to go up. Phone test builds use a number below the coming release, so the release replaces them.

## A release

1. Cut `release/X.Y.Z` from `main`. Feature PRs keep going into `main` meanwhile.
2. On the release branch:
   - Write `docs/releases/vX.Y.Z.md`. CI uses it as the release text, so the name must match the tag.
   - Run the checks, plus a minified release build (`./gradlew :app:assembleRelease -PappVersion=X.Y.Z`).
   - Try it on a phone with `-PphoneApp`, after a backup.
   - Fix what the checks find on this branch.
3. Tag the release branch's last commit and push the tag:

   ```bash
   git tag vX.Y.Z release/X.Y.Z && git push origin vX.Y.Z
   ```

4. Check the GitHub release has the APK, `SHA256SUMS.txt` and the notes. If a job failed on a download, re-run the failed jobs.
5. Open a PR from `release/X.Y.Z` into `main` and merge it with a merge commit, so the tag stays on `main`'s history. Delete the branch.

A small release with nothing to fix can skip the branch: commit the notes to `main` through a PR and tag `main`.

## A hotfix

Branch `release/X.Y.Z` from the last release's tag, not from `main`, so unreleased work stays out. Then follow steps 2 to 5.
