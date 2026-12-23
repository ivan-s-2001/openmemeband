"""Verify every bundled exercise artwork entry, license, association and frame."""
from pathlib import Path
import hashlib
import json
import re
import unittest
from xml.etree import ElementTree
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

    def test_expanded_catalogue_labels(self):
        names = CODE.with_name("GymExpansionNames.kt").read_text()
        expanded = CATALOG.with_name("GymCatalogExpansion.kt").read_text()
        ids = set(re.findall(r'GymExercise\("([a-z_]+)"', expanded))
        self.assertGreaterEqual(len(ids), 200)
        mapped = set(re.findall(r'"([a-z_]+)" to R.string.gym_exp_', names))
        self.assertEqual(ids, mapped)
        localized = {}
        for folder in ("values", "values-ru"):
            path = ROOT / "app/src/main/res" / folder / "strings_gym_expansion.xml"
            localized[folder] = {node.attrib["name"].removeprefix("gym_exp_"): node.text for node in ElementTree.parse(path).getroot()}
            self.assertEqual(ids, set(localized[folder]))
            self.assertEqual(len(ids), len(set(localized[folder].values())))
        self.assertTrue(all(re.search("[А-Яа-яЁё]", name) for name in localized["values-ru"].values()))

    def test_artwork_provenance(self):
        manifest = json.loads((ASSETS / "provenance.json").read_text())
        self.assertEqual("CC BY-SA 4.0", manifest["license"])
        self.assertEqual(40, len(manifest["commit"]))
        catalog_ids = set(re.findall(r'(?:load|cardio|GymExercise)\("([a-z_]+)"', CATALOG.read_text() + CATALOG.with_name("GymCatalogExpansion.kt").read_text()))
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
        self.assertGreaterEqual(len(ids), 200)
        self.assertEqual(len(ids), len({e["slug"] for e in manifest["entries"]}))
        self.assertEqual(set(expected), {p.name for p in ASSETS.glob("*.zip")})
        for name, filenames in expected.items():
            with ZipFile(ASSETS / name) as archive:
                self.assertEqual(filenames, set(archive.namelist()))
                self.assertEqual(len(filenames), len(archive.namelist()))

        index = {}
        for line in (CODE.read_text() + "\n" + CODE.with_name("GymExpansionNames.kt").read_text()).splitlines():
            match = re.fullmatch(r'\s*("[a-z_]+"(?:, "[a-z_]+")*) -> (\d+)', line)
            if match:
                for identifier in re.findall(r'"([a-z_]+)"', match.group(1)):
                    index[identifier] = f'pack-{int(match.group(2)):02}.zip'
        self.assertEqual({e["exerciseId"]: e["pack"] for e in manifest["entries"]}, index)


if __name__ == "__main__":
    unittest.main()
