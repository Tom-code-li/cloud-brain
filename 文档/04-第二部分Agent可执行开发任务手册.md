# Cloud Brain v2.0 —— 第二部分 AI Coding Agent 可执行开发任务手册

> **文档用途**：本手册专为 AI 编程助手（Antigravity / Claude Code / Cursor / Windsurf / GitHub Copilot Agent 等）编写，可直接作为 Agent 的系统执行说明书。  
> **适用基线**：Git 分支 `refactor/v2-base` / 标签 `v2.0-base-ready`（全仓 16 个 Maven 模块均已通过 368 条 JUnit 测试）。  
> **参考背景**：[01-当前项目功能与重大缺陷审计报告.md](./01-当前项目功能与重大缺陷审计报告.md) | [02-架构重构与AI深度升级方案.md](./02-架构重构与AI深度升级方案.md)

---

## 0. 给组员的 Agent 启动提示词模板（直接复制发给你的 Agent）

```text
请先完整阅读仓库中的 `文档/04-第二部分Agent可执行开发任务手册.md`。
你现在负责【板块 X（请替换为 A / B / C / D / E）】的全部开发任务。
请严格遵守文档第 1 节的所有全局红线、只修改第 2 节授权给【板块 X】的白名单路径、严禁触碰冻结文件与其他板块目录。
请先核对当前 Git 分支（确保基于 v2.0-base-ready 切出本板块专属分支），然后按任务编号逐项实现、补齐单元测试、执行验收命令，并在完成后输出修改文件列表（git diff --name-only）与全部测试通过证明。
```

---

## 1. 全局硬性规则（所有 Agent 必须 100% 遵守）

### 1.1 技术栈与编码规范（已锁定，严禁变更版本）
- **后端栈**：Java 17、`Spring Boot 3.5.0`、`Spring Cloud 2025.0.0`、`Spring Cloud Alibaba 2025.0.0.0`、`Spring AI 1.0.0`、`MyBatis-Plus 3.5.12`。
- **响应协议**：全平台统一返回 `code == 0` 表示成功（公共类 `com.cloudbrain.common.core.api.R<T>`，业务异常抛出 `com.cloudbrain.common.core.exception.BusinessException`，禁止吞异常返回成功，禁止向前端泄露 SQL/堆栈原文）。
- **身份与权限**：
  - 所有服务通过网关 `cloud-gateway:9000` 接入，当前登录用户信息直接从 `com.cloudbrain.common.security.context.UserContextHolder` 读取（`getUserId()`、`getDoctorId()`、`getPatientId()`、`getDeptId()`、`getRoleCode()`、`getDoctorType()`）。
  - 严禁硬编码 `doctorId = 1L`、`deptId = 1L`、操作人姓名或数据库明文密码。
  - 必须执行**数据归属权校验**（患者仅可读写本人 `patientId` 数据；医生操作需校验角色/科室归属）。
- **状态枚举**：严禁随意发明中文/英文状态字符串，必须严格使用 `com.cloudbrain.common.core.constants.DomainStatuses` 中的常量。
- **文件编码（Windows 关键注意事项）**：所有新建/编辑的 `.java`、`.sql`、`.yml`、`.js`、`.vue` 文件必须保存为 **UTF-8 无 BOM（NO BOM）**，避免 javac/H2 解析报 `\ufeff` 非法字符。
- **单测兼容**：各模块 `src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker` 已配置 `mock-maker-subclass`，请勿删除。

### 1.2 绝对禁止修改的文件黑名单（防 Git 合并冲突红线）
任何板块的 Agent **严禁修改**以下公共/冻结文件（除非总控另行通知）：
- `/pom.xml`
- `/cloud-common/**`（包含 `common-core`、`common-security`、`common-mybatis`、`common-mq`、`common-api`）
- `/cloud-gateway/**`
- `/cloud-auth/**`
- `/deploy/docker-compose.yml`、`/deploy/.env.example`、`/deploy/nginx/**`
- `/deploy/sql/01-schema.sql`、`/deploy/sql/02-seed.sql`、`/deploy/sql/03-drug-rules.sql`
- `/services/service-ai/pom.xml`、`/services/service-ai/src/main/resources/application.yml`、`/services/service-ai/src/main/java/com/cloudbrain/ai/ServiceAiApplication.java`、`/services/service-ai/src/main/java/com/cloudbrain/ai/core/**`
- `/frontends/frontend-staff/package.json`、`/frontends/frontend-staff/vite.config.js`、`/frontends/frontend-staff/src/api/http.js`、`/frontends/frontend-staff/src/router/routes.js`、`/frontends/frontend-staff/src/views/LoginView.vue`
- 其他板块的独占目录（详见 `.github/CODEOWNERS`）

### 1.3 数据库增量脚本规范
若你的板块必须增加表、字段、索引或种子数据：
- **禁止**改 `deploy/sql/01-schema.sql` / `02-seed.sql` / `03-drug-rules.sql`；
- 必须在 `deploy/sql/migrations/` 下**新建独立幂等脚本**：`V2_<板块字母>_<两位序号>__<英文简述>.sql`（例：`V2_C_01__seed_more_drug_rules.sql`）。

### 1.4 已冻结的跨服务公共契约（只读调用参考）
1. **OpenFeign 客户端（`cloud-common/common-api/src/main/java/com/cloudbrain/common/api/client/`）**：
   - `RegistrationFeeClient`：`POST /registration/fee/order/charge`、`GET /registration/fee/pending`、`GET /registration/schedules`、`GET /registration/departments`
   - `PharmacyStockClient`：`GET /api/pharmacy/stock`
   - `AiGatewayClient`：`POST /api/ai/prescription/audit`、`GET /api/ai/context`
