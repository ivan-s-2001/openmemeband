"""Static regression: all localizable Android resources cover Russian and preserve formatting."""
import collections
import pathlib
import re
import unittest
import xml.etree.ElementTree as ET

RES = pathlib.Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "res"
TAGS = {"string", "plurals", "string-array"}
FORMAT = re.compile(r"%(?:\d+\$)?(?:0\d+)?(?:\.\d+)?[a-zA-Z%]")


def read(directory):
    resources = {}
    for file in sorted((RES / directory).glob("*.xml")):
        for element in ET.parse(file).getroot():
            if element.tag not in TAGS:
                continue
            key = element.attrib["name"]
            if key in resources:
                raise AssertionError(f"Duplicate {key} in {directory}")
            resources[key] = element
    return resources


def fields(element):
    return collections.Counter(FORMAT.findall("".join(element.itertext())))


class RussianResourceTest(unittest.TestCase):
    def test_coverage_and_format(self):
        default, russian = read("values"), read("values-ru")
        expected = {key for key, element in default.items() if element.get("translatable") != "false"}
        self.assertEqual(expected, set(russian))
        for key in sorted(expected):
            with self.subTest(key=key):
                source, translated = default[key], russian[key]
                self.assertEqual(source.tag, translated.tag)
                if source.tag == "string":
                    self.assertEqual(fields(source), fields(translated))
                elif source.tag == "plurals":
                    source_items = {item.attrib["quantity"]: item for item in source}
                    translated_items = {item.attrib["quantity"]: item for item in translated}
                    self.assertIn("other", translated_items)
                    for quantity, item in translated_items.items():
                        original = source_items.get(quantity, source_items["other"])
                        self.assertEqual(fields(original), fields(item))
                else:
                    self.assertEqual(len(source), len(translated))
                    for a, b in zip(source, translated):
                        self.assertEqual(fields(a), fields(b))

    def test_legacy_has_full_russian_plurals(self):
        root = ET.parse(RES / "values-ru" / "strings_legacy_ru.xml").getroot()
        for element in root.findall("plurals"):
            with self.subTest(key=element.attrib["name"]):
                self.assertEqual({"one", "few", "many", "other"}, {it.attrib["quantity"] for it in element})


if __name__ == "__main__":
    unittest.main()
