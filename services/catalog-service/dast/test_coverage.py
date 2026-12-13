"""Run from the repo root: python -m unittest discover -s services/catalog-service/dast"""

import unittest

import coverage

SPEC = {
    "servers": [{"url": "/api/v1"}],
    "paths": {
        "/things": {
            "get": {"operationId": "listThings"},
            "post": {"operationId": "createThing", "requestBody": {}, "responses": {"201": {}}},
        },
        "/things/{id}": {"parameters": [], "put": {"operationId": "updateThing"}},
    },
}


def problems(*lines):
    """Problems of the operations in SPEC after these log lines."""
    return coverage.check(SPEC, coverage.collect(SPEC, lines))


class CoverageTest(unittest.TestCase):

    def test_reached_operations_pass(self):
        found = problems("200 GET /api/v1/things ZAP", "200 PUT /api/v1/things/1 ZAP", "400 PUT /api/v1/things/1 ZAP",
                         *["201 POST /api/v1/things ZAP"] * 50)
        self.assertEqual({"listThings": "", "updateThing": "", "createThing": ""}, found)

    def test_setup_requests_and_other_paths_do_not_count(self):
        found = problems("200 GET /api/v1/things dast-setup", "200 PUT /api/v1/things/1/extra ZAP", "200 GET /api/v1/things/1 ZAP")
        self.assertEqual({"NOT REACHED"}, set(found.values()))

    def test_first_request_must_succeed(self):
        found = problems("400 GET /api/v1/things ZAP", "200 GET /api/v1/things ZAP")
        self.assertEqual("FIRST REQUEST FAILED (400)", found["listThings"])

    def test_stale_etags_must_be_rare(self):
        ok = ["200 PUT /api/v1/things/1 ZAP"] * 95
        stale = ["412 PUT /api/v1/things/1 ZAP"]
        self.assertEqual("", problems(*ok, *stale * 5)["updateThing"])
        self.assertEqual("STALE ETAGS", problems(*ok, *stale * 6)["updateThing"])

    def test_operations_with_input_need_more_than_the_first_request(self):
        self.assertEqual("NOT ATTACKED", problems("201 POST /api/v1/things ZAP")["createThing"])

    def test_creates_must_not_stop_at_conflicts(self):
        ok = ["201 POST /api/v1/things ZAP"] * 95
        conflict = ["409 POST /api/v1/things ZAP"]
        self.assertEqual("", problems(*ok, *conflict * 5)["createThing"])
        self.assertEqual("BLOCKED BY CONFLICTS", problems(*ok, *conflict * 6)["createThing"])


if __name__ == "__main__":
    unittest.main()