2. **RabbitMQ 临床事件总线（`cloud-common/common-mq/src/main/java/com/cloudbrain/common/mq/`）**：
   - Exchange：`ClinicalMqConstants.EXCHANGE_CLINICAL`（`cloudbrain.clinical.exchange`）
   - Routing Keys & Payloads：
     - `RK_FEE_PAID` → `FeePaidEvent`
     - `RK_FEE_REFUNDED` → `FeeRefundedEvent`
     - `RK_REGISTRATION_CREATED` → `RegistrationCreatedEvent`
     - `RK_REPORT_PUBLISHED` → `ReportPublishedEvent`
     - `RK_POST_VISIT_PLAN` → `PostVisitPlanEvent`
   - 专属消费队列：`QUEUE_EXAM_FEE_EVENTS`、`QUEUE_PHARMACY_FEE_EVENTS`、`QUEUE_OUTPATIENT_REPORT_EVENTS`、`QUEUE_AI_CLINICAL_EVENTS`、`QUEUE_PATIENT_REMINDER_EVENTS`
3. **Spring AI 公共底座（`services/service-ai/src/main/java/com/cloudbrain/ai/core/`）**：
   - `AiOrchestrator.executeText(...)`：已内置 `PhiMaskingAdvisor` 隐私脱敏、自动写入 `ai_call_log`、自动挂载全部 `AiToolProvider` 与 MCP 工具、无 API Key 时显式降级返回 `degraded = true`。
   - `AiToolProvider`：在你的专属 `service-ai` 子包中实现该接口并标注 `@Component`/`@RestController`，并在方法上标注 Spring AI `@Tool` + `@ToolParam`，框架自动发现注入，无需改任何公共配置。
   - `EncounterContextController`：`GET /api/ai/context?registrationId=&visitId=` 与 `POST /api/ai/context`（表 `encounter_context`），实现诊前→诊中→诊后上下文接力。

---

## 2. 五大板块 Agent 详细执行规格

---

### 【板块 A】患者门户 + AI 导诊（诊前闭环）

#### A.1 分支与独占可写路径白名单
- **Git 分支**：`git checkout -b feat/track-a-patient v2.0-base-ready`
- **允许创建/修改的路径（白名单）**：
  - `services/service-patient/**`
  - `services/service-ai/src/main/java/com/cloudbrain/ai/triage/**`
  - `services/service-ai/src/test/java/com/cloudbrain/ai/triage/**`
  - `frontends/frontend-patient/**`
  - `deploy/rag-docs/triage/**`
  - `deploy/sql/migrations/V2_A_*.sql`

#### A.2 必须完成的功能修复清单
1. **数据归属权与防越权（IDOR 清零）**：
   - 检查 `services/service-patient/src/main/java/com/neu/patient/controller/` 下全部 Controller（`RegistrationController`、`MedicalRecordController`、`PrescriptionController`、`ExamLabController`、`FeeController`、`AiConsultationController`）。
   - 当 `UserContextHolder.getPatientId() != null` 且角色非 `SUPER_ADMIN` 时，强制校验请求参数 `patientId` 及按单据 ID 查询出的记录归属 `record.getPatientId().equals(currentPatientId)`，不匹配则抛出 `BusinessException(403, "无权访问他人诊疗数据")`。
2. **修复 `DrugServiceImpl` SQL `OR` 优先级越权泄漏禁用药**：
   - 文件：`services/service-patient/src/main/java/com/neu/patient/service/impl/DrugServiceImpl.java`
   - 将 `qw.like("drug_name", keyword).or().like("drug_code", keyword); qw.eq("status", 1);` 改为 `qw.and(w -> w.like("drug_name", keyword).or().like("drug_code", keyword)).eq("status", 1);`。
3. **修复挂号核价、并发超卖、状态恢复与科室类型过滤**：
   - 文件：`services/service-patient/src/main/java/com/neu/patient/service/impl/RegistrationServiceImpl.java`、`mapper/DepartmentMapper.java`、`mapper/DoctorScheduleMapper.java`、`mapper/DoctorMapper.java`
   - `DepartmentMapper.findAllActive()` 增加 `AND dept_type = 'OUTPATIENT'`，防止收费/药房/医技窗口暴露为可预约挂号科室。
   - `registerAppointment()`：严禁使用前端传入的 `reg.getRegistrationFee()`，强制读取 `schedule.getRegistrationFee()`；校验 `schedule.getWorkDate()` 不早于今天、校验 `reg.getDoctorId()`/`deptId` 与 `schedule` 一致、校验同一患者同一排班不可重复挂号；改用原子 SQL `UPDATE doctor_schedule SET remain_quota = remain_quota - 1, status = CASE WHEN remain_quota - 1 = 0 THEN '约满' ELSE status END WHERE schedule_id = #{id} AND status = '可预约' AND remain_quota > 0` 防超卖；挂号单号/费用单号改用 `UUID` 或雪花避免毫秒碰撞。
   - `cancelRegistration()`：取消未支付挂号时同步将关联 `fee_order` 置为 `已取消`（防止残余待支付单复活已取消挂号）；取消后释放余号用原子 SQL 恢复，且若原状态为 `约满` 需同步恢复为 `可预约`；已支付退费同步更新 `fee_order_item.status = '已退费'`。
   - 统一排班状态判断，全部对齐 `DomainStatuses.ScheduleStatus`（`可预约`/`约满`/`停诊`/`已过期`，移除不一致的 `'停用'`/`'active'`）。
4. **患者缴费对接统一收费中心**：
   - 文件：`services/service-patient/src/main/java/com/neu/patient/service/impl/FeeServiceImpl.java`
   - 通过已冻结的 `RegistrationFeeClient.chargeFeeOrder(...)`（`common-api`）代理执行全类型订单缴费（`REGISTRATION`/`EXAM_LAB_ORDER`/`PRESCRIPTION`），确保缴费后正确写入 `payment_record` 并触发下游医技/药房事件；保留本地降级或清晰错误提示，确保绝不误改挂号状态。
