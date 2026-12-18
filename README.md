# 东软智联云脑诊疗生态平台（Cloud Brain v2.0）

基于 **Spring Boot 3.5 + Spring Cloud 2025 + Spring Cloud Alibaba 2025 + Spring AI 1.0 + MyBatis-Plus 3.5 + Vue 3** 构建的分布式智慧医疗平台。

> 本分支（`refactor/v2-base`）已完成**第一部分：底座重构与契约冻结**（移除了 OceanBase 国产库与鸿蒙端，收敛至统一单仓多模块微服务与唯一 MySQL 8 主库）。

---

## 一、 模块与端口一览

| 模块 | 端口 | 职责 | 第二阶段归属板块 |
| :--- | :--- | :--- | :--- |
| `cloud-gateway` | `9000` | 统一 API 网关（Nacos 路由、JWT/Redis 鉴权、路径 RBAC、Knife4j/Swagger 聚合） | 公共底座（冻结） |
| `cloud-auth` | `9100` | 统一认证中心（三端登录/登出/注册/改密、BCrypt、Redis 单设备会话） | 公共底座（冻结） |
| `services/service-admin` | `9101` | 医院基础资源（科室树/医生/角色/排班/AI 治理） | 板块 E |
| `services/service-registration` | `9200` | 挂号队列 + 全院统一收退费事件枢纽 | 板块 D |
| `services/service-outpatient` | `9300` | 门诊接诊、EMR 病历、检查检验开单、报告回阅、智慧处方 | 板块 B |
| `services/service-medical-exam` | `9400` | 医技检查执行、检验采样、结构化结果录入与报告发布 | 板块 D |
| `services/service-pharmacy` | `9500` | 处方审核、发药出库、退药入库、库存管理 | 板块 C |
| `services/service-patient` | `9600` | 患者门户档案与就诊记录聚合服务 | 板块 A |
| `services/service-ai` | `9700` | Spring AI 智能中枢（阿里云百炼/PHI 脱敏/RAG ETL/Tool Calling/MCP Client） | 公共核心 + 分包 A/B/C/E |
| `services/mcp-hospital-server` | `9701` | Spring AI MCP Server（药房库存核验、诊后服药时间表与复诊提醒） | 板块 C |
| `frontends/frontend-staff` | `5173` | 医护统一工作台（门诊/医技/挂号/药房，已按路由模块拆分解耦） | 分包 B/C/D |
| `frontends/frontend-patient` | `5174` | 患者 Web 端 | 板块 A |
| `frontends/frontend-admin` | `5175` | 后台管理端 | 板块 E |

---

## 二、 快速启动指南

### 1. 配置环境变量并拉起基础设施
```bash
cp deploy/.env.example deploy/.env
# 编辑 deploy/.env，至少填好 DB_PASSWORD 与 DASHSCOPE_API_KEY（无 Key 将自动进入显式降级演示模式）

cd deploy
# 启动默认核心层（MySQL 8 + Redis Stack + Nacos + MinIO + RabbitMQ + Nginx，约 2.2GB 内存）
docker compose --env-file .env up -d

# 如需开启治理与监控（Sentinel + XXL-JOB + Prometheus + Grafana）
docker compose --env-file .env --profile full up -d
```

### 2. 编译与测试后端全部 15 个模块
```bash
mvn test
```

### 3. 本地启动前端（全部经 `cloud-gateway:9000` 访问）
```bash
# 医护工作台 (:5173)
cd frontends/frontend-staff && npm install && npm run dev

# 患者端 (:5174)
cd frontends/frontend-patient && npm install && npm run serve

# 管理后台 (:5175)
cd frontends/frontend-admin && npm install && npm run dev
```

### 4. 默认测试账号（全员 BCrypt 加密存储）
- 系统管理员：`admin_chen` / `Admin@123`
- 挂号医生：`doc_reg_lu` / `Doctor@123`
- 门诊医生：`doc_out_zhou` / `Doctor@123`
- 检查医生：`doc_exam_yu` / `Doctor@123`
- 检验医生：`doc_lab_han` / `Doctor@123`
- 药房药师：`doc_pha_jin` / `Doctor@123`
- 患者账号：`patient_guo` / `Patient@123`

---

## 三、 项目核心文档（`文档/` 目录）
- `文档/01-当前项目功能与重大缺陷审计报告.md`
- `文档/02-架构重构与AI深度升级方案.md`
- `文档/03-两阶段任务拆分与低耦合团队分工方案.md`
- `.github/CODEOWNERS`（第二阶段各板块独占目录清单）
