# Cdwy 统一权限管理系统

面向对象分析与设计课程项目，围绕企业统一权限治理实现一套可配置、可追溯的统一权限管理系统。系统把用户、部门、应用、角色、菜单、按钮和 API 资源组织成完整授权链，并提供结构化设计与面向对象设计两种后端实现。

**小组：Cdwy**
**成员：温家正、姚景云、杜奕含、陈浩贤**

> GitHub 页面展示的是项目说明和静态截图，不会启动 Spring Boot，也不能直接操作系统。要使用真正的前端，请先按“启动系统”运行后端，再打开下面的访问地址。

## 第三次检查（2026-12-14 至 12-20）与近期改造重点

[第三轮交付索引](docs/third-review/README.adoc)包含需求、数据库、详细设计、测试追踪、升级迁移和部署说明。本轮重点完成了以下后端技术升级与前端控制台整合改造：

### 1. 第三轮核心技术特性（结构化 & DDD 双实现同步落地）

| 检查要求 | 本轮实现 |
|---|---|
| **RBAC2 职责约束（开闭原则）** | 在结构化（`DutyService` 事务脚本）与 DDD（`DddDutyService` + `ConstraintRule` 聚合 + `ConstraintPolicy` 领域服务 + `AssignmentConstraint` 策略接口）两条 MVC 路线上同步实现 **基数（Cardinality）**、**静态职责分离（SeparationOfDuty，支持最多同时持有上限 `maximum` 及按用户合并权限检查）** 与 **先决（Prerequisite）** 三种约束，并拦截重复规则（`409 RULE_EXISTS`）；DDD 领域层零 Spring 依赖，新增约束类型只需扩展策略实现并装配。 |
| **密码加密、敏感字段加解密与防篡改签名** | 用户密码采用 **BCrypt**；用户姓名、电话号码采用 **AES-GCM** 加解密；用户信息、用户-角色关系、角色-权限关系使用 **HMAC-SHA256** 签名防篡改，并在校验异常时提供可控检测与修复入口。 |
| **MongoDB 审计日志** | 接入 **Spring Data MongoDB** 实现操作与请求日志落库及分页检索，记录菜单维度（`X-Client-Menu`）与接入应用审计事件。 |
| **Redis 读缓存** | 通过 `ReadCacheAspect` + `ReadSnapshot` 接入 **Spring Cache / Redis**，对高频身份与权限查询（`/auth/me`、`/auth/permissions/*`、`/auth/api-permissions/*`、`/auth/departments`、`menu`）提供读缓存：缓存键包含由触发器维护的数据版本表（`sys_data_version`），读写事务提交后清空缓存，数据一变即失效。 |
| **WebFlux + R2DBC 响应式高频接口** | 在独立模块 `reactive-identity-service` 中基于 **Spring WebFlux + Spring Data R2DBC**（满血模型 `RichApplication` / `RichRoleGraph` / `RichAccount`）实现高频只读鉴权与身份查询接口。 |
| **完整测试与文档体系** | 补充正常空间/异常空间等价类与边界值用例、结构化/DDD/满血/函数式设计对比文档、Docker Swarm 第三轮部署编排（[deploy/stack.yml](deploy/stack.yml)）。 |

### 2. 前端控制台重构与用户工作台整合

- **全新企业级界面风格**：基于 `frontend-access-registry`（Vue 3 + TypeScript + Vite）重构视觉体系，采用深岩灰侧栏 + 翠青主色、清晰表格排版与响应式布局。
- **「用户」中心三合一整合**：移除左侧栏中冗余的「用户授权」和「权限来源」独立菜单，将其与人员档案统一整合到「用户」页：
  - 点击任意人员的 **账号** 或 **姓名**，弹出宽版详情弹窗，默认展示 **详细信息**（工号、姓名、状态、人员类型、所属部门、分公司/单位、来源部门、岗位、电话号码、有效期至、已分配角色及编辑/重置密码快捷入口）。
  - 弹窗内可直接切换至 **用户授权** 页签，支持按应用视角筛选角色、勾选暂存变更（标注 `已分配` / `待授予` / `待收回` / `未分配`），并通过 **确认授权 / 重置** 按钮批量提交生效。
  - 弹窗内可直接切换至 **权限来源** 页签，按应用筛选并展开该用户的有效权限列表及每条直接/继承授权链。