5. **修复患者 Web 前端认证与页面缺陷（`frontends/frontend-patient/`）**：
   - `src/views/Login.vue`、`src/views/EditProfile.vue`、`src/views/Profile.vue`：对接统一认证中心 `/api/auth/login`、`/api/auth/login-force`、`/api/auth/register`、`/api/auth/logout`、`/api/auth/change-password`，登录后将 `token` 存入 `sessionStorage.setItem('patient_token', data.token)`，保存 `userId` 和 `patientId`；密码修改与登出统一调用 `/api/auth/logout`（前端 `Profile.vue` 身份证号脱敏展示如 `310101********0021`）。
   - `src/views/Appointment.vue`：停诊状态判断改为 `'停诊'`（对齐后端）。
   - `src/views/Fees.vue`：读取路由参数 `route.query.feeOrderId` 自动高亮定位待支付订单。
   - `src/views/MyAppointments.vue`：状态筛选补齐 `'已完成'`；`src/views/ExamReports.vue` 修正 `'待缴费'` 标签。
   - 补齐药品查询页（调用 `/api/drug/search`）与检查检验报告详情页（调用 `/api/exam/report/{reportId}`）及诊后服药提醒展示区（读取 `medication_reminder` 表接口）。

#### A.3 AI 导诊与多模态进阶升级（核心得分项）
1. **升级 `com.cloudbrain.ai.triage`（位于 `services/service-ai`）**：
   - 完善 `RedFlagGuard`（扩展急危重症红旗规则库：胸痛大汗、卒中 FAST、严重呼吸困难、高热抽搐、呕血/黑便休克、孕妇大出血等），命中即返回 `emergencyBlocked: true` 与急诊引导卡片，阻断普通预约。
   - **多模态化验单/药盒识别接口**：新增 `POST /api/ai/triage/multimodal`（接收图片上传或 MinIO 对象 URL），在 `service-patient` 增加图片上传至 MinIO（或本地对象存储回退）接口；使用 Spring AI `UserMessage.builder().text(...).media(new Media(mimeType, resource)).build()` 调用 `qwen-vl-max`（配置化读取 `cloudbrain.ai.vision-model`，无 Key 时显式降级返回 `degraded: true` + 示例解析 JSON），抽取异常检验指标或药品名称、用法与推荐科室。
   - **RAG 导诊检索 + Tool Calling 一键挂号**：结合 `VectorStore` 检索 `deploy/rag-docs/triage/` 分诊知识，通过 `TriageAiController` 内的 `@Tool` 方法调用 `RegistrationFeeClient` 查询真实活跃科室与未来可预约排班，输出包含“推荐科室、推荐医生、可约排班列表、风险等级、RAG 参考来源”的结构化 JSON。
   - **预问诊摘要沉淀（上下文接力）**：患者通过导诊确认挂号后，调用 `POST /api/ai/context` 将 `preTriageSummary`（结构化主诉/症状持续时间/伴随症状/多模态解析摘要）写入 `encounter_context` 表，供板块 B 门诊医生接诊自动带入。
2. **患者端 `AiCenter.vue` 升级**：
   - 支持文本咨询 + 上传化验单/药盒图片预览与解析结果卡片；
   - 命中 Red-Flag 时渲染醒目红色急诊警示弹窗并禁用普通挂号按钮；
   - 导诊推荐卡片增加“一键跳转预约该科室/医生”并携带 `consultationId` 完成预问诊绑定。

#### A.4 板块 A 必须完成的测试与验收命令
- 新增/更新 JUnit 单测：归属权越权拦截测试、`DrugServiceImpl` 禁用药过滤测试、`RegistrationServiceImpl` 权威核价与超卖/取消回补测试、`RedFlagGuard` 全规则与多模态降级测试。
- 执行验收命令（必须全部通过）：
  ```bash
  mvn test -pl services/service-patient,services/service-ai -am
  cd frontends/frontend-patient && npm install && npm test && npm run build
  git diff --name-only v2.0-base-ready
  ```

---

### 【板块 B】门诊工作站 + AI 病历（诊中核心闭环）

#### B.1 分支与独占可写路径白名单
- **Git 分支**：`git checkout -b feat/track-b-outpatient v2.0-base-ready`
- **允许创建/修改的路径（白名单）**：
  - `services/service-outpatient/**`
  - `services/service-ai/src/main/java/com/cloudbrain/ai/emr/**`
  - `services/service-ai/src/test/java/com/cloudbrain/ai/emr/**`
  - `frontends/frontend-staff/src/views/PatientView.vue`
  - `frontends/frontend-staff/src/views/MedicalHomeView.vue`
  - `frontends/frontend-staff/src/views/ExamRequestView.vue`
  - `frontends/frontend-staff/src/views/LabRequestView.vue`
  - `frontends/frontend-staff/src/views/ConsultRecordView.vue`
  - `frontends/frontend-staff/src/views/AiReportView.vue`
  - `frontends/frontend-staff/src/views/AiReportDetailView.vue`
  - `frontends/frontend-staff/src/views/DiagnosisView.vue`
  - `frontends/frontend-staff/src/views/DiagnosisDetailView.vue`
  - `frontends/frontend-staff/src/views/PrescriptionView.vue`
  - `frontends/frontend-staff/src/views/PrescriptionDetailView.vue`
  - `frontends/frontend-staff/src/views/FeeQueryView.vue`
  - `frontends/frontend-staff/src/api/outpatient.js`
  - `frontends/frontend-staff/src/stores/patientStore.js`
  - `frontends/frontend-staff/src/router/modules/outpatient.js`
  - `deploy/sql/migrations/V2_B_*.sql`

