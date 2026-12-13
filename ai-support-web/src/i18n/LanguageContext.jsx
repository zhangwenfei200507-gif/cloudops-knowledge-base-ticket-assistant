import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import { Languages } from 'lucide-react';

const STORAGE_KEY = 'cloudops_lang';

const LanguageContext = createContext({
  lang: 'zh',
  isZh: true,
  setLang: () => {},
  toggleLang: () => {},
  t: (zh, en) => zh,
});

/**
 * 全站 UI 静态文案英中双向词典（覆盖导航、页头、概览、知识库、源文档、外部证据、
 * 文件候选、自主知识整理 Agent、知识盲区、工单、AI 活动、AI 助手、用户管理、设置与全部弹窗）。
 * 文章正文、知识包内容、AI 回答 Markdown 与代码块区域自动排除，不受切换影响。
 */
const EN_TO_ZH = new Map([
  // 品牌与侧边栏导航
  ['Admin console', '管理控制台'],
  ['Admin Console', '管理控制台'],
  ['Support workspace', '支持工作台'],
  ['WORKSPACE', '工作空间'],
  ['Operations', '运营中心'],
  ['Overview', '总览'],
  ['Operations overview', '运营总览'],
  ['Support tickets', '支持工单'],
  ['AI assistant', 'AI 助手'],
  ['AI Assistant', 'AI 助手'],
  ['AI activity', 'AI 活动'],
  ['AI Activity', 'AI 活动'],
  ['Knowledge', '知识体系'],
  ['Knowledge library', '知识库'],
  ['Knowledge Library', '知识库'],
  ['Source library', '源文档库'],
  ['Source Library', '源文档库'],
  ['Source documents', '源文档'],
  ['Source Documents', '源文档'],
  ['Knowledge review', '知识整理与治理'],
  ['Knowledge Review', '知识整理与治理'],
  ['Web evidence', '外部证据'],
  ['Web Evidence', '外部证据'],
  ['Knowledge gaps', '知识盲区'],
  ['Knowledge Gaps', '知识盲区'],
  ['Administration', '系统管理'],
  ['Users and access', '用户与权限'],
  ['Users & access', '用户与权限'],
  ['Users & Access', '用户与权限'],
  ['User Management', '用户管理'],
  ['Settings', '系统设置'],
  ['Platform Admin', '平台管理员'],
  ['Platform Admin Profile', '平台管理员资料'],
  ['Collapse navigation', '收起导航'],
  ['Expand navigation', '展开导航'],
  ['Open navigation', '展开导航'],
  ['Close navigation', '关闭导航'],
  ['Admin navigation', '管理台导航'],
  ['System documentation', '系统文档'],
  ['System Documentation', '系统文档'],
  ['Sign out', '退出登录'],
  ['Sign Out', '退出登录'],
  ['Logout', '退出登录'],

  // 页面主标题与副标题（pageHeadings & 页头）
  ['Triage support requests and review the knowledge your assistant uses.', '统筹支持工单队列，治理 AI 助手依赖的知识库与可信证据。'],
  ['Search your knowledge, investigate issues, and get grounded answers', '检索内部知识库、排查故障并获取有据可查的智能回答'],
  ['Search your knowledge, investigate issues, and get grounded AI answers.', '检索内部知识库、排查运维故障并获取有据可查的 AI 回答。'],
  ['Maintain reviewed, durable knowledge packs', '维护结构统一、低冗余的长期知识包'],
  ['Organize and maintain reviewed knowledge packs and articles used by CloudOps.', '组织并持续维护 CloudOps 内部可信知识包与技术文章。'],
  ['Knowledge Pack', '知识包'],
  ['KNOWLEDGE PACK', '知识包'],
  ['Read and maintain one published knowledge pack', '阅读与维护当前已发布的知识包'],
  ['Article', '知识文章'],
  ['ARTICLE', '知识文章'],
  ['Read and maintain one published knowledge article', '阅读与维护当前已发布的知识文章'],
  ['Manage uploaded documents and retrieval sources', '管理上传的运维文档与语义检索数据源'],
  ['Manage uploaded documents and retrieval sources.', '管理上传的运维文档与语义检索数据源。'],
  ['Document Details', '文档详情'],
  ['Inspect one uploaded source document and its retrieval units', '查看单个源文档详情及其切分后的语义检索单元'],
  ['Review and approve knowledge candidates', '通过自主知识整理 Agent 与候选队列治理知识沉淀'],
  ['Review external evidence before it becomes internal knowledge', '核验外部权威技术资料与模型兜底记录'],
  ['Inspect real AI usage, grounding, and answer quality', '查看真实 AI 调用轨迹、证据接地度与回答质量'],
  ['Review real AI usage, source grounding, and answer quality signals.', '查看真实 AI 使用情况、来源引用与回答质量指标。'],
  ['Find and resolve unanswered or low-confidence questions', '定位并补齐未命中或低置信度的知识盲区'],
  ['Manage support requests and escalations', '管理用户提交及 AI 升级的支持工单'],
  ['Manage registered users, roles, and account access', '管理已注册账号、角色及工作空间访问权限'],
  ['Inspect system configuration and service readiness', '检查后端当前生效的系统配置与服务就绪状态'],
  ['CloudOps AI Knowledge Operations Center', 'CloudOps AI 知识库运营中心'],

  // 登录页
  ['Cloud operations support workspace.', '云运维智能支持工作台。'],
  ["Investigate with your team's knowledge and move unresolved issues into the support queue.", '基于团队沉淀的运维知识快速排查故障，并在需要时一键升级至支持工单队列。'],
  ['Investigate an issue', '排查运维问题'],
  ['Start with a technical question or a relevant file.', '输入技术问题或附加日志与配置文件开始分析。'],
  ['Check the evidence', '核验引用依据'],
  ['See which runbooks and documents support the answer.', '查看支撑该回答的内部知识包、文档与权威外链。'],
  ['Escalate when needed', '按需升级工单'],
  ['Review a support ticket before sending it to the team.', '在证据不足时快速生成工单草稿提交团队处理。'],
  ['Private workspace access', '内部工作空间安全访问'],
  ['Sign in to CloudOps', '登录 CloudOps'],
  ['Use an account approved for your workspace.', '请使用已获工作空间授权的账号登录。'],
  ['Continue with GitHub', '使用 GitHub 登录'],
  ['Continue with Google', '使用 Google 登录'],
  ['Checking connection', '正在检查连接'],
  ['Looking up the available sign-in providers.', '正在获取可用的登录方式。'],
  ['Sign-in service online', '登录服务在线'],
  ['Choose an available provider to continue.', '请选择一种可用的登录方式继续。'],
  ['Sign-in service unavailable', '登录服务不可用'],
  ['Check your connection and retry. If the issue persists, contact your CloudOps administrator.', '请检查网络连接并重试；若持续不可用，请联系 CloudOps 管理员。'],
  ['Provider setup required', '需要配置登录提供商'],
  ['Ask your CloudOps administrator to enable a sign-in provider for this workspace.', '请联系 CloudOps 管理员为当前工作空间启用登录提供商。'],
  ['For access or role changes, contact your CloudOps administrator.', '如需申请访问权限或调整角色，请联系 CloudOps 管理员。'],
  ['Securing your CloudOps session…', '正在验证 CloudOps 会话安全…'],
  ['Checking', '检查中'],
  ['Unavailable', '不可用'],
  ['Service offline', '服务离线'],

  // 用户支持工作台 & 管理台 AI 助手
  ['Ask about a CloudOps incident, a runbook, or a document you attach.', '咨询 CloudOps 故障排查、运维知识包，或上传文档辅助定位问题。'],
  ['Ask a precise CloudOps question and I will search internal knowledge first, then trusted web evidence when needed.', '输入具体的 CloudOps 技术问题，助手会优先检索内部知识库，必要时结合可信外部资料作答。'],
  ['Ask about an uploaded file, internal knowledge, or a CloudOps issue', '围绕上传文件、内部知识库或 CloudOps 故障提问'],
  ['How can CloudOps help you today?', '今天想排查或了解什么云运维问题？'],
  ['Your question', '请输入您的问题'],
  ['Ask a follow-up question', '继续追问'],
  ['Include any details needed to understand the follow-up.', '补充有助于理解追问的上下文信息。'],
  ['Describe the issue or ask what to check next…', '描述当前故障现象，或询问下一步排查方法…'],
  ['Ask a question...', '输入您的问题...'],
  ['Ask CloudOps a question', '向 CloudOps 提问'],
  ['Ask AI', '向 AI 提问'],
  ['Ask AI With Optional File', '向 AI 提问（可附文件）'],
  ['Attach', '附件'],
  ['Attach a file', '附加文件'],
  ['Attach file optional', '附加文件（可选）'],
  ['Change file', '更换文件'],
  ['Remove attachment', '移除附件'],
  ['PDF, DOCX, TXT, MD up to 10 MB', '支持 PDF、DOCX、TXT、MD，最大 10 MB'],
  ['Ask CloudOps', '向 CloudOps 提问'],
  ['Finding an answer…', '正在检索与分析…'],
  ['Send', '发送'],
  ['New Chat', '新对话'],
  ['New conversation', '新对话'],
  ['Conversations', '历史对话'],
  ['Search conversations...', '搜索历史对话...'],
  ['No conversations yet.', '暂无历史对话。'],
  ['Suggested questions', '推荐问题'],
  ['Find a runbook', '查找运维手册'],
  ['Review a configuration', '检查配置规范'],
  ['Investigate an incident', '排查线上故障'],
  ['Troubleshoot an incident', '排查线上故障'],
  ['Web reference', '外部网页参考'],
  ['Web-assisted answer', '外部辅助回答'],
  ['AI analysis', 'AI 分析'],
  ['Reference', '参考依据'],
  ['Troubleshoot a production incident', '排查生产环境故障'],
  ['Explain a technical concept', '解释技术原理'],
  ['Explain a technical concept clearly', '清晰解释技术概念'],
  ['Search internal knowledge', '检索内部知识库'],
  ['Search internal knowledge for a technical answer', '在内部知识库中检索技术方案'],
  ['Find web evidence', '查找外部权威证据'],
  ['Searching for supporting evidence…', '正在检索权威知识与证据…'],
  ['Asked', '提问内容'],
  ['Answer', '智能回答'],
  ['Insufficient evidence', '依据不足'],
  ['See evidence', '查看依据'],
  ['Show Grounding', '展开引用依据'],
  ['Hide Grounding', '收起引用依据'],
  ['Grounding', '引用依据'],
  ['Open full screen', '全屏查看'],
  ['Exit full screen', '退出全屏'],
  ['Evidence', '参考依据'],
  ['References used by the assistant', '助手回答所引用的知识来源'],
  ['Ask to find references', '提问后在此展示参考依据'],
  ['No references returned', '未返回参考依据'],
  ['Runbooks, uploaded documents, and web references will appear here when the assistant uses them.', '当助手检索到内部知识包、上传文档或权威网页时，将在此展示引用明细。'],
  ['Add a document or more detail to help the assistant find supporting evidence.', '请补充更多上下文或附加相关文档，帮助助手找到可靠依据。'],
  ['Verify the answer before acting on it.', '执行生产变更前请结合实际环境核对建议内容。'],
  ['Still investigating?', '还需要进一步排查？'],
  ['Add context or send the issue to support.', '补充更多上下文，或直接提交工单给运维团队。'],
  ['Ask a follow-up', '继续追问'],
  ['Draft a ticket', '起草工单'],
  ['Review ticket draft', '确认工单草稿'],
  ['Include the impact and any troubleshooting steps that will help the support team.', '请补充影响范围及已尝试的排查步骤，便于支持团队快速处理。'],
  ['Cancel draft', '取消草稿'],
  ['Create ticket', '创建工单'],
  ['Creating ticket…', '正在创建工单…'],
  ['Support ticket created', '支持工单已创建'],
  ['The support team can now review it in the ticket queue.', '支持团队现可在工单队列中查看并处理。'],

  // 概览页与指标卡片（含后端 AdminDashboardServiceImpl 文案）
  ['Operations metrics', '运营核心指标'],
  ['Total Knowledge Articles', '知识包总数'],
  ['Published internal articles', '已发布内部知识包'],
  ['Published knowledge packs', '已发布知识包'],
  ['Runbook Documents', '运维源文档'],
  ['Active uploaded documents', '当前生效的上传文档'],
  ['Knowledge Coverage', '领域覆盖率'],
  ['Knowledge coverage', '领域覆盖率'],
  ['Overall coverage', '整体覆盖率'],
  ['Coverage across core CloudOps domains', 'CloudOps 核心领域知识覆盖情况'],
  ['Based on article and document categories', '基于知识包与源文档分类统计'],
  ['Questions Answered (7D)', '近 7 天回答数'],
  ['Questions Answered In 7 Days', '近 7 天 AI 问答记录'],
  ['Answered questions in 7 days', '近 7 天已回答问题'],
  ['Recorded AI answers in the last 7 days', '最近 7 天记录的 AI 回答'],
  ['Avg Answer Confidence', '平均回答置信度'],
  ['Average Confidence', '平均置信度'],
  ['Avg Confidence', '平均置信度'],
  ['Calculated from answered source types', '根据回答命中内部权威来源比例计算'],
  ['internal-source ratio', '内部权威来源占比'],
  ['0 internal-source ratio', '内部来源占比 0'],
  ['Open Tickets', '待处理工单'],
  ['Open tickets', '待处理工单'],
  ['Open or in-progress support tickets', '待处理或处理中的支持工单'],
  ['Waiting for live backend data', '等待后端实时数据'],
  ['Waiting for live AI activity data', '等待 AI 活动实时数据'],
  ['Waiting for live ticket data', '等待工单实时数据'],
  ['Requires live article and domain data', '需要后端文章与领域实时数据'],
  ['Service health', '服务健康状态'],
  ['System Health', '系统健康'],
  ['System status', '系统状态'],
  ['All systems healthy', '所有核心服务运行正常'],
  ['Attention required', '需要关注'],
  ['Backend unavailable', '后端服务不可用'],
  ['Checking services…', '正在检测服务状态…'],
  ['Service health is unavailable until the backend responds.', '后端响应前暂无法获取服务健康状态。'],
  ['Service health was not reported.', '后端未上报服务健康信息。'],
  ['Live state reported by the operations API', '由运营接口实时上报的状态'],
  ['Status reported by the backend', '后端上报状态'],
  ['Dashboard data is unavailable', '概览数据暂不可用'],
  ['Metrics and activity will appear after the operations API responds.', '运营接口恢复响应后将自动展示实时指标与动态。'],
  ['No sample metrics are shown. Check the backend connection, then refresh to load real data.', '当前不展示模拟数据。请检查后端连接后点击刷新加载真实数据。'],
  ['Loading live operations data', '正在加载实时运营数据'],
  ['Loading recent activity…', '正在加载近期动态…'],
  ['Recent activity is unavailable. Refresh to try again.', '近期动态加载失败，请刷新重试。'],
  ['No AI activity has been recorded yet.', '暂未记录任何 AI 问答活动。'],
  ['Recent AI activity', '近期 AI 问答动态'],
  ['Inspect recent answers and their grounding', '查看近期 AI 回答及其引用来源'],
  ['Recent open support requests', '近期未关闭支持工单'],
  ['Ticket queue', '工单队列'],
  ['All tickets', '全部工单'],
  ['All activity', '全部记录'],
  ['Resolve gaps and validate incoming sources', '处理知识盲区并核验新引入的知识来源'],
  ['Review candidates', '待整理候选'],
  ['Review count unavailable', '待处理数暂不可用'],
  ['Web evidence to review', '待核验外部证据'],
  ['Internal Answer Rate', '内部知识命中率'],
  ['From internal knowledge', '由内部知识库直接回答'],
  ['Web-assisted Rate', '外部辅助回答率'],
  ['External evidence assisted', '结合外部权威资料辅助作答'],
  ['Recorded AI requests', '累计 AI 请求数'],
  ['Reported by retrieval pipeline', '由检索管线实时统计'],
  ['Retrieval & Answer Quality', '检索与回答质量'],
  ['Answer Quality', '回答质量分析'],
  ['Reasoning and Question Logs', '推理分析与问答日志'],
  ['Intent Detection', '问题意图分布'],
  ['Citation coverage', '内部引用覆盖率'],
  ['Citation Coverage', '内部引用覆盖率'],
  ['Hallucination risk', '幻觉风险占比'],
  ['Hallucination Risk', '幻觉风险占比'],
  ['Total Questions', '总提问数'],
  ['No AI questions yet.', '暂无 AI 提问记录。'],
  ['No open tickets reported.', '当前没有待处理工单。'],
  ['No recent knowledge gaps reported.', '近期无未解决知识盲区。'],
  ['No knowledge gaps.', '当前无知识盲区。'],
  ['No matching knowledge gaps.', '没有匹配的知识盲区。'],

  // 服务与组件专名（保留核心技术缩写，中文说明更清晰）
  ['API', 'API 服务'],
  ['Search', '检索服务'],
  ['LLM Gateway', '大模型网关'],
  ['Storage', '数据存储'],
  ['LLM Gateway Status', '大模型网关状态'],
  ['Environment', '运行环境'],
  ['Environment Status', '运行环境状态'],
  ['Storage Summary', '存储统计概览'],
  ['Local', '本地环境'],
  ['Live backend data', '后端实时数据'],
  ['Local fallback structure', '本地降级结构'],

  // 通用按钮与操作
  ['Refresh', '刷新'],
  ['Refresh Dashboard', '刷新总览'],
  ['Refresh Logs', '刷新日志'],
  ['Refresh Tickets', '刷新工单'],
  ['Refresh status', '刷新状态'],
  ['Refresh users', '刷新用户列表'],
  ['Apply', '应用'],
  ['Cancel', '取消'],
  ['Save', '保存'],
  ['Saving…', '正在保存…'],
  ['Save Article', '保存文章'],
  ['Save Changes', '保存修改'],
  ['Save Chunk', '保存分块'],
  ['Save Review Content', '保存修改内容'],
  ['Save Status', '保存状态'],
  ['Update', '更新'],
  ['Close', '关闭'],
  ['Delete', '删除'],
  ['Delete Gap', '删除盲区'],
  ['Delete Log', '删除日志'],
  ['Archive', '归档'],
  ['Reject', '拒绝'],
  ['Approve', '采纳'],
  ['Resolve', '标记已解决'],
  ['View', '查看'],
  ['View details', '查看详情'],
  ['View all chunks', '查看全部分块'],
  ['View account profile', '查看账号资料'],
  ['View gateway details', '查看网关详情'],
  ['Edit', '编辑'],
  ['Preview', '预览'],
  ['Retry', '重试'],
  ['Retry connection', '重试连接'],
  ['Previous', '上一页'],
  ['Prev', '上一页'],
  ['Previous page', '上一页'],
  ['Next', '下一页'],
  ['Next page', '下一页'],
  ['Back to Knowledge', '返回知识库'],
  ['Back to Sources', '返回源文档库'],
  ['Back to list', '返回列表'],
  ['Open AI assistant', '打开 AI 助手'],
  ['Ask With File', '附文件提问'],
  ['Copy', '复制'],
  ['Copied', '已复制'],
  ['Copy Answer', '复制回答'],
  ['Copy Draft', '复制草稿'],
  ['Copy Evidence', '复制证据'],
  ['Copy Chunks', '复制分块'],
  ['Edit Before Approve', '采纳前编辑'],
  ['Approve Reorganization', '采纳并重构'],
  ['Approve New Pack', '采纳为新知识包'],
  ['Approve to Article', '采纳写入知识库'],
  ['Approve & Reorganize', '采纳并重构'],
  ['Publish Article', '发布文章'],
  ['Open Knowledge Gaps', '打开知识盲区'],
  ['Open Web Evidence', '打开外部证据'],
  ['Open Source', '打开原链接'],
  ['Open source', '打开原链接'],
  ['Open article view', '打开文章视图'],
  ['Search Web', '检索网页'],
  ['Rebuild Index', '重建索引与知识包'],
  ['Rebuild Library', '重建知识库与分块'],
  ['+ New Knowledge Pack', '+ 新建知识包'],
  ['+ Upload Document', '+ 上传源文档'],
  ['Upload Article', '上传知识文章'],
  ['Upload Knowledge Article', '上传知识文章'],
  ['Upload Document', '上传源文档'],
  ['Upload Runbook Document', '上传运维源文档'],
  ['New Knowledge Pack', '新建知识包'],

  // 筛选下拉与占位符
  ['All Categories', '全部分类'],
  ['All categories', '全部分类'],
  ['All Status', '全部状态'],
  ['All status', '全部状态'],
  ['All statuses', '全部状态'],
  ['All Sources', '全部来源'],
  ['All answer sources', '全部回答来源'],
  ['All feedback', '全部反馈'],
  ['All priorities', '全部优先级'],
  ['All roles', '全部角色'],
  ['All accounts', '全部账号'],
  ['Needs review', '待复核'],
  ['Needs Review', '待复核'],
  ['Pending Review', '待复核'],
  ['Converted', '已转化'],
  ['Approved', '已采纳'],
  ['Rejected', '已拒绝'],
  ['Archived', '已归档'],
  ['Active', '启用'],
  ['Disabled', '已禁用'],
  ['Open', '待处理'],
  ['In progress', '处理中'],
  ['In Progress', '处理中'],
  ['Resolved', '已解决'],
  ['Closed', '已关闭'],
  ['Completed', '已完成'],
  ['Useful', '有帮助'],
  ['Not useful', '无帮助'],
  ['Not Useful', '无帮助'],
  ['Low', '低'],
  ['Medium', '中'],
  ['High', '高'],
  ['Critical', '紧急'],
  ['Internal knowledge', '内部知识库'],
  ['Internal Knowledge', '内部知识库'],
  ['Web search', '网页检索'],
  ['Web Search', '网页检索'],
  ['AI-assisted web', 'AI 辅助网页'],
  ['AI-assisted Web', 'AI 辅助网页'],
  ['AI only', '纯大模型回答'],
  ['AI Only', '纯大模型回答'],
  ['AI-Generated', 'AI 生成'],
  ['No reliable answer', '无可靠依据'],
  ['Published knowledge', '已发布知识包'],
  ['Active source documents', '有效源文档'],
  ['Category filter', '按分类筛选'],
  ['Document category filter', '按文档分类筛选'],
  ['Review status', '审核状态'],
  ['Review category', '审核分类'],
  ['Search knowledge, documents...', '搜索知识库、文档...'],
  ['Search knowledge and documents', '搜索知识库和文档'],
  ['Search knowledge packs...', '搜索知识包...'],
  ['Search documents...', '搜索文档...'],
  ['Search review candidates...', '搜索候选知识...'],
  ['Search AI logs...', '搜索 AI 问答日志...'],
  ['Search tickets...', '搜索工单...'],
  ['Search gaps...', '搜索知识盲区...'],
  ['Search retrieval units...', '搜索语义检索分块...'],
  ['Filter evidence...', '筛选外部证据...'],
  ['Search external evidence for a CloudOps question...', '输入 CloudOps 问题检索外部权威证据...'],
  ['Search name, username, or email', '搜索姓名、用户名或邮箱'],
  ['Search stored knowledge', '搜索已有知识'],
  ['Search Stored Knowledge', '搜索已有知识'],
  ['Search articles and document chunks', '搜索知识包文章与文档分块'],
  ['Use filename if left blank', '留空则默认使用文件名'],

  // 外部证据页与文件候选页
  ['EXTERNAL RETRIEVAL LOOP', '外部检索与验证闭环'],
  ['External Retrieval Loop', '外部检索与验证闭环'],
  ['Turn external research into reviewed knowledge.', '将外部权威技术资料沉淀为可信知识库。'],
  ['Review verified web sources and clearly separated AI-only candidates before they enter the knowledge base.', '集中查看经过检索的外部网页证据与 AI 兜底候选，配合自主整理 Agent 完成高可信知识归档。'],
  ['Total Records', '总记录数'],
  ['Web Sources', '网页来源'],
  ['External Sources', '外部参考来源'],
  ['All Retrieved Sources', '全部检索来源'],
  ['Web Evidence Summary', '外部证据概览'],
  ['Searches', '检索次数'],
  ['Useful Evidence', '有效证据'],
  ['Converted to Articles', '已转化入库'],
  ['Source', '来源信息'],
  ['Review', '审核状态'],
  ['Evidence Origin', '证据来源类型'],
  ['Question', '原始问题'],
  ['Query', '检索词'],
  ['Domain', '域名'],
  ['Credibility', '可信度'],
  ['Status', '状态'],
  ['Category', '分类'],
  ['Categories', '分类'],
  ['Converted Article', '已关联文章'],
  ['Reviewed', '已复核'],
  ['Suggested Internal Article', '建议归档知识草稿'],
  ['AI-GENERATED CANDIDATE · NOT WEB EVIDENCE', 'AI 模型生成候选 · 非网页证据'],
  ['AI-GENERATED CANDIDATE', 'AI 模型生成候选'],
  ['NOT WEB EVIDENCE', '非网页证据'],
  ['WEB EVIDENCE', '外部网页证据'],
  ['AI-Generated Draft · Needs Verification', 'AI 生成草稿 · 待交叉核验'],
  ['AI-Generated Draft', 'AI 生成草稿'],
  ['Needs Verification', '待交叉核验'],
  ['AI-generated fallback (unverified)', 'AI 兜底回答（未验证）'],
  ['AI fallback · No web source', 'AI 兜底 · 无网页来源'],
  ['AI fallback', 'AI 兜底'],
  ['No web source', '无网页来源'],
  ['OpenAI fallback · No external source', '大模型兜底 · 无外部来源'],
  ['OpenAI fallback', '大模型兜底'],
  ['No external source', '无外部来源'],
  ['OpenAI model', 'OpenAI 模型'],
  ['Untitled source', '未命名来源'],
  ['Official', '官方来源'],
  ['SOURCE', '外部来源'],
  ['General', '通用'],
  ['Recorded', '已记录'],
  ['Not recorded', '未记录'],
  ['No call recorded', '暂无调用记录'],
  ['Source recorded by backend', '后端已记录引用来源'],
  ['Reorganize Knowledge Pack', '融合重构知识包'],
  ['No external sources were used. This answer came from model fallback and must be independently verified.', '该回答未引用外部来源，属于纯模型兜底输出，需经交叉核验后入库。'],
  ['No source-level records were saved for this evidence.', '该证据未保存细分来源记录。'],
  ['No verified source was available', '暂无经过核验的外部来源'],
  ['Published date unknown', '发布时间未知'],
  ['Technical source', '技术参考来源'],
  ['Select a web evidence record to review its source and suggested article.', '选择左侧外部证据记录以查看来源详情与归档内容。'],
  ['Select an item to preview its stored knowledge.', '选择左侧条目以预览已存储的知识内容。'],
  ['No external evidence yet. Ask an unknown question or run a manual web search.', '暂无外部证据记录。提出知识库未覆盖的问题或手动检索即可生成。'],
  ['No file insights awaiting review.', '暂无待处理的文件提取洞察。'],
  ['No web evidence awaiting review.', '暂无待核验的外部证据。'],
  ['File Insights', '文件提取洞察'],
  ['File Knowledge', '文件提取候选'],
  ['File knowledge review queue', '文件提取候选队列'],
  ['No knowledge review candidates yet. Ask AI with a CloudOps file to create reviewable insights.', '暂无文件提取候选。在提问时附加运维文档即可自动抽取知识点。'],

  // 知识库 / 源文档 / 分块详情页 & 弹窗
  ['Name', '名称'],
  ['Type', '类型'],
  ['Chunks', '分块数'],
  ['Updated', '更新时间'],
  ['Created', '创建时间'],
  ['Actions', '操作'],
  ['Size', '大小'],
  ['File type', '文件类型'],
  ['Document status', '文档状态'],
  ['Uploaded by', '上传人'],
  ['Created by', '创建人'],
  ['Created By', '创建人'],
  ['Assigned To', '负责人'],
  ['Created Ticket', '关联工单'],
  ['Ticket ID', '工单编号'],
  ['Title', '标题'],
  ['Description', '问题描述'],
  ['Content', '内容'],
  ['Priority', '优先级'],
  ['Details', '详情'],
  ['Metadata', '元数据'],
  ['Ownership', '归属信息'],
  ['Related Information', '关联信息'],
  ['Knowledge Content', '知识正文'],
  ['SOURCE DOCUMENT', '源文档'],
  ['Document Chunks', '文档分块'],
  ['DOCUMENT CHUNKS', '文档分块'],
  ['Chunk', '分块'],
  ['Chunk content', '分块内容'],
  ['Searchable chunks', '可检索分块'],
  ['Semantic passages used for search; these are not separate knowledge articles.', '以下为用于语义检索的文本分块，而非独立知识文章。'],
  ['These are the exact passages used by document retrieval.', '以下为文档检索实际命中的精确片段。'],
  ['Extracted content is available through the document chunks.', '文档解析内容已切分并展示在下方检索分块中。'],
  ['Published content used as an internal answer source.', '作为内部权威问答来源的已发布知识内容。'],
  ['Only backend-supported metadata is shown.', '仅展示后端实际记录的元数据字段。'],
  ['Index Status', '索引状态'],
  ['Embedding status', '向量化状态'],
  ['Retrieval Index', '检索索引'],
  ['Available to AI', 'AI 检索可用'],
  ['Not active', '未生效'],
  ['Not available', '暂不可用'],
  ['No searchable chunks are available for this document.', '当前文档暂无可检索分块。'],
  ['No active retrieval units match this search.', '没有匹配当前关键词的生效检索分块。'],
  ['No knowledge articles uploaded yet.', '暂未上传任何知识文章。'],
  ['No documents uploaded yet.', '暂未上传任何源文档。'],
  ['No matching articles.', '没有匹配的知识文章。'],
  ['No matching document chunks.', '没有匹配的文档分块。'],
  ['No AI question logs loaded yet.', '暂无 AI 问答日志。'],
  ['No matching AI records yet.', '暂无匹配的 AI 问答记录。'],
  ['No structured trace was recorded for this historical question.', '该历史问答未记录结构化检索轨迹。'],
  ['The page is loading the current record from the backend.', '正在从后端加载当前记录详情。'],
  ['Resource unavailable', '资源不可用'],
  ['Command / SQL block', '命令 / SQL 代码块'],
  ['Article ID', '文章 ID'],
  ['Article title', '文章标题'],
  ['Article file', '文章文件'],
  ['Document file', '文档文件'],
  ['Document', '文档'],
  ['Documents', '文档'],
  ['Articles', '文章'],
  ['Knowledge Packs', '知识包'],
  ['Knowledge packs', '知识包'],
  ['Knowledge pack', '知识包'],
  ['Source document', '源文档'],
  ['Internal Rag', '内部知识检索'],
  ['Internal RAG', '内部知识检索'],
  ['Llm', '大模型'],
  ['LLM', '大模型'],
  ['None', '无'],
  ['Knowledge Coverage Detail', '领域覆盖度详情'],
  ['Coverage is calculated from real published articles and active uploaded documents across the core CloudOps domains.', '覆盖率基于各核心 CloudOps 领域下已发布知识包与有效源文档数量实时计算。'],
  ['This panel is computed from the current backend response and active knowledge storage state.', '该面板基于后端实时响应与当前有效知识存储状态计算生成。'],
  ['Answer Confidence Sources', '回答置信度来源分析'],
  ['Confidence is derived from the ratio of answers grounded in ARTICLE or DOCUMENT sources.', '置信度依据回答直接命中内部知识包（ARTICLE）或源文档（DOCUMENT）的比例计算。'],
  ['This list is loaded from the real AI question log table.', '当前列表数据直接读取自后端 AI 问答日志表。'],
  ['Edit Knowledge Article', '编辑知识包文章'],
  ['Edit Retrieval Chunk', '编辑检索分块'],
  ['Edit Review Content Before Approval', '采纳前编辑候选内容'],
  ['Review Knowledge Gap', '处理知识盲区'],
  ['Reviewed article content', '审核后文章内容'],
  ['Reviewed knowledge content', '审核后知识内容'],
  ['Ticket Detail', '工单详情'],
  ['Open Ticket Queue', '待处理工单队列'],
  ['Open tickets are loaded from the real ticket queue and update as tickets are created or resolved.', '工单列表直接读取自实时工单队列，并随创建与处理同步更新。'],
  ['AI Answer Detail', 'AI 回答详情'],
  ['Retrieval Trace', '检索执行轨迹'],
  ['Retrieval', '检索策略'],
  ['Retrieval Strategy', '检索策略配置'],
  ['Model Profile', '模型配置信息'],
  ['Model Usage', '模型消耗统计'],
  ['Web Search Settings', '网页检索设置'],
  ['Answer Mode', '回答路由模式'],
  ['Answer Engine', '回答生成引擎'],
  ['Source Type', '来源类型'],
  ['Provider', '服务商'],
  ['Model', '模型'],
  ['Tokens', 'Token 用量'],
  ['Estimated Cost', '预估费用'],
  ['Latency', '耗时'],
  ['Request Status', '请求状态'],
  ['Error Category', '错误分类'],
  ['Last Call', '最近调用'],
  ['Successful Calls', '成功调用'],
  ['Failed Calls', '失败调用'],
  ['Primary Model', '主模型'],
  ['Embedding Model', '向量模型'],
  ['Reranker Model', '重排模型'],
  ['Reranker Enabled', '启用重排器'],
  ['Top-K Articles', '知识包 Top-K'],
  ['Top-K Documents', '文档 Top-K'],
  ['Top-K Web Evidence', '外部证据 Top-K'],
  ['Trusted Domains', '可信域名数'],
  ['Trusted Sources', '可信来源'],
  ['Max Web Results', '最大网页结果数'],
  ['Web Fallback Threshold', '外部兜底阈值'],
  ['Web Threshold', '网页阈值'],
  ['Data Mode', '数据模式'],
  ['Sources recorded', '已记录来源数'],
  ['Token usage not reported', '未上报 Token 用量'],
  ['latency not reported', '未上报耗时'],
  ['This is the real current model configuration state returned by the backend. Not configured means no model gateway has been connected yet.', '此处展示后端返回的真实模型网关状态；显示「未配置」表示尚未接入模型密钥。'],
  ['Capability not configured', '能力尚未配置'],
  ['Current document processing state.', '当前文档解析与索引状态。'],
  ['Admin Notifications', '管理员待办通知'],
  ['Notifications', '通知'],
  ['Notifications show new unread file insights, web evidence, knowledge gaps, and open support tickets that need administrator action.', '通知中心汇总了待关注的文件洞察、外部证据、知识盲区与未关闭支持工单。'],
  ['(All time)', '（全部时间）'],
  ['Yes', '是'],
  ['No', '否'],
  ['On', '已开启'],

  // 知识盲区 / 工单 / 设置 / 用户管理
  ['Unanswered or Low Confidence Questions', '未命中或低置信度问题'],
  ['Turn repeated misses into durable internal knowledge.', '将高频未命中问题转化为长期可复用的内部知识。'],
  ['Tickets', '支持工单'],
  ['Support Escalation Queue', '支持升级工单队列'],
  ['Track real open support work created by users or AI escalation.', '追踪用户提交及 AI 助手自动升级的支持工单。'],
  ['No open tickets.', '当前无待处理工单。'],
  ['Configuration Snapshot', '系统配置快照'],
  ['Current system configuration', '当前运行配置'],
  ['Values below are read from the running backend. This workspace does not expose unpersisted settings controls.', '以下参数均实时读取自运行中的后端服务，确保所见即所得。'],
  ['AI Configuration', 'AI 模型配置'],
  ['Model gateway state and usage health', '模型网关状态与调用健康度'],
  ['Primary model', '主模型'],
  ['Gateway', '网关状态'],
  ['Successful calls', '成功调用次数'],
  ['Failed calls', '失败调用次数'],
  ['Configured', '已配置'],
  ['Not configured', '未配置'],
  ['Not reported', '未上报'],
  ['Knowledge Retrieval', '知识检索策略'],
  ['Active retrieval configuration', '当前生效的检索参数'],
  ['Document candidates', '文档候选 Top-K'],
  ['Reranker', '重排器'],
  ['Embedding model', '向量模型'],
  ['Enabled', '已启用'],
  ['Fallback and source policy values', '外部检索与可信源策略'],
  ['Fallback threshold', '兜底阈值'],
  ['Trusted domains', '可信域名数'],
  ['Maximum results', '最大结果数'],
  ['Search service', '检索服务'],
  ['Security & Access', '安全与访问'],
  ['Current administrator session', '当前管理员会话'],
  ['Authentication', '认证方式'],
  ['Role', '角色'],
  ['Access', '访问状态'],
  ['Session identity', '登录身份'],
  ['Secret handling', '密钥管理'],
  ['Credentials remain server-side', '凭据全程保留在服务端'],
  ['Not reported by backend', '后端暂未上报'],
  ['IDENTITY & ACCESS', '身份与访问控制'],
  ['Registered users', '已注册用户'],
  ['Manage OAuth accounts, administrator roles, and workspace access.', '管理 OAuth 登录账号、管理员角色及工作空间访问权限。'],
  ['matching accounts', '个匹配账号'],
  ['Account', '账号'],
  ['ACCOUNT', '账号'],
  ['ROLE', '角色'],
  ['ACCESS', '状态'],
  ['PROVIDER', '登录源'],
  ['LAST SIGN-IN', '最近登录'],
  ['Account details', '账号详情'],
  ['Select an account to inspect its identity and manage access.', '选择左侧账号以查看身份详情并管理访问权限。'],
  ['Loading account details…', '正在加载账号详情…'],
  ['Loading account details...', '正在加载账号详情...'],
  ['ACCOUNT PROFILE', '账号资料'],
  ['Protected admin', '受保护管理员'],
  ['Username', '用户名'],
  ['User ID', '用户 ID'],
  ['Sign-in providers', '已绑定登录源'],
  ['Last sign-in', '最近登录'],
  ['Account created', '创建时间'],
  ['Last updated', '最后更新'],
  ['Manage access', '管理权限'],
  ['Account role', '账号角色'],
  ['Account access', '访问权限'],
  ['Review change', '确认变更'],
  ['Confirm access change', '确认权限变更'],
  ['Confirm change', '确认修改'],
  ['Administrator', '管理员'],
  ['User', '普通用户'],
  ['Admin', '管理员'],
  ['No matching accounts', '暂无匹配账号'],
  ['New users appear after their first successful OAuth sign-in.', '新用户在首次通过 OAuth 登录成功后会自动出现在列表中。'],
  ['Loading accounts', '正在加载账号列表'],
  ['Retrieving registered users from the backend.', '正在从后端获取已注册用户数据。'],
  ['Never recorded', '暂无记录'],
  ['None linked', '未绑定'],
  ['No provider linked', '未绑定登录源'],
  ['No accounts to display', '暂无可展示账号'],
  ['Your current account is protected from self-modification.', '当前登录账号受保护，不支持自我修改权限。'],
  ['Your current account cannot be modified here.', '不可在此修改当前登录账号。'],
  ['The configured administrator cannot be demoted or deactivated. Reactivation remains available if needed.', '系统初始化管理员不可被降级或停用，如有需要仍支持重新激活。'],

  // 意图分布 & 常见后端枚举展示名
  ['Troubleshooting', '故障排查'],
  ['How-to Guide', '操作指南'],
  ['Concept Explanation', '概念原理'],
  ['Configuration', '配置参数'],
  ['Other', '其他'],
  ['Unassigned', '未分配'],
  ['Uncategorized', '未分类'],
  ['User Upload', '用户上传'],
  ['External evidence', '外部证据'],
  ['Web', '网页'],
  ['Upload', '上传'],
  ['Parse', '解析'],
  ['Index', '索引'],
  ['Embed', '向量化'],
  ['Ready', '就绪'],
  ['Auto Published', '已自动入库'],
  ['Quarantined', '安全隔离'],
  ['Duplicate Skipped', '重复跳过'],
  ['Rolled Back', '已回滚'],
  ['Cross-Verified LLM', '跨源交叉核验'],
  ['Verified Web', '权威网页核验'],
  ['Verified Internal', '内部知识核验'],
  ['Unverified LLM', '未核验模型回答'],
  ['Conflict Detected', '检测到冲突'],
  ['Flagged by Feedback', '负反馈警示'],
  ['Self-Check Failed', '自检未通过'],
  ['Model Fallback', '模型兜底'],
  ['Model synthesized', '模型综合生成'],
  ['LLM synthesized', '大模型综合生成'],
  ['Grounded answer', '基于证据生成'],
  ['Deterministic grounded answer', '确定性证据生成'],
  ['Web and model fallback were not sufficient', '外部检索与模型兜底均未提供足够可靠依据'],
  ['Healthy', '正常'],
  ['HEALTHY', '正常'],
  ['Unknown', '未知'],
  ['Unknown route', '未知路由'],
  ['Unknown domain', '未知域名'],
  ['NOT_CONFIGURED', '未配置'],
  ['OPEN', '待处理'],
  ['IN_PROGRESS', '处理中'],
  ['RESOLVED', '已解决'],
  ['CLOSED', '已关闭'],
  ['HIGH', '高'],
  ['MEDIUM', '中'],
  ['LOW', '低'],
  ['ACTIVE', '启用'],
  ['PUBLISHED', '已发布'],
  ['Published', '已发布'],
  ['Llm Synthesized', '大模型综合生成'],
  ['Ai Assisted Web', 'AI 辅助网页'],
  ['ARCHIVED', '已归档'],
  ['REJECTED', '已拒绝'],
  ['CONVERTED', '已转化'],
  ['NEEDS_REVIEW', '待复核'],
  ['AUTO_PUBLISHED', '已自动入库'],
  ['QUARANTINED', '安全隔离'],
  ['ROLLED_BACK', '已回滚'],
  ['SKIPPED_DUPLICATE', '重复跳过'],
  ['SUCCEEDED', '成功'],
  ['FAILED', '失败'],
  ['SKIPPED', '已跳过'],
  ['WARNING', '告警'],
  ['FALLBACK', '降级'],
  ['NOT_ATTEMPTED', '未执行'],

  // 操作进度与成功/错误反馈提示（actionStatus）
  ['Loading stored knowledge articles...', '正在加载已存储的知识包文章...'],
  ['Loading uploaded documents...', '正在加载已上传的源文档...'],
  ['Loading searchable retrieval chunks...', '正在加载可检索的语义分块...'],
  ['Loading document learning candidates...', '正在加载文件提取知识候选...'],
  ['Loading external web evidence queue...', '正在加载外部网页证据队列...'],
  ['Loading real AI question records...', '正在加载真实 AI 问答记录...'],
  ['Loading knowledge gaps...', '正在加载知识盲区列表...'],
  ['Loading real ticket queue...', '正在加载实时工单队列...'],
  ['Loading ticket detail...', '正在加载工单详情...'],
  ['Loading real admin notifications...', '正在加载管理员通知...'],
  ['Opening external evidence record...', '正在打开外部证据记录...'],
  ['Searching articles and uploaded document chunks...', '正在检索知识包与源文档分块...'],
  ['Searching the web and saving evidence for review...', '正在检索外部权威网页并保存证据...'],
  ['Uploading article and saving it to the knowledge base...', '正在上传文章并保存至知识库...'],
  ['Uploading document, extracting text, and creating chunks...', '正在上传文档、提取文本并构建语义分块...'],
  ['Rebuilding Knowledge Packs and semantic chunks...', '正在重建知识包与语义分块...'],
  ['Reorganizing durable knowledge...', '正在重构并融合知识包内容...'],
  ['Converting web evidence into an internal knowledge article...', '正在将外部证据转化为内部知识包...'],
  ['Publishing knowledge gap as an internal article...', '正在将知识盲区发布为内部知识文章...'],
  ['Saving article changes...', '正在保存文章修改...'],
  ['Saving retrieval chunk...', '正在保存检索分块修改...'],
  ['Saving reviewed knowledge content...', '正在保存候选知识修改...'],
  ['Updating ticket status...', '正在更新工单状态...'],
  ['Resolving ticket...', '正在将工单标记为已解决...'],
  ['Closing ticket...', '正在关闭工单...'],
  ['Signing out...', '正在退出登录...'],
  ['Archiving article...', '正在归档文章...'],
  ['Archiving document...', '正在归档文档...'],
  ['Archiving external evidence...', '正在归档外部证据...'],
  ['Archiving knowledge candidate...', '正在归档候选知识...'],
  ['Archiving retrieval chunk...', '正在归档检索分块...'],
  ['Deleting AI question log...', '正在删除 AI 问答日志...'],
  ['Deleting knowledge gap...', '正在删除知识盲区...'],
  ['Deleting rejected evidence...', '正在删除已拒绝的外部证据...'],
  ['Deleting rejected knowledge candidate...', '正在删除已拒绝的候选知识...'],
  ['Rejecting external evidence...', '正在拒绝外部证据...'],
  ['Rejecting knowledge candidate...', '正在拒绝候选知识...'],
  ['Asking AI and recording the question log...', '正在向 AI 提问并记录日志...'],
  ['Uploading file, searching precise knowledge, and asking AI...', '正在上传文件、精准检索知识并生成回答...'],
  ['Answer generated and recorded.', '回答已生成并完成记录。'],
  ['Answer generated from the uploaded file and recorded.', '已基于上传文件生成回答并记录。'],
  ['Article saved to the knowledge base.', '文章已保存至知识库。'],
  ['Article updated and ready for AI retrieval.', '文章已更新并可供 AI 检索。'],
  ['Article archived. It is removed from active AI retrieval.', '文章已归档并从生效检索中移除。'],
  ['Document uploaded and indexed for AI retrieval.', '文档已上传并完成语义分块索引。'],
  ['Document archived. Its chunks are removed from active retrieval.', '文档已归档，其分块已从生效检索中移除。'],
  ['Retrieval unit updated. Future searches will use the revised passage.', '检索分块已更新，后续检索将使用修订后的内容。'],
  ['Retrieval unit archived and removed from active search.', '检索分块已归档并从生效检索中移除。'],
  ['Review content saved. It is ready for approval.', '修订内容已保存。'],
  ['External evidence saved to the review queue.', '外部证据已保存至证据队列。'],
  ['Evidence rejected and removed from the pending queue.', '证据已拒绝并移出待处理队列。'],
  ['Evidence archived.', '外部证据已归档。'],
  ['Rejected evidence deleted.', '已删除被拒绝的外部证据。'],
  ['Knowledge candidate rejected.', '候选知识已拒绝。'],
  ['Knowledge candidate archived.', '候选知识已归档。'],
  ['Rejected knowledge candidate deleted.', '已删除被拒绝的候选知识。'],
  ['AI question log deleted.', 'AI 问答日志已删除。'],
  ['Knowledge gap deleted.', '知识盲区已删除。'],
  ['Ticket status updated.', '工单状态已更新。'],
  ['Ticket resolved.', '工单已标记为解决。'],
  ['Ticket closed.', '工单已关闭。'],
  ['Title and content are required.', '标题和内容不能为空。'],
  ['Title and content are required before publishing.', '发布前请填写完整的标题和内容。'],
  ['Title and content are required before saving review content.', '保存前请填写完整的标题和内容。'],
  ['Chunk content is required.', '分块内容不能为空。'],
  ['Enter a keyword to search stored knowledge.', '请输入搜索关键词。'],
  ['Enter a question before asking AI.', '请先输入要咨询的问题。'],
  ['Enter a CloudOps question before searching the web.', '请先输入 CloudOps 问题再发起网页检索。'],
  ['Choose a .txt, .md, .pdf, or .docx article file first.', '请先选择 .txt、.md、.pdf 或 .docx 文章文件。'],
  ['Choose a .txt, .md, .pdf, or .docx document file first.', '请先选择 .txt、.md、.pdf 或 .docx 文档文件。'],
  ['Clipboard permission was not available. Select and copy the text manually.', '剪贴板权限不可用，请手动选中复制。'],
  ['AI answer copied.', 'AI 回答已复制。'],
  ['Answer copied.', '回答已复制。'],
  ['Draft article copied.', '文章草稿已复制。'],
  ['Document chunks copied.', '文档分块已复制。'],
  ['Retrieval unit copied.', '检索分块已复制。'],
  ['Knowledge candidate copied.', '候选知识已复制。'],
  ['Article content copied.', '文章内容已复制。'],
  ['Reviewed knowledge pack', '已审核知识包'],
  ['Operations data is unavailable. Check the backend connection and refresh system status.', '运营数据暂不可用，请检查后端连接并刷新系统状态。'],
  ['Autonomous Knowledge Curation Agent', '自主知识整理 Agent'],
  ['Close account details', '关闭账号详情'],
  ['Close confirmation', '关闭确认框'],
  ['Filter AI logs by answer source', '按回答来源筛选 AI 日志'],
  ['Filter AI logs by feedback', '按反馈筛选 AI 日志'],
  ['Filter by evidence origin', '按证据来源筛选'],
  ['Filter evidence by category', '按分类筛选外部证据'],
  ['Filter evidence records', '筛选外部证据记录'],
  ['Filter gaps by category', '按分类筛选知识盲区'],
  ['Filter gaps by review status', '按处理状态筛选知识盲区'],
  ['Filter tickets by priority', '按优先级筛选工单'],
  ['Filter tickets by status', '按状态筛选工单'],
  ['Knowledge review queues', '知识整理与候选队列'],
  ['Search users', '搜索用户'],
]);