- **工作台每人自带**：工作台不再是可授予的菜单权限，每个登录用户登录后都进入工作台，看到本人账号、有效权限概况和运行模式；有用户、角色或应用管理菜单时，同时显示对应的全局统计。
- **全库批量启停**：在「用户」页顶部新增 **全部启用 / 全部停用** 按钮，对接后端新增的全局批量接口 `PUT /api/users/status`（`UserService` 与 `DddUserService` 双实现同步支持，已在 `ConsoleCatalog` 登记接口权限），在单事务内批量更新全库所有非管理员、非本人账号状态并递增凭证版本。

| 本轮本地验收 | 结果 |
| --- | --- |
| 主工程（Java 21 / Spring Boot 4.0.8） | 587 项通过，0 失败、0 错误、0 跳过；每条功能需求一个测试类，两种设计路线运行同一组测试，统一身份相关测试另开 Mongo/Redis 读缓存重跑 |
| 响应式服务（WebFlux + R2DBC） | 23 项通过，0 失败、0 跳过 |
| 权限台账浏览器 E2E | 结构化与 DDD 各 26 项通过，共 52 项 |
| 主工程 JaCoCo | 行覆盖率 98.21%（4,016 / 4,089），分支覆盖率 89.62%（1,494 / 1,667），见[本轮报告](docs/third-review/evidence/jacoco/index.html) |
| Swarm | 2026-12-20 线上换到 `ae4da4e`，公网联调 50/50、本次改动线上核对 12/12 通过；读缓存接口平均耗时 `/auth/me` 200.6 → 2.6 ms，见[部署证据](docs/third-review/evidence/deployment/README.md) |

## 前端界面展示

以下截图均来自最新版 Vue 前端控制台（`frontend-access-registry`）：

### 工作台（含本人权限概况与全局纳管统计）
![工作台](docs/screenshots/overview.png)

### 用户管理列表（含全库「全部启用 / 全部停用」与可点击人员详情）
![用户管理列表](docs/screenshots/users-list.png)

### 人员详细信息弹窗（整合档案、岗位、部门与角色）
![人员详细信息弹窗](docs/screenshots/users-detail-modal.png)

### 用户授权弹窗（暂存勾选与「确认授权」按钮）
![用户授权弹窗](docs/screenshots/users-grants-modal.png)

### 权限来源弹窗（直接与继承授权链溯源）
![权限来源弹窗](docs/screenshots/users-effective-modal.png)

## 第二次检查（2026-11-24 至 11-26）

本版在同组初版的基础上补齐第二次检查要求，材料入口：[docs/second-review](docs/second-review/README.adoc)（adoc）。