#### B.2 必须完成的功能修复清单
1. **权威核价、库存预校验与防篡改**：
   - 文件：`services/service-outpatient/src/main/java/com/doctor/platform/examlab/service/ExamLabOrderService.java`、`prescription/service/PrescriptionService.java`
   - `ExamLabOrderService`：必须按 `itemId` 从 `medical_item` 表查询权威 `price`、`item_name`、`item_code`、`dept_id`（拒绝停用项目与 `quantity <= 0`），按执行科室自动分组拆单，严禁信任前端传入的价格与负数。
   - `PrescriptionService`：注入 `DrugMapper`，按 `drugId` 查询权威 `sale_price`、校验 `status == 1` 且 `stock_quantity >= quantity`、拒绝 `quantity <= 0`；统一由后端求和计算 `prescription.total_amount` 与 `fee_order.total_amount` 杜绝金额分歧；`doctorId` 从 `UserContextHolder.getDoctorId()` 获取；不再在开方时硬编码 `auditStatus = "审核通过"`（改为通过 `AiGatewayClient.auditPrescription(...)` 完成审方，若无阻断级冲突或医生填写警示级强制放行理由后记录 `audit_note`）。
   - 新增 `GET /api/prescriptions?visitId=` 接口返回处方主表及明细列表。
2. **事务、状态机与查询完整性修复**：
   - 文件：`services/service-outpatient/src/main/java/com/doctor/platform/modules/outpatient/service/OutpatientWorkbenchService.java`、`examlab/service/ExamLabReportService.java`
   - 为 `saveMedicalRecord`、`saveFinalDiagnosis`、`startEncounter`、`skipExam`、`skipLab`、`markReportReviewed` 补齐 `@Transactional` 及实体判空（消除全部 NPE，找不到抛 `BusinessException(404, ...)`）。
   - `saveMedicalRecord`：当 `recordId == null` 时先查该 `visitId` 是否已存在病历（防止重复插入引发 `TooManyResultsException` 与唯一键冲突）；禁止将 `已完成`/`待处置`/`待确诊`/`待检查检验` 就诊状态错误回退为 `接诊中`；终诊时补齐写入 `medical_record.completed_at`、`outpatient_visit.finished_at` 及联动更新 `registration.status`。
   - `ExamLabReportService`：先按 `visitId` 关联 `exam_lab_order` 过滤再分页/限制条数（修复先 `LIMIT 50` 导致静默丢数据 Bug）；`markReportReviewed` 仅允许回阅 `status = '已发布'` 的报告（禁止回阅草稿），且仅当该 `visitId` 下所有已发布报告均已回阅时才推进就诊状态至 `待确诊`。
   - 监听 RabbitMQ `ClinicalMqConstants.QUEUE_OUTPATIENT_REPORT_EVENTS`（`ReportPublishedEvent`），同步更新 `outpatient_visit` 与 `encounter_context.report_ai_summary`。
3. **修复门诊前端全部交互 Bug（`frontends/frontend-staff/` 门诊白名单内）**：
   - `src/stores/patientStore.js`：初始化时从 `sessionStorage` 恢复 `his-active-patient`（带 `try/catch`），修复刷新页面丢当前患者上下文问题；`loadRequestDraft` 加 `try/catch`。
   - `src/views/MedicalHomeView.vue`：保存病历后将后端返回的 `recordId` 写回 `patientStore`，消除后续页面报“缺少病历上下文”；传给 AI 的 `patientId` 使用数字型 `patient.patientId` 而非字符串 `patientNo`。
   - `src/views/PrescriptionDetailView.vue`：总价改为 `sum(item.price * item.count)`；修复批量删除按钮 `@click` 与复选框双向绑定；优先提交 `finalDiagnosis`。
   - `src/views/AiReportDetailView.vue`：医生修改的 `diagnosisOpinion` 同步写回 `patientStore`；解除“未调用 AI 就禁止回阅/进入确诊”的强阻塞。
   - `src/views/FeeQueryView.vue`：将单向 `:model-value` 改为 `v-model` 支持实际按患者编号/姓名检索；为各门诊视图异步调用补齐 `try/catch` 错误提示。

#### B.3 AI 病历与上下文接力进阶升级（核心得分项）
1. **诊前→诊中上下文自动预填充**：
   - `OutpatientWorkbenchService.getPatientContext(...)` 通过 `AiGatewayClient.getEncounterContext(registrationId, visitId)` 读取 `encounter_context`；
   - 前端 `MedicalHomeView.vue` 打开接诊页时自动展示“诊前 AI 预问诊摘要卡片”，并支持一键填入主诉/现病史/过敏史，同时把多模态化验单解析结果展示给医生参考。
2. **升级 `com.cloudbrain.ai.emr`（位于 `services/service-ai`）—— 伴随式语音录入 + 原文溯源高亮**：
   - 新增 `POST /api/ai/emr/voice-to-emr`（支持上传浏览器录制音频 `MultipartFile` 或直接提交医患对话文本）：
     - 若为音频：存 MinIO（或本地临时存储）并调用阿里云百炼 `paraformer-v2`（或兼容 ASR 接口，无 Key 时支持示例转写降级 `degraded: true`）输出带说话人标识的医患对话文本；
     - 使用 Spring AI `BeanOutputConverter<EmrStructuredDraft>` 将对话文本抽取为严格 JSON 结构：包含 `chiefComplaint`、`presentIllness`、`pastHistory`、`allergyHistory`、`physicalExam`、`preliminaryDiagnosis`、`treatmentAdvice`，**每个字段均附带 `{ value, sourceQuote, confidence }`（`HIGH`/`MEDIUM`/`LOW`）**，并持久化至 `encounter_context.emr_ai_draft`！
   - 新增 `POST /api/ai/emr/post-report-analysis`：聚合结构化 `exam_result_feature` + `lab_result_item`（修复原门诊 AI 遗漏数值检验指标与未过滤草稿、误判 `allergy_history="无"` 为过敏的缺陷）生成诊中综合解读。
   - 前端 `MedicalHomeView.vue` 新增“伴随式语音/对话生成病历”抽屉：点击任意 AI 预填字段，右侧对话栏自动高亮定位对应 `sourceQuote` 原句；`LOW` 置信度字段自动标黄提示医生复核。
