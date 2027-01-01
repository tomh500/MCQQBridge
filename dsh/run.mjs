import { createInterface } from 'node:readline'
import { Context } from '@deepseek-ai/cordis'
import AgentRegistry from '@deepseek-ai/dsh-agent'
import AgentLoop from '@deepseek-ai/dsh-agent-loop'
import SessionProjectionRegistry from '@deepseek-ai/dsh-session-projection'
import LlmRuntime, { createUserMessage, LlmAdapter } from '@deepseek-ai/dsh-llm'
import SessionStore from '@deepseek-ai/dsh-session-store'
import SessionData from '@deepseek-ai/dsh-session-data-persisted'
import SystemPrompt from '@deepseek-ai/dsh-system-prompt'
import ToolRuntime, { defineTool } from '@deepseek-ai/dsh-tools'
import * as Native from '@deepseek-ai/dsh-tool-registry-native'

const input = createInterface({ input: process.stdin, crlfDelay: Infinity })
const lines = input[Symbol.asyncIterator]()
const read = async () => JSON.parse((await lines.next()).value)
const send = data => process.stdout.write(JSON.stringify(data) + '\n')
const { mode, prompt } = await read()
let observed
let steps = 0

class Gateway extends LlmAdapter {
  async resolveModel(provider, model) {
    return { provider, id: model, name: model }
  }

  async *stream() {
    if (++steps > 2 || (steps === 2 && !observed)) throw Error('Unexpected continuation')
    send({ type: 'generate', observed })
    let { text } = await read()
    if (mode !== 'plain' && text.trimStart().startsWith('{')) {
      let action
      try { action = JSON.parse(text) } catch {}
      if (action && Object.hasOwn(action, 'tool')) {
        if (mode === 'clock' && steps === 1 && action.tool === 'clock' && Object.keys(action).length === 1) {
          const id = 'clock_1', name = 'clock'
          yield { type: 'block-start', index: 0, blockType: 'tool-call' }
          yield { type: 'tool-call-delta', index: 0, id, name, argumentsDelta: '{}' }
          yield { type: 'block-end', index: 0, block: { type: 'tool-call', id, name, arguments: '{}' } }
          yield { type: 'finish', reason: { kind: 'tool-calls' } }
          return
        }
        text = '该工具未获授权。'
      }
    }
    yield { type: 'block-start', index: 0, blockType: 'text' }
    yield { type: 'text-delta', index: 0, text }
    yield { type: 'block-end', index: 0, block: { type: 'text', text } }

    yield { type: 'finish', reason: { kind: 'stop' } }
  }
}

const ctx = new Context()
try {
  for (const plugin of [LlmRuntime, SessionStore, SessionData, SessionProjectionRegistry,
                        SystemPrompt, ToolRuntime, Native, AgentRegistry]) await ctx.plugin(plugin)
  await ctx.plugin(AgentLoop, {})
  ctx.llm.registerAdapter(['mcqq'], new Gateway())
  if (mode === 'clock') ctx.tools.register(defineTool({
    name: 'clock', description: '北京时间', parameters: {},
    output: { schema: { type: 'string' }, render: (_, text) => [{ type: 'text', text }] },
    async execute() {
      observed = new Date(Date.now() + 8 * 3600000).toISOString().replace('Z', '+08:00')
      return observed
    }
  }))
  const { agent } = await ctx.agents.create({
    sessionId: crypto.randomUUID(), agentOptions: { provider: 'mcqq', model: 'gateway' }, meta: {}
  })
  const idle = new Promise(resolve => {
    const off = ctx.on('agent/status', ({ agent: subject, status }) => {
      if (subject === agent && status === 'idle') {
        off()
        resolve()
      }
    })
  })
  agent.followup(createUserMessage({ content: [{ type: 'text', text: prompt }], source: { kind: 'user' } }))
  await idle
  const events = agent.session.snapshotEvents()
  const end = events.findLast(e => e.type === 'turn/end')
  const answer = events.findLast(e => e.type === 'assistant/message')?.data.message.content[0]?.text
  if (end?.data.reason.kind !== 'completed') throw Error('Incomplete turn')
  if (typeof answer !== 'string') throw Error('Turn failed')
  send({ type: 'done', text: answer })
} finally {
  input.close()
  await ctx.fiber.dispose()
}