| 检查要求 | 本版落实 |
|---|---|
| 两个系统的权限都由权限系统管理 | 实现 Apifox「统一身份鉴权」的 9 个接口（`/api/apps/{应用编码}/auth/login`、`logout`、`me`、`permissions/{permission}`、`api-permissions`、`api-permissions/{operationId}`、`departments`、`departments/{departmentId}/users`、`users/{userId}`）及审计接口 `/auth/audit-logs`，与老师课程项目管理系统的统一身份契约一致；课程系统只需配置 `IDENTITY_BASE_URL=http://rbac-backend:18081/api/apps/course-project-management`。API 资源新增后端权限码（`TC`、`CV` 等），随角色及继承下发 |
| 前后端部署到 Docker Swarm | 已部署：权限系统 http://120.46.213.158:8080/ （首页进权限台账；stack `cdwy`，[deploy/stack.yml](deploy/stack.yml)），课程系统 http://124.70.102.248/ （stack `course-project`，[deploy/course/stack.yml](deploy/course/stack.yml)，后端用老师发布的镜像，前端按老师 master 编译，未改老师代码）；老师员工信息表的一万名员工都是测试账号（总公司员工是教师，分公司员工是学生）；权限系统与课程前端的镜像在服务器上构建，密码用 docker secret，健康检查用 Actuator；[部署说明](docs/second-review/05-deployment.adoc)、[部署证据](docs/second-review/evidence/deployment/README.md) |
| 菜单切换产生 logback 日志 | 前端每个请求带 `X-Client-Menu`；`logback-spring.xml` + `RequestLoggingFilter`（请求号、菜单、操作人）+ `LayerLoggingAspect`（Controller / Service / DDD 应用服务 / 基础设施分层日志，令牌与密码打码） |
| 需求与测试对应 | [需求规格](docs/second-review/01-requirements.adoc) FR-01~FR-39、NFR-01~NFR-12；[需求—测试追踪](docs/second-review/04-test-traceability.adoc)（由 `scripts/build-test-traceability.py` 按测试源码生成） |
| 按课程代码规范整改 | DTO/VO 分包并以 `DTO`/`VO` 结尾，Controller 负责 DTO → Command、Result → VO 映射；优先 CloneFactory 0.0.2 拷贝；Lombok 去样板代码，禁用 `var`；全部类与公开方法写中文 Javadoc；列表分页统一 `page`/`pageSize`/`total`；格式校验在 API 层，业务异常带稳定错误码；测试连接真实 MySQL 并回滚、带需求编号、每个错误码与不存在的 id 都有契约测试。见[详细设计](docs/second-review/03-detailed-design.adoc)“代码规范”一节 |
| 包图、类图、顺序图、GRASP、结构化与 DDD 区别、JavaEE 技术 | [详细设计](docs/second-review/03-detailed-design.adoc)：包图、DFD、模块结构图、两个答辩 API 的两种类图与顺序图 |
| 数据库设计（adoc） | [数据库设计](docs/second-review/02-database-design.adoc)、[增量迁移](docs/second-review/migrate-second-review.sql) |
| 课程系统登记与联调 | [scripts/register-course-app.py](scripts/register-course-app.py) 用普通管理 API 登记 `course-project-management` 应用的菜单、按钮、API、角色，同步员工信息表，并把一万名员工启用为测试账号；[scripts/verify-course-integration.py](scripts/verify-course-integration.py) 跨系统验收（45 项；结构化、DDD 两种模式各 45/45 通过，公网部署后复核通过） |
| 课程系统构建 | [deploy/course](deploy/course)：后端用老师发布的镜像 `course-mgt-backend:0.0.1`（11-23 重新发布版，以权限码作为 operationId 查接口权限），前端按老师仓库 master（`24a4d7d`）编译，不打补丁 |

## 你应该先看哪里

| 目标 | 入口 |
|---|---|
| 打开已部署的权限台账 | http://120.46.213.158:8080/ |
| 直接进入本机权限台账前端 | `http://127.0.0.1:18081/access-registry/index.html` |
| 了解 Vue 前端构建 | [`frontend-access-registry/README.md`](frontend-access-registry/README.md) |
| 了解 API 设计 | [`docs/first-review/api-design.md`](docs/first-review/api-design.md) |
| 了解数据库与 ER 图 | [`docs/first-review/database-design.md`](docs/first-review/database-design.md) |
| 了解第三阶段交付物 | [`docs/third-review/README.adoc`](docs/third-review/README.adoc) |
| 了解第二阶段交付物 | [`docs/second-review/README.adoc`](docs/second-review/README.adoc) |
| 按角色阅读项目 | [`docs/team-guide.md`](docs/team-guide.md) |

## 当前版本完成了什么

