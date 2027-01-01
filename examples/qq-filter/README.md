# QQ 群词库示例

四个文件共用一个虚构词，方便对照格式。全部加载时，同一个词按最高级别 A 类处理。请在私有目录中按需填写各级词库，保留线上已有配置。

| 文件 | 用途 |
| --- | --- |
| [chat-alerts.yml](chat-alerts.yml) | 黄线关键词放在 `words`，`groups` 填群别名。 |
| [data/qq-red.txt](data/qq-red.txt) | 普通红线，多字按归一化拼音匹配，单字按原字匹配。 |
| [data/qq-direct.txt](data/qq-direct.txt) | 原文连续出现词条时直接提醒群管理负责人。 |
| [data/qq-a.txt](data/qq-a.txt) | 原文连续出现词条时尝试撤回，并通知负责人复核。 |

TXT 使用 UTF-8，每行一个词，不加引号、注释或首尾空格。直报和 A 类词条至少两个字符。无需启用的 TXT 文件可以省略。机器人从 YAML 所在目录下的 `data/` 读取这些文件。
