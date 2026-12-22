# Privacy policy

Last updated: 22 December 2026

OpenMemeBand is an open-source Android app for the Xiaomi Smart Band 10. This policy covers the app. It is short because the app collects very little: no accounts, no ads, and no analytics or tracking today. Everything below can be checked in the source code in this repository.

## In short

- Your health data, notifications, contacts and settings stay on your phone and your band.
- Online features include weather from Open-Meteo, the update check on GitHub, and product lookup plus temporary generic food reference values when editing a recipe.
- A later version will be able to send anonymous crash reports, error logs and usage statistics to help fix bugs. It will ask you first, and nothing is sent unless you say yes.
- We don't sell or share data, and we don't show ads.

## What stays on your phone

The app keeps these in its private storage on your phone. They aren't uploaded anywhere.

- **Band and health data**: activity, heart rate, blood oxygen, stress, sleep, workouts and their GPS routes, and the readiness and training figures the app works out from them. The fork also keeps your unified profile, food diary, confirmed food products (including brand, barcode and internal catalogue provenance), recipe templates, prepared-food batches and household stock adjustments, manual training records, body measurements and blood pressure locally.
- **Your band's auth key**, sealed by the phone's Keystore. It is never logged, backed up or shared.
- **Settings and lists**: alarms, tasks, world clocks, QR codes, cycle tracking, alert rules, watch faces and their previews, and the Bluetooth address of the scale you explicitly select (only in private device settings, not a health record).
- **The app's log**: what the app did and any crash, kept so you can share it when reporting a problem. It never contains message contents, your auth key or your location.

Android's own cloud backup is turned off for the app. The app's backup feature writes one file to a place you choose, and it never includes the auth key or the log.

## What the app uses, and why

- **Notifications, calls and messages**: forwarded to your band, and to nothing else.
- **Contacts**: only the contacts you star as favourites are sent to the band. Call history stays on the phone.
- **Calendar**: upcoming events are shown on the band.
- **Location**: for weather (see below), and for GPS routes during a workout you start from the band. Location is never logged.
- **Camera and photo picker**: only when you choose to read a product barcode, the app decodes the captured or selected image locally. A temporary camera file is removed after decoding or cancellation; only the recognized barcode may be sent to a product catalog when searching. The image is never sent.
- **Bluetooth and nearby devices**: to talk to the band, and to read a deliberately selected compatible household scale. No measurements are associated with a person without their confirmation.
- **Health Connect**, only if you turn it on: the app writes your band's data there, so other apps you choose can read it. It never reads other apps' health data.
- **Mi Fitness import**, only if you use it: the export and its password are read on the phone and used for that import only.

## What goes online

- **Weather**, from [Open-Meteo](https://open-meteo.com/en/terms#privacy): the app sends the coordinates of your weather place, rounded to about 1 km, and the text you type when searching for a city. Air quality comes from the same service.
- **Update check**, from GitHub: when you open or return to the stable app, at most once per 15 minutes automatically, it reads the latest release manifest from this fork and downloads the verified APK only when you choose to install it. GitHub sees your IP address, as with any download ([GitHub's privacy statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement)). You can turn the check off in Settings → Updates.
- **Optional food lookup**: [Open Food Facts](https://world.openfoodfacts.org/privacy) receives the barcode or product-search text you submit, display language, and app-version User-Agent. For generic ingredients, including automatic approximate estimates while editing a recipe, [stebi.me](https://stebi.me) provides a language-specific public nutrition reference; ingredient and search terms are matched locally and are not sent there. Both services see your IP address as with any web request. The reference cache is temporary and in memory; only products you explicitly confirm are stored in the local library. Your measurements, diary, weight goals, profile and device identifiers are never sent. You can use manual entry and the local library instead.
- **Links you open**: the app opens links in your browser or in other apps, and those services' own policies apply.

## Diagnostics (planned)

A future version will offer to send diagnostics, so we can find crashes and bugs we can't reproduce.

- **Off until you agree.** The app will ask you once. If you don't answer yes, nothing is sent. You can change your answer at any time in Settings.
- **What it would send**: crash reports (where in the app's code it failed), error logs, and counts of which features are used. With these, it would send the app version, Android version, phone model, and band model and firmware. A random ID would group reports from one install; it isn't linked to you, your phone or your band, and turning diagnostics off deletes it.
- **What it would never send**: health data, message or notification contents, contacts, calendar events, location, names, your band's auth key or its MAC address.
- **Where it goes and for how long**: not decided yet. This policy will be updated to name the service, where it stores the data and how long it keeps it, before the version that adds diagnostics is released.

## Your choices

- Every online feature above can be turned off or left unused, and the app still works with your band.
- To delete everything the app holds, clear its data in Android's settings or uninstall it. Nothing about you is kept anywhere else.

## Changes

Changes to this policy are made in this file, so its history shows every change. When a new version of the app sends something it didn't before, the app will say so, and ask first where this policy says it will.

## Contact

Questions or concerns: open an issue at [github.com/ivan-s-2001/openmemeband](https://github.com/ivan-s-2001/openmemeband/issues). For anything private, use the repository's [private security report](https://github.com/ivan-s-2001/openmemeband/security/advisories/new).
