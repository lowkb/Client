import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const publicDirectory = path.resolve(__dirname, 'public');
const port = Number.parseInt(process.env.PORT ?? '3000', 10);

const testItems = [
  {
    type: 'test_cape',
    model: 'items/test_cape/model.cfg',
    texture: 'items/test_cape/users/default.png'
  },
  {
    type: 'santa_hat',
    model: 'items/santa_hat/model.cfg',
    texture: 'items/santa_hat/users/default.png'
  }
];

const mimeTypes = {
  '.cfg': 'application/json; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.png': 'image/png'
};

function sendJson(response, status, data) {
  response.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store'
  });
  response.end(JSON.stringify(data, null, 2));
}

const server = createServer(async (request, response) => {
  if (request.method !== 'GET' && request.method !== 'HEAD') {
    response.writeHead(405, { allow: 'GET, HEAD' });
    response.end();
    return;
  }

  let pathname;
  try {
    pathname = decodeURIComponent(new URL(request.url, 'http://localhost').pathname);
  } catch {
    sendJson(response, 400, { error: 'Invalid URL' });
    return;
  }

  if (pathname === '/health') {
    sendJson(response, 200, { ok: true, service: 'Player Items test API' });
    return;
  }

  // The client asks for /users/<minecraft-name>.cfg.
  // During local testing every valid player receives the same two cosmetics.
  const playerConfigMatch = pathname.match(/^\\/users\\/([A-Za-z0-9_]{1,16})\\.cfg$/);
  if (playerConfigMatch) {
    sendJson(response, 200, { items: testItems });
    return;
  }

  const filePath = path.resolve(publicDirectory, `.${pathname}`);
  if (filePath !== publicDirectory && !filePath.startsWith(publicDirectory + path.sep)) {
    sendJson(response, 403, { error: 'Path is not allowed' });
    return;
  }

  try {
    const data = await readFile(filePath);
    const contentType = mimeTypes[path.extname(filePath).toLowerCase()] ?? 'application/octet-stream';
    response.writeHead(200, {
      'content-type': contentType,
      'content-length': data.length,
      'cache-control': 'no-store'
    });
    response.end(request.method === 'HEAD' ? undefined : data);
  } catch (error) {
    if (error.code === 'ENOENT' || error.code === 'EISDIR') {
      sendJson(response, 404, { error: 'Not found' });
      return;
    }
    console.error(error);
    sendJson(response, 500, { error: 'Internal server error' });
  }
});

server.listen(port, '0.0.0.0', () => {
  console.log(`Player Items test API listening on http://127.0.0.1:${port}`);
  console.log('GET /users/<nickname>.cfg -> test cape + Santa hat');
});
