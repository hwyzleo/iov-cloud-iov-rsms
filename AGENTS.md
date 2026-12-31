# SPEC-Driven Development 约束文档
- 参考 Notion Page ID: 37d0ec7a4b9280bd8c84c922f57f6d3e

# 全局研发环境与行为准则
- 参考 Notion Page ID: 37d0ec7a4b928005aee8d863af5b2518

# 开源车联网研发与行为准则
- 参考 Notion Page ID: 37d0ec7a4b92802d8915c7c310e24486

# 当前项目需求文档
- 参考 Notion Page ID: 05a0ec7a4b9282cf8e11819433e4c0de
- 变更记录 Notion Page ID: fab0ec7a4b9282bcbcf3816c1757f8c1

# 当前项目设计文档
- 参考 Notion Page ID: d810ec7a4b9283d68eba018f2482ec12
- 变更记录 Notion Page ID: 5a30ec7a4b928278adee81ce026270f8

# 当前项目系统架构文档
- 参考 Notion Page ID: 65f0ec7a4b92821ab48081af352de6fb

# 当前项目功能架构文档
- 参考 Notion Page ID: 55f0ec7a4b928316a8f701bf4e49fe48

# 当前项目数据库文档
- 参考 Notion Page ID: 8060ec7a4b92821e8dd601ac8281d9dd

# 当前项目错误码文档
- 参考 Notion Page ID: 09d0ec7a4b9283b8bcee01146fa6ac0e

# graphify

This project has a graphify knowledge graph at graphify-out/.

Rules:
- Before answering architecture or codebase questions, read graphify-out/GRAPH_REPORT.md for god nodes and community structure
- If graphify-out/wiki/index.md exists, navigate it instead of reading raw files
- For cross-module "how does X relate to Y" questions, prefer `graphify query "<question>"`, `graphify path "<A>" "<B>"`, or `graphify explain "<concept>"` over grep — these traverse the graph's EXTRACTED + INFERRED edges instead of scanning files
- After modifying code files in this session, run `graphify update .` to keep the graph current (AST-only, no API cost)
