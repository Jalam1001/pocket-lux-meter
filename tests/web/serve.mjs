// Serves web/ under /pocket-lux-meter/ like GitHub Pages, on localhost (a secure context).
import { createServer } from "node:http";
import { readFile, stat } from "node:fs/promises";
import { join, extname, normalize } from "node:path";
const ROOT = new URL("../../web/", import.meta.url).pathname;
const TYPES = { ".html": "text/html; charset=utf-8", ".css": "text/css", ".js": "text/javascript", ".mjs": "text/javascript", ".wasm": "application/wasm", ".svg": "image/svg+xml", ".png": "image/png", ".webmanifest": "application/manifest+json", ".json": "application/json" };
export function serve(port = 0) {
  const srv = createServer(async (req, res) => {
    let p = decodeURIComponent(new URL(req.url, "http://x").pathname);
    if (!p.startsWith("/pocket-lux-meter/")) { res.writeHead(302, { location: "/pocket-lux-meter/" }); return res.end(); }
    p = normalize(p.slice("/pocket-lux-meter/".length));
    if (p.startsWith("..")) { res.writeHead(403); return res.end(); }
    let f = join(ROOT, p);
    try { if ((await stat(f)).isDirectory()) f = join(f, "index.html"); const b = await readFile(f); res.writeHead(200, { "content-type": TYPES[extname(f)] || "application/octet-stream", "cache-control": "no-cache" }); res.end(b); }
    catch { res.writeHead(404); res.end("not found"); }
  });
  return new Promise(r => srv.listen(port, "127.0.0.1", () => r({ srv, url: `http://localhost:${srv.address().port}/pocket-lux-meter/` })));
}
if (process.argv[1] && process.argv[1].endsWith("serve.mjs")) serve(Number(process.argv[2] || 8080)).then(s => console.log(s.url));
