# Nagisumi Downloads

A standalone Android download manager from the Nagisumi family. Paste HTTPS links or share a single HTTPS link and confirm before anything starts. Batch input accepts up to 25
links, one per line; duplicate links in the batch are queued only once. Android keeps the queue after the app closes and saves files
to the system **Downloads** folder. You can view progress, cancel, retry a failed transfer as a new
file, and open or share completed files. Filter by filename, status, or file category, sort by
newest, name, or size, and calculate a completed file’s SHA-256 locally for optional comparison.

This is a **standalone source preview**. It does not depend on the Nagisumi launcher or browser.
It does not import browser cookies or account credentials. Custom save locations, authenticated
downloads, manual resume, and browser integration are not included. See the
[device checklist](docs/design/DOWNLOADS_PREVIEW.md) for the remaining transfer tests.

## AI Studio integration

The reviewed batch input, category and status filtering, sorting, and local checksum features
were adapted from the Google AI Studio export (source commit `b447daf`). The experimental
custom Android engine and web proof of concept are retained on `review/ai-studio-engine`
for further testing, not merged into this app. This branch retains Android DownloadManager
so existing framework queue/history remains available; custom scheduling, manual pause/resume,
segmented transfers, and speed limiting are still not shipped.

## Build

Install JDK 21, Android SDK command-line tools and Android SDK platform **37.2**. Point
`ANDROID_HOME` to your SDK or create a private `local.properties` with `sdk.dir`.
The wrapper uses Gradle 9.9.1, and the first build needs Google Maven and Maven Central access.
No Android NDK, Rust toolchain, signing key or Nagisumi checkout is required for the debug APK.

```sh
./gradlew :apps:downloads:assembleDebug :apps:downloads:testDebugUnitTest \
  :apps:downloads:lintDebug :core:design:testDebugUnitTest
```

The debug APK is `apps/downloads/build/outputs/apk/debug/downloads-debug.apk`, package
`app.nagisumi.downloads.debug`. The production ID stays `app.nagisumi.downloads`.
A release build from this repository is unsigned; an official update must use the same owner
signing certificate and increase its version code. Do not put release keys in Git.

## Source and shared design

[upstream.lock](upstream.lock) records the exact Nagisumi commit and the immutable tree for the
copied `core/design` module. The original Downloads source and approved Ink artwork were
extracted from that same commit, without importing the rest of the original Git history.
The standalone additions are its build setup, About credit and bundled notices.

To sync shared design, first check that the standalone checkout is clean. In a separate local
Nagisumi checkout, select a reviewed commit. Export that commit's `core/design/` into a temporary
staging directory with `git archive <commit> core/design`. Compare it against this repo and
replace only the `core/design/` snapshot, removing files retired upstream. Update the commit
and the output of `git rev-parse <commit>:core/design` in `upstream.lock` together. Review any
dependency-alias or version changes, then run the build/check command above. Apply app changes
as reviewed patches rather than replacing the Downloads directory wholesale.

Based on Nagisumi by Pourya FA. Code is GPL-3.0-or-later: see [LICENSE](LICENSE),
[NOTICE](NOTICE) and [third-party notices](THIRD_PARTY_NOTICES.md). Branding and package-name
permissions are separate from the code license.
