import { createServer } from 'node:http';
import { access, readFile, readdir } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const publicDirectory = path.resolve(__dirname, 'public');
const port = Number.parseInt(process.env.PORT ?? '3000', 10);

const cosmeticSlots = ['body', 'head', 'leftArm', 'rightArm', 'leftLeg', 'rightLeg'];

const mimeTypes = {
  '.cfg': 'application/json; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.jem': 'application/json; charset=utf-8',
  '.jpm': 'application/json; charset=utf-8',
  '.png': 'image/png',
  '.gif': 'image/gif'
};

function sendJson(request, response, status, data) {
  response.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'cache-control': 'no-store'
  });
  response.end(request.method === 'HEAD' ? undefined : JSON.stringify(data, null, 2));
}

async function fileExists(filePath) {
  try {
    await access(filePath);
    return true;
  } catch {
    return false;
  }
}

async function getPlayerCosmetics() {
  const items = [];
  const cosmetics = [];

  // Legacy Player Items are kept so existing model.cfg cosmetics continue to work.
  for (const slot of cosmeticSlots) {
    const slotDirectory = path.join(publicDirectory, 'cosmetics', slot);
    let entries;

    try {
      entries = await readdir(slotDirectory, { withFileTypes: true });
    } catch (error) {
      if (error.code === 'ENOENT') continue;
      throw error;
    }

    for (const entry of entries) {
      if (!entry.isDirectory() || !/^[A-Za-z0-9_.-]{1,64}$/.test(entry.name)) continue;

      const cosmeticDirectory = path.join(slotDirectory, entry.name);
      const modelFile = path.join(cosmeticDirectory, 'model.cfg');
      const cemModelFile = path.join(cosmeticDirectory, 'model.jem');
      if (!(await fileExists(modelFile)) || await fileExists(cemModelFile)) continue;

      const item = {
        type: entry.name,
        attachTo: slot,
        model: 'cosmetics/' + slot + '/' + entry.name + '/model.cfg'
      };

      const textureFile = path.join(cosmeticDirectory, 'texture.png');
      if (await fileExists(textureFile)) {
        item.texture = 'cosmetics/' + slot + '/' + entry.name + '/texture.png';
      }

      items.push(item);
    }
  }

  // The CEM catalog is the source of truth for category/type based cosmetics.
  const catalogPath = path.join(publicDirectory, 'cosmetics', 'catalog.json');
  const catalog = JSON.parse(await readFile(catalogPath, 'utf8'));
  if (!Array.isArray(catalog.categories)) {
    throw new Error('Cosmetic catalog must contain categories[]');
  }

  for (const category of catalog.categories) {
    if (!category || !/^[A-Za-z0-9_.-]{1,64}$/.test(category.id ?? '')
        || !Array.isArray(category.cosmetics)) continue;

    for (const cosmetic of category.cosmetics) {
      if (!cosmetic || !/^[A-Za-z0-9_.-]{1,64}$/.test(cosmetic.id ?? '')
          || typeof cosmetic.model !== 'string') continue;

      const modelPath = path.resolve(publicDirectory, '.' + path.sep + cosmetic.model);
      if (modelPath !== publicDirectory && !modelPath.startsWith(publicDirectory + path.sep)) continue;
      if (!(await fileExists(modelPath))) continue;

      cosmetics.push({
        category: category.id,
        type: cosmetic.id
      });
    }
  }

  return { items, cosmetics };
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
    sendJson(request, response, 400, { error: 'Invalid URL' });
    return;
  }

  if (pathname === '/health') {
    sendJson(request, response, 200, {
      ok: true,
      service: 'Player Items test API',
      cosmeticSlots
    });
    return;
  }

  const playerConfigMatch = pathname.match(/^\/users\/([A-Za-z0-9_]{1,16})\.cfg$/);
  if (playerConfigMatch) {
    try {
      const playerCosmetics = await getPlayerCosmetics();
      sendJson(request, response, 200, playerCosmetics);
    } catch (error) {
      console.error('Could not build player cosmetics config:', error);
      sendJson(request, response, 500, { error: 'Could not load cosmetics' });
    }
    return;
  }

  const filePath = path.resolve(publicDirectory, '.' + pathname);
  if (filePath !== publicDirectory && !filePath.startsWith(publicDirectory + path.sep)) {
    sendJson(request, response, 403, { error: 'Path is not allowed' });
    return;
  }

  try {
    const data = await readFile(filePath);
    const contentType = mimeTypes[path.extname(filePath).toLowerCase()]
      ?? 'application/octet-stream';

    response.writeHead(200, {
      'content-type': contentType,
      'content-length': data.length,
      'cache-control': 'no-store'
    });
    response.end(request.method === 'HEAD' ? undefined : data);
  } catch (error) {
    if (error.code === 'ENOENT' || error.code === 'EISDIR') {
      sendJson(request, response, 404, { error: 'Not found' });
      return;
    }
    console.error(error);
    sendJson(request, response, 500, { error: 'Internal server error' });
  }
});

server.listen(port, '0.0.0.0', () => {
  console.log('Player Items test API listening on http://127.0.0.1:' + port);
  console.log('GET /users/<nickname>.cfg -> cosmetics discovered from /cosmetics');
  console.log('GET /capes/animated/cape.gif -> animated cape (preferred)');
  console.log('GET /capes/cape.png -> static cape fallback');
});