// Two initial viewers and one late join on loopback; no credentials or graphical client required.
const bedrock = require('bedrock-protocol');
const assert = require('node:assert/strict');
const fixture = require('../../shared/test/hop-only.json').creatures[0];
const clip = name => fixture.animations.findIndex(c => c.trigger === name) + 1;
const viewers = [];
const expected = require('node:fs').readFileSync('plugins/LongNoseMonkey/studio-geyser.zip');

// Replace the protocol library's automatic acknowledgement with a real pack download.
function download(client, state) {
  const uuid = process.argv[3];
  const respond = (response_status, response_status_name, resourcepackids = []) =>
    client.write('resource_pack_client_response', { response_status, response_status_name, resourcepackids });
  client.removeAllListeners('resource_packs_info');
  client.once('resource_packs_info', ({ texture_packs }) => {
    // The Bedrock UUID field is two little-endian longs, while the library reads raw bytes.
    const wire = Buffer.from(uuid.replaceAll('-', ''), 'hex').swap64().toString('hex');
    const pack = texture_packs.find(p => p.uuid === uuid || p.uuid.replaceAll('-', '') === wire);
    if (!pack) console.log('Expected', uuid, expected.length, 'offers', texture_packs.map(p => [p.uuid, Number(p.size)]));
    assert.ok(pack, 'Studio pack advertised');
    respond('send_packs', 'sendpacks', [`${uuid}_${pack.version}`]);
  });
  client.once('resource_pack_data_info', ({ pack_id, chunk_count }) => {
    assert.ok(pack_id.startsWith(uuid));
    const chunks = [];
    const next = () => client.write('resource_pack_chunk_request', { pack_id, chunk_index: chunks.length });
    client.on('resource_pack_chunk_data', packet => {
      assert.equal(packet.chunk_index, chunks.length);
      chunks.push(packet.payload);
      if (chunks.length < chunk_count) return next();
      assert.ok(Buffer.concat(chunks).equals(expected), 'pack bytes must match the export');
      state.pack = true;
      respond('have_all_packs', 'haveallpacks');
    });
    next();
  });
  client.once('resource_pack_stack', () => {
    respond('completed', 'resourcepackstackfinished');
    client.queue('client_cache_status', { enabled: false });
    setTimeout(() => client.queue('request_chunk_radius', { chunk_radius: 4 }), 500);
  });
}
function connect(username, index) {
  const client = bedrock.createClient({ host: '127.0.0.1', port: Number(process.argv[2]), username,
    offline: true, skipPing: true, raknetBackend: 'raknet-native' });
  // Both offline fixtures otherwise have the same (zero) player number in Geyser.
  if (client.profile) client.profile.xuid = index + 1;
  else client.prependOnceListener('session', profile => { profile.xuid = index + 1; });
  const state = { username, properties: false, air: false, phase: false, bounce: false,
    attacks: new Set(), hurt: false, resumed: false, idle: false };
  download(client, state);
  client.on('play_sound', p => {
    if (p.name === 'chime.amethyst_block') state.chime = true;
  });
  client.on('spawn_particle_effect', p => {
    if (p.particle_name === 'minecraft:snowflake_particle') state.snow = true;
  });
  let id;
  const values = [];
  function read(packet, spawn) {
    for (const { index, value } of packet.properties.ints) values[index] = value;
    const [action, sequence, elapsed, movement, phase, air] = values;
    if (action === clip('petted')) {
      state.pet = sequence;
      if (spawn) state.late = elapsed;
      if (index === 0 && viewers.length === 2) connect('StudioLate', 2);
    }
    if (movement === 4 && air === 1) state.air = true;
    if (phase === 2) state.phase = true;
    if (action === clip('custom_bounce')) state.bounce = true;
    if (action === clip('attack')) {
      state.attacks.add(sequence);
      if (spawn && elapsed > 0) state.resumed = true;
    }
    if (action === clip('hurt') && state.attacks.size >= 2) state.hurt = true;
    if (state.hurt && !action && movement === 0 && !air) state.idle = true;
  }
  client.on('sync_entity_property', packet => {
    const data = JSON.stringify(packet);
    if (data.includes('studio:hopper') && data.includes('studio:action_sequence')) state.properties = true;
  });
  client.on('add_entity', packet => {
    if (packet.entity_type !== 'studio:hopper') return;
    id = String(packet.runtime_id);
    values.length = 0;
    read(packet, true);
    console.log(username, 'spawn snapshot', values.join(','));
  });
  client.on('set_entity_data', packet => {
    if (String(packet.runtime_entity_id) === id) read(packet, false);
  });
  client.on('error', err => console.warn(username, err.message));
  client.on('kick', packet => console.warn(username, 'kick', packet.message));
  viewers.push(state);
  client.once('spawn', () => {
    console.log(username, 'joined');
    // Let the first login finish initializing Geyser's locale cache before the second.
    if (!index) connect('StudioTwo', 1);
  });
}
connect('StudioOne', 0);
function finish() {
  console.log('Viewer results', JSON.stringify(viewers, (_, v) => v instanceof Set ? [...v] : v));
  assert.equal(viewers.length, 3);
  assert.ok(viewers[2].late > 0 && viewers[2].late < 120);
  for (const v of viewers) {
    assert.ok(v.pack && v.properties && v.phase && v.attacks.size === 2 && v.hurt && v.idle);
    if (v !== viewers[2]) assert.ok(v.air && v.bounce && v.snow && v.chime);
    assert.equal(v.pet, viewers[0].pet);
    assert.deepEqual(v.attacks, viewers[0].attacks);
  }
  assert.ok(viewers.some(v => v.resumed));
  console.log('VIEWERS_PASS');
  process.exit(0);
}
setInterval(() => { if (viewers.every(v => v.idle)) finish(); }, 100);
setTimeout(finish, 30000);
