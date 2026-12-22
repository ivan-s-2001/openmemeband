# Recipes and cooked portions

A recipe is a template of ingredient descriptions and planned gram quantities, not a packaged product and never a diary entry. Optional per-100-g estimates describe the abstract ingredient. The editor will offer an automatic value only for a unique exact generic reference (e.g. punctuation and percent spacing may vary, but not fat percentage or preparation). Otherwise the user may select a reference estimate or enter one manually. The recipe shows approximate total raw nutrients only if all ingredients have values, never zero-filled gaps.

When preparing a recipe, choose an actual saved product or search the unified catalogue for each ingredient (name, brand, barcode or a decoded barcode photo), adjust actual quantities, omit or add ingredients, then enter measured cooked mass. The batch takes a snapshot of those actual labels and facts, not the recipe estimates. Its per-100-g values are total actual nutrients divided by measured cooked mass; total nutrients are not rescaled when water changes the mass.

The active shelf is independent of the diary date. Each batch has initial and remaining mass. Logging a portion consumes stock and inserts an immutable diary snapshot transactionally; editing or removing that entry adjusts stock by the exact delta. Family use or waste subtracts only stock; "finished" consumes the remaining stock. On any failure, the entire operation rolls back; a portion cannot exceed the remaining weight. A restored diary entry can reopen a finished batch. Multiple preparations of the same recipe create independent batches.

Products, brands, barcodes, originally selected source IDs, recipes and batch snapshots remain on the device; no source name appears alongside an individual search result. Public catalogue credits are accessible from the app settings. The data migration preserves old products and diary entries and imports only old recipe templates (not fictional cooked stock). No actual source data is inferred from old names.

## Navigation

The Nutrition tab has three top-level sections: Diary, Recipes, and Prepared. The diary keeps the selected day; meal + opens one small native action chooser for name search, barcode capture/input, prepared food, manual food, or recently logged actual products. Detailed editing uses normal pushed screens, retaining the originating meal and returning to its search on Back. Complete catalogue selections go directly to portion confirmation (with optional edit); confirming them stores the product and diary entry in one transaction. Incomplete or volume-based facts must be corrected first, never guessed.

Recipe cards open a detail page (the plan, estimated values, Edit, Prepare). Cooking first resolves actual ingredients; a separate second step enters cooked yield and previews nutrient density. This avoids stacking popup dialogs or re-entering the recipe when selecting a product. Prepared batches have their own stock tiles and a detail page; the small family quantity and finish confirmation are contextual only. Finished batches disappear from the active shelf without deleting diary history.

The existing blue Today goal card combines separate energy rings for active calories and food intake; the numbers are not subtracted. Its food control opens the Nutrition tab on the same day. The old separate food/activity tile is gone.
