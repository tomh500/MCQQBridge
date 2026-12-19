import unittest
from types import SimpleNamespace
from unittest.mock import AsyncMock

from mcqq.bot import QQBot
from mcqq.llm_transport import parse, request


class TransportTests(unittest.IsolatedAsyncioTestCase):
    def test_protocols(self):
        messages = [{"role": "system", "content": "intro"}, {"role": "user", "content": "hi"}]
        for protocol, path, response in [
            ("chat", "chat/completions", {"choices": [{"message": {"content": "ok"}}]}),
            ("openai", "responses", {"output": [{"type": "message", "content": [
                {"type": "output_text", "text": "ok"}]}]}),
            ("anthropic", "messages", {"content": [{"type": "text", "text": "ok"}]}),
        ]:
            cfg = dict(api_key="test", base_url="https://example.com/v1/", model="model",
                       protocol=protocol, cache_control=True, prompt_cache_key="stable")
            _, url, headers, body = request(cfg, messages, 500)
            self.assertEqual(url, "https://example.com/v1/" + path)
            self.assertEqual(parse(protocol, response), "ok")
            if protocol == "anthropic":
                self.assertEqual(headers["x-api-key"], "test")
                self.assertEqual(body["messages"], messages[1:])
                self.assertEqual(body["system"][0]["cache_control"]["type"], "ephemeral")
            else:
                self.assertEqual(body["prompt_cache_key"], "stable")
                self.assertEqual(body.get("messages", body.get("input")), messages)
        with self.assertLogs("mcqq.llm_transport") as logs:
            parse("anthropic", dict(response, usage=dict(input_tokens=4, cache_read_input_tokens=50,
                  cache_creation_input_tokens=6, output_tokens=3)))
        self.assertIn("input=60 cached=50 write=6 output=3", logs.output[0])

    async def test_generated_image_uses_temporary_upload(self):
        upload = AsyncMock(return_value={"file_info": "file"})
        post = AsyncMock()
        bot = SimpleNamespace(api=SimpleNamespace(_http=SimpleNamespace(request=upload), post_group_message=post))
        await QQBot.send_group_report_image(bot, "group", b"png", msg_id="message", sequence=2)
        self.assertEqual(upload.await_args.kwargs["json"]["file_data"], "cG5n")
        post.assert_awaited_once_with(group_openid="group", msg_type=7, media={"file_info": "file"},
                                      msg_id="message", msg_seq=2)
