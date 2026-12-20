# 部署证据（2026-12-20）

权限系统 2026-12-20 换到镜像 `cdwy/rbac-{backend,frontend,reactive}:178101a`（换镜像前执行了 `deploy/permission/upgrade/2026-12-20-*.sql` 三个增量脚本）。权限系统与课程系统部署在小组 5 节点 Swarm 上，以下证据从集群外部经公网地址采集：权限系统 http://120.46.213.158:8080 ，课程系统 http://124.70.102.248 。部署过程见 [05-deployment.adoc](../../05-deployment.adoc) 第 1 节。

| 文件 | 内容 |
|---|---|
| `swarm-services.txt` | 两个栈的服务、镜像和任务所在节点：权限系统 5 个服务（MVC、WebFlux、前端、Mongo、Redis），课程系统 4 个服务（后端、前端、Redis、Prometheus） |
| `health.txt` | 两个节点上各容器的健康检查状态和内存占用，以及两个系统公网 `/healthz` |
| `register-course-app.txt` | 重跑课程系统登记脚本（可重复执行）：菜单 4 个、按钮 14 个、API 资源 22 个，一万名测试账号保持启用 |
| `verify-public.txt` | 公网联调检查 50/50：课程系统两个入口登录、一万名测试账号、统一会话、浏览器直连与跨域、两级部门选择器、添加教师、按钮权限码、撤销即时生效、审计、全部后端权限码、退出登录 |
| `read-cache-latency.txt` | 读缓存接口上线前后的耗时对比（Mongo 请求日志）：`/auth/me` 平均 200.6 → 2.6 ms，`/auth/api-permissions/{operationId}` 平均 167.8 → 2.0 ms |
