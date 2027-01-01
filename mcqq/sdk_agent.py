"""Bounded SDK runs using the existing authorized, metered gateway."""
import json
from datetime import datetime

from agents import Agent, Model, ModelResponse, Runner, RunConfig, Usage, function_tool
from openai.types.responses import ResponseFunctionToolCall, ResponseOutputMessage, ResponseOutputText

from .feature_policy import ZONE
from .llm_context import request_scope


@function_tool
def clock() -> str:
    """返回当前北京时间。"""
    return datetime.now(ZONE).isoformat()


class GatewayModel(Model):
    def __init__(self, ai, limit, visual):
        self.ai, self.limit, self.visual = ai, limit, visual

    async def stream_response(self, *args, **kwargs):
        raise NotImplementedError("Group turns are non-streaming")

    async def get_response(self, system_instructions, input, *args, **kwargs):
        messages = [{"role": "system", "content": system_instructions}]
        followup = False
        for item in input:
            if item.get("type") == "function_call_output":
                followup = True
                messages.append({"role":"user", "content":"北京时间 " + str(item["output"]) + "，请直接回答。"})
            elif item.get("type") == "function_call":
                messages.append({"role":"assistant", "content":'{"tool":"clock"}'})
            else:
                messages.append({"role":item["role"], "content":item["content"]})
        with request_scope(**({"task":"tool_result"} if followup else {})):
            answer = await self.ai.complete(messages, max_tokens=self.limit)
        if not self.visual and answer.lstrip().startswith("{"):
            try:
                action = json.loads(answer)
            except ValueError:
                action = None
            if isinstance(action, dict) and "tool" in action:
                if action == {"tool":"clock"} and not followup and self.clock_allowed:
                    call = ResponseFunctionToolCall(name="clock", arguments="{}", call_id="clock_1", type="function_call")
                    return ModelResponse(output=[call], usage=Usage(requests=1), response_id=None)
                answer = "该工具未获授权。"
        output = ResponseOutputMessage(id="reply", type="message", status="completed", role="assistant",
            content=[ResponseOutputText(type="output_text", text=answer, annotations=[])])
        return ModelResponse(output=[output], usage=Usage(requests=1), response_id=None)


async def run_turn(ai, messages, limit, visual, allow_clock):
    model = GatewayModel(ai, limit, visual)
    model.clock_allowed = allow_clock
    agent = Agent(name="GroupAgent", instructions=messages[0]["content"], model=model,
                  tools=[clock] if allow_clock else [])
    result = await Runner.run(agent, messages[1:], max_turns=2,
        run_config=RunConfig(tracing_disabled=True, trace_include_sensitive_data=False))
    return result.final_output
