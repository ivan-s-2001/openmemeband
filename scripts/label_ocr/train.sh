#!/usr/bin/env bash
# Run in a throwaway working directory, with generate.py copied here; requires
# Tesseract 5.5, Python Pillow/numpy, and the fonts listed in generate.py.
set -euo pipefail
export OMP_THREAD_LIMIT=1
mkdir -p best checkpoints
curl -fsSL --retry 2 -o best/rus.traineddata https://raw.githubusercontent.com/tesseract-ocr/tessdata_best/e12c65a915945e4c28e237a9b52bc4a8f39a0cec/rus.traineddata
echo 'b617eb6830ffabaaa795dd87ea7fd251adfe9cf0efe05eb9a2e8128b7728d6b6  best/rus.traineddata' | sha256sum -c
python3 generate.py
combine_tessdata -e best/rus.traineddata best/rus.lstm
find train val -name '*.png' -print0 | xargs -0 -P 4 -I {} sh -c 'tesseract "$1" "${1%.png}" --psm 7 lstm.train >/dev/null 2>&1' _ {}
find "$PWD/train" -name '*.lstmf' | sort > train.txt
find "$PWD/val" -name '*.lstmf' | sort > val.txt
lstmtraining --continue_from best/rus.lstm --traineddata best/rus.traineddata --model_output checkpoints/rus_label --train_listfile train.txt --eval_listfile val.txt --learning_rate 0.0002 --max_iterations 1200 --target_error_rate 0.1 2>&1 | tee training.log
for f in checkpoints/*.*.checkpoint; do
  printf '%s\t' "$f"
  lstmeval --model "$f" --traineddata best/rus.traineddata --eval_listfile val.txt 2>&1 | grep 'BCER eval' | tail -1
done | tee validation.log
# Select the best validation CER checkpoint, not the lowest training error.
best=$(awk -F '\t' '{x=$2;sub(/^BCER eval=/,"",x);sub(/,.*/,"",x);print x "\t" $1}' validation.log | sort -n | head -1 | cut -f2)
mkdir -p tuned
lstmtraining --stop_training --convert_to_int --continue_from "$best" --traineddata best/rus.traineddata --model_output tuned/rus.traineddata
sha256sum tuned/rus.traineddata
