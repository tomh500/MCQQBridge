# 后续架构拆分

- [ ] 从 MCQQBridge 中剥离通用 QQBot 框架，按以下拓扑维护：

```text
C++Master 总代
└─ QQBot 框架 → pyqqbot（WebSocket）
   ├─ MCQQ 桥
   ├─ 其他平级功能
   └─ 插件
```

MCQQ 桥作为与其他功能平级的模块，不再承载通用机器人框架。迁移时保留现有配置、群身份、数据和功能；具体协议、仓库与发布安排后续确定。本次仅登记 TODO，不执行架构迁移。
