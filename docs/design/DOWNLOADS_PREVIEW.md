# Nagisumi Downloads preview

Install the standalone APK from the :apps:downloads module. It has no launcher, family app or
browser-engine dependency. Paste an HTTPS link or pick Nagisumi Downloads for an explicit
plain-text share, then tap Download; receiving an intent doesn't start a transfer.

Android's DownloadManager owns progress, waiting for connectivity, and persistent queue entries.
Files go to the user's public Downloads folder with a fresh name, no overwrite and no broad
storage permission. Open and Share hand out only a read-only content URI for the selected
completed file. Retry starts a fresh download with a fresh filename; the app never appends to a
file itself, and offers no manual Resume. The preview does not yet support picking a different
destination with SAF, browser pairing, authenticated requests, or multiple links at once.

HTTPS is enforced on initial input and the app opts out of cleartext for Android DownloadManager.
The app takes no cookies, request headers, browsing history or account state. Signed query strings
are allowed so a short-lived link can work: Android's download provider must retain the URL in
its app-scoped queue, but the app shows only the filename and never logs the URL. Future task 114
should share an explicitly selected ordinary HTTPS link only and keep an in-browser fallback when
this optional app is missing or authentication is required.

## Before enabling in the suite catalog

- Use an expendable HTTPS fixture: paste and share separately, verify share alone does not queue.
- Close/reopen the app during a transfer, check that progress resumes reporting and preserve the
  final file's bytes. Find it in Files and open/share it from the app.
- Test terminal server error, offline waiting, insufficient storage, same-name downloads,
  HTTPS-to-HTTPS redirect and HTTPS-to-HTTP rejection on the A54; verify Cancel deletes only the
  chosen transfer and Retry starts a new one. Don't use personal links or documents.
- No custom partial-file resume until the server's range and identity rules are tested.
  Do not mark tasks 113 or 114 completed based on the local preview alone.

References: [Android DownloadManager](https://developer.android.com/reference/android/app/DownloadManager)
and [Android DownloadManager request destinations](https://developer.android.com/reference/android/app/DownloadManager.Request).
