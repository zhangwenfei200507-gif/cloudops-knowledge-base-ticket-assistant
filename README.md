# CloudOps Knowledge Base & Ticket Assistant

[![Live Demo](https://img.shields.io/badge/Live%20Demo-zwf--kb.duckdns.org-16a34a)](https://zwf-kb.duckdns.org)

## 在线访问（Live Demo）

- **在线访问网址**：https://zwf-kb.duckdns.org（支持 GitHub / Google OAuth 登录，完整包含混合 RAG 问答、自主知识整理 Agent、工单协同与中英双语切换）
- **在线时段**：每日 **08:00–18:00（UTC+8）** 自动开机运行。

## 项目概览

CloudOps 是一款面向云运维支持场景的全栈智能知识库与工单协同系统，集成了内部知识包检索、文档语义分块、可信外部证据验证、**自主知识整理 Agent（高可信免审自动归档）**、工单升级流转与全站中英双语切换能力。

## 界面展示

最新 10 张全站核心高清界面截图见 [UI 截图图库](ui/screenshots/README.md)（包含登录页、用户支持工作台与反馈闭环、工单升级、管理台总览、自主知识整理 Agent 控制台、文件提取候选、外部证据、AI 活动分析、知识包详情与用户权限管理）。

## 核心特性

- **自主知识整理 Agent（免人工审核高可信归档）**：基于多步工具调用（内部知识定位、针对 `AI_ONLY` 回答的外部官方文档交叉核验、双语语义去重与数值/策略冲突检测）、6 维加权可信度门禁 + 7 条安全红线、以及独立质检反思器（Critic + Self-Repair），达标自动重构入库并保留前后快照支持一键回滚，风险项自动安全隔离。
- **用户反馈闭环**：支持工作台提供「有帮助 / 需改进」反馈，实时联动 Agent 触发补录核验或负反馈回滚告警。
- **全站中英自由切换**：全局 `中 / EN` 切换按钮，覆盖导航、面板、筛选、状态、提示与原生确认弹窗，同时严格保护知识文章、AI 回答正文与代码块保持原文。
- **证据优先的知识与工单协同**：内部知识包与文档分块优先检索、可选可信网页与 OpenAI 综合回答，证据不足时一键起草支持工单。
- **OAuth2 / JWT 与角色权限控制**：基于 Spring Security、JWT 与 Redis 会话版本管理实现管理员与普通用户权限隔离。

## 技术栈

Java 17、Spring Boot 3.5.x、Spring Security、MyBatis、PostgreSQL、Redis、React 19、Vite、Docker Compose、Maven。

## 系统架构

```mermaid
flowchart LR
  Browser[React 19 & Vite 双语 UI] --> API[Spring Boot REST Controllers]
  API --> Service[Services & Access Rules]
  Service --> Agent[Autonomous Knowledge Curation Agent]
  Agent --> Tools[内部检索 / 外部权威交叉核验 / 冲突去重 / 可信度门禁 / Critic]
  Service --> Mapper[MyBatis Mappers]
  Mapper --> DB[(PostgreSQL)]
  Service --> Redis[(Redis 会话与状态)]
  Service --> LLM[OpenAI Responses API]
```

## 快速启动

前置依赖：JDK 17、Docker Desktop、Node.js & npm。

1. 准备环境变量并启动 PostgreSQL 与 Redis：

```powershell
copy .env.example .env
docker compose up -d
```

2. 初始化数据库（新库按序执行 `ai-support-server/src/main/resources/db/manual` 中的 2 个幂等脚本；存量库仅执行增量脚本 `025_add_autonomous_agent_curation_fields.sql`）：
   - `001_init_schema.sql`
   - `025_add_autonomous_agent_curation_fields.sql`

3. 启动后端服务：

```powershell
cd ai-support-server
.\mvnw.cmd spring-boot:run
```

4. 启动前端开发服务：

```powershell
cd ai-support-web
npm ci
npm run dev
```

## 构建验证

- 后端打包：`cd ai-support-server && .\mvnw.cmd -DskipTests package`
- 前端构建：`cd ai-support-web && npm ci && npm run build`
