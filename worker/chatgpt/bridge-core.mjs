import { createCipheriv, createDecipheriv, randomBytes } from 'node:crypto';

export function prepareInput(messages, limit) {
  if (!Array.isArray(messages) || !Number.isInteger(limit) || limit < 1) throw new Error('invalid_request');
  const instructions = [];
  const input = [];
  for (const message of messages) {
    if (!message || (!Array.isArray(message.content) && typeof message.content !== 'string') || !['system', 'developer', 'user', 'assistant'].includes(message.role)) {
      throw new Error('invalid_request');
    }
    if (message.role === 'system') instructions.push(message.content);
    else input.push({ role: message.role, content: message.content });
  }
  instructions.push(`请在约 ${limit} 个输出 token 内完整作答。`);
  return { instructions: instructions.join('\n\n'), input, maxOutputTokens: limit };
}

export function chooseModel(models, requested, options = {}) {
  if (requested === 'auto-sol') {
    const sol = models.filter(model => /sol/i.test(`${model.slug} ${model.displayName}`));
    const selected = sol.find(model => /6[._-]?2/.test(`${model.slug} ${model.displayName}`))
      ?? sol.find(model => /6[._-]?1/.test(`${model.slug} ${model.displayName}`)) ?? sol[0];
    if (!selected) throw new Error('model_selection_required');
    return selected.slug;
  }
  if (requested && !requested.startsWith('auto-')) {
    if (models.some(model => model.slug === requested)) return requested;
    throw new Error('model_not_found');
  }
  if (requested === 'auto-luna') {
    const lunar = models.filter(model => /luna/i.test(`${model.slug} ${model.displayName}`));
    const selected = lunar.find(model => /(?:gpt[- ]?6[- ]|\b6\b)/i.test(model.slug)) ?? lunar[0];
    if (!selected) throw new Error('model_selection_required');
    return selected.slug;
  }
  const found = models.find(model => /instant/i.test(`${model.slug} ${model.displayName}`));
  if (found && (requested === 'auto-instant' || options.instantUnmetered)) return found.slug;
  if (requested === 'auto-chat') {
    const sol = models.filter(model => /6[._-]?2/.test(`${model.slug} ${model.displayName}`) && /sol/i.test(`${model.slug} ${model.displayName}`));
    const selected = sol.find(model => /nano/i.test(model.slug)) ?? sol.find(model => /mini/i.test(model.slug)) ?? sol[0];
    if (selected) return selected.slug;
  }
  if (!found) throw new Error('model_selection_required');
  throw new Error('model_selection_required');
}

export function encryptionProvider(available, getKey, id = 'mcqq-linux-secret-service-aes256gcm-v1') {
  return {
    id,
    isAvailable: available,
    async encrypt(plaintext) {
      const key = await getKey(true);
      const nonce = randomBytes(12);
      const cipher = createCipheriv('aes-256-gcm', key, nonce);
      const ciphertext = Buffer.concat([cipher.update(plaintext, 'utf8'), cipher.final()]);
      return Buffer.concat([nonce, cipher.getAuthTag(), ciphertext]);
    },
    async decrypt(ciphertext) {
      const raw = Buffer.from(ciphertext);
      if (raw.length < 28) throw new Error('storage_encryption_unavailable');
      const key = await getKey(false);
      const decipher = createDecipheriv('aes-256-gcm', key, raw.subarray(0, 12));
      decipher.setAuthTag(raw.subarray(12, 28));
      return Buffer.concat([decipher.update(raw.subarray(28)), decipher.final()]).toString('utf8');
    },
  };
}
