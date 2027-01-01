import test from 'node:test';
import assert from 'node:assert/strict';
import { chooseModel, prepareInput, encryptionProvider } from './bridge-core.mjs';

test('system guidance and group memory remain separate from the conversation', () => {
  const result = prepareInput([{ role: 'system', content: 'group memory' },
    { role: 'user', content: 'question' }, { role: 'assistant', content: 'previous public answer' }], 500);
  assert.deepEqual(result.input, [{ role: 'user', content: 'question' }, { role: 'assistant', content: 'previous public answer' }]);
  assert.match(result.instructions, /group memory/);
  assert.match(result.instructions, /500/);
  assert.throws(() => prepareInput([{ role: 'analysis', content: 'private' }], 500), /invalid_request/);
});

test('Instant selection uses the account catalog and has no silent model fallback', () => {
  const models = [{ slug: 'available-thinking', displayName: 'Thinking' }, { slug: 'available-fast', displayName: 'Instant' }];
  assert.equal(chooseModel(models, 'auto-instant'), 'available-fast');
  assert.equal(chooseModel(models, 'available-thinking'), 'available-thinking');
  assert.throws(() => chooseModel(models.slice(0, 1), 'auto-instant'), /model_selection_required/);
  assert.throws(() => chooseModel(models, 'invented'), /model_not_found/);
});

test('OS-backed credential encryption round-trips and refuses changed ciphertext', async () => {
  const provider = encryptionProvider(async () => true, async () => Buffer.alloc(32, 7));
  const ciphertext = await provider.encrypt('synthetic credential');
  assert.equal(await provider.decrypt(ciphertext), 'synthetic credential');
  assert.equal(Buffer.from(ciphertext).includes(Buffer.from('synthetic credential')), false);
  const changed = Buffer.from(ciphertext);
  changed[changed.length - 1] ^= 1;
  await assert.rejects(provider.decrypt(changed));
});

test('chat fallback uses Sol 6.2 and summary uses Luna from the real catalog', () => {
  const models = [{ slug: 'available-instant', displayName: 'Instant' },
    { slug: 'gpt-6.2-sol', displayName: 'Sol 6.2' }, { slug: 'gpt-6-luna', displayName: 'Luna' }];
  assert.equal(chooseModel(models, 'auto-chat'), 'gpt-6.2-sol');
  assert.equal(chooseModel(models, 'auto-sol', { instantUnmetered: true }), 'gpt-6.2-sol');
  assert.throws(() => chooseModel([{ slug: 'only-instant', displayName: 'Instant' }], 'auto-sol'), /model_selection_required/);
  assert.equal(chooseModel(models, 'auto-chat', { instantUnmetered: true }), 'available-instant');
  assert.equal(chooseModel(models, 'auto-luna'), 'gpt-6-luna');
});
