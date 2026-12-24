# Household measurements: supported packet formats, not guaranteed model compatibility

The Xiaomi legacy BLE frames below carry weight and, on body composition
scale 2, measured electrical impedance. They do not carry body-fat percentage.
A separate optional estimate uses the profile and a documented community
formula with explicit provenance (see below).

## Verified formats

- Legacy Mi Scale v1, **10-byte** BLE service data UUID `181D`. The app accepts
  recognized non-step-off unit frames; confirm the value after the scale settles.
- Mi Body Composition Scale 2 / XMTZC05HM, **13-byte** service data UUID `181B`.
  Requires stabilized weight and not load removed. Impedance is optional, not
  a fat percentage. A different scale with these same UUIDs is not assumed to
  be compatible. Source: [ESPHome parser and documentation](https://esphome.io/components/sensor/xiaomi_miscale/)
  and [implementation](https://github.com/esphome/esphome/blob/dev/esphome/components/xiaomi_miscale/xiaomi_miscale.cpp).
- Generic Bluetooth SIG Blood Pressure Service `1810`, final measurement indication
  `2A35`. The optional transmitted User ID is opaque (including the possibility
  of arbitrary IDs and unknown `FF`). Source: [Blood Pressure Service v1.1.1](https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/BLS_v1.1.1/out/en/index-en.html).

## Not verified

- Xiaomi S400 / MJTZC01YM requires a different authenticated/encrypted protocol
  and a device-specific binding key; the legacy parser must not be used. See
  [openScale supported models](https://github.com/oliexdev/openScale/wiki/Supported-scales-in-openScale).
- PICOOC PA-54 / X1 Pro documentation describes network/Wi-Fi onboarding,
  not a confirmed standard BLE Blood Pressure Service. PICOOC models vary.
  [PA-54 manual/FCC filing](https://fccid.io/2ALE7-PA-54).
  No private API, reverse-engineered cloud credentials or fabricated adapter.
- To verify: exact model number on the labels, BLE advertised name/UUIDs if
  supported, a sample from each physical user button; confirm measured data
  from each against its display. Map transmitted IDs only after that comparison.
  Never infer family-member identity from the button position, raw user ID,
  weight, or previous measurement.

All protocol tests exercise constructed frames derived from documented fields;
they do not establish physical-device compatibility.

## Optional body-fat estimate for legacy Scale 2

The raw packet contains electrical impedance; it does not contain fat mass.
The optional local estimate uses the adult user's existing single profile
(age at the observation, height, sex), together with this measurement's weight
and impedance. It uses the community numerical equations in
[MiScaleBodyComposition / MiScale.cs](https://github.com/lswiderski/MiScaleBodyComposition/blob/b1b78c48577f5b3773db980bffa0d780f5407889/src/MiScale.cs#L418-L466)
(`GetLbmCoefficient` and `GetFatPercentage`), independent Kotlin implementation;
[Apache-2.0 attribution/license](../licenses/miscale-body-composition-Apache-2.0.txt).
No GPL openScale source is imported. The open implementation describes inspiration
from other projects and reverse-engineered legacy behavior, not an official or
clinically validated Xiaomi equation.

We use lower/upper engineering input guards and return no estimate rather than
clamp a questionable result to 5% or 75%. This avoids fabricated boundary
values. Only adults, recognized profile sex, actual measured weight/impedance,
and reasonable height/measurement values are accepted. The
[manufacturer's specifications](https://www.mi.com/uk/product/mi-body-composition-scale-2/specs/)
give the upper weight capacity of 150kg; [manufacturer FAQ](https://www.mi.com/my/support/faq/details/KA-07495/)
describes profile and measurement requirements. Hydration and other factors
influence consumer BIA; it is not medical measurement accuracy
([observational study](https://pubmed.ncbi.nlm.nih.gov/33929337/)).
The app records the algorithm version and input snapshot with each estimate,
and lets the user keep just weight and impedance instead. Never use an
impedance mode when the device's instructions contraindicate it.

The body analysis screen and optional trend selector show weight first, fat share
(percent), fat mass and fat-free mass. Three additional model-based quantities are
available only from the same **accepted** legacy community estimate and its saved
profile snapshot and impedance: water fraction, estimated bone mass, and soft
fat-free mass. Corresponding formulas are GetWaterPercentage, GetBoneMass and the
residual in GetMuscleMass in the same pinned Apache-2.0 source. The stored fat
percentage must agree with the original algorithm and inputs. Unknown algorithm,
missing inputs, weight-only readings, and mismatches produce no extra estimates.
There is no database migration or backfill; these read-time calculations don't
change any measurement or silently substitute the current profile.

These are not independent device measurements. Water is derived from fat share,
not a hydration measurement. Bone mass is a community regression estimate, not
principled bone mineral density; never infer bone health from it. The source
calls its fat-free-minus-bone residual muscle mass; we use the more accurate
label soft fat-free mass because it includes water and organs as well as muscle.
We omit outliers at artificial clamps/jump thresholds and reject inconsistent
mass sums. Internal discontinuities also exist: the water correction changes
at 50% and the bone correction at 2.2 kg. The numerical source formula is
preserved, but the three extra derived metrics use individual estimate points
only, without connecting lines or computed trend change. We do not present invented visceral fat, protein or metabolic age
scores: their consumer heuristic has no independently supported reference scale.

The distinction matters: [manufacturer FAQ](https://www.mi.com/uk/support/faq/details/KA-07496/)
describes impedance combined with profile inputs to calculate additional outputs;
[comparison of 15 consumer BIA devices](https://pmc.ncbi.nlm.nih.gov/articles/PMC10404482/)
found varying longitudinal and cross-sectional validity. Use estimates as
non-medical observations under consistent weighing conditions, not diagnoses.

A separate current-profile resting-energy display uses the adult
[Mifflin–St Jeor prediction equation](https://pubmed.ncbi.nlm.nih.gov/2305711/).
It is not a Xiaomi reading, nutrition target, or medical recommendation;
it is limited to the study age range and does not change dietary targets.
