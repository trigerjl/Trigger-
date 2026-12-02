const WebSocket = require('ws');

const PORT = process.env.PORT || 8085;
const MAX_CLIENTS = Number(process.env.MAX_CLIENTS || 2048);
const MAX_PAYLOAD = Number(process.env.MAX_PAYLOAD || 64 * 1024);
const RATE_LIMIT_WINDOW_MS = 10_000;
const RATE_LIMIT_MAX = 120;
const ID_RE = /^[A-Za-z0-9:_-]{8,128}$/;

const wss = new WebSocket.Server({ port: PORT, host: '0.0.0.0', maxPayload: MAX_PAYLOAD });

const clients = new Map();
const onlineSince = new Map();
const rate = new Map();

function shortId(id) {
  if (!id) return 'unknown';
  const s = String(id);
  return s.length <= 12 ? s : `${s.slice(0, 6)}…${s.slice(-4)}`;
}

function rateOk(ws) {
  const now = Date.now();
  const bucket = rate.get(ws) || { ts: now, count: 0 };
  if (now - bucket.ts > RATE_LIMIT_WINDOW_MS) {
    bucket.ts = now;
    bucket.count = 0;
  }
  bucket.count += 1;
  rate.set(ws, bucket);
  return bucket.count <= RATE_LIMIT_MAX;
}

function onlineIds(excludeId) {
  const peers = [];
  clients.forEach((socket, id) => {
    if (id !== excludeId && socket.readyState === WebSocket.OPEN) {
      peers.push(id);
    }
  });
  return peers;
}

function send(ws, obj) {
  if (ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify(obj));
  }
}

wss.on('connection', (ws) => {
  ws.peerId = null;
  ws.isAlive = true;
  ws.on('pong', () => { ws.isAlive = true; });
  if (wss.clients.size > MAX_CLIENTS) {
    try { ws.close(1013, 'server_busy'); } catch (e) { /* ignore */ }
    return;
  }

  ws.on('message', (raw) => {
    if (!rateOk(ws)) {
      send(ws, { type: 'error', payload: 'rate_limited' });
      return;
    }
    let msg;
    try {
      const text = raw.toString();
      if (text.length > MAX_PAYLOAD) return;
      msg = JSON.parse(text);
    } catch (e) {
      send(ws, { type: 'error', payload: 'bad_json' });
      return;
    }
    if (!msg || typeof msg !== 'object') return;

    if (msg.type === 'ping') {
      ws.isAlive = true;
      if (ws.peerId) onlineSince.set(ws.peerId, Date.now());
      return;
    }

    if (msg.type === 'register') {
      const id = typeof msg.id === 'string' ? msg.id.trim() : '';
      if (!ID_RE.test(id)) {
        send(ws, { type: 'error', payload: 'invalid_id' });
        return;
      }
      const old = clients.get(id);
      if (old && old !== ws) {
        try { old.close(); } catch (e) { /* ignore */ }
      }
      ws.peerId = id;
      clients.set(id, ws);
      onlineSince.set(id, Date.now());
      send(ws, { type: 'registered', id });
      clients.forEach((c, cid) => {
        if (cid !== id && c.readyState === WebSocket.OPEN) {
          send(c, { type: 'peer_joined', id });
        }
      });
      return;
    }

    if (msg.type === 'get_peers') {
      const peers = onlineIds(ws.peerId);
      send(ws, { type: 'peers_list', peers });
      return;
    }

    if (msg.type === 'get_online') {
      if (ws.peerId) onlineSince.set(ws.peerId, Date.now());
      const peers = onlineIds(ws.peerId);
      const online = peers.map((id) => ({ id, since: onlineSince.get(id) || 0 }));
      send(ws, { type: 'online_list', peers, online, ts: Date.now() });
      return;
    }

    if (typeof msg.to !== 'string' || !ID_RE.test(msg.to)) {
      send(ws, { type: 'error', payload: 'invalid_target' });
      return;
    }
    if (!ws.peerId) {
      send(ws, { type: 'error', payload: 'not_registered' });
      return;
    }

    const target = clients.get(msg.to);
    if (target && target.readyState === WebSocket.OPEN) {
      const forwarded = Object.assign({}, msg, { from: ws.peerId });
      send(target, forwarded);
    } else {
      send(ws, { type: 'error', to: msg.to, from: ws.peerId, payload: 'peer_offline' });
    }
  });

  ws.on('close', () => {
    rate.delete(ws);
    if (ws.peerId && clients.get(ws.peerId) === ws) {
      clients.delete(ws.peerId);
      onlineSince.delete(ws.peerId);
      clients.forEach((c) => {
        send(c, { type: 'peer_left', id: ws.peerId });
      });
    }
  });

  ws.on('error', () => {
    rate.delete(ws);
  });
});

const heartbeat = setInterval(() => {
  wss.clients.forEach((ws) => {
    if (ws.isAlive === false) return ws.terminate();
    ws.isAlive = false;
    try { ws.ping(); } catch (e) { /* ignore */ }
  });
}, 30000);

wss.on('close', () => clearInterval(heartbeat));
console.log('Triger signaling server listening on port ' + PORT);
