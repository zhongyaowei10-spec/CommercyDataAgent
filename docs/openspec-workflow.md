# OpenSpec + Superpowers 使用与迁移

## 在 Codex 中使用

在项目根目录打开会话，按需要选择一句。以下是发给 Codex 的提示词。

| 场景 | 提示词 |
| --- | --- |
| 新需求 | `$openspec-superpowers-workflow 为订单导出增加权限校验，先给我方案和清单。` |
| 同一会话确认 | `确认，继续执行。` |
| 明确授权全程开发 | `$openspec-superpowers-workflow 实现订单导出权限校验，提案完成后直接开发和验证。` |
| 新会话续做 | `$openspec-executing-plans 继续 order-export，按 tasks.md 执行。` |
| 方案未定 | `$openspec-superpowers-workflow 先用 brainstorming 比较同步和异步导出，再生成提案。` |
| 只细化高风险步骤 | `$openspec-write-plan 为 order-export 的 2.1 补充切换与回滚步骤，暂不编码。` |

将示例名换成 `openspec list --json` 中的实际变更名。只确认一次的约定适用于桥接流程。直接要求执行已有清单时无需再次确认。已授权的范围内，验收通过后只更新 tasks.md。旧计划按编号参考，进度以清单为准。

## 自动启用与复用

本项目按 [AGENTS.md](../AGENTS.md) 自动分级，L3、L4 启用桥接流程。三个桥接技能和 `java-code-review`统一从用户级 `~/.agents/skills/` 加载。安装在个人技能仓库的 `skills/` 目录下，在该仓库根目录执行 `.\scripts\install.ps1` 建立 Windows 目录联接。项目不保留同名副本。

涉及 Java 的 L3、L4 变更在归档前由主智能体调用 `java-code-review` 自查一次，L4 加查相关高风险路径。独立请求 Java Review 时只读。

其他项目可以手动点名技能。Java 日常规范可从 `templates/AGENTS-Java Code.md` 按需合并。需要自动启用时，合并个人技能仓库的 `templates/AGENTS.md` 和 `templates/openspec-rules.yaml` 到目标项目的 AGENTS.md 与 openspec/config.yaml，保留原有项目规则和测试命令。用 `openspec instructions tasks --change CHANGE_NAME --json` 检查 rules，将 CHANGE_NAME 换成真实变更名。
