// Serves the renderer to the local browser and saves the frames it posts back.
import http from 'node:http'; import fs from 'node:fs'; import path from 'node:path';
const S = import.meta.dirname;
const types = { '.js': 'text/javascript', '.mjs': 'text/javascript', '.html': 'text/html', '.json': 'application/json' };
http.createServer((q, r) => {
  const u = decodeURIComponent(new URL(q.url, 'http://x').pathname);
  if (q.method === 'POST') {
    const name = path.basename(u); const parts = [];
    q.on('data', d => parts.push(d)).on('end', () => {
      fs.mkdirSync(S + '/out', { recursive: true }); fs.writeFileSync(S + '/out/' + name, Buffer.concat(parts)); r.end('ok');
    });
    return;
  }
  const f = path.join(S, u);
  if (!f.startsWith(S + '/') || !fs.existsSync(f) || fs.statSync(f).isDirectory()) { r.writeHead(404); return r.end(); }
  r.writeHead(200, { 'content-type': types[path.extname(f)] ?? 'application/octet-stream', 'cache-control': 'no-store' });
  fs.createReadStream(f).pipe(r);
}).listen(8791, '127.0.0.1');
