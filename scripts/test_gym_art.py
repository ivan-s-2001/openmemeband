"""Verify every bundled exercise artwork entry, license, association and frame."""
from pathlib import Path
import hashlib
import json
import re
import unittest
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/gym_art"
CODE = ROOT / "app/src/main/kotlin/club/touchtech/openmemeband/ui/workouts/GymExerciseArtwork.kt"
CATALOG = ROOT / "app/src/main/kotlin/club/touchtech/openmemeband/training/TrainingModel.kt"


class ExerciseArtworkTest(unittest.TestCase):
    def test_video_provenance(self):
        manifest = json.loads((ASSETS / "video-provenance.json").read_text())
        self.assertEqual("CC BY-SA 4.0", manifest["license"])
        self.assertEqual(43, len(manifest["entries"]))
        code = CODE.with_name("GymExerciseVideo.kt").read_text()
        ids = set()
        for v in manifest["entries"]:
            self.assertNotIn(v["exerciseId"], ids)
            ids.add(v["exerciseId"])
            self.assertEqual("CC BY-SA 4.0", v["license"])
            self.assertEqual("Goulart", v["author"])
            self.assertRegex(v["url"], r'^https://wger\.de/media/exercise-video/\d+/[a-f0-9-]+\.[mM][pP]4$')
            self.assertGreater(v["durationSeconds"], 0)
            filename = v["url"].rsplit("/", 1)[1]
            self.assertIn(f'"{v["exerciseId"]}" to GymTechniqueVideo({v["wgerId"]}, "{filename}"', code)

    def test_artwork_provenance(self):
        manifest = json.loads((ASSETS / "provenance.json").read_text())
        self.assertEqual("CC BY-SA 4.0", manifest["license"])
        self.assertEqual(40, len(manifest["commit"]))
        catalog_ids = set(re.findall(r'(?:load|cardio|GymExercise)\("([a-z_]+)"', CATALOG.read_text()))
        ids = set()
        expected = {}
        for exercise in manifest["entries"]:
            identifier = exercise["exerciseId"]
            self.assertIn(identifier, catalog_ids)
            self.assertNotIn(identifier, ids)
            ids.add(identifier)
            pack = exercise["pack"]
            self.assertEqual([1, 2, 3], [f["index"] for f in exercise["frames"]])
            for frame in exercise["frames"]:
                self.assertEqual("CC BY-SA 4.0", frame["attribution"]["license"])
                self.assertIn("creator", frame["attribution"])
                self.assertEqual(f'{identifier}/{frame["index"]}.webp', frame["file"])
                with ZipFile(ASSETS / pack) as archive:
                    raw = archive.read(frame["file"])
                    self.assertEqual(frame["sha256"], hashlib.sha256(raw).hexdigest())
                    self.assertEqual(b"RIFF", raw[:4])
                    self.assertEqual(b"WEBP", raw[8:12])
                expected.setdefault(pack, set()).add(frame["file"])
        self.assertEqual(76, len(ids))
        self.assertEqual(set(expected), {p.name for p in ASSETS.glob("*.zip")})
        for name, filenames in expected.items():
            with ZipFile(ASSETS / name) as archive:
                self.assertEqual(filenames, set(archive.namelist()))
                self.assertEqual(len(filenames), len(archive.namelist()))

        index = {}
        for line in CODE.read_text().splitlines():
            match = re.fullmatch(r'\s*("[a-z_]+"(?:, "[a-z_]+")*) -> (\d+)', line)
            if match:
                for identifier in re.findall(r'"([a-z_]+)"', match.group(1)):
                    index[identifier] = f'pack-{int(match.group(2)):02}.zip'
        self.assertEqual({e["exerciseId"]: e["pack"] for e in manifest["entries"]}, index)


if __name__ == "__main__":
    unittest.main()
