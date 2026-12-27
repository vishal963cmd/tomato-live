"""Short-lived, API-backed view of offers for the isolated workflow runner."""

from concurrent.futures import ThreadPoolExecutor
from threading import Lock
from time import monotonic


class OfferDirectory:
    def __init__(self, riders, fetch_offers, refresh_seconds=1.0):
        self.riders = riders
        self.fetch_offers = fetch_offers
        self.refresh_seconds = refresh_seconds
        self._lock = Lock()
        self._updated = None
        self._offers = {}

    def lookup(self, order_id):
        # Share one refresh among concurrent order workers.
        with self._lock:
            now = monotonic()
            if self._updated is None or now - self._updated >= self.refresh_seconds:
                with ThreadPoolExecutor(max_workers=12) as pool:
                    listings = list(pool.map(self.fetch_offers, self.riders))
                offers = {}
                for rider, listing in zip(self.riders, listings):
                    for offer in listing["offers"]:
                        oid = offer["order_id"]
                        if oid in offers and offers[oid] != rider["id"]:
                            raise RuntimeError("Multiple riders have an active offer for one order")
                        offers[oid] = rider["id"]
                self._offers = offers
                self._updated = monotonic()
            return self._offers.get(order_id)
