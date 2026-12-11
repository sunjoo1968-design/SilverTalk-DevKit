"""SilverTalk guardian relay. Run behind HTTPS for connections from phones."""

import argparse
import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import time
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


VERSION = "1.20.0-dev"
PAIR_SECONDS = 900
COMMAND_SECONDS = 86400
TOKEN = re.compile(r"[A-Za-z0-9_-]{32,100}\Z")
MODEL = {0, 1}
SERVICES = {1, 2, 3, 5}


class RelayError(Exception):
    def __init__(self, status, message):
        super().__init__(message)
        self.status = status


class Relay:
    def __init__(self, path, setup):
        if not TOKEN.fullmatch(setup):
            raise ValueError("SILVERTALK_RELAY_SETUP must be 32–100 URL-safe characters")
        self.path = path
        self.setup = setup
        with closing(sqlite3.connect(path)) as db, db:
            db.execute("""CREATE TABLE IF NOT EXISTS devices (
                device TEXT PRIMARY KEY,
                device_token TEXT UNIQUE NOT NULL,
                guardian_token TEXT UNIQUE,
                pair_token TEXT UNIQUE,
                pair_expires INTEGER,
                last_seen INTEGER,
                snapshot TEXT NOT NULL DEFAULT '{}',
                command TEXT,
                command_state TEXT,
                command_result TEXT)""")

    @staticmethod
    def digest(value):
        return hashlib.sha256(value.encode()).hexdigest()

    @staticmethod
    def new_token():
        return secrets.token_urlsafe(32)

    def request(self, route, token, data):
        if not TOKEN.fullmatch(token):
            raise RelayError(401, "연결 인증을 확인해 주세요.")
        now = int(time.time())
        with closing(sqlite3.connect(self.path, timeout=5, isolation_level="IMMEDIATE")) as db, db:
            db.row_factory = sqlite3.Row
            db.execute("BEGIN IMMEDIATE")
            if route == "/v1/enroll":
                if not hmac.compare_digest(token, self.setup):
                    raise RelayError(401, "서버 설정 키를 확인해 주세요.")
                device, device_token, pair = secrets.token_hex(12), self.new_token(), self.new_token()
                db.execute("INSERT INTO devices(device,device_token,pair_token,pair_expires) VALUES(?,?,?,?)",
                           (device, self.digest(device_token), self.digest(pair), now + PAIR_SECONDS))
                return {"deviceToken": device_token, "pair": pair}
            if route == "/v1/link":
                device = db.execute("SELECT * FROM devices WHERE pair_token=? AND pair_expires>?",
                                    (self.digest(token), now)).fetchone()
                if device is None:
                    raise RelayError(401, "연결 코드가 만료됐거나 이미 사용됐어요.")
                guardian = self.new_token()
                db.execute("UPDATE devices SET guardian_token=?,pair_token=NULL,pair_expires=NULL,"
                           "command=NULL,command_state=NULL,command_result=NULL WHERE device=?",
                           (self.digest(guardian), device["device"]))
                return {"guardianToken": guardian}
            if route in {"/v1/pair", "/v1/revoke", "/v1/checkin"}:
                device = db.execute("SELECT * FROM devices WHERE device_token=?", (self.digest(token),)).fetchone()
                if device is None:
                    raise RelayError(401, "부모님 기기의 연결을 확인해 주세요.")
                return self.device_request(db, device, route, data, now)
            if route in {"/v1/status", "/v1/command"}:
                device = db.execute("SELECT * FROM devices WHERE guardian_token=?", (self.digest(token),)).fetchone()
                if device is None:
                    raise RelayError(401, "보호자 연결이 해제됐어요. 다시 연결해 주세요.")
                return self.guardian_request(db, device, route, data, now)
            raise RelayError(404, "지원하지 않는 요청입니다.")

    @staticmethod
    def current_command(db, device, now):
        command = json.loads(device["command"]) if device["command"] else None
        status = device["command_state"]
        if status == "pending" and command and command["expires"] <= now:
            status = "expired"
            db.execute("UPDATE devices SET command_state='expired' WHERE device=?", (device["device"],))
        return command, status

    def device_request(self, db, device, route, data, now):
        identifier = device["device"]
        if route == "/v1/pair":
            code = self.new_token()
            db.execute("UPDATE devices SET pair_token=?,pair_expires=? WHERE device=?",
                       (self.digest(code), now + PAIR_SECONDS, identifier))
            return {"pair": code}
        if route == "/v1/revoke":
            db.execute("UPDATE devices SET guardian_token=NULL,pair_token=NULL,pair_expires=NULL,"
                       "command=NULL,command_state=NULL,command_result=NULL WHERE device=?", (identifier,))
            return {"ok": True}
        snapshot = data.get("snapshot", {})
        if type(snapshot) is not dict:
            raise RelayError(400, "기기 상태 형식을 확인해 주세요.")
        safe = {}
        for key in ("version", "board", "recentError"):
            if type(snapshot.get(key)) is str:
                safe[key] = snapshot[key][:160]
        for key in ("connected", "usb", "foreground", "accessibility", "batteryUnrestricted", "quotaPaused", "awake"):
            if type(snapshot.get(key)) is bool:
                safe[key] = snapshot[key]
        for key in ("a", "b", "model", "orientation"):
            if type(snapshot.get(key)) is int:
                safe[key] = snapshot[key]
        db.execute("UPDATE devices SET last_seen=?,snapshot=? WHERE device=?", (now, json.dumps(safe), identifier))
        command, status = self.current_command(db, device, now)
        ack = data.get("ack")
        if status == "pending" and command and type(ack) is dict and ack.get("id") == command["id"]:
            outcome = ack.get("status")
            if outcome in ("applied", "failed"):
                note = ack.get("message", "")
                note = note[:120] if type(note) is str else ""
                db.execute("UPDATE devices SET command_state=?,command_result=? WHERE device=?", (outcome, note, identifier))
                status = outcome
        return {"linked": bool(device["guardian_token"]), "command": command if status == "pending" else None}

    def guardian_request(self, db, device, route, data, now):
        previous, status = self.current_command(db, device, now)
        if route == "/v1/status":
            last = device["last_seen"] or 0
            return {"lastSeen": last, "online": last > now - 120, "snapshot": json.loads(device["snapshot"]),
                    "commandId": previous["id"] if previous else "", "commandState": status or "",
                    "commandResult": device["command_result"] or ""}
        identifier = data.get("id")
        if type(identifier) is not str or not re.fullmatch(r"[0-9a-f-]{36}", identifier):
            raise RelayError(400, "변경 요청 번호를 확인해 주세요.")
        if previous and previous["id"] == identifier:
            return {"id": identifier, "state": status}
        if status == "pending":
            raise RelayError(409, "먼저 보낸 설정 변경이 아직 처리 중이에요.")
        kind = data.get("kind")
        values = data.get("values")
        if type(values) is not dict:
            raise RelayError(400, "설정 값을 확인해 주세요.")
        if kind == "assign" and all(type(values.get(k)) is int and values[k] in SERVICES for k in ("a", "b")):
            clean = {"a": values["a"], "b": values["b"]}
        elif kind == "model" and type(values.get("model")) is int and values["model"] in MODEL:
            clean = {"model": values["model"]}
        elif kind == "screen" and type(values.get("orientation")) is int and values["orientation"] in (0, 1, 2) and type(values.get("awake")) is bool:
            clean = {"orientation": values["orientation"], "awake": values["awake"]}
        elif kind == "reconnect":
            clean = {}
        else:
            raise RelayError(400, "원격에서 변경할 수 없는 설정이거나 값이 잘못됐어요.")
        command = {"id": identifier, "kind": kind, "values": clean, "expires": now + COMMAND_SECONDS}
        db.execute("UPDATE devices SET command=?,command_state='pending',command_result=NULL WHERE device=?",
                   (json.dumps(command), device["device"]))
        return {"id": identifier, "state": "pending"}


