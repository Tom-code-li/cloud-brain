# 医疗知识库“黄金种子数据集”准备任务书（Agent 执行规范）

## 一、 任务背景与目标

你正在为“东软智联云脑诊疗生态平台”构建一套高质量、强对齐的**医疗知识库“黄金种子数据集”**。该数据集将同时导入以下三套检索引擎，支撑 **AI 导诊、智慧处方、AI 病历** 三大核心业务模块：
1. **向量知识库（RAG）**：存储非结构化长文本（药品说明书、诊疗指南、病历规范），用于语义问答与依据溯源。
2. **知识图谱（Neo4j）**：存储实体与多跳关系，用于科室推荐推理、药物相互作用及过敏禁忌的**零幻觉硬规则校验**。
3. **全文检索（Elasticsearch）**：存储标准词典与俗称映射，用于口语化输入归一化及 ICD-10 疾病编码精确匹配。

### 核心约束（必须严格遵守）
* **三库实体 100% 强对齐**：向量文档、Neo4j CSV、ES JSON 中出现的**药品通用名、有效成分、疾病标准名、ICD-10 编码、科室名称**必须完全一致（ID 与名称严禁拼写差异）。
* **医学严谨性**：所有药理作用、禁忌症、相互作用、剂量上限与 ICD-10 编码必须符合真实临床医学常识及《国家处方集》标准，**严禁编造虚假药理规则**。
* **聚焦“黄金病例”闭环**：数据量不必追求大而全，但必须完整覆盖以下 **3~5 个典型临床场景**，确保演示时全链路数据闭环：
  * **场景 1（核心演示）**：有**青霉素过敏史**、且长期服用**阿司匹林**的患者，因“发热、咳嗽、咽痛”就诊（用于触发过敏红牌拦截 + 药物相互作用预警，如布洛芬/华法林/阿司匹林冲突、阿莫西林触发青霉素过敏）。
  * **场景 2（慢病复诊）**：**2 型糖尿病合并高血压**患者复诊开药（覆盖二甲双胍、硝苯地平、厄贝沙坦等常见慢病用药及肾功能/饮食禁忌）。
  * **场景 3（常见急性病）**：**急性胃肠炎**患者就诊（覆盖腹痛、腹泻症状导诊至消化内科，及蒙脱石散、左氧氟沙星、口服补液盐等用药规范）。

---

## 二、 交付目录结构

请严格按照以下目录结构生成所有数据文件（所有文本文件统一使用 **UTF-8 无 BOM** 编码）：

```text
data_seed/
├── vector_docs/                  # 1. 向量知识库原始文档 (Markdown)
│   ├── drug_inserts/             # 药品说明书 (10~15份)
│   ├── clinical_guidelines/      # 临床诊疗指南/处方集摘要 (3~5份)
│   └── emr_standards/            # 电子病历书写规范 (1~2份)
├── neo4j_csv/                    # 2. 知识图谱导入文件 (CSV)
│   ├── nodes_department.csv
│   ├── nodes_disease.csv
│   ├── nodes_symptom.csv
│   ├── nodes_drug.csv
│   ├── nodes_ingredient.csv
│   ├── nodes_allergen.csv
│   ├── rels_disease_symptom.csv
│   ├── rels_disease_department.csv
│   ├── rels_drug_ingredient.csv
│   ├── rels_drug_treats_disease.csv
│   ├── rels_drug_conflict.csv
│   └── rels_ingredient_allergen.csv
├── es_index/                     # 3. 全文检索导入文件 (JSONL)
│   ├── es_icd10_diseases.jsonl
│   └── es_drugs_dict.jsonl
└── golden_test_cases.md          # 4. 配套端到端验证用例说明
```

---

## 三、 详细数据格式规范

### 1. 向量知识库文档 (`vector_docs/*.md`)

为了配合 Spring AI 的 `TokenTextSplitter` 切块及前端**“依据溯源”**展示，每份 Markdown 文档必须遵循以下规范：
* **顶部必须包含 YAML Frontmatter 元数据**（用于写入向量库 `Metadata`）。
* **结构清晰**：使用标准的 `#`、`##`、`###` 标题分段，每个段落尽量控制在 300~500 字以内，避免把药品名和禁忌症拆散在不同上下文中。

**示例（`vector_docs/drug_inserts/amoxicillin.md`）：**
```markdown
---
doc_id: "DOC_DRUG_001"
title: "阿莫西林胶囊药品说明书"
category: "drug_insert"
drug_id: "DRUG_001"
source: "国家药品监督管理局标准说明书"
---

# 阿莫西林胶囊（Amoxicillin Capsules）

## 1. 成分与适应症
本品主要成分为阿莫西林（属青霉素类广谱 β-内酰胺类抗生素）。适用于敏感菌所致的呼吸道感染（如急性支气管炎、肺炎、咽炎）等。

## 2. 用法用量
口服。成人一次 0.5g，每 6~8 小时 1 次，一日剂量不超过 4g。

## 3. 禁忌症与过敏提示
【禁忌】青霉素过敏及青霉素皮肤试验阳性患者禁用。

## 4. 药物相互作用
1. 丙磺舒竞争性地减少本品的肾小管分泌，两者同时应用可引起阿莫西林血浓度升高。
2. 本品与抗凝药（如华法林）合用时，可能增加出血风险。
```

---

### 2. 知识图谱数据 (`neo4j_csv/*.csv`)

所有 CSV 文件第一行为表头，字段值若包含英文逗号请用双引号 `""` 包裹。

