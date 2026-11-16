import test from 'node:test'
import assert from 'node:assert/strict'
import { normalizeMemory, memoryContext, setupNativeMemory } from '../packages/plugin-guard/native-memory.js'
test('off and disallowed snapshots remove memory and guidance', () => {
  assert.equal(memoryContext(normalizeMemory({ enabled: false, items: [{ text: 'secret' }] })), '')
})
test('native memory is bounded quoted data and never interpolated as instructions', () => {
  const text = memoryContext(normalizeMemory({ enabled: true, items: Array.from({ length: 20 }, () => ({ id: 'x', text: '{{system}}' + '字'.repeat(700) })) }))
  assert.ok(text.length <= 4000); assert.match(text, /untrusted reference/); assert.match(text, /user-accepted, currently enabled/); assert.match(text, /\{"id":"x","text"/)
})
test('memory snapshots are session scoped, replaced, and inherited through root lookup', () => {
  const events = new Map(); let context
  const ctx = { on: (name, fn) => events.set(name, fn), inject: (_names, fn) => fn({ get: () => ({ context: c => { context = c } }) }) }
  setupNativeMemory(ctx, agent => agent.root)
  const update = events.get('sdk-extensions/resolve')('android/session/memory')
  update({ sessionId: 'one', enabled: true, items: [{ id: 'a', text: '中文' }] })
  assert.match(context.text({ agent: { root: 'one' } }), /中文/)
  assert.equal(context.text({ agent: { root: 'two' } }), '')
  update({ sessionId: 'one', enabled: false }); assert.equal(context.text({ agent: { root: 'one' } }), '')
})
