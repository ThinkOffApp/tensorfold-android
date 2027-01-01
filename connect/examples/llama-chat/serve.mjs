// Serve the prebuilt Llama Chat app and Connect behind one loopback origin.
// Forward only the browser's bearer credential. No phone key is stored here.
import http from 'node:http';
import { createReadStream, statSync, realpathSync } from 'node:fs';
import { resolve, extname, sep } from 'node:path';

const root = realpathSync(process.argv[2]);
const port = Number(process.env.PORT || 18766);
const host = '127.0.0.1';
const origin = 'http://' + host + ':' + port;
const mime = {'.html':'text/html','.js':'text/javascript','.json':'application/json',
  '.webmanifest':'application/manifest+json','.css':'text/css','.svg':'image/svg+xml',
  '.png':'image/png','.woff2':'font/woff2','.wasm':'application/wasm'};
http.createServer((req,res) => {
  function fail(status) {
    if (!res.headersSent) res.writeHead(status);
    res.end();
  }
  if (req.headers.host !== origin.slice(7) || (req.headers.origin && req.headers.origin !== origin))
    return fail(403);
  const url = new URL(req.url, origin);
  const path = url.pathname;
  const chat = path === '/v1/chat/completions';
  if (req.method !== (chat ? 'POST' : 'GET')) return fail(405);
  if (path === '/config.json') {
    res.writeHead(200, {'Content-Type':'application/json'});
    return res.end('{}');
  }
  if (!chat && !['/props','/v1/models','/health'].includes(path)) {
    try {
      const file = realpathSync(resolve(root, '.' + (path === '/' ? '/index.html' : path)));
      if (!file.startsWith(root + sep) || !statSync(file).isFile()) return fail(404);
      res.writeHead(200, {'Content-Type':mime[extname(file)] || 'application/octet-stream',
        'Cross-Origin-Opener-Policy':'same-origin','Cross-Origin-Embedder-Policy':'require-corp'});
      createReadStream(file).on('error',()=>res.destroy()).pipe(res);
    } catch { fail(404); }
    return;
  }
  const headers = {authorization:req.headers.authorization || ''};
  if (chat) {
    if (!req.headers['content-length']) return fail(411);
    headers['content-length'] = req.headers['content-length'];
    headers['content-type'] = 'application/json';
  }
  const proxy = http.request({host,port:18765,method:req.method,agent:false,headers,
    path:path === '/props' ? '/v1/models' : path}, upstream => {
    if (path !== '/props' || upstream.statusCode !== 200) {
      res.writeHead(upstream.statusCode, {'Content-Type':upstream.headers['content-type'] || 'application/json'});
      upstream.pipe(res);
      return;
    }
    let body = '';
    upstream.on('data', chunk => body += chunk);
    upstream.on('end', () => {
      try {
        const models = JSON.parse(body).data;
        const id = url.searchParams.get('model');
        const model = id ? models.find(m=>m.id === id) : models[0];
        if (!model) return fail(404);
        res.writeHead(200, {'Content-Type':'application/json','Cache-Control':'no-store'});
        res.end(JSON.stringify({role:'model',model_alias:model.id,model_path:model.id,total_slots:1,
          modalities:{vision:false,audio:false},default_generation_settings:{
            n_ctx:model.context_length,params:{n_predict:model.max_output_tokens}}}));
      } catch { fail(502); }
    });
  });
  proxy.on('error',()=>fail(502));
  res.on('close',()=>proxy.destroy());
  req.pipe(proxy);
}).listen(port, host, () => console.log(origin));