- 账号登录、JWT 认证、当前用户信息和修改密码。
- 用户、部门、接入应用、角色、菜单、按钮和 API 资源管理。
- 用户分配角色，角色授予菜单、按钮和 API 权限，并支持撤回授权。
- RBAC1 角色继承，支持多级继承和多继承，阻止自继承与循环继承。
- 权限来源查询，可以说明一项有效权限来自哪个角色或继承链。
- 员工信息同步的 Excel 预览、校验、变化摘要和确认导入流程。
- 审计日志：记录角色继承的建立与解除，以及接入应用（课程系统）报上来的操作，按应用分开查看。
- 权限台账本身也由统一授权管理：侧栏菜单与写操作按钮按本人在 `rbac` 应用中的授权显示；权限系统自身的内置应用、管理员角色、菜单按钮与管理接口不能停用或注销。
- 同一套 HTTP API、数据库和 Vue 前端下的结构化与面向对象双后端实现。

## 前端入口

本机由 Spring Boot 服务提供权限台账：

| 页面 | 地址 | 用途 |
|---|---|---|
| 权限台账 Vue 前端 | `http://127.0.0.1:18081/access-registry/index.html` | 当前整合的现代化管理台，覆盖工作台、用户、部门、应用、角色、继承、权限、API 资源、授权、权限来源、员工同步和审计；菜单与写操作按本人授权显示 |

服务器上的部署：http://120.46.213.158:8080/ 进入权限台账（见[第三轮部署说明](docs/third-review/05-deployment.adoc)）。

下面的图片只用于说明视觉布局，不能替代运行中的页面（更多最新页面见上方「前端界面展示」）：

![权限台账工作台（含本人权限概况、运行模式与全局纳管统计）](docs/screenshots/overview.png)

如果你在 GitHub 上只看到这张图，说明你当前停留在 README 页面；这不是前端没有更新。启动服务后访问上面的 `127.0.0.1` 地址，才会进入可登录、可点击、会调用 API 的页面。

## 启动系统

### 环境要求

- JDK 21
- Maven 3.9，或仓库内的 `mvnw.cmd`
- Node.js 20.19+ 或 22.12+（只有重新构建前端时需要）
- Windows PowerShell

### 构建前配置密钥

构建测试和应用启动需要 `PERMISSION_AES_KEY` 与 `PERMISSION_HMAC_KEY`（两份独立的 32 字节随机数，Base64 编码）。[密钥配置与旧库升级](docs/third-review/upgrade.adoc)提供临时 H2 示例和 MySQL 迁移步骤。持久库的密钥须跨重启保留。

### 构建后端和权限台账

在 PowerShell 中执行：

```powershell
git clone https://gitee.com/W2097382371/nified-permission-system.git
cd nified-permission-system
.\scripts\build-first-review.ps1
```

构建脚本会安装仓库内的 CloneFactory 依赖、把 `frontend-access-registry/` 中的权限台账构建到 Spring Boot 静态目录，并执行 Maven `clean verify`。权限台账的单独开发命令见下文。JaCoCo 报告位于 `target/site/jacoco/index.html`。

### 启动并打开权限台账

```powershell
.\scripts\start-first-review.ps1 -AdminUsername admin -Port 18081
```

启动脚本会在当前终端要求你输入本次演示的管理员密码。密码不会写进仓库，也没有固定的公共初始密码。启动成功后，在浏览器打开权限台账：

```text
http://127.0.0.1:18081/access-registry/index.html
```

演示默认使用 H2 内存数据库，停止服务后数据会清空。运行期间请保持启动窗口打开，结束时在该窗口按 `Ctrl+C`。

### 单独开发 Vue 前端

先启动后端，再打开另一个 PowerShell 窗口：

```powershell
cd frontend-access-registry
npm ci
npm run dev
```

开发地址是 `http://127.0.0.1:5173`，前端的 `/api` 请求默认代理到 `http://127.0.0.1:18081`。完成修改后，使用下面的命令把生产资源写入 Spring Boot 静态目录：

