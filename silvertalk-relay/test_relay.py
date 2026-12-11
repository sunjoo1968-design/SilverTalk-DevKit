import json
import sqlite3
import tempfile
import threading
import unittest
import uuid
from contextlib import closing
from http.server import ThreadingHTTPServer
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen

from relay import Handler, Relay


class RelayTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.database = str(Path(self.temp.name) / "relay.sqlite3")
        self.setup = "test_setup_key__" * 3
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.server.relay = Relay(self.database, self.setup)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.base = f"http://127.0.0.1:{self.server.server_port}"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()
        self.temp.cleanup()

    def post(self, path, token, **data):
        request = Request(self.base + "/v1/" + path, data=json.dumps(data).encode(), method="POST",
                          headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"})
        try:
            with urlopen(request, timeout=5) as response:
                return response.status, json.load(response)
        except HTTPError as error:
            return error.code, json.load(error)

    def test_pairing_status_command_and_revoke(self):
        self.assertEqual(self.post("enroll", "x" * 40)[0], 401)
        device = self.post("enroll", self.setup)[1]
        guardian = self.post("link", device["pair"])[1]["guardianToken"]
        self.assertEqual(self.post("link", device["pair"])[0], 401)
        self.assertEqual(self.post("status", device["deviceToken"])[0], 401)
        self.assertFalse(self.post("status", guardian)[1]["online"])
        self.post("checkin", device["deviceToken"], snapshot={"connected": True, "apiKey": "test-only"})
        status = self.post("status", guardian)[1]
        self.assertTrue(status["online"])
        self.assertNotIn("apiKey", status["snapshot"])
        identifier = str(uuid.uuid4())
        self.assertEqual(self.post("command", guardian, id=identifier, kind="shell", values={})[0], 400)
        self.assertEqual(self.post("command", guardian, id=identifier, kind="assign", values={"a": 2, "b": 5})[0], 200)
        self.assertEqual(self.post("command", guardian, id=str(uuid.uuid4()), kind="model", values={"model": 0})[0], 409)
        self.assertEqual(self.post("checkin", device["deviceToken"], snapshot={})[1]["command"]["id"], identifier)
        self.post("checkin", device["deviceToken"], snapshot={"a": 2, "b": 5}, ack={"id": identifier, "status": "applied"})
        self.assertEqual(self.post("status", guardian)[1]["commandState"], "applied")
        self.assertEqual(self.post("status", guardian)[1]["snapshot"]["b"], 5)
        self.post("revoke", device["deviceToken"])
        self.assertEqual(self.post("status", guardian)[0], 401)

    def test_expired_pair_code(self):
        device = self.post("enroll", self.setup)[1]
        with closing(sqlite3.connect(self.database)) as db, db:
            db.execute("UPDATE devices SET pair_expires=0")
        self.assertEqual(self.post("link", device["pair"])[0], 401)


if __name__ == "__main__":
    unittest.main()
