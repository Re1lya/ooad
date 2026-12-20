# 响应式身份查询服务

第三轮 R5 的独立只读模块，基于 JDK 21、Spring Boot 4.0.8、WebFlux、Spring Data R2DBC 和响应式 Spring Security。使用主工程的 MySQL 14 表，登录和写入由原 MVC 应用负责。建议给本服务使用独立的 MySQL 只读账号，初始化和迁移沿用主工程流程。

| 方法 | 路径 | 返回内容 |
| --- | --- | --- |
| GET | `/api/apps/{systemCode}/auth/me` | 当前用户身份、有效角色及应用权限码 |
| GET | `/api/apps/{systemCode}/auth/permissions/{permission}` | 前端权限是否有效 |
| GET | `/api/apps/{systemCode}/auth/api-permissions/{operationId}` | 后端操作是否可调用 |
| GET | `/api/me/menu` | 当前用户的菜单和按钮树，支持 `system` 筛选 |
| GET | `/api/apps/{systemCode}/auth/departments` | 有目录访问权限时返回本级部门分页 |
| GET | `/actuator/health` | 服务及数据库连接健康状态 |

`RichAccount` 每次读取账号，检查状态、到期时间、签名与凭证版本。`RichRoleGraph` 按层加载有效继承并核对用户角色、角色权限签名。`RichApplication` 读取应用及 API 资源并计算访问结果，部门接口以最具体匹配的资源为准。HTTP 路由映射请求与响应，R2DBC 适配器负责参数化 SQL。响应式链路没有阻塞式数据库访问。

从仓库根目录构建和启动，确认 `JAVA_HOME` 指向 JDK 21。

```powershell
mvn -f reactive-identity-service/pom.xml package
java -jar reactive-identity-service/target/reactive-identity-service-0.0.1-SNAPSHOT.jar
```

| 环境变量 | 用途 |
| --- | --- |
| `PERMISSION_R2DBC_URL` | 同一业务 schema 的连接地址，如 `r2dbc:mysql://localhost:3306/permission` |
| `PERMISSION_DB_USERNAME`、`PERMISSION_DB_PASSWORD` | 本服务的数据库账号 |
| `PERMISSION_JWT_SECRET` | 与 MVC 一致的 UTF-8 JWT 密钥 |
| `PERMISSION_AES_KEY`、`PERMISSION_HMAC_KEY` | 与 MVC 一致的独立 Base64 密钥 |
| `REACTIVE_IDENTITY_PORT` | 监听端口，默认 `8081` |

业务请求使用 MVC 签发的 Bearer Token。接入应用路由要求目标包含路径中的应用编码。`/api/me/menu` 要求令牌目标包含 `rbac`，即使传入其他 `system`。业务错误沿用 `{code, message}` 格式，个人响应禁止浏览器缓存。

默认构建运行领域和架构测试。执行真实 MySQL 集成测试时，先在仓库根目录编译主工程的 `Protection` 类供互操作用例使用，再用与主工程测试相同的 `TEST_DB_*` 环境变量指向专用测试库（账号只需该库权限）。测试会建表、清理并重建用例数据。

```powershell
mvn -DskipTests compile
$env:RUN_REACTIVE_MYSQL_TESTS = 'true'
$env:TEST_DB_HOST = '127.0.0.1'; $env:TEST_DB_PORT = '3306'; $env:TEST_DB_NAME = 'rbac_test'; $env:TEST_DB_USERNAME = 'rbac_test'
$env:TEST_DB_PASSWORD = Read-Host '测试库密码' -MaskInput
mvn -f reactive-identity-service/pom.xml verify
```
