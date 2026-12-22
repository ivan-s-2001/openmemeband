# Devices and health information architecture

- The Devices root replaces Band, with saved devices first and add-device choices second.
- Band connection, alerts, watch faces, clocks, alarms, display and health tracking settings stay in the original reusable band screen. Cycle diary is health information and is entered from Today.
- Scale 2 is a saved local BLE advertisement association, not a continuously connected GATT device. Discovery and reading are separate; switching or removing the selected scale never deletes measurements. Every reading still requires confirmation. PICOOC remains model-dependent and is not shown as connected.
- Today pages contain the existing health metric tiles plus weight/composition, blood pressure and the nutrition/water summary, all with the same Omb tile primitive. A historical page shows only readings before the end of that day and labels their actual dates; nutrition opens the matching date. The device operation is no longer embedded in measurement history.
- The app can open Today without a band. Shared profile, backup, theme and app update settings are accessible independently through the global settings button.
- Hardware connection and layout need a real Android device test; CI checks compile, unit tests and lint.
