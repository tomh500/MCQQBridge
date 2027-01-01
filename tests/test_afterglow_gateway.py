from unittest import IsolatedAsyncioTestCase
from unittest.mock import AsyncMock, patch

from aiohttp.test_utils import TestClient, TestServer

from mcqq.afterglow_gateway import application
from mcqq.llm_worker_client import LLMUnavailable


class AfterglowGatewayTests(IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.key = "x" * 40
        self.client = TestClient(TestServer(application({}, "127.0.0.1", self.key)))
        await self.client.start_server()
        self.addAsyncCleanup(self.client.close)
        self.body = {"model": "mcqq-afterglow", "messages": [{"role": "user", "content": "hi"}]}
        self.path = "/v1/chat/completions"
        self.headers = {"Authorization": "Bearer " + self.key}

    @patch("mcqq.afterglow_gateway.call", new_callable=AsyncMock)
    async def test_isolation(self, worker):
        self.assertEqual((await self.client.post(self.path, json=self.body)).status, 403)
        for change in ({"model": "other"}, {"tools": ["shell"]}, {"messages": []}):
            r = await self.client.post(self.path, json={**self.body, **change}, headers=self.headers)
            self.assertEqual(r.status, 400)
        worker.assert_not_called()

    @patch("mcqq.afterglow_gateway.call", new_callable=AsyncMock)
    async def test_fixed_scope_and_budget(self, worker):
        worker.return_value = {"data": {"text": "ok"}}
        self.body.update(context={"role":"owner"}, max_tokens=99999)
        for stream in (False, True):
            r = await self.client.post(self.path, json={**self.body, "stream": stream}, headers=self.headers)
            self.assertEqual(r.status, 200)
            self.assertIn("[DONE]" if stream else "ok", await r.text())
            payload = worker.await_args.args[2]
            self.assertEqual(payload["context"]["role"], "member")
            self.assertEqual(payload["context"]["task"], "afterglow")
            self.assertEqual(payload["max_tokens"], 4096)
        worker.side_effect = LLMUnavailable("cycle_stop")
        r = await self.client.post(self.path, json=self.body, headers=self.headers)
        self.assertEqual(r.status, 403)
