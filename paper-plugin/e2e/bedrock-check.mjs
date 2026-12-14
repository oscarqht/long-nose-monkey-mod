// Headless Bedrock client (bedrock-protocol, offline login) for the sandbox: downloads the resource
// packs Geyser offers, checks the monkey pack's SHA-256, and logs the custom entity registration and
// AddEntity packets. Usage: NODE_PATH=<dir with bedrock-protocol> node bedrock-check.mjs host port mcpack [seconds]
import { createRequire } from 'node:module';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
const require = createRequire(process.env.NODE_PATH + '/');
const bedrock = require('bedrock-protocol');
const [host, port, mcpack, secs = '25'] = process.argv.slice(2);
const expectedSha = createHash('sha256').update(readFileSync(mcpack)).digest('hex');
const log = (...a) => console.log(new Date().toISOString().slice(11, 23), ...a);
const result = { packOffered: false, packDownloaded: false, packSha256Match: false, entityIdRegistered: false, collarPropertySynced: false, monkeysAdded: [] };
const client = bedrock.createClient({ host, port: Number(port), username: 'BedrockTester', offline: true, skipPing: true, raknetBackend: process.env.RAKNET || 'raknet-native' });
client.removeAllListeners('resource_packs_info');
client.removeAllListeners('resource_pack_stack');
const MONKEY_PACK = '6f0b8a3e-2b9c-4c55-9a7d-1d6e4b2f7a10'; // other packs (Geyser's own) are reported as cached
const packs = new Map();
const queue = []; let busy = false;
// one chunk request in flight at a time (the pure-JS RakNet client reorders large parallel frames)
const next = () => { const r = queue.shift(); busy = !!r; if (r) client.write('resource_pack_chunk_request', r); };
// bedrock-protocol decodes the UUID type with each 8-byte half reversed; restore the real UUID.
const realUuid = (u) => { const h = String(u).replace(/-/g, ''); const r = (x) => x.match(/../g).reverse().join(''); const x = r(h.slice(0, 16)) + r(h.slice(16));
  return `${x.slice(0, 8)}-${x.slice(8, 12)}-${x.slice(12, 16)}-${x.slice(16, 20)}-${x.slice(20)}`; };
client.on('resource_packs_info', (p) => {
  const list = p.texture_packs || p.resource_packs || [];
  for (const pack of list) {
    log('ResourcePacksInfo pack', realUuid(pack.uuid), pack.version, 'size', String(pack.size));
    if (Number(pack.size) === readFileSync(mcpack).length) result.packOffered = true;
  }
  client.write('resource_pack_client_response', { response_status: 'send_packs', response_status_name: '', resourcepackids: list.filter((x) => realUuid(x.uuid) === MONKEY_PACK).map((x) => `${realUuid(x.uuid)}_${x.version}`) });
});
client.on('resource_pack_data_info', (p) => {
  packs.set(p.pack_id, { chunks: [], count: p.chunk_count, size: Number(p.size) });
  queue.push(...Array.from({ length: p.chunk_count }, (_, i) => ({ pack_id: p.pack_id, chunk_index: i })));
  if (!busy) next();
});
client.on('resource_pack_chunk_data', (p) => {
  const pack = packs.get(p.pack_id);
  pack.chunks[p.chunk_index] = p.payload;
  next();
  if (pack.chunks.filter(Boolean).length === pack.count) {
    const sha = createHash('sha256').update(Buffer.concat(pack.chunks)).digest('hex');
    log('downloaded pack', p.pack_id, pack.size, 'bytes sha256', sha);
    if (sha === expectedSha) { result.packDownloaded = true; result.packSha256Match = true; log('monkey pack sha256 matches longnosemonkey-bedrock.mcpack'); }
    if ([...packs.values()].every((x) => x.chunks.filter(Boolean).length === x.count)) {
      client.write('resource_pack_client_response', { response_status: 'have_all_packs', response_status_name: '', resourcepackids: [] });
    }
  }
});
client.on('resource_pack_stack', () => client.write('resource_pack_client_response', { response_status: 'completed', response_status_name: '', resourcepackids: [] }));
client.on('available_entity_identifiers', (p) => {
  const ids = JSON.stringify(p.nbt);
  result.entityIdRegistered = ids.includes('longnosemonkey:long_nose_monkey');
  log('AvailableEntityIdentifiers contains longnosemonkey:long_nose_monkey =', result.entityIdRegistered);
});
client.on('sync_entity_property', (p) => {
  const s = JSON.stringify(p);
  if (s.includes('longnosemonkey')) { result.collarPropertySynced = true; log('SyncEntityProperty', s.slice(0, 300)); }
});
client.on('add_entity', (p) => {
  if (String(p.entity_type).startsWith('longnosemonkey')) {
    const entry = { type: p.entity_type, runtimeId: String(p.runtime_id), pos: p.position, properties: p.properties };
    result.monkeysAdded.push(entry);
    log('AddEntity', JSON.stringify(entry));
  } else if (p.entity_type === 'minecraft:wolf') log('AddEntity plain wolf', String(p.runtime_id));
});
client.on('spawn', () => log('spawned in world as BedrockTester'));
client.on('kick', (r) => log('kicked', JSON.stringify(r)));
client.on('error', (e) => log('error', e.message));
setTimeout(() => { log('RESULT', JSON.stringify(result, null, 1)); client.close(); process.exit(0); }, Number(secs) * 1000);
