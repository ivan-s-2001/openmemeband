# Devices and health information architecture

- The Devices root replaces Band, with saved devices first and add-device choices second.
- Band connection, alerts, watch faces, clocks, alarms, display and health tracking settings stay in the original reusable band screen. Cycle diary is health information and is entered from Today.
- Scale 2 is a saved local BLE advertisement association, not a continuously connected GATT device. Discovery and reading are separate; switching or removing the selected scale never deletes measurements. Every reading still requires confirmation. PICOOC remains model-dependent and is not shown as connected.
- Today pages contain the existing health metric tiles plus weight and pressure using the original mirrored card primitive, large figures, shared sparkline and native footer. A full-width nutrition/activity overview has separate food and active calorie figures; a dedicated fifth Nutrition tab contains the diary, water, products and recipes. A historical page shows only readings before the end of that day and labels their actual dates; the overview opens the Nutrition tab at the matching date. The device operation is no longer embedded in measurement history.
- The app can open Today without a band. Shared profile, backup, theme and app update settings are accessible independently through the global settings button.
- Hardware connection and layout need a real Android device test; CI checks compile, unit tests and lint.
