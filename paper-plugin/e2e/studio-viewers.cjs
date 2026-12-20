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
  // Links use unique IDs, while positions and incremental properties use runtime IDs.
  const byUnique = new Map(), byRuntime = new Map();
  state.studio = {};
  state.monkey = {};
  client.on('set_entity_link', ({ link }) => {
    const parent = byUnique.get(String(link.ridden_entity_id));
    const child = byUnique.get(String(link.rider_entity_id));
    if (!parent || parent.family !== child?.family) return;
    const family = parent.family;
    if (link.type) {
      assert.notEqual(parent.id, child.id);
      if (family.parent) assert.deepEqual([parent.id, child.id], [family.parent, family.child]);
      family.parent = parent.id;
      family.child = child.id;
    } else if (family.parent === parent.id && family.child === child.id) family.released = true;
  });
  function moved(packet) {
    const mob = byRuntime.get(String(packet.runtime_entity_id));
    if (!mob || mob.id !== mob.family.parent || mob.family.released) return;
    const y = packet.position?.y ?? packet.y;
    if (y >= 104.9) mob.family.canopy = true;
    if (mob.family.canopy && y < 100.5) mob.family.returned = true;
  }
  client.on('move_entity', moved);
  client.on('move_entity_delta', moved);
  client.on('add_entity', packet => {
    if (packet.entity_type === 'minecraft:wolf') console.warn(username, 'unmapped wolf', String(packet.unique_id));
    if (packet.entity_type === 'studio:climber' || packet.entity_type === 'longnosemonkey:long_nose_monkey') {
      const family = packet.entity_type === 'studio:climber' ? state.studio : state.monkey;
      const mob = { id: String(packet.runtime_id), family, props: [] };
      for (const { index, value } of packet.properties.ints) mob.props[index] = value;
      byUnique.set(String(packet.unique_id), mob);
      byRuntime.set(mob.id, mob);
      console.log(username, packet.entity_type, 'spawn', String(packet.unique_id), mob.id);
    }
    if (packet.entity_type !== 'studio:hopper') return;
    id = String(packet.runtime_id);
    values.length = 0;
    read(packet, true);
    console.log(username, 'spawn snapshot', values.join(','));
  });
  client.on('set_entity_data', packet => {
    const entity = String(packet.runtime_entity_id);
    if (entity === id) read(packet, false);
    const mob = byRuntime.get(entity);
    if (!mob || mob.family !== state.studio) return;
    for (const { index, value } of packet.properties.ints) mob.props[index] = value;
    const { family, props } = mob;
    if (entity !== family.parent || family.released) return;
    if (props[3] === 7) family.climbing = true;
    if (family.climbing && props[3] === 0 && props[5] === 0) family.rested = true;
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
    for (const family of [v.studio, v.monkey]) {
      assert.ok(family.parent && family.child && family.canopy && family.returned && family.released,
        'same linked parent climbed to canopy, returned to ground and released rider');
    }
    assert.ok(v.studio.climbing && v.studio.rested, 'climb then canopy idle');
    assert.equal(v.pet, viewers[0].pet);
    assert.deepEqual(v.attacks, viewers[0].attacks);
  }
  assert.ok(viewers.some(v => v.resumed));
  console.log('VIEWERS_PASS');
  process.exit(0);
}
setInterval(() => { if (viewers.every(v => v.idle && v.studio.released && v.monkey.released)) finish(); }, 100);
setTimeout(finish, 40000);