3. **门诊处方页对接智慧处方审方交互**：
   - 在 `PrescriptionDetailView.vue` 提交处方前调用 `POST /api/ai/prescription/audit`（板块 C 实现的契约接口）：
     - 返回 `BLOCK`（红）：禁用提交并展示冲突明细、替代用药建议与 **RAG 说明书/规范条款引用来源**；
     - 返回 `WARN`（黄）：弹窗要求医生填写“临床强制放行理由”（非空），留痕后方可提交；
     - 返回 `PASS`（绿）：直接放行提交。

#### B.4 板块 B 必须完成的测试与验收命令
- 新增/更新 JUnit 单测：权威核价防负数测试、病历防重复插入与状态机防回退测试、报告回阅过滤草稿测试、`EmrAiController` 结构化抽取与降级测试。
- 执行验收命令：
  ```bash
  mvn test -pl services/service-outpatient,services/service-ai -am
  cd frontends/frontend-staff && npm install && npm test -- tests/unit/outpatient*.test.js tests/unit/patientStore.test.js
  git diff --name-only v2.0-base-ready
  ```

---

### 【板块 C】药房工作站 + 智慧处方审方引擎 + MCP 诊后闭环

#### C.1 分支与独占可写路径白名单
- **Git 分支**：`git checkout -b feat/track-c-pharmacy-mcp v2.0-base-ready`
- **允许创建/修改的路径（白名单）**：
  - `services/service-pharmacy/**`
  - `services/service-ai/src/main/java/com/cloudbrain/ai/prescription/**`
  - `services/service-ai/src/test/java/com/cloudbrain/ai/prescription/**`
  - `services/mcp-hospital-server/**`
  - `frontends/frontend-staff/src/views/pharmacy/**`
  - `frontends/frontend-staff/src/api/pharmacy.js`
  - `frontends/frontend-staff/src/router/modules/pharmacy.js`
  - `deploy/rag-docs/pharmacy/**`
  - `deploy/sql/migrations/V2_C_*.sql`

#### C.2 必须完成的功能修复清单
1. **彻底根治药房发药、库存与退药 P0 缺陷（`services/service-pharmacy/.../DispenseServiceImpl.java`）**：
   - **发药门禁与原子扣库存**：`markDispensed()` 必须校验 `prescription.fee_status == '已支付'` 且 `audit_status == '审核通过'`；用原子 SQL `UPDATE pharmacy_dispense SET status = '已发药', dispensed_at = NOW() WHERE dispense_id = :id AND status = '待发药'` 防并发双发；扣减库存改用原子 SQL `UPDATE drug SET stock_quantity = stock_quantity - :qty WHERE drug_id = :drugId AND stock_quantity >= :qty`，影响行数为 0 时**立即抛 `BusinessException(409, "库存不足，无法发药")`**（彻底删除原 `after < 0` 静默归零强发的灾难逻辑！）。
   - **修复外键/操作人张冠李戴**：所有写入 `drug_stock_record.operator_user_id` 和 `pharmacy_return.operator_user_id` 的位置，统一取 `UserContextHolder.getUserId()`，严禁再把 `pharmacy_doctor_id`（`doctor_id`）当作 `user_id` 写入。
   - **彻底修复退药 6 大 Bug**：
     - 禁止对 `待发药` 状态退药（仅允许 `已发药` 或 `部分退药`）；
     - `return_no` 改为 `"RET" + yyyyMMddHHmmss + UUID前6位`，彻底解决同单退多药主键冲突必崩问题；
     - 校验 `refundQuantity > 0` 且对同请求内重复 `drugId` 合并求和，总量不得超过 `原发药数量 - 历史已退数量`；
     - 支持**明细级部分退药**：仅当所有处方明细全部退完时才将 `pharmacy_dispense`/`prescription` 置为 `已退药`，否则置为 `部分退药`；
     - 修复 `loadRefundTime` 兼容 `LocalDateTime` 与 `Timestamp`；
     - 退药完成后发布退费联动事件或记录标准退药明细，防止库存与账务脱节。
   - **库存管理修正**：`updateStock` 拒绝负数库存；库存预警级别统一读取表内 `drug.warning_quantity`（与 `/stats` 口径一致）；停止覆盖 `drug.manufacturer` 字段；`listQueue` 默认查待发药，`listHistory` 查已发药/退药历史。
   - **接入 RabbitMQ 消费**：监听 `ClinicalMqConstants.QUEUE_PHARMACY_FEE_EVENTS`（`FeePaidEvent` 且 `businessType == PRESCRIPTION`）自动幂等创建 `pharmacy_dispense` 待发药记录；监听 `FeeRefundedEvent` 自动取消未发药的 `pharmacy_dispense`。
2. **修复药房前端全部 Bug（`frontends/frontend-staff/src/views/pharmacy/`）**：
   - `StockManagement.vue`：补货提交成功后立刻刷新 `loadRows()` 并在 Toast 显示真实最新库存，消除连续补货覆盖前值 Bug；补齐 `try/catch`。
   - `DispatchManagement.vue`：发药人从 `useAuthStore().state.user?.name` 读取，不再硬编码 `'药房药师'`。
   - `RefundManagement.vue`：勾选单个药品复选框时自动初始化 `refundQuantity = 1`；提交成功弹出 `ElMessage.success` 并刷新列表，补齐 `try/catch`。