```powershell
npm run build:backend
```

之后重新构建并启动后端即可。

## 结构化与面向对象双设计

启动时通过 `PERMISSION_BACKEND_STRATEGY` 选择后端实现，默认使用结构化实现。两种实现共用登录、HTTP API、数据库表和前端页面，业务结果保持一致。

| 实现 | 组织方式 | 典型调用链 |
|---|---|---|
| 结构化 `structured` | Service 按事务脚本组织步骤，直接协调持久化操作 | Controller → UseCase → Structured Service → Repository → 数据库 |
| 面向对象 `ddd` | 应用服务协调领域对象和仓储端口，持久化由适配器完成 | Controller → UseCase → DDD Application Service → Domain / Repository Port → JPA Adapter → 数据库 |

切换到面向对象实现：

```powershell
$env:PERMISSION_BACKEND_STRATEGY = 'ddd'
.\scripts\start-first-review.ps1 -AdminUsername admin -Port 18081
```

使用结构化实现时设置为 `structured`，或清除该环境变量后重新启动。可以通过 `GET /api/system-info` 查看当前装载的策略。

## RBAC1 继承与 RBAC2 职责约束

两种后端分别按事务脚本（`DutyService`）与领域驱动策略（`DddDutyService` + `ConstraintPolicy` + `AssignmentConstraint`）实现一致的 RBAC2 职责约束契约。可在「职责约束」维护基数、互斥（支持多成员持有上限）与先决关系，查看完整性异常。详见[第三轮需求](docs/third-review/01-requirements.adoc)与[第三轮详细设计](docs/third-review/03-detailed-design.adoc)。

系统按下面的授权关系计算有效权限：

```text
用户 → 用户角色关系 → 角色 → 角色继承 → 菜单 / 按钮 / API 资源
```

角色继承只扩大可计算的权限来源，不直接复制权限记录。系统在写入继承关系时检查自继承和环，查询有效权限时沿继承链汇总并去重。这样既能表达“管理员继承普通管理员”的层次，也能保留每条授权的来源，便于审计和撤回。

## API、数据库与设计材料

- [`docs/third-review/01-requirements.adoc`](docs/third-review/01-requirements.adoc)：第三轮需求规格（FR-01～FR-51、NFR-01～NFR-12）。
- [`docs/third-review/02-database-design.adoc`](docs/third-review/02-database-design.adoc)：MySQL 14 张业务表 + 读缓存版本表 `sys_data_version`、MongoDB 与 Redis 存储边界。
- [`docs/third-review/03-detailed-design.adoc`](docs/third-review/03-detailed-design.adoc)：系统体系结构、统一领域模型、四种设计对比（含三方类图/顺序图）、七大设计原则与 Spring 技术栈。
- [`docs/third-review/04-test-traceability.adoc`](docs/third-review/04-test-traceability.adoc)：需求与测试追踪矩阵、错误码契约与覆盖率入口。
- [`docs/third-review/05-deployment.adoc`](docs/third-review/05-deployment.adoc)：Docker Swarm 双栈编排、增量升级与线上验证。
- [`docs/first-review/api-design.md`](docs/first-review/api-design.md) · [`docs/first-review/openapi.json`](docs/first-review/openapi.json) · [物理 ER 图](docs/design/images/er-physical.png) · [概念 ER 图](docs/design/images/er-core.png) · [`docs/second-review/README.adoc`](docs/second-review/README.adoc)（第一、二轮历史材料归档）。

## 测试与验证

后端测试连接真实 MySQL：每个 Spring 上下文启动时用部署建表脚本重建测试库，Hibernate 以 `validate` 启动；每个测试在事务内执行并回滚。运行前准备一个空库和有建表、删表、建触发器权限的账号。建表脚本里有维护读缓存版本的触发器，MySQL 开启 binlog（默认开启）时，测试实例需要 `SET PERSIST log_bin_trust_function_creators = 1`（或以 `--log-bin-trust-function-creators=1` 启动），否则建触发器报 1419：