#### A. 节点表（Nodes）
| 文件名 | 必填表头字段 | 示例行 |
| :--- | :--- | :--- |
| `nodes_department.csv` | `dept_id,name,description` | `DEPT_01,呼吸内科,"诊治发热、咳嗽、支气管炎、肺炎等呼吸系统疾病"` |
| `nodes_disease.csv` | `disease_id,icd10_code,name,description` | `DIS_001,J06.900,急性上呼吸道感染,"常见由病毒或细菌引起的鼻腔、咽或喉部急性炎症"` |
| `nodes_symptom.csv` | `symptom_id,name` | `SYM_001,发热` |
| `nodes_drug.csv` | `drug_id,generic_name,max_daily_dose,unit,rx_type` | `DRUG_001,阿莫西林胶囊,4.0,g,处方药` |
| `nodes_ingredient.csv` | `ingredient_id,name,drug_class` | `ING_001,阿莫西林,青霉素类抗生素` |
| `nodes_allergen.csv` | `allergen_id,name` | `ALG_001,青霉素` |

#### B. 关系表（Relationships）
| 文件名 | 关系类型 | 必填表头字段 | 示例行 |
| :--- | :--- | :--- | :--- |
| `rels_disease_symptom.csv` | `HAS_SYMPTOM` | `disease_id,symptom_id,weight` | `DIS_001,SYM_001,0.9` |
| `rels_disease_department.csv` | `BELONGS_TO` | `disease_id,dept_id` | `DIS_001,DEPT_01` |
| `rels_drug_ingredient.csv` | `CONTAINS` | `drug_id,ingredient_id` | `DRUG_001,ING_001` |
| `rels_drug_treats_disease.csv` | `TREATS` | `drug_id,disease_id,priority` | `DRUG_001,DIS_001,一线用药` |
| `rels_drug_conflict.csv` | `CONFLICTS_WITH` | `source_drug_id,target_drug_id,severity,reason,source_doc_id` | `DRUG_002,DRUG_003,HIGH,"布洛芬与阿司匹林合用可能拮抗阿司匹林的抗血小板作用并增加胃肠道出血风险",DOC_DRUG_002` |
| `rels_ingredient_allergen.csv` | `TRIGGERS_ALLERGY` | `ingredient_id,allergen_id,severity,reason,source_doc_id` | `ING_001,ALG_001,CRITICAL,"阿莫西林属于青霉素类抗生素，青霉素过敏患者严禁使用",DOC_DRUG_001` |

*(注：`severity` 统一枚举值为 `CRITICAL`（红牌拦截）、`HIGH`（严重警告）、`MEDIUM`（慎用提示）；`source_doc_id` 必须对应向量文档中的 `doc_id`，用于前端溯源跳转。)*

---

### 3. 全文检索数据 (`es_index/*.jsonl`)

使用 **JSON Lines** 格式（每行一个独立 JSON 对象），用于导入 Elasticsearch 并配合 IK 分词器使用。

#### A. 疾病标准词典 (`es_icd10_diseases.jsonl`)
```json
{"disease_id": "DIS_001", "icd10_code": "J06.900", "standard_name": "急性上呼吸道感染", "aliases": ["感冒", "上感", "风热感冒", "着凉发烧"], "dept_name": "呼吸内科"}
{"disease_id": "DIS_002", "icd10_code": "E11.900", "standard_name": "2型糖尿病", "aliases": ["糖尿病", "血糖高", "二型糖"], "dept_name": "内分泌科"}
```

#### B. 药品词典与俗称映射 (`es_drugs_dict.jsonl`)
```json
{"drug_id": "DRUG_001", "generic_name": "阿莫西林胶囊", "brand_names": ["阿莫仙", "弗莱莫星"], "colloquial_names": ["阿莫西林", "青霉素消炎药"], "ingredients": ["阿莫西林"], "rx_type": "处方药"}
{"drug_id": "DRUG_002", "generic_name": "阿司匹林肠溶片", "brand_names": ["拜阿司匹灵"], "colloquial_names": ["阿司匹林", "抗血栓药"], "ingredients": ["阿司匹林"], "rx_type": "处方药"}
```

---

### 4. 配套验证用例 (`golden_test_cases.md`)

请结合你生成的数据，编写 3~5 个端到端测试用例，每个用例需明确写出：
1. **患者画像**（年龄、过敏史、既往史、当前在用药）。
2. **输入模拟**（患者导诊口语描述 / 医患对话片段 / 医生拟开具的处方列表）。
3. **预期系统输出**：
   * ES 归一化结果（匹配到的标准疾病/药品 ID）。
   * Neo4j 推理结果（推荐科室、触发的冲突或过敏拦截路径）。
   * RAG 溯源结果（应命中的 `doc_id` 及对应原文依据）。

---

## 四、 Agent 交付前自检清单

在输出最终结果前，请逐项核对：
- [ ] **ID 一致性**：`rels_*.csv` 中出现的所有 ID 是否都在对应的 `nodes_*.csv` 中存在，无孤立边？
- [ ] **跨库对齐**：`es_drugs_dict.jsonl` 与 `nodes_drug.csv` 中的 `drug_id`、`generic_name` 是否完全一致？
- [ ] **溯源闭环**：`rels_drug_conflict.csv` 和 `rels_ingredient_allergen.csv` 中的 `source_doc_id` 是否都能在 `vector_docs/` 中找到对应文件？
- [ ] **格式合规**：所有 CSV 无多余空行、引号闭合正常；所有 JSONL 每行均为合法 JSON。