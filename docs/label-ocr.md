# Local nutrition label OCR

The common ProductEditor opens a native CameraX preview in a sheet. No photos,
transcripts, or corrections are uploaded or retained by the app. A capture is
processed on a worker; bitmaps and ImageProxy are released. Apply remains
explicit, then the ordinary editor Save is required.

## Recognition

- Tesseract4Android standard 4.9.0, Apache-2.0:
  https://github.com/adaptech-cz/Tesseract4Android/tree/4.9.0
- English remains the verified tessdata_fast model revision
  87416418657359cb625c412a48b6e1d6d41c29bd.
- Russian uses the adapted integer model SHA256
  6fd09dd8edcdd94b93fe103874d6d6f82fcf41c9556d4206faeac2f428b3a236.
  Base: tessdata_best revision e12c65a915945e4c28e237a9b52bc4a8f39a0cec
  (Apache-2.0); float-model SHA256
  b617eb6830ffabaaa795dd87ea7fd251adfe9cf0efe05eb9a2e8128b7728d6b6.
- The adapted Russian model is 5,053,706 bytes and packed into six gzip
  fragments at source. Build reconstructs and checks the raw digest; the
  English model is downloaded and checked at build time. Runtime is fully local.
- Camera capture prioritizes quality, with optional torch and tap-to-focus.
  Original image and a bounded contrast/scale/sharpen pass use different
  segmentation modes. A third adaptive-contrast/sparse-text pass runs only
  if needed and accepts new text lines only when every word has confidence
  >=85. Input is capped at 1800 pixels on the longest side; OCR has a
  cooperative 10-second budget and checks cancellation in Tesseract's HOCR
  callback. This is not a guaranteed wall-clock deadline on arbitrary hardware.
- Conflicting numeric values and incompatible label bases are left blank.
  Optional quantities contributed only by preprocessing need corroboration
  because small decimals are especially prone to OCR errors. Values on
  100 ml are not automatically treated as 100 g; no density is guessed.
  The user sees the source text and editable review before saving.

## Reproducing model training and evaluation

The scripts in scripts/label_ocr document the exact synthetic generator and
training command; run train.sh in a throwaway working directory with
generate.py, Tesseract 5.5.0, Pillow, numpy, and its listed fonts. We used 640
generated training lines, 100 held-out-font validation lines, and 150
held-out-font line test images. Some line-to-LSTMF conversions or character
encodings (Latin g in the Russian-only model) were skipped; 588 training and
89 validation LSTMF files were produced. 1,200 iterations from the float base,
learning rate 0.0002. Checkpoint selection used validation CER, not train CER:
checkpoint 1100 had 6.517% validation BCER. Exported using
lstmtraining --stop_training --convert_to_int. Model file is pinned deliberately
rather than regenerated automatically in Android CI.

Training is synthetic; public real-label images were used for evaluation
only. Attribution and source URLs are in scripts/label_ocr/real-manifest.json;
manual, visually read annotations in real-groundtruth.json. Product images
are CC BY-SA at Open Food Facts
(https://openfoodfacts.github.io/openfoodfacts-server/api/). Images are not
included in the APK or in the source tree. We did not use database nutrient
values as image ground truth. One extremely blurry ketchup image is
unreadable; a liquid label on 100 ml is tested for abstention, not grams.

Benchmarks: Tesseract 5.5 CLI with actual APK base weights or adapted weights;
the original and new production Kotlin parser were compiled and run on
engine output. The bounded Kotlin raster processor was used directly in
the final table-image benchmark. Generated images are independent of train
fonts and seeds. They simulate text blur, noise, low contrast, skew,
uneven lighting, low resolution, and glare, not all physical camera effects.
See the recorded benchmark results in scripts/label_ocr/metrics.json.
This limited test cannot establish accuracy across all packaging.