#### C.3 智慧处方双引擎 + MCP 诊后闭环（核心得分项）
1. **智慧处方五维硬审方 + RAG 可解释溯源（`services/service-ai/.../prescription/`）**：
   - 完善 `POST /api/ai/prescription/audit`（严格遵循 `common-api` 的 `PrescriptionAuditRequestDto` → `PrescriptionAuditResultDto` 契约）并新增 `POST /api/ai/prescription/recommend`（根据诊断与病历给用药建议）：
   - **Tool Calling 五维硬规则检查**（通过 `@Tool` 查询 MySQL `drug_interaction_rule` 表 + 调用 `PharmacyStockClient` 查药房实时库存）：
     1. `ALLERGY`（患者过敏史与药品/交叉过敏冲突 → `BLOCK`/`WARN`）
     2. `DDI`（处方内两两药品相互作用冲突，如布洛芬+阿司匹林 → `BLOCK`）
     3. `DUPLICATE`（同药或同类重复用药 → `WARN`）
     4. `DOSAGE`（超单日最大剂量或特殊人群/既往病史禁忌，如肾不全禁用二甲双胍 → `BLOCK`/`WARN`）
     5. `STOCK`（调用 `PharmacyStockClient` 实时核验库存，缺货或低于预警提示替代药 → `BLOCK`/`WARN`）
   - **RAG 条款溯源**：结合 `VectorStore` 检索 `deploy/rag-docs/pharmacy/` 国家处方集与药品说明书条款，将命中片段填充至 `citations: [{ docName, section, snippet }]`；同时把审查快照写入 `encounter_context.prescription_audit_snapshot`。
2. **MCP 诊后闭环真实落地（`services/mcp-hospital-server/`）**：
   - 完善 `HospitalPostVisitTools` 的 3 个真实 MCP 工具：
     - `verify_pharmacy_stock_and_reserve`：通过 `PharmacyStockClient` 实时查询 `service-pharmacy` 库存并返回真实余量与预警状态；
     - `build_and_push_medication_schedule`：将处方明细转化为结构化早/中/晚服药时间表 + 饮食禁忌，生成标准 **iCalendar (`.ics`) 日程文件内容**（存入 MinIO 或返回下载链接），写入 `medication_reminder` 表，并发布 `PostVisitPlanEvent`（`ClinicalMqConstants.RK_POST_VISIT_PLAN`）或写入 `encounter_context.post_visit_plan`；
     - `send_followup_reminder`：持久化复诊提醒记录。
   - 在 `services/service-ai/.../prescription/` 中增加 RabbitMQ 监听器：监听处方缴费/发药事件后，通过 `AiOrchestrator`（自动启用 MCP Client 连接 `mcp-hospital-server:9701`）自动触发诊后服药时间表生成与推送闭环！

#### C.4 板块 C 必须完成的测试与验收命令
- 新增/更新 JUnit 单测：药房缺货拒绝发药测试、多药品同单退药不冲突测试、未发药禁止退药与部分退药测试、五维硬审方（过敏/DDI/剂量/库存）全命中测试、MCP 工具单测。
- 执行验收命令：
  ```bash
  mvn test -pl services/service-pharmacy,services/service-ai,services/mcp-hospital-server -am
  git diff --name-only v2.0-base-ready
  ```

---

### 【板块 D】挂号收费中心 + 医技检查检验工作站（院内履约与资金闭环）

#### D.1 分支与独占可写路径白名单
- **Git 分支**：`git checkout -b feat/track-d-reg-exam v2.0-base-ready`
- **允许创建/修改的路径（白名单）**：
  - `services/service-registration/**`
  - `services/service-medical-exam/**`
  - `frontends/frontend-staff/src/views/registration/**`
  - `frontends/frontend-staff/src/views/ExamListView.vue`
  - `frontends/frontend-staff/src/views/ExamDetailView.vue`
  - `frontends/frontend-staff/src/views/LabListView.vue`
  - `frontends/frontend-staff/src/views/LabDetailView.vue`
  - `frontends/frontend-staff/src/api/registration.js`
  - `frontends/frontend-staff/src/api/registrationHttp.js`
  - `frontends/frontend-staff/src/api/registrationAiHttp.js`
  - `frontends/frontend-staff/src/api/medicalExam*.js`
  - `frontends/frontend-staff/src/router/modules/registration.js`
  - `frontends/frontend-staff/src/router/modules/examLab.js`
  - `deploy/sql/migrations/V2_D_*.sql`

#### D.2 挂号收费中心修复与升级（`services/service-registration/` + 挂号前端）
1. **根治资金与状态机 P0 漏洞（`RegistrationJdbcRepository.java` & `RegistrationWorkflowService.java`）**：
   - **消除免付挂号**：`createOnlineRegistration` 忽略/移除客户端传入的 `paid` 布尔值，新建线上挂号一律为 `fee_status = '待支付'`、`status = '待支付'`、`queue_no = NULL`。
   - **消除未支付退费漏洞**：`checkRefund` 与 `refund` 必须强校验 `feeOrder.status == '已支付'`，未支付订单一律返回 `refundable = false` 并拒绝退费；退费使用原子条件更新 `WHERE fee_order_id = ? AND status = '已支付'` 防并发双退。
   - **消除重复收费与状态回退**：`chargeFeeOrder` 强校验 `WHERE fee_order_id = ? AND status = '待支付'`，已支付订单直接抛 409 禁止重复收费。
   - **退检查/处方费联动撤销下游单据**：`refund()` 当 `businessType == EXAM_LAB_ORDER` 时撤销未执行的 `exam_lab_order`/`exam_lab_order_item`；当 `businessType == PRESCRIPTION` 时撤销未发药的 `prescription`/`pharmacy_dispense`；同时发布 `FeeRefundedEvent` 到 RabbitMQ！
   - **排班防超卖与状态联动**：扣减余号必须加 `AND status = '可预约' AND remain_quota > 0`，归零时自动置 `status = '约满'`；退号回补余号时从 `约满` 恢复为 `可预约`。
   - **叫号与并发安全**：`listQueue` 与 `callNext` 必须加 `AND r.queue_no IS NOT NULL`（防未确认线上挂号插队），并用 `FOR UPDATE` 或原子条件更新防双叫号；`nextBusinessNo` 改用 `UUID`/时间序列彻底取代无锁 `max(id)+1`；`syncPatient` 仅覆盖非空字段（严禁把已有过敏史/既往史清空）；操作人 `operator_user_id` 从 `UserContextHolder.getUserId()` 填充；移除逐行元数据扫描 `getMetaData().getTables(null, ...)` 消除 N+1 性能灾难。
