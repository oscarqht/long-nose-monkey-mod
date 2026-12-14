// Mineflayer bot (as MCAI bots connect: loopback, offline, older protocol via ViaProxy) stays
// connected for N seconds, receives no resource pack, and sees monkeys as plain wolves.
// usage: NODE_PATH=<node_modules with mineflayer> node bot-check.cjs host port version seconds
const mineflayer = require('mineflayer');
const [host, port, version, secs = '30'] = process.argv.slice(2);
const bot = mineflayer.createBot({ host, port: Number(port), version, username: 'LNM_BotCheck', auth: 'offline', physicsEnabled: process.env.PHYSICS === '1' });
let pack = false;
bot._client.on('resource_pack_send', () => { pack = true; });
bot._client.on('add_resource_pack', () => { pack = true; });
bot.on('spawn', () => console.log('spawned at', bot.entity.position.toString()));
bot.on('kicked', (r) => console.log('KICKED', JSON.stringify(r)));
bot.on('error', (e) => console.log('error', e.message));
setTimeout(() => {
  const near = Object.values(bot.entities).filter((e) => e !== bot.entity);
  const kinds = {};
  for (const e of near) kinds[e.name] = (kinds[e.name] || 0) + 1;
  console.log(JSON.stringify({ connected: !!bot.entity && bot._client.state === 'play', resourcePackOffered: pack, entities: kinds }));
  bot.quit(); setTimeout(() => process.exit(0), 500);
}, Number(secs) * 1000);
