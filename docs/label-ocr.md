# Local nutrition label OCR

The common ProductEditor opens a native CameraX preview in a sheet. On request,
one image is converted to a bitmap and recognized by Tesseract on a worker.
The bitmap is recycled and ImageProxy closed. No picture file, upload, catalogue
update, family message or network call is created. Dismissal discards OCR output
without changing the editor. Recognized values are only copied on "Apply values";
the regular product Save is still required.

- Tesseract4Android standard 4.9.0, Apache-2.0:
  https://github.com/adaptech-cz/Tesseract4Android/tree/4.9.0
  JitPack distribution POM/AAR verified (AAR SHA256
  bce5d6413a1a5ae3d7240033fbbc851ba3217d0a08d9769400e17a077f42cb2a).
- Tesseract fast LSTM models, pinned source:
  https://github.com/tesseract-ocr/tessdata_fast/tree/87416418657359cb625c412a48b6e1d6d41c29bd
  English and Russian are bundled *at build time*, each verified by SHA256;
  runtime extraction and verification are entirely local. The original model and
  native library licenses are included at assets/label_ocr/.
- Gradle JitPack access is restricted to the OCR group. A first clean build
  needs Internet access for the libraries/model inputs; an installed APK does not.
  Approximate universal APK increase: 13 MiB native AAR compression plus
  compressed 7.7 MiB uncompressed models. Extracted model weights need 7.7 MiB
  additional internal storage.

Review includes the source basis (per 100 g vs serving), editable serving mass,
optional partial kcal/protein/fat/carbs, per-100 g conversion and explicit apply.
Both-basis tables are deliberately left blank rather than picking a column.
Unknown values are never turned into 0; existing manual values are preserved
unless the user confirms a new value. The parser chooses explicit kcal over kJ,
converts kJ only when kcal is absent, doesn't guess unitless energy readings,
or infer a mass from volume. Saturated fat and threshold/subtype values are not
used as total fats. Values with multiple candidates remain ambiguous.

Verification: unit tests cover Russian decimal commas, English serving labels
with daily-value percentages, kcal/kJ, unknown and conflicting values and mass
validation. Independently rendered raster labels were recognized with Tesseract
5.5 CLI using the same two verified model files and PSM_AUTO; feeding the actual
recognized text through the app parser yielded exact Russian 215 kcal/12.5/10.2/
18.9 per 100 g, English 125 kcal/10/5/10 per serving (OCR misread the serving
mass unit, correctly requiring explicit mass), and no guessed values on a dual
column label. These are controlled synthetic pixel fixtures, not a claim about
accuracy on arbitrary packaging. Android device camera permission/capture,
real-world curved or blurry label accuracy and full Android build still require
validation.
