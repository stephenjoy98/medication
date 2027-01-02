"""Stands in for Google Drive's hidden app folder in the emulator test: python3 -I fake_drive.py <port>

Answers as much of Drive's API as app-common's DriveFolder uses; nothing ever reaches Google. Any token will do, once "allowed". For the test itself:
/allow, /forbid (which empties the folder, as Google may), /full, /room, /slow, /quick, /broken (no answers until /allow), /count?<start of a name> and /outside
(everything but the contents: names, ids and properties)."""
import hashlib
import json
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import unquote, urlparse

files = {}  # id: {"about": …, "bytes": …}, the oldest change first
state = {"allowed": False, "full": False, "slow": 0.0, "broken": False, "next": 1}
lock = threading.Lock()
LIMIT = 15_000_000_000


class Drive(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, line, *values):
        print(time.strftime("%H:%M:%S"), line % values, flush=True)

    def send(self, code, body):
        data = body if isinstance(body, bytes) else (body if isinstance(body, str) else json.dumps(body)).encode()
        self.send_response(code)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        if code != 204:
            self.wfile.write(data)

    def no(self, code, reason):
        self.send(code, {"error": {"code": code, "message": reason, "errors": [{"reason": reason}]}})

    def told(self, url):
        """What the test itself says or asks."""
        what = url.path.strip("/")
        if what == "allow":
            state.update(allowed=True, broken=False)
        elif what == "forbid":
            state["allowed"] = False
            files.clear()
        elif what in ("full", "room"):
            state["full"] = what == "full"
        elif what in ("slow", "quick"):
            state["slow"] = 1.0 if what == "slow" else 0.0
        elif what == "broken":
            state["broken"] = True
        elif what == "count":
            return self.send(200, str(sum(f["about"]["name"].startswith(unquote(url.query)) for f in files.values())))
        elif what == "outside":
            return self.send(200, "\n".join(json.dumps(f["about"]) for f in files.values()))
        else:
            return self.send(404, "?")
        self.send(200, "ok")

    def answer(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        method = self.headers.get("X-HTTP-Method-Override") or self.command
        url = urlparse(self.path)
        if "drive/v3" not in url.path:
            # The app's own "Yes, allow it" comes here too; a broken Drive stays broken until the test says so.
            if url.path == "/allow" and state["broken"] and self.headers.get("User-Agent", "").startswith("Dalvik"):
                return self.send(200, "ok")
            return self.told(url)
        time.sleep(state["slow"])
        if state["broken"]:
            return self.no(400, "broken")
        if not state["allowed"]:
            return self.no(401, "authError")
        with lock:
            self.drive(method, url, body)

    def drive(self, method, url, body):
        which = url.path.rsplit("/", 1)[1]
        used = sum(len(f["bytes"]) for f in files.values())
        if which == "about":
            others = LIMIT - used if state["full"] else 9_200_000_000
            return self.send(200, {"storageQuota": {"usage": str(used + others), "limit": str(LIMIT)}})
        if method == "GET" and which == "files":
            if "spaces=appDataFolder" not in url.query:
                return self.no(403, "not the app's folder")
            return self.send(200, {"files": [f["about"] for f in reversed(files.values())]})
        if method in ("POST", "PATCH"):
            if state["full"]:
                return self.no(403, "storageQuotaExceeded")
            mark = re.search("boundary=(.+)", self.headers["Content-Type"]).group(1).encode()
            _, about, data, _ = body.split(b"--" + mark)
            about = json.loads(about.split(b"\r\n\r\n", 1)[1])
            data = data.split(b"\r\n\r\n", 1)[1][:-2]
            if method == "POST":
                which = f"f{state['next']}"
                state["next"] += 1
            elif which not in files:
                return self.no(404, "notFound")
            else:
                # Drive only changes the properties it's given.
                about["appProperties"] = {**files.pop(which)["about"]["appProperties"], **about["appProperties"]}
            files[which] = {"bytes": data, "about": {
                "id": which, "name": about["name"], "size": str(len(data)), "md5Checksum": hashlib.md5(data).hexdigest(),
                "modifiedTime": time.strftime("%Y-%m-%dT%H:%M:%S") + f".{time.time_ns() // 1_000_000 % 1000:03d}Z", "appProperties": about["appProperties"],
            }}
            return self.send(200, files[which]["about"])
        if which not in files:
            return self.no(404, "notFound")
        if method == "DELETE":
            del files[which]
            return self.send(204, b"")
        self.send(200, files[which]["bytes"])

    do_GET = do_POST = do_PATCH = do_DELETE = answer


ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1])), Drive).serve_forever()