```bash
export TEST_DB_HOST=127.0.0.1 TEST_DB_PORT=3306 TEST_DB_NAME=rbac_test TEST_DB_USERNAME=rbac_test
export TEST_DB_PASSWORD=<测试账号密码>
mvn -B -f third-party/clonefactory/pom.xml install -Dmaven.test.skip=true
mvn -B clean verify
```

| 验证项 | 结果（2026-12-21） |
|---|---|
| 后端测试（真实 MySQL 8.4 + MongoDB + Redis） | 主工程 587 项、响应式模块 23 项，0 失败、0 错误、0 跳过；结构化与 DDD 两条路线运行同一组测试，统一身份相关测试另开 MongoDB 与 Redis 读缓存再跑一遍；FR-01～FR-51 全部具备等价类、边界值、异常三类独立测试 |
| 错误码与不存在的 id | 全部业务错误码均有契约测试；按 id 操作的请求组合覆盖不存在的 id，未匹配的 `/api/**` 路径返回统一 404 错误体 |
| JaCoCo | 主工程行覆盖率 98.21%（4,016 / 4,089）、分支覆盖率 89.62%（1,494 / 1,667） |
| 前端 | 权限台账（`frontend-access-registry`）TypeScript 检查与 Vite 生产构建通过；结构化与 DDD 两条路线浏览器 E2E 各 26 项（共 52 项）全部通过 |
| 跨系统联调与线上核验 | 2026-12-20 Swarm 集群线上换到 `ae4da4e`，与老师课程系统公网联调 50/50 项通过、本轮整改线上核对 12/12 项通过，`/auth/me` 平均耗时 200.6 → 2.6 ms |

需求与测试的对应见[需求—测试追踪](docs/third-review/04-test-traceability.adoc)。完整 JaCoCo 报告在构建后生成到 `target/site/jacoco/index.html`；2026-12-21 本次运行的报告存档在 [docs/third-review/evidence/jacoco/index.html](docs/third-review/evidence/jacoco/index.html)（下载仓库后用浏览器打开）。

## 技术栈

| 层次 | 技术 |
|---|---|
| 后端 | Java 21、Spring Boot 4.0.8、Spring MVC、Spring WebFlux、Spring Security、Bean Validation、Actuator |
| 持久化与缓存 | Spring Data JPA、Hibernate、R2DBC、MySQL、MongoDB、Redis；浏览器隔离回归使用 H2 |
| 认证 | JWT、BCrypt |
| 对象映射 | CloneFactory、Lombok |
| 前端 | Vue 3、TypeScript、Vite、Vue Router |
| 测试 | JUnit、Maven Surefire、JaCoCo；浏览器验收用 playwright-core 与 node:test |

## 仓库结构

```text
frontend-access-registry/                  整合后的 Vue 权限台前端源码与浏览器测试
src/main/java/                             Spring Boot 后端源码
src/main/resources/static/access-registry/ 权限台前端生产构建资源
src/test/                                  后端测试
docs/                                      需求、设计、数据库和验收文档
scripts/                                   构建、启动和验证脚本
deploy/                                    Docker 部署配置
third-party/clonefactory/                  CloneFactory 源码与构建文件
```

## 数据与安全

演示账号由启动脚本创建，密码由运行者输入。不要把密码、JWT、密钥或包含真实员工信息的 Excel 文件提交到仓库；员工数据应由授权管理员在运行中的系统里完成导入。部署环境的数据库连接、密钥和账号凭据应通过环境变量或 Docker Secret 提供。

## 许可证与课程用途

本仓库用于 Cdwy 小组课程设计、检查和答辩演示。第三方依赖遵循各自许可证，CloneFactory 相关源码和构建文件保存在 `third-party/clonefactory/`。
