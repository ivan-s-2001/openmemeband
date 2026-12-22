# Stable fork releases and updates

This fork publishes a new stable APK for each verified new commit on **main**, without merging upstream releases or downloading an upstream APK. The regular CI debug artifact stays available independently.

## First-time setup (owner only)

1. In GitHub Settings → Secrets and variables → Actions, add a repository secret named `OMB_SIGNING_PASSWORD`. Use a unique random single-line value of at least 32 characters. Keep an offline copy in a password manager. It must not be the Plasma password.
2. Run **Stable APK release** from main once through Actions, or push a main commit.
3. CI creates the orphan branch `omb-signing` containing two encrypted backups and their public certificate digests. Preserve that branch and the password for the lifetime of the app. No APK or RPK plaintext private key is uploaded or committed. Their signing keys are independent of each other and of Plasma.
4. Following runs restore the exact keys. An existing damaged/missing vault, wrong password, or certificate/version mismatch fails publication instead of regenerating an identity. If the encrypted branch is gone after a release was created, it must be restored from backup; do not make a new signing key.

No other signing secrets or repository variables are required. The repository token only grants write to the source-free identity initialization and final publish jobs; the build job cannot write the repository and never receives the Android APK private key. The RPK compiler does require its separate private key to create stable band apps; it is restored only for trusted main builds and removed before the Android build. Do not grant untrusted collaborators write access to main or its workflows.

## Installing and updating

- Download **OpenMemeBand-`<version>`.apk** from the latest GitHub release. The stable Android package is `app.falseheat.openmemeband`, independent of the original project and of the debug package.
- If you already use `app.falseheat.openmemeband.debug`, export a backup in that app first, then restore it in the new stable app. Android cannot install the stable APK over a different package/signing certificate. In particular, do not delete the debug installation before verifying your backup and the new app. Disconnect the old companion app before connecting the same band to the new one. Previously installed developer-signed band apps may also require replacing, because RPK signing identity changed.
- The stable app checks the fork's latest release on opening/returning, throttled to one automatic check per 15 minutes; Settings → Updates also has a manual check and an automatic-check switch.
- Update download validates the exact fork asset, positive monotonic version, package ID, file size, SHA-256, and the same APK signing certificate as the installed app. Cached files are revalidated. Android still requires the user's confirmation to install.

## Build and publication

The release workflow allocates an Android `versionCode` greater than every published release and an automatically increasing stable semver tag. It compiles/tests/lints the source, signs the release variant in a separate job, verifies the package and version and the actual previous signed APK, uploads a draft, verifies GitHub's uploaded asset digests, and only then makes the complete release latest. The manifest `update.json` and `SHA256SUMS` accompany the APK and band apps. A stale build never supersedes a newer main commit.

The standalone **CI** and **Dev build** workflows intentionally publish debug artifacts only. Their APKs have the debug application ID and do not check for updates. No scheduled nightlies or signed builds from arbitrary branches are offered.