2. **发布 RabbitMQ 临床事件**：
   - 缴费成功（`chargeRegistration` / `chargeFeeOrder`）事务提交后发布 `FeePaidEvent`（`ClinicalMqConstants.RK_FEE_PAID`）；
   - 挂号成功发布 `RegistrationCreatedEvent`（`ClinicalMqConstants.RK_REGISTRATION_CREATED`）。
3. **修复挂号前端 Bug（`frontends/frontend-staff/src/views/registration/`）**：
   - `OfflineRegistration.vue`：监听患者姓名/身份证/手机号改动时清空缓存 `patient.value = null`，防止换患者提交复用旧 `patientId`。
   - `RegistrationDashboard.vue` / `RefundManagement.vue`：移除危险默认 `feeOrderId: 1` / `registrationId: 1`，改为必须显式选择/输入；补齐所有异步操作的 `try/catch` 错误提示。

#### D.3 医技检查检验修复与升级（`services/service-medical-exam/` + 医技前端）
1. **彻底解决多项目订单死锁与未缴费采样绕过（`MedicalExamWorkflowService.java`）**：
   - **状态机下沉到明细 `exam_lab_order_item`**：
     - `executeOrder` 校验 `order.feeStatus == '已支付'` 且 `item.status == '待执行'`，更新 `item.status = '已执行'` 与 `item.executedAt = now`，父单 `order.status` 置为 `执行中`（不再因父单已 `执行中` 而永久锁死第 2..N 个项目！）；
     - `confirmSample` **补齐 `order.feeStatus == '已支付'` 强校验**，校验 `item.status == '待执行'`，更新 `item.status = '已执行'` 并保留独立 `sampleId` 字段不被 `saveLabResult` 覆盖；
     - `saveExamResult` / `saveLabResult` 禁止覆盖已 `已完成`/`已发布`/`已回阅` 明细；按数据库 `item.getItemName()` 而非客户端 `request.itemName()` 查找模板；修复心电图异常（房颤/早搏标 `ABNORMAL`）与 CT 正常表现（“双肺纹理清晰”标 `NORMAL`）反转 Bug；
     - `allItemsHavePublishedReports` 同时认可 `已发布` 与 `已回阅` 两种状态，防止门诊提前回阅导致父单永久卡死；
     - 修复 `ReportNoGenerator` 并发主键冲突（改用 `RPT + yyyyMMdd + UUID前8位`）并将 AI 草稿生成移出 `@Transactional` 外部，防止长耗时 HTTP 占死数据库连接；
     - 修复 `toLocalDateTime`/`toLocalDate` 兼容 `java.sql.Timestamp`/`java.sql.Date`，修复 `findOrderItemDetail` 漏选 `o.visit_id`，移除 GET 请求里的数据库写副作用。
2. **动态项目指标模板 + MinIO 报告 + RabbitMQ 联动**：
   - 扩展检验检查模板支持 `medical_item` 中全部常见项目（或提供通用结构化模板兜底，不再对 8 项之外报错 `"不支持的检查/检验项目"`）。
   - 监听 `ClinicalMqConstants.QUEUE_EXAM_FEE_EVENTS`（`FeePaidEvent` / `FeeRefundedEvent`）自动流转医技单状态；发布报告时发布 `ReportPublishedEvent`（`ClinicalMqConstants.RK_REPORT_PUBLISHED`）。
   - 修复 `ExamDetailView.vue` / `LabDetailView.vue` 监听 `route.params.orderItemId` 变化重新加载，补齐 `try/catch`。

#### D.4 板块 D 必须完成的测试与验收命令
- 新增/更新 JUnit 单测：挂号未支付禁退费/防重复收费/防超卖/未确认不插队测试；医技多项目连续执行不死锁、未缴费采样被拒、发布报告回填 `report_id` 测试。
- 执行验收命令：
  ```bash
  mvn test -pl services/service-registration,services/service-medical-exam -am
  git diff --name-only v2.0-base-ready
  ```

---

### 【板块 E】管理端 + RAG 知识库与 AI 效能治理 + E2E 自动化测试

#### E.1 分支与独占可写路径白名单
- **Git 分支**：`git checkout -b feat/track-e-admin-rag v2.0-base-ready`
- **允许创建/修改的路径（白名单）**：
  - `services/service-admin/**`
  - `services/service-ai/src/main/java/com/cloudbrain/ai/rag/**`
  - `services/service-ai/src/main/java/com/cloudbrain/ai/analytics/**`
  - `services/service-ai/src/test/java/com/cloudbrain/ai/rag/**`
  - `frontends/frontend-admin/**`
  - `tests/e2e/**`
  - `deploy/observability/**`
  - `deploy/sql/migrations/V2_E_*.sql`

#### E.2 管理端前后端 Bug 清零（`services/service-admin/` + `frontends/frontend-admin/`）
1. **后端缺陷修复**：
   - `DoctorQueryServiceImpl.buildListWrapper`：将 `.like(title).or().like(specialty)` 加上 `.and(w -> ...)` 括号分组（消除击穿科室/状态过滤的 SQL 优先级 Bug），并支持按 `sys_user.real_name` 和 `doctor.doctor_no` 模糊检索；修复角色查询 N+1；补齐 `exportDoctors` 中的 `loginUsername`/`roleName`/`email` 字段。
   - `ScheduleQueryServiceImpl.countActiveSchedulesByDoctor`：将错误状态 `"待接诊"/"已开放"` 修正为 `DomainStatuses.ScheduleStatus.AVAILABLE`（`"可预约"`），恢复停用医生防误操作保护！修复 `toResponse` 返回 `schedule.getDeptId()` 而非 `doctor.getDeptId()`；移除 `GET /schedules` 里的逐行写库副作用。
   - `DepartmentCommandServiceImpl` / `RoleCommandServiceImpl` / `DoctorCommandServiceImpl`：补齐 `deptCode` 唯一性校验、父子科室循环检测、删除前子科室/关联用户/挂号记录依赖检查、保护 `SUPER_ADMIN` 系统角色不可删除停用、`DeptCodeGeneratorImpl.fallbackCode` 仅保留 ASCII 字母避免生成中文科室码、`TEMP_` 改 UUID 防同毫秒撞车。
   - `AISuggestionServiceImpl`：修复 `parseAiDetails` 漏设 `status = PENDING`、校验 AI 输出 `doctorId` 归属与日期范围上限（防 DoS）、修复按历史工作量均衡统计（替换空 `HashMap`）、修复部分采纳+部分驳回父状态误覆盖及 `endDate` 错赋 `startDate` Bug。
   - 为全部 `/api/admin/**` Controller 加上 `@RequireRole(DomainStatuses.RoleCode.SUPER_ADMIN)` 注解双保险。
