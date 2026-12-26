# EXPERIMENTAL REVIEW BRANCH — not release-ready

This branch preserves the Google AI Studio export from
`PouryaFA81/Nagisumi-Download-Manager` commit
`b447daf70b0276e9b364679b9a178e052e6c005b` for code review only. The production
DownloadManager-based app remains on main. Do not install this branch over the
production application, deploy its preview web server, publish or merge as-is.
The added Haze dependency repairs the missing native compilation classpath;
the preview binds localhost and ignores local environment/build files. These
changes are not an engine safety certification.

## Release blockers and required tests

- No migration of existing Android DownloadManager queues/history. Existing
  downloads must keep completing and remain openable/shareable after upgrade.
- Segment transfers currently accept HTTP 206 without matching Content-Range
  and actual received byte counts; truncated ranges may publish preallocated
  zero-filled bytes. Require exact range and validators, check all completed
  segments and integrity before publishing; expected checksum mismatch must
  not expose a file as successfully completed.
- Pause/cancel/resume can race an old coroutine which still writes the same
  staging file; wait for cancellation and isolate transfer generations. Check
  process death, lost connectivity, full storage, restart, cancellation at
  publication, collision-resistant filenames and persisted state consistency.
- Scheduler only ticks while process lives; dataSync FGS startup and Android
  timeouts must be handled. Test real Android background restrictions and
  scheduled starts; do not promise reliable background execution until tested.
- Network guard does DNS resolution before a second connection lookup (TOCTOU);
  threat-model local/private targets and redirects, ensure actual connected
  IPs are guarded, avoid credential or signed query logging and cookies.
- Web preview is unauthenticated, accepts URL download requests and exposes
  downloaded files and queue operations; localhost only, no homelab/public
  deployment. Require authentication, ownership isolation, bounded storage,
  safe request validation and no DNS rebinding before network use.
- No native upgrade, actual transfer, signed release or runtime test was done.

The compatible batch/search/category/sort/checksum subset belongs on main
without replacing the Android framework queue, introducing new service
permissions, or running the web server.

---

# Nagisumi Downloads

A standalone Android download manager from the Nagisumi family. Paste or share one HTTPS link
and confirm before anything starts. Android keeps the queue after the app closes and saves files
to the system **Downloads** folder. You can view progress, cancel, retry a failed transfer as a new
file, and open or share completed files.

This is a **standalone source preview**. It does not depend on the Nagisumi launcher or browser.
It does not import browser cookies or account credentials. Custom save locations, authenticated
downloads, manual resume, and browser integration are not included. See the
[device checklist](docs/design/DOWNLOADS_PREVIEW.md) for the remaining transfer tests.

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
