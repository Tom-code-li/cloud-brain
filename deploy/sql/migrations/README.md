# 数据库增量迁移脚本规范（第二阶段防冲突铁律）

第一阶段已冻结 `deploy/sql/01-schema.sql`、`02-seed.sql`、`03-drug-rules.sql`。
**第二阶段组员严禁直接编辑上述 3 个基础脚本！**

如某板块在第二阶段确需新增局部字段、索引或演示数据，请在本目录 `deploy/sql/migrations/` 下**新建独立文件**：

- 命名格式：`V2_<板块字母>_<两位序号>__<英文简述>.sql`
- 示例：
  - 板块 A（患者+导诊）：`V2_A_01__triage_media_columns.sql`
  - 板块 B（门诊+病历）：`V2_B_01__emr_quote_index.sql`
  - 板块 C（药房+审方+MCP）：`V2_C_01__more_drug_rules.sql`
  - 板块 D（挂号+医技）：`V2_D_01__exam_dynamic_schema.sql`
  - 板块 E（管理+RAG+测试）：`V2_E_01__rag_doc_categories.sql`

所有迁移脚本必须具备幂等性（`CREATE TABLE IF NOT EXISTS` / `INSERT IGNORE`）。
