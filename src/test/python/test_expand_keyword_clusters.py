import sys
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(REPO_ROOT / "src" / "main" / "python"))

import expandKeywordClusters as ekc


class ExpandKeywordClustersStemTests(unittest.TestCase):
    def test_create_base_clusters_matches_stemmed_forms(self) -> None:
        documents = [
            "Flooding hit the region",
            "Bombings were reported",
            "Hurricanes caused damage",
        ]
        keyword_sets = [["flood"], ["bomb"], ["hurricane"]]

        base_clusters = ekc.create_base_clusters(documents, keyword_sets)

        self.assertEqual(base_clusters[0], [0])
        self.assertEqual(base_clusters[1], [1])
        self.assertEqual(base_clusters[2], [2])


if __name__ == "__main__":
    unittest.main()
