// A headless player for the multiplayer server test (server_multiplayer.py). It joins as an offline-mode vanilla
// 1.21.1 client through mineflayer, keeps no world of its own (Chunks3 sends cubes as custom payloads), and stands
// wherever the server puts it, sending its position every tick the way a still client does.
//
// Reads one command per line on stdin and answers each with one JSON line on stdout:
//   status            -> {pos, health, dim, spawned, deaths, ready}
//   has <cx> <cy> <cz> -> whether the client holds that cube now (sent and not unloaded since)
//   step <dx> <dz>    -> moves by a small horizontal step (as walking would)
//   quit              -> leaves the server
// Events (join, death, kick, end) are printed as they happen with an "ev" field.
const mineflayer = require('mineflayer')

const [host, port, name] = process.argv.slice(2)
const out = obj => process.stdout.write(JSON.stringify(obj) + '\n')
const bot = mineflayer.createBot({ host, port: Number(port), username: name, version: '1.21.1', auth: 'offline',
  physicsEnabled: false, hideErrors: true, respawn: true })

let spawned = false, deaths = 0, ready = false, ended = false
const cubes = new Set()

function varint (buf, at) {
  let value = 0, shift = 0, b
  do {
    b = buf[at.i++]
    value |= (b & 0x7f) << shift
    shift += 7
  } while (b & 0x80)
  return value | 0
}

bot._client.on('custom_payload', p => {
  if (p.channel === 'chunks3:cube_data') {
    const at = { i: 0 }
    const x = varint(p.data, at), y = varint(p.data, at), z = varint(p.data, at)
    cubes.add(`${x},${y},${z}`)
  } else if (p.channel === 'chunks3:cube_unload') {
    // A long array of Chunks3 CubeKey.pack keys: x and z in 22 bits each, y in 20, all signed.
    const at = { i: 0 }
    const count = varint(p.data, at)
    for (let n = 0; n < count; n++) {
      const key = p.data.readBigInt64BE(at.i)
      at.i += 8
      const signed = (value, bits) => Number(BigInt.asIntN(bits, value))
      const x = signed(key >> 42n, 22), z = signed(key >> 20n, 22), y = signed(key, 20)
      cubes.delete(`${x},${y},${z}`)
    }
  } else if (p.channel === 'axismundi:spawn_ready') {
    ready = true
  }
})

// A respawn starts a fresh stream of cubes (the Chunks3 client drops every cube it has, see CubicClient.respawn), and
// the server sends no unloads for the old ones: drop them too, or a check could pass on cubes from before the death.
bot._client.on('respawn', () => cubes.clear())

// Physics is off, so mineflayer sends nothing on its own: send the position every tick (onGround, as a client
// standing still would), which also lets the server run its per-move checks such as portals.
setInterval(() => {
  if (!spawned || ended || bot._client.state !== 'play' || !bot.entity) return
  const p = bot.entity.position
  bot._client.write('position', { x: p.x, y: p.y, z: p.z, onGround: true, flags: { onGround: true } })
}, 50)

bot.on('spawn', () => { spawned = true; out({ ev: 'spawn', pos: bot.entity.position }) })
bot.on('death', () => { deaths++; out({ ev: 'death' }) })
bot.on('kicked', reason => out({ ev: 'kicked', reason: typeof reason === 'string' ? reason : JSON.stringify(reason) }))
bot.on('error', e => out({ ev: 'error', message: e.message }))
bot.on('end', reason => { ended = true; out({ ev: 'end', reason }); setTimeout(() => process.exit(0), 200) })

require('readline').createInterface({ input: process.stdin }).on('line', line => {
  const [cmd, ...args] = line.trim().split(/\s+/)
  const p = bot.entity ? bot.entity.position : null
  if (cmd === 'status') {
    out({ pos: p && { x: p.x, y: p.y, z: p.z }, health: bot.health, dim: bot.game && bot.game.dimension,
      spawned, deaths, ready, ended })
  } else if (cmd === 'has') {
    out({ has: cubes.has(args.join(',')) })
  } else if (cmd === 'step') {
    if (p) bot.entity.position = p.offset(Number(args[0]), 0, Number(args[1]))
    out({ ok: !!p })
  } else if (cmd === 'quit') {
    out({ ok: true }); bot.quit()
  } else {
    out({ error: 'unknown ' + cmd })
  }
})
