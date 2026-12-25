"""Serves the room to this PC only (serve.py 8123), and writes the measurements that the page sends to results.jsonl."""
import http.server, os, sys
here = os.path.dirname(os.path.abspath(__file__))
class H(http.server.SimpleHTTPRequestHandler):
    def __init__(s, *a): super().__init__(*a, directory=here + "/../../app/src/main/assets/room3d")
    def end_headers(s): s.send_header("Cache-Control", "no-store"); super().end_headers()
    def do_POST(s):
        b = s.rfile.read(min(int(s.headers.get("Content-Length", 0)), 9999))
        open(os.getcwd() + "/results.jsonl", "ab").write(b + b"\n")
        s.send_response(204); s.end_headers()
    def log_message(s, *a): pass
http.server.ThreadingHTTPServer(("127.0.0.1", int(sys.argv[1])), H).serve_forever()