const translateTokenOrKeep = (value) => {
  const trimmed = String(value || '').trim();
  if (!trimmed) return '';
  return EN_TO_ZH.get(trimmed) || trimmed;
};

const DYNAMIC_ZH_PATTERNS = [
  [/^(\d+)\s+Review Candidates$/i, '$1 条文件提取候选'],
  [/^(\d+)\s+Evidence Records$/i, '$1 条外部证据记录'],
  [/^(\d+)\s+Gap Records$/i, '$1 条知识盲区记录'],
  [/^(\d+)\s+Active Retrieval Units$/i, '$1 个生效语义分块'],
  [/^(\d+)\s+searchable chunks$/i, '$1 个可检索分块'],
  [/^(\d+)\s+results from stored internal knowledge$/i, '共检索到 $1 条内部知识结果'],
  [/^(\d+)\s+Pending Steward Tasks$/i, '$1 条整理任务'],
  [/^(\d+)\s+Domains$/i, '$1 个可信域名'],
  [/^Chunk\s+(\d+)$/i, '分块 #$1'],
  [/^Updated\s+(.+)$/i, '更新于 $1'],
  [/^Uploaded\s+(.+)$/i, '上传于 $1'],
  [/^Published\s+(.+)$/i, '发布于 $1'],
  [/^Retrieved\s+(.+)$/i, '检索于 $1'],
  [/^Published article:\s*(.+)$/i, '已发布知识文章：$1'],
  [/^Knowledge Pack updated:\s*(.+)$/i, '已更新知识包：$1'],
  [/^Rebuild complete:\s*(\d+)\s+articles rewritten,\s*(\d+)\s+duplicates archived,\s*(\d+)\s+chunks created\.$/i, '重建完成：重写 $1 篇知识包，归档 $2 篇重复文章，新建 $3 个检索分块。'],
  [/^(.+)\s+Source$/i, (_, v) => `${translateTokenOrKeep(v)}来源`],
  [/^(.+)\s+Priority$/i, (_, v) => `${translateTokenOrKeep(v)}优先级`],
  [/^Showing\s+(\d+)[–-](\d+)\s+of\s+(\d+)$/i, '第 $1–$2 条，共 $3 条'],
  [/^Page\s+(\d+)\s+of\s+(\d+)$/i, '第 $1 / $2 页'],
  [/^(\d+)\s+this week$/i, '本周新增 $1'],
  [/^(\d+)\s+last 7 days$/i, '近 7 天 $1 次'],
  [/^(\d+)\s+active queue$/i, '当前队列 $1 条'],
  [/^(\d+)%\s+of core domains covered$/i, '已覆盖 $1% 核心领域'],
  [/^(\d+)\s+articles?$/i, '$1 篇文章'],
  [/^(\d+)\s+chunks?$/i, '$1 个分块'],
  [/^(\d+)\s+documents?$/i, '$1 份文档'],
  [/^(\d+)\s+references?$/i, '$1 条参考依据'],
  [/^(\d+)\s+questions?$/i, '$1 个问题'],
  [/^(\d+)\s+items?$/i, '$1 项'],
  [/^(\d+)\s+pending review$/i, '$1 条待复核'],
  [/^(\d+)\s+minutes?\s+ago$/i, '$1 分钟前'],
  [/^(\d+)\s+hours?\s+ago$/i, '$1 小时前'],
  [/^(\d+)\s+days?\s+ago$/i, '$1 天前'],
  [/^(\d+)\s*m ago$/i, '$1 分钟前'],
  [/^(\d+)\s*h ago$/i, '$1 小时前'],
  [/^(\d+)\s*d ago$/i, '$1 天前'],
  [/^User\s+#(\d+)$/i, '用户 #$1'],
  [/^Owner:\s*Unassigned$/i, '负责人：未分配'],
  [/^Owner:\s*(.+)$/i, '负责人：$1'],
  [/^SLA:\s*(.+)$/i, 'SLA：$1'],
  [/^Suggested action:\s*Create a new Knowledge Pack\.$/i, '建议动作：创建新的 Knowledge Pack。'],
  [/^Suggested action:\s*Reorganize\s+"(.+)"\.$/i, '建议动作：融合重构至「$1」。'],
  [/^Reorganize\s+(.+)$/i, '融合重构至 $1'],
  [/^AI-generated answer:\s*(.+)$/i, 'AI 生成回答：$1'],
  [/^Connecting to (.+)…$/i, '正在连接 $1…'],
  [/^Continue with (.+)$/i, '使用 $1 登录'],
  [/^Support ticket #(\d+) created$/i, '已创建支持工单 #$1'],
  [/^Failure reason:\s*(.+)$/i, '失败原因：$1'],
  [/^Priority:\s*(.+)$/i, (_, v) => `优先级：${translateTokenOrKeep(v)}`],
  [/^Category:\s*(.+)$/i, (_, v) => `分类：${translateTokenOrKeep(v)}`],
  [/^Status:\s*(.+)$/i, (_, v) => `状态：${translateTokenOrKeep(v)}`],
  [/^Type:\s*(.+)$/i, (_, v) => `类型：${translateTokenOrKeep(v)}`],
  [/^Source:\s*(.+)$/i, (_, v) => `来源：${translateTokenOrKeep(v)}`],
  [/^Frequency:\s*(\d+)$/i, '出现频次：$1 次'],
  [/^Frequency\s+(\d+)$/i, '出现频次 $1 次'],
  [/^(\d+)\s+times?$/i, '$1 次'],
];

const PROTECTED_SLASH_TERMS = new Set(['Auth / JWT', 'Command / SQL block']);

// 记录 { original, translated }，确保 React 复用同一 DOM 节点更新动态文本时不会把新值覆盖成旧缓存
const textRecordMap = new WeakMap();
const attrRecordMap = new WeakMap();

/**
 * 精准排除文章正文、知识包标题/摘要、文档内容、AI 回答正文、代码块及显式标记 data-no-i18n 的区域。
 */
function shouldSkipElement(el) {
  if (!el) return true;
  if (el.closest?.(
    '[data-no-i18n="true"], .knowledgeContentBlock, .supportMarkdown, .knowledgeReader pre, pre, code, script, style, svg'
  )) {
    return true;
  }
  return false;
}

function translateSinglePhrase(raw) {
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed) return null;

  const direct = EN_TO_ZH.get(trimmed);
  if (direct) {
    return raw.replace(trimmed, direct);
  }
  for (const [pattern, replacement] of DYNAMIC_ZH_PATTERNS) {
    if (pattern.test(trimmed)) {
      return raw.replace(trimmed, trimmed.replace(pattern, replacement));
    }
  }
  return null;
}

function translateToZh(raw) {
  const direct = translateSinglePhrase(raw);
  if (direct) return direct;

  if (!raw) return null;
  const trimmed = raw.trim();
  if (!trimmed || PROTECTED_SLASH_TERMS.has(trimmed)) return null;

  // 支持 " · " 与 " / " 连接的复合元数据行（如 "Web Search · Grounded answer · 2h ago" 或 "PostgreSQL / Needs Review / New Knowledge Pack"）
  for (const sep of [' · ', ' / ']) {
    if (trimmed.includes(sep)) {
      const parts = trimmed.split(sep);
      let changed = false;
      const mapped = parts.map((part) => {
        const translatedPart = translateSinglePhrase(part);
        if (translatedPart && translatedPart.trim() !== part.trim()) {
          changed = true;
          return translatedPart.trim();
        }
        return part;
      });
      if (changed) {
        return raw.replace(trimmed, mapped.join(sep));
      }
    }
  }
  return null;
}

function syncDomLanguage(root, lang) {
  if (!root) return;

  const textWalker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT);
  let node = textWalker.nextNode();
  while (node) {
    const parent = node.parentElement;
    if (parent && !shouldSkipElement(parent)) {
      const current = node.nodeValue || '';
      const record = textRecordMap.get(node);
      if (lang === 'zh') {
        if (!record || current !== record.translated) {
          const translated = translateToZh(current);
          if (translated && translated !== current) {
            textRecordMap.set(node, { original: current, translated });
            node.nodeValue = translated;
          } else if (record) {
            textRecordMap.delete(node);
          }
        }
      } else if (record) {
        if (current === record.translated) {
          node.nodeValue = record.original;
        }
        textRecordMap.delete(node);
      }
    }
    node = textWalker.nextNode();
  }

  const attrElements = root.querySelectorAll('input[placeholder], textarea[placeholder], [title], [aria-label]');
  attrElements.forEach((el) => {
    if (shouldSkipElement(el)) return;
    let saved = attrRecordMap.get(el);
    ['placeholder', 'title', 'aria-label'].forEach((attr) => {
      if (!el.hasAttribute(attr)) {
        if (saved && saved[attr]) delete saved[attr];
        return;
      }
      const currentVal = el.getAttribute(attr) || '';
      const record = saved?.[attr];
      if (lang === 'zh') {
        if (!record || currentVal !== record.translated) {
          const translated = translateToZh(currentVal);
          if (translated && translated !== currentVal) {
            if (!saved) {
              saved = {};
              attrRecordMap.set(el, saved);
            }
            saved[attr] = { original: currentVal, translated };
            el.setAttribute(attr, translated);
          } else if (record) {
            delete saved[attr];
          }
        }
      } else if (record) {
        if (currentVal === record.translated) {
          el.setAttribute(attr, record.original);
        }
        delete saved[attr];
      }
    });
  });
}