class Handler(BaseHTTPRequestHandler):
    def setup(self):
        self.request.settimeout(8)
        super().setup()

    def log_message(self, fmt, *args):
        return

    def send_json(self, status, result):
        body = json.dumps(result, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/health":
            self.send_json(200, {"ok": True, "name": "SilverTalk Relay", "version": VERSION, "author": "SunjooAn"})
        else:
            self.send_json(404, {"error": "지원하지 않는 요청입니다."})

    def do_POST(self):
        try:
            if len(self.path) > 64 or "?" in self.path:
                raise RelayError(404, "지원하지 않는 요청입니다.")
            header = self.headers.get("Authorization", "")
            if not header.startswith("Bearer "):
                raise RelayError(401, "연결 인증을 확인해 주세요.")
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 1 <= length <= 16384:
                    raise ValueError()
                data = json.loads(self.rfile.read(length))
                if type(data) is not dict:
                    raise ValueError()
            except (ValueError, UnicodeError):
                raise RelayError(400, "요청 내용을 확인해 주세요.")
            result = self.server.relay.request(self.path, header[7:], data)
            self.send_json(200, result)
        except RelayError as error:
            self.send_json(error.status, {"error": str(error)})
        except (sqlite3.Error, TimeoutError):
            self.send_json(503, {"error": "중계 서버에 잠시 연결할 수 없어요."})


def main():
    parser = argparse.ArgumentParser(description="SilverTalk Relay · SunjooAn · " + VERSION)
    parser.add_argument("--bind", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--database", default="silvertalk-relay.sqlite3")
    args = parser.parse_args()
    server = ThreadingHTTPServer((args.bind, args.port), Handler)
    server.relay = Relay(args.database, os.environ.get("SILVERTALK_RELAY_SETUP", ""))
    server.serve_forever()


if __name__ == "__main__":
    main()
