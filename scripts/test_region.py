import unittest
from pathlib import Path
import tempfile
import region

class RegionTest(unittest.TestCase):
    def test_detour(self):
        with tempfile.TemporaryDirectory() as folder:
            target = Path(folder) / "synthetic.nexusmap"
            region.convert("fixtures/synthetic.osm", target, "2026-01-01")
            rows = target.read_text().splitlines()
            self.assertEqual([r for r in rows if r.startswith("W")], ["W\t0\t1\t2\t3"])
            self.assertEqual(sum(r.startswith("P") for r in rows), 2)

    def test_restricted(self):
        for key in ('barrier','hazard','foot','foot:conditional','construction','military'):
            self.assertFalse(region.allowed({'highway':'footway', key:'no'}))