export function LanguageProvider({ children }) {
  const [lang, setLangState] = useState(() => {
    try {
      const saved = localStorage.getItem(STORAGE_KEY);
      if (saved === 'zh' || saved === 'en') return saved;
    } catch {
      // ignore storage errors
    }
    return 'zh';
  });

  const setLang = useCallback((next) => {
    const normalized = next === 'en' ? 'en' : 'zh';
    setLangState(normalized);
    try {
      localStorage.setItem(STORAGE_KEY, normalized);
    } catch {
      // ignore storage errors
    }
  }, []);

  const toggleLang = useCallback(() => {
    setLangState((prev) => {
      const next = prev === 'zh' ? 'en' : 'zh';
      try {
        localStorage.setItem(STORAGE_KEY, next);
      } catch {
        // ignore storage errors
      }
      return next;
    });
  }, []);

  const t = useCallback((zhText, enText) => (lang === 'zh' ? zhText : enText), [lang]);

  useEffect(() => {
    document.documentElement.lang = lang === 'zh' ? 'zh-CN' : 'en';
    const root = document.getElementById('root');
    if (!root) return undefined;

    let scheduled = false;
    let applying = false;
    const runSync = () => {
      scheduled = false;
      if (applying) return;
      applying = true;
      try {
        syncDomLanguage(root, lang);
      } finally {
        applying = false;
      }
    };

    runSync();

    const observer = new MutationObserver(() => {
      if (applying || scheduled) return;
      scheduled = true;
      requestAnimationFrame(runSync);
    });
    observer.observe(root, {
      childList: true,
      subtree: true,
      characterData: true,
      attributes: true,
      attributeFilter: ['placeholder', 'title', 'aria-label'],
    });
    return () => observer.disconnect();
  }, [lang]);

  const value = useMemo(() => ({
    lang,
    isZh: lang === 'zh',
    setLang,
    toggleLang,
    t,
  }), [lang, setLang, toggleLang, t]);

  return <LanguageContext.Provider value={value}>{children}</LanguageContext.Provider>;
}

export function useI18n() {
  return useContext(LanguageContext);
}

export function LanguageSwitch({ className = '' }) {
  const { lang, toggleLang } = useI18n();
  return (
    <button
      type="button"
      data-no-i18n="true"
      className={`langSwitchButton ${className}`.trim()}
      onClick={toggleLang}
      aria-label={lang === 'zh' ? 'Switch to English' : '切换为简体中文'}
      title={lang === 'zh' ? 'Switch to English' : '切换为简体中文'}
    >
      <Languages size={15} aria-hidden="true" />
      <span className={lang === 'zh' ? 'active' : ''}>中</span>
      <i>/</i>
      <span className={lang === 'en' ? 'active' : ''}>EN</span>
    </button>
  );
}
