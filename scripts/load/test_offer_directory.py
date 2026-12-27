import unittest
from concurrent.futures import ThreadPoolExecutor

from offer_directory import OfferDirectory


class OfferDirectoryTest(unittest.TestCase):
    def test_concurrent_lookups_share_refresh(self):
        riders = [{"id": "r1"}, {"id": "r2"}]
        calls = []

        def fetch(rider):
            calls.append(rider["id"])
            return {"offers": [{"order_id": "o1", "offer_id": "f1"}]
                    if rider["id"] == "r2" else []}

        directory = OfferDirectory(riders, fetch, refresh_seconds=60)
        with ThreadPoolExecutor(max_workers=8) as pool:
            self.assertEqual(["r2"] * 20, list(pool.map(directory.lookup, ["o1"] * 20)))
        self.assertCountEqual(["r1", "r2"], calls)
        self.assertIsNone(directory.lookup("unknown"))

    def test_refresh_replaces_old_offers(self):
        listings = iter([{"offers": [{"order_id": "old"}]}, {"offers": []}])
        directory = OfferDirectory([{"id": "r1"}], lambda _: next(listings), refresh_seconds=0)
        self.assertEqual("r1", directory.lookup("old"))
        self.assertIsNone(directory.lookup("old"))

    def test_duplicate_active_offers_fail(self):
        directory = OfferDirectory([{"id": "r1"}, {"id": "r2"}],
                                   lambda _: {"offers": [{"order_id": "o1"}]})
        with self.assertRaisesRegex(RuntimeError, "Multiple riders"):
            directory.lookup("o1")

    def test_fetch_failure_is_not_cached(self):
        attempts = iter([False, True])

        def fetch(_):
            if not next(attempts):
                raise RuntimeError("unavailable")
            return {"offers": [{"order_id": "o1"}]}

        directory = OfferDirectory([{"id": "r1"}], fetch)
        with self.assertRaisesRegex(RuntimeError, "unavailable"):
            directory.lookup("o1")
        self.assertEqual("r1", directory.lookup("o1"))


if __name__ == "__main__":
    unittest.main()