2. **前端缺陷修复（`frontends/frontend-admin/`）**：
   - `src/views/admin/Department.vue`：将 `doctorEditData.id = row.id` 修正为 `row.doctorId`（修复医生编辑保存静默失效）；补全 `<Setting />` 图标导入；支持编辑/删除带子科室的父科室与清空父科室；搜索框加 300ms 防抖。
   - `src/views/admin/Doctor.vue`：提交表单保留 `loginUsername`；修复取消强制停用确认框后误弹第二个确认框的 `catch` 逻辑；状态开关增加 `@click.stop` 防触发行详情弹窗；移除不存在的 `hireDate` 字段。
   - `src/views/admin/Schedule.vue`：修正 `defaultFeeByTitle` 判断顺序（先判断 `"副主任医师"` 再判断 `"主任医师"`）；统一状态字符串为 `"停诊"`；创建排班传递 `registrationFee`；为批量采纳/驳回/删除补齐 `catch` 并同步更新状态。
   - `src/views/admin/Role.vue`：状态开关改为 `@click.stop`；`src/router/index.js` 在首屏进入前调用 `userStore.fetchInfo()` 校验真实 Token 有效性。

#### E.3 RAG 知识库管理 + AI 效能大屏 + 10 步 E2E 自动化测试（核心得分项）
1. **RAG 知识库可视化管理（`service-ai/.../rag/` + `frontend-admin` 新增页面）**：
   - 完善 `RagKnowledgeController`：支持上传 `.md` / `.txt` / `.pdf` 医学指南与药品说明书（存 MinIO + 通过 Spring AI `MarkdownDocumentReader` / `TokenTextSplitter` 切片写入 `RedisVectorStore`，记录 `rag_knowledge_doc`）、删除文档及重建索引、在线相似度检索调试接口（返回命中片段与 `metadata.docName`）。
   - 新增启动时自动导入 `deploy/rag-docs/` 下基线语料的按需初始化接口 `POST /api/ai/rag/init-baseline`。
   - 在 `frontend-admin` 新增 `/rag-knowledge` 菜单与页面（文档上传、切片数/状态列表、删除、在线提问命中测试）。
2. **AI 诊疗效能大屏（`service-ai/.../analytics/` + 升级 `frontend-admin/src/views/Dashboard.vue`）**：
   - 扩展 `AiAnalyticsController` 基于真实 `ai_call_log` 提供：按场景分布（导诊/病历/审方/排班）调用量、成功率与降级率、平均响应耗时、Token 消耗趋势、高危处方拦截统计与医生采纳率。
   - 改造 `Dashboard.vue` 替换原硬编码假数据（如“在线用户=1”），真实接入科室/医生/排班统计与 AI 效能大屏卡片/图表。
3. **10 步全链路自动化 E2E 冒烟测试套件（`tests/e2e/`）**：
   - 编写可一键执行的脚本 `tests/e2e/e2e_smoke.py`（仅依赖 Python 标准库或 `requests`/`pytest`）+ `tests/e2e/README.md`，经 `cloud-gateway:9000` 自动验证：
     1. 管理员登录 + 建排班 + 校验患者访问 `/api/admin/**` 被网关 403 拦截；
     2. 患者登录 + AI 导诊（含 Red-Flag 急诊拦截验证）+ 在线挂号 + 缴费；
     3. 门诊医生登录 + 读取诊前预问诊摘要 + AI 病历抽取 + 开检查检验单；
     4. 收费员确认缴费；
     5. 医技检查/检验医生执行 + 录入指标 + 发布报告；
     6. 门诊医生回阅报告（验证结构化指标非空）+ 终诊 + 智慧处方审方（验证青霉素过敏硬性拦截）+ 改开安全处方；
     7. 缴费激活药房发药单；
     8. 药房医生核验发药并验证库存原子扣减；
     9. 验证 MCP 诊后服药时间表生成；
     10. 管理员查看 AI 效能大屏确认 `ai_call_log` 真实记录增长。

#### E.4 板块 E 必须完成的测试与验收命令
- 执行验收命令：
  ```bash
  mvn test -pl services/service-admin,services/service-ai -am
  cd frontends/frontend-admin && npm install && npm test && npm run build
  git diff --name-only v2.0-base-ready
  ```

---

## 3. Agent 提交前自检清单（每个板块完成时必须核对）

1. **零越界自检**：运行 `git diff --name-only v2.0-base-ready`，确认所有改动文件路径 **100% 落在本板块白名单内**，未改动任何第 1.2 节黑名单文件。
2. **零秘钥泄露自检**：确认未提交 `.env`、真实 API Key、数据库明文密码或本机绝对路径日志。
3. **无 BOM 自检**：确认新增/修改的 `.java` 与 `.sql` 文件均无 UTF-8 BOM 头。
4. **测试全绿自检**：本板块对应后端模块 `mvn test -pl ... -am` 全部通过（0 Failures / 0 Errors），前端单测与构建通过。
5. **增量 SQL 规范自检**：若有数据库变更，已作为独立幂等脚本保存在 `deploy/sql/migrations/V2_<板块>_<序号>__<描述>.sql`。
