# Shared weight and nutrition plan: references and storage

- [CDC adult BMI categories](https://www.cdc.gov/bmi/adult-calculator/bmi-categories.html):
  adult reference interval at age 20+ is BMI 18.5 to below 25, not an individual ideal weight.
- [CDC weight-loss guidance](https://www.cdc.gov/healthy-weight-growth/losing-weight/):
  typical gradual loss about 1–2 lb/week (~0.45–0.9 kg), and modest loss around 5% may be meaningful.
  The optional UI suggestion of 0.5 kg/week or less is a conservative app choice constrained by the
  remaining target distance and the existing EER calculation's limits. It is not a clinical guideline
  or a requirement. No preset gain rate. [Russian Ministry of Health obesity guideline 2024](https://cr.minzdrav.gov.ru/view-cr/28_3) discusses 5–10% over 3–6 months and 0.5–1 kg/week during deficit specifically in patients with diagnosed obesity; those clinical recommendations are not presented as a universal personal target in the app.
- [National Academies AMDR table](https://www.ncbi.nlm.nih.gov/books/NBK610333/):
  adults 10–35% energy protein, 20–35% fat, 45–65% carbohydrates. The app presets
  (P/F/C) 15/25/60, 25/25/50, and 20/20/60 are general preferences within these ranges,
  not individual nutrient recommendations. The same energy estimate is split by energy share,
  using 4/9/4 kcal/g; calculation uses unrounded values.
- [WHO healthy diet](https://www.who.int/news-room/fact-sheets/detail/healthy-diet) covers overall
  dietary quality and healthy sources; a macro split alone does not ensure a healthy diet.
- [ADA plate method](https://diabetes.org/food-nutrition/meal-planning) and
  [ADA Standards of Care 2026](https://diabetesjournals.org/care/article/49/Supplement_1/S89/163932/5-Facilitating-Positive-Health-Behaviors-and-Well):
  no universal protein/fat/carbohydrate split for diabetes; individualize nutrition therapy.
  [Russian Ministry of Health clinical recommendations](https://cr.minzdrav.gov.ru/view-cr/290_2)
  also provide clinical context. No automatic diabetic diet or numbered therapeutic table is set.
  Pregnancy, kidney disease, diabetes, other medical needs and recovery need individualized advice;
  the manual mode accepts the person's agreed targets.

Schema v10 adds only a strategy field to the existing nutrition_targets row. Older rows default to
BALANCED; manual preferences and previous-date numeric snapshots are unchanged. Untouched profiles
(with no saved row) calculate targets automatically once the shared data are sufficient. Existing
manual configurations stay manual. Invalid automatic estimates produce no calorie/macro target
rather than displaying an old manual target as calculated; previously entered manual values remain
available when the user explicitly selects manual mode.
