import { createInterface } from 'node:readline';
import { dirname, join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { spawn } from 'node:child_process';
import { encryptionProvider, prepareInput, chooseModel } from './bridge-core.mjs';

const directory = dirname(fileURLToPath(import.meta.url));
// sdk.mjs is built locally from the pinned official OpenAI DevKit, with its
// production dependencies bundled. It is not copied into the public repository.
const { createChatGPT, EnvHttpProxyAgent, setGlobalDispatcher } = await import(pathToFileURL(join(directory, 'sdk.mjs')));
setGlobalDispatcher(new EnvHttpProxyAgent());

function keyring(action) {
  return new Promise((resolve, reject) => {
    const process = spawn('/usr/bin/python3', [join(directory, 'keyring.py'), action], { stdio: ['ignore', 'pipe', 'ignore'] });
    const chunks = [];
    const timeout = setTimeout(() => { process.kill(); reject(new Error('storage_encryption_unavailable')); }, 15000);
    process.stdout.on('data', chunk => chunks.push(chunk));
    process.once('error', () => { clearTimeout(timeout); reject(new Error('storage_encryption_unavailable')); });
    process.once('close', code => {
      clearTimeout(timeout);
      if (code !== 0) reject(new Error('storage_encryption_unavailable'));
      else resolve(Buffer.concat(chunks).toString().trim());
    });
  });
}

let pendingLogin;
let loginFailure;
let pendingUrl;
let deliverUrl;
let rejectUrl;
let modelCatalog;
const credentialEncryption = encryptionProvider(
  async () => { try { return await keyring('available') === 'available'; } catch { return false; } },
  async create => Buffer.from(await keyring(create ? 'create' : 'read'), 'base64'),
  process.env.CREDENTIALS_DIRECTORY ? 'mcqq-systemd-user-aes256gcm-v1' : 'mcqq-linux-secret-service-aes256gcm-v1',
);
const client = createChatGPT({
  appName: 'MCQQBridge', appId: 'top.luotiany1.mcqqbridge', redirectPort: 18784,
  storageDir: process.env.MCQQ_CHATGPT_STORAGE,
  credentialEncryption,
  openBrowser(url) {
    if (new URL(url).origin !== 'https://auth.openai.com') throw new Error('invalid_authorization_origin');
    pendingUrl = url;
    deliverUrl?.({ authorization_url: url, callback_port: 18784 });
  },
});

async function status() {
  const state = await client.getSession();
  return loginFailure ? { ...state, error: { code: loginFailure } } : state;
}

async function handle(request) {
  switch (request.operation) {
    case 'status': return status();
    case 'login': {
      const current = await status();
      if (current.status === 'connected' && current.sharing) return { connected: true };
      if (pendingLogin) {
        if (pendingUrl) return { authorization_url: pendingUrl, callback_port: 18784 };
        throw new Error('connection_busy');
      }
      loginFailure = undefined;
      pendingUrl = undefined;
      const ready = new Promise((resolve, reject) => { deliverUrl = resolve; rejectUrl = reject; });
      pendingLogin = client.signIn({ label: 'MCQQBridge owner' });
      pendingLogin.then(() => { modelCatalog = undefined; }, error => {
        loginFailure = /^[a-z0-9_]+$/.test(error.code ?? '') ? error.code : 'sign_in_required';
        rejectUrl?.(new Error(loginFailure));
      }).finally(() => { pendingLogin = undefined; pendingUrl = undefined; deliverUrl = undefined; rejectUrl = undefined; });
      return ready;
    }
    case 'cancel-login': client.cancelSignIn(); return { cancelled: true };
    case 'logout': modelCatalog = undefined; return client.disconnect().then(() => ({ disconnected: true }));
    case 'models': return client.listModels();
    case 'complete': {
      const state = await status();
      if (state.status !== 'connected') throw new Error(state.status === 'reauth_required' ? 'reauth_required' : 'sign_in_required');
      if (!state.sharing) throw new Error('sharing_not_enabled');
      modelCatalog ??= await client.listModels();
      const model = chooseModel(modelCatalog, request.model, { instantUnmetered: request.instant_unmetered });
      const prepared = prepareInput(request.messages, request.max_tokens);
      const instant = /instant/i.test(`${model} ${modelCatalog.find(item => item.slug === model)?.displayName}`);
      const result = await client.streamResponse({ ...prepared, model, ...(instant ? {} : { reasoningEffort: request.effort ?? 'low' }) });
      return { ...result, model };
    }
    default: throw new Error('invalid_request');
  }
}

const lines = createInterface({ input: process.stdin, crlfDelay: Infinity });
lines.on('line', async line => {
  let request;
  try {
    if (Buffer.byteLength(line) > 8 * 1024 * 1024) throw new Error('invalid_request');
    request = JSON.parse(line);
    const result = await handle(request);
    process.stdout.write(JSON.stringify({ id: request.id, result }) + '\n');
  } catch (error) {
    const candidate = error.code ?? error.message;
    const code = typeof candidate === 'string' && /^[a-z0-9_]{1,149}$/.test(candidate) ? candidate : 'worker_unavailable';
    process.stdout.write(JSON.stringify({ id: request?.id, error: { code } }) + '\n');
  }
});
lines.on('close', () => { client.cancelSignIn(); process.exit(0); });
