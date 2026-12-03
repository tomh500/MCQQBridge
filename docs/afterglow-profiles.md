# Afterglow 私聊人格与群友记忆

私聊发送当前一条消息和稳定的会话 ID。私聊上下文、向量索引和回写由 Afterglow 管理。QQ 桥持久化已创建人格名称和当前选择，切换人格也会切换会话 ID。

## 准备一个人格

每位目标成员使用单独的 Afterglow 实例和数据目录。管理员核对目标群与成员的 QQ 官方 OpenID 后，在私有连接 JSON 的 `persona_profiles` 中登记该实例。示例中的明文号码是可选的人工映射，必须由可信来源确认。

```json
{
  "persona_profiles": {
    "sample": {
      "group_openid": "REPLACE_WITH_GROUP_OPENID",
      "member_openid": "REPLACE_WITH_MEMBER_OPENID",
      "group_number": "654321",
      "qq_number": "123456",
      "base_url": "http://127.0.0.1:18010",
      "api_key": "REPLACE_WITH_THE_ISOLATED_INSTANCE_KEY"
    }
  }
}
```

目标实例启用 `MCQQ_MEMORY_IMPORT_ENABLED=true`，`FRIEND_UID` 设置为 `mcqq:` 加上 `[group_openid, member_openid]` 的紧凑 JSON UTF-8 SHA-256。计算函数为 `mcqq.afterglow_profiles.subject_uid`。默认私聊实例继续使用原先的身份和数据目录。

已授权的私聊用户可以发送以下命令。

- `/afterglow list` 显示当前与已导入的人格。
- `/afterglow switch sample` 切换到已创建的人格。`/afterglow switch default` 返回默认实例。
- `/afterglow create 123456from654321` 导入指定成员的个人摘要并切换。明文账号可以与已登记的 OpenID 混用。

`create` 会读取该群、该成员最近最多 1000 条个人摘要，分批发送给已登记的独立实例。Afterglow 重新生成向量，按稳定摘要 ID 写入。原始发言与其他群友的摘要不在导入范围内。重试完成前，QQ 桥保留原有的人格选择。摘要可以提供过去的兴趣和行为依据，语气和原话的依据仍取决于该实例另行导入的聊天样本。
