# 阶段 6：Docker Compose 全栈部署与毕设/简历交付总览

## 一、容器化部署拓扑架构

```mermaid
flowchart TB
    Browser["管理员浏览器 / 压测机 / STM32"] -->|"HTTP :80 / /prod-api / /ws / /iot"| Nginx["env-frontend (nginx:1.27-alpine)"]
    Nginx -->|"/prod-api/ & /iot/"| Backend["env-backend (Eclipse Temurin JDK 21)"]
    Nginx -->|"/ws/ (HTTP/1.1 Upgrade + 3600s 超时)"| Backend
    Backend -->|"JDBC + rewriteBatchedStatements=true"| MySQL[("env-mysql (mysql:8.0)")]
    Backend -->|"Lettuce Pool + Pipeline"| Redis[("env-redis (redis:7.2-alpine AOF)")]
```

### 核心容器化工程要点
1. **零人工导表自动初始化**：`docker-compose.yml` 按 `01_base.sql` → `02_stage1_clean.sql` → `03_stage2_schema.sql` → `04_stage4_alert.sql` 挂载至 MySQL `/docker-entrypoint-initdb.d/`，空数据卷首次启动即可自动建库、建表并灌入全量演示点位、16 条 GB/T 18883 规则及 Quartz 巡检任务。
2. **健康检查编排顺序**：`env-mysql`（`mysqladmin ping`）与 `env-redis`（`redis-cli ping`）均达到 `healthy` 后，`env-backend` 才启动，彻底避免容器编排中常见的冷启动连库崩溃问题。
3. **Nginx WebSocket 穿透配置**：在 [nginx.conf](file:///D:/shan/env-monitor/frontend/nginx.conf) 中显式声明 `proxy_http_version 1.1`、`Upgrade $http_upgrade`、`Connection "upgrade"` 与 `proxy_read_timeout 3600s`，保障云端实时双级告警弹窗长连接稳定不掉线。

---

## 二、一键在 Linux / VMware 虚拟机（`192.168.100.168`）上线部署步骤

1. **宿主机准备 JAR 包（推荐，避免容器内重复拉取 Maven 依赖）**：
   ```powershell
   cd D:\shan\env-monitor\backend
   mvn -o test-compile package -DskipTests
   ```
2. **上传工程并配置环境变量**：
   将 `D:\shan\env-monitor` 目录同步至虚拟机（如 `/opt/env-monitor`），在目录内执行：
   ```bash
   cp .env.example .env
   # 若已有独立 MySQL/Redis 占用 3306/6379，可在 docker-compose.yml 将宿主机映射端口改为 13306:3306 / 16379:6379
   ```
3. **启动全栈服务**：
   ```bash
   docker compose up -d --build
   docker compose ps
   ```
4. **访问与验证**：
   - 前端大屏与后台：`http://192.168.100.168/`（默认管理员 `admin / admin123`）
   - 硬件/模拟器直推入口：`http://192.168.100.168/iot/onenet/notify`

---

## 三、全 6 阶段改造总成果与简历项目模板

### 1. 可直接写入简历的精选版本
> **基于物联网与 AI 的室内环境监测与云端预警系统**（Java 21 + Spring Boot 3.3 + Vue 3 + Redis + MySQL + Docker）  
> - **现代基座与协议重构**：主导将传统 Spring Boot 2 / 阿里云 IoT 项目升级至 **JDK 21 + Spring Boot 3.3.6**（Jakarta EE 10 + OpenAPI 3），裁剪冗余历史表并重构「楼栋-房间」监测点位模型与 6 类国标传感器物模型，对接 OneNET 协议支持远程阈值下发。  
> - **高并发削峰落库（核心亮点①）**：针对多节点高频并发上报易打满数据库连接池的问题，设计 **本地元数据短 TTL 缓存 + Redis Pipeline（单次 RTT 同步写实时快照 Hash 与心跳 ZSet）+ 有界 `ArrayBlockingQueue` + 手动配置 `ThreadPoolExecutor` 攒批落库（开启 MySQL `rewriteBatchedStatements`）** 与 `@PreDestroy` 停机排空机制。50 并发实测对比同步直写基线，**接口吞吐由 32.6 QPS 提升至 819.5 QPS（提升 25.1 倍，约 4,917 条记录/秒），P95 延迟从 5714 ms 降至 103 ms（降幅 98.2%）**。  
> - **双级防误报引擎与 WebSocket 闭环（核心亮点②）**：基于 GB/T 18883—2022 实现 6 类参数一级/二级双级预警规则，使用 **Redis ZSet 10s 滑动时间窗（`ZADD + ZREMRANGEBYSCORE + ZCARD`）** 拦截瞬时毛刺误报（正常回落即刻清窗），并以规则级 TTL 沉默期支持「一级沉默期内二级升级穿透」；基于心跳 ZSet + Quartz 实现 60s 离线巡检，结合线程安全 WebSocket（`ConcurrentHashMap` + 单连接同步锁）与 Nginx Upgrade 代理实现秒级告警弹窗。  
> - **AI 环境诊断与高可用降级（核心亮点③）**：聚合 Redis 快照、24h 历史统计与告警频次构建 Grounded Prompt 对接 OpenAI 兼容大模型，内置 **8s 超时熔断与 GB/T 18883 专家规则引擎自动降级通道**（降级推理耗时 <70ms），配合免微信 AppID 双模移动端接口输出 ECharts 六维健康雷达图。

---

## 四、毕业答辩 5 分钟现场演示脚本

1. **第 1 分钟（架构与大屏总控台）**：登录首页 [智境云测总控台](http://localhost:8001)，展示 4 栋楼宇、4 台终端实时 IAQ 评分、6 传感器国标矩阵与 ECharts 24h 虚线限值趋势。
2. **第 2 分钟（点位与 OneNET 远程下发）**：进入「监测场所 → 楼栋与房间」及「设备管理 → 详情」，演示设备详情 6 路状态卡片与远程阈值下行回执。
3. **第 3 分钟（高并发压测对比）**：在终端执行 `python -X utf8 scripts/simulate_stm32_nodes.py --mode benchmark --threads 50 --requests 300`，现场向评委展示同步 32.6 QPS vs 异步 819.5 QPS（25 倍提升）的实测输出。
4. **第 4 分钟（防误报与 WebSocket 实时弹窗）**：运行 `python -X utf8 scripts/simulate_stm32_nodes.py --mode simulate --rounds 2 --interval 3 --inject-alert`，10s 窗满瞬间浏览器右上角及页面中央弹出红色「二级告警」弹窗，点击直达「报警数据」完成闭环处置。
5. **第 5 分钟（AI 24h 环境诊断 + 手机仿真预览）**：进入「智能监测 → AI环境诊断」，点击「一键生成 AI 环境诊断报告」查看 **ECharts 六维雷达图**，并打开右侧「移动端 / 小程序仿真预览」抽屉演示免微信 JWT 一键登录与三端联动。
