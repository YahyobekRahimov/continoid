"""protocol/test-vectors/call-controls-v1.json is what protocol/tools/call_controls_vectors.py writes."""
import importlib.util
import json
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[3]


class CallControlsVectorsTest(unittest.TestCase):
    def test_checked_in_vectors_match_the_generator(self):
        spec = importlib.util.spec_from_file_location("call_controls_vectors", ROOT / "protocol/tools/call_controls_vectors.py")
        module = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(module)
        checked_in = json.loads((ROOT / "protocol/test-vectors/call-controls-v1.json").read_text(encoding="utf-8"))
        self.assertEqual(checked_in, json.loads(json.dumps(module.out)), "run python3 protocol/tools/call_controls_vectors.py")

    def test_the_feature_is_a_listed_draft(self):
        contract = json.loads((ROOT / "protocol/messages.json").read_text(encoding="utf-8"))
        feature = next(f for f in contract["features"] if f["key"] == "call_controls_draft1")
        self.assertEqual(feature["v1"], "draft")
        kinds = {m["kind"]: m for m in contract["messages"] if m["feature"] == "call_controls_draft1"}
        self.assertEqual(set(kinds), {"calls.controls", "calls.control", "calls.control_result"})
        self.assertTrue(all(m["v1"] == "draft" for m in kinds.values()))

    def test_every_group_has_valid_and_rejected_cases(self):
        vectors = json.loads((ROOT / "protocol/test-vectors/call-controls-v1.json").read_text(encoding="utf-8"))
        for group in ("controls", "control", "controlResult"):
            cases = vectors[group]
            self.assertTrue(any(c["expect"] == "reject" for c in cases), group)
            self.assertTrue(any(c["expect"] != "reject" for c in cases), group)


if __name__ == "__main__":
    unittest.main()
