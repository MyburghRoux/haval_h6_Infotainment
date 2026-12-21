"""Local server for the map previewer: http://127.0.0.1:8765

Serves this folder, the map file from ../../../mapdata (gitignored) at /tiles/, and H6 Dash's own
fonts at /fonts/. Answers Range requests, which the map file reader needs (python's http.server
doesn't).
    python3 server.py [port]
"""
import http.server
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOTS = {
    "/tiles/": os.path.normpath(os.path.join(HERE, "..", "..", "..", "mapdata")),
    "/fonts/": os.path.normpath(os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "fonts")),
    "/": HERE,
}
TYPES = {".html": "text/html", ".js": "text/javascript", ".mjs": "text/javascript", ".css": "text/css",
         ".json": "application/json", ".pbf": "application/x-protobuf", ".pmtiles": "application/octet-stream",
         ".ttf": "font/ttf", ".map": "application/json", ".svg": "image/svg+xml"}


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        pass

    def resolve(self):
        url = self.path.split("?", 1)[0]
        from urllib.parse import unquote
        url = unquote(url)
        for prefix, root in ROOTS.items():
            if url.startswith(prefix):
                rel = url[len(prefix):] or "index.html"
                full = os.path.normpath(os.path.join(root, rel))
                if not full.startswith(root):   # no ../ out of the folder
                    return None
                return full if os.path.isfile(full) else None
        return None

    def do_GET(self):
        f = self.resolve()
        if f is None:
            self.send_error(404)
            return
        size = os.path.getsize(f)
        start, end = 0, size - 1
        m = re.match(r"bytes=(\d*)-(\d*)", self.headers.get("Range", ""))
        if m:
            if m.group(1):
                start = int(m.group(1))
                if m.group(2):
                    end = min(int(m.group(2)), size - 1)
            elif m.group(2):
                start = max(0, size - int(m.group(2)))
            if start > end:
                self.send_error(416)
                return
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        else:
            self.send_response(200)
        self.send_header("Content-Type", TYPES.get(os.path.splitext(f)[1], "application/octet-stream"))
        self.send_header("Content-Length", str(end - start + 1))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        with open(f, "rb") as fh:
            fh.seek(start)
            left = end - start + 1
            while left > 0:
                chunk = fh.read(min(left, 1 << 20))
                if not chunk:
                    break
                self.wfile.write(chunk)
                left -= len(chunk)


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    print(f"map previewer: http://127.0.0.1:{port}")
    http.server.ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
