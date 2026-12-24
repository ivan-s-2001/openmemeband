# Meal photo

One optional photo is attached to the local diary date and stable meal slot (breakfast, lunch, etc.). A replacement is committed atomically only after image decoding and JPEG re-encoding succeeds; the maximum long side is 1600 px, and the original metadata is not copied. The user's gallery original is never removed or changed.

The image remains in private no-backup storage, is not transferred by sharing/copying a meal or family synchronization, and is not included in the app's backup ZIP. Restoring a database on the same device does not remove local images; they remain associated with their original date and slot. Uninstalling or clearing app storage removes them. If a replacement cannot be decoded, the original saved image remains. The camera's temporary scoped FileProvider cache is deleted after success or cancellation; abandoned captures are removed on the next meal photo screen. Camera permission is requested only when taking a photo, and the system gallery picker grants just the chosen image.

Verification checklist (disposable app/emulator):
1. Open a dated diary meal, choose Add photo, verify the privacy note and gallery/camera actions.
2. Seed a synthetic JPEG on the emulator via MediaStore/media scanner, choose it with the Android photo picker, and confirm the preview. Verify only the app-private dated JPEG is stored and has no EXIF metadata.
3. Restart app, reopen the same meal, verify preview; open another meal/date, verify absence.
4. Cancel a replacement and verify original is retained; choose a different photo and verify replacement persists.
5. Delete, confirm, restart and verify the photo is gone. Cancel delete confirmation and verify no loss.
6. Confirm camera cancellation cleans temporary file and gallery can still be used if camera permission is denied. Actual camera hardware and Android photo-picker providers require device testing.
7. Save a backup and inspect entries to ensure it does not include photos. On the same device restore the diary and reopen the same date/meal; existing photos should remain.
