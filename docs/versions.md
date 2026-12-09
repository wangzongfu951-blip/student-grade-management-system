# 开发依赖核查

核实日期为 2026-11-17。首轮后端沿用课程要求的 Spring Boot 3.2，开发服务默认绑定本机。前端初始构建的依赖审计发现 Vue 3.4 和 Vite 5 有高危告警，因此更新到可兼容现有组件和插件的 Vue 3.5、Vite 6.4。Node 20 已结束维护，本机用 Node 26 LTS 构建前端。

| 依赖 | 首轮选型 | 兼容性与维护核查 |
|---|---|---|
| Java、Maven | Java 17、Maven 3.9.14（本机） | Boot 3.2.12 要求 Java 17+、Maven 3.6.3+。Maven 3.9 系列仍维护，Apache 为系列最新补丁提供支持。[Spring 文档](https://docs.spring.io/spring-boot/docs/3.2.x/reference/htmlsingle/) · [Maven 维护政策](https://maven.apache.org/docs/history.html) |
| Spring Boot、Spring Data JPA | 3.2.12、JPA 3.2.12 | Boot 3.2.12 是 3.2 最后一个开源维护版本。JPA、MySQL 驱动与 JUnit 由 Boot 父工程统一定版。[Spring 发行公告](https://spring.io/blog/2024/11/21/spring-boot-3-2-12-available-now/) · [Boot 依赖清单](https://docs.spring.io/spring-boot/docs/3.2.12/reference/html/dependency-versions.html) |
| MySQL、Flyway | MySQL 8.0.40（本机）、Flyway 9.22.3 | 驱动与 Flyway 的 MySQL 插件由 Boot 管理。MySQL 8.0 有高于本机 8.0.40 的补丁版本。[MySQL 8.0 发行记录](https://dev.mysql.com/doc/relnotes/mysql/8.0/en/) · [Boot 依赖清单](https://docs.spring.io/spring-boot/docs/3.2.12/reference/html/dependency-versions.html) |
| 集成测试 | JUnit 5、MockMvc、Testcontainers 1.19.8 | 测试使用 MySQL；可通过配置连接到独立测试库。[Boot 依赖清单](https://docs.spring.io/spring-boot/docs/3.2.12/reference/html/dependency-versions.html) |
| 前端 | Vue 3.5.45、Vite 6.4.6、Vue Router 4、Pinia 2、Axios 1、Element Plus 2 | 精确版本由 `web/package-lock.json` 固定。Vite 6.4 在官方安全补丁支持列表内。更新后 `npm ci`、`npm run build` 和 `npm audit --audit-level=moderate` 均通过，依赖审计报告 0 项告警。[Vite 维护版本](https://vite.dev/releases) |
| Node.js | Node 26.13.1（本机） | Node 26 属于 LTS，计划原指定的 Node 20 已于 2026 年 3 月结束维护。[Node.js 发布状态](https://nodejs.org/en/about/previous-releases) · [EOL 列表](https://nodejs.org/en/about/eol) |
