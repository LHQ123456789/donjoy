# 动享 Donjoy · 运动场馆分时预约

动享是一个前后端分离的场馆预约平台。用户可以按距离查找西安的演示场馆，在同一笔订单里选择不同场地和时段，付款后也可以只退其中一场。

**Java 17 · Spring Boot 2.7 · MyBatis-Plus · MySQL 8 · Redis · JavaScript · Vite**

## 一笔订单如何流转

例如，用户在同一家羽毛球馆预订明天 1 号场 19:00–20:00 和 2 号场 20:00–21:00，共 28 元。

1. **下单**　服务端按数据库中的单价计费，同时占用两个时段。任一时段已被抢订，整笔订单回滚。
2. **支付**　用户最多有 5 分钟完成模拟支付，付款截止时间不超过最早开场时间。确认未付款后，超时任务关闭订单并释放场地。
3. **部分退订**　明天 18:00 前（含 18:00）可退订第一场。退款成功后退回 14 元，1 号场重新开放预约，2 号场仍归原用户。

每天 08:00–22:00 开放，按整小时划分，每场地每小时 14 元。预约窗口覆盖今天起的 14 天，只能选择尚未开始的时段，同一笔订单限同馆同日。退订截止时间按每个时段单独计算。

> 本项目用于本地演示。场馆数据为示例，短信、支付和退款均为模拟，不产生真实扣款。

## 核心实现

| 问题 | 处理方式 | 代码入口 |
| --- | --- | --- |
| 多人同时预订，如何避免重复占位？ | 按时段 ID 升序加行锁，当前占位与历史明细分表。`dj_occupancy.slot_id` 作为主键，订单、明细、占位和支付流水在同一事务内写入。 | [预约事务](donjoy-backend/src/main/java/dev/donjoy/service/BookingService.java) · [表结构](donjoy-backend/db/02-venues.sql) |
| 下单请求超时，如何安全重试？ | 前端保存请求号，超时后先按原请求号查单。后端按用户和请求号查找原订单，比较排序后的时段集合。参数一致则返回原订单，参数冲突返回 HTTP 409。 | [前端请求恢复](donjoy-frontend/src/api.js) · [订单接口](donjoy-backend/src/main/java/dev/donjoy/controller/BookingController.java) |
| 退订后又有人预约，旧请求会影响新订单吗？ | 支付、取消和超时关单共用订单行锁。支付状态未知时保留占位。退款成功后同时匹配时段 ID 和预约明细 ID，只释放原订单对应的占位。 | [订单读写](donjoy-backend/src/main/java/dev/donjoy/mapper/BookingMapper.java) · [后台任务](donjoy-backend/src/main/java/dev/donjoy/service/BookingJobs.java) |
| 热门场馆缓存过期时，如何减少集中查库？ | 热点详情逻辑过期后先返回旧值，由有界线程池异步重建。Lua 校验锁归属，防止旧任务覆盖新数据。场馆更新和缓存失效任务同时提交，清理失败后定时重试。 | [详情缓存](donjoy-backend/src/main/java/dev/donjoy/service/VenueCache.java) · [失效重试](donjoy-backend/src/main/java/dev/donjoy/service/VenueInvalidations.java) |

附近检索使用 [Redis GEO](donjoy-backend/src/main/java/dev/donjoy/service/VenueGeo.java) 筛选候选场馆，再批量查询 MySQL 校验上架状态、运动类型和距离。场馆详情允许短暂展示旧值，是否可订始终在下单事务中重新检查。

## 本地运行

准备 JDK 17、Maven 3.9、Node.js 22、npm、MySQL 8.0.16 及以上的 8.0 版本、MySQL 命令行客户端和 Redis。以下命令使用 Windows PowerShell，从仓库根目录开始。

### 1. 初始化演示数据库

先启动 MySQL 和 Redis。在后端目录打开 MySQL 客户端，确保 `SOURCE` 能找到相对路径。

```powershell
Set-Location donjoy-backend
mysql --default-character-set=utf8mb4 -h 127.0.0.1 -u root -p
```

仅在新建的空库中执行一次。若已有同名数据库，请先核对库名，避免重复导入演示数据。

```sql
CREATE DATABASE donjoy CHARACTER SET utf8mb4;
USE donjoy;
SOURCE db/init-demo.sql
SELECT COUNT(*) FROM dj_court;
exit
```

初始化后应有 6 家场馆、32 块场地。启动应用时会自动生成排期。

### 2. 配置本地连接

在 `donjoy-backend` 目录执行以下命令，已有本地配置时跳过复制。

```powershell
if (-not (Test-Path config/application-local.yaml)) {
    Copy-Item config/application-local.example.yaml config/application-local.yaml
}
```

编辑 `config/application-local.yaml`，将数据库用户名和密码改为可访问演示库的本地账号。默认连接本机 MySQL 3306 和 Redis 6379 的 DB 0。也可通过[配置模板](donjoy-backend/config/application-local.example.yaml)列出的 `DONJOY_*` 环境变量传入连接信息。请勿提交本地配置。

### 3. 构建并启动

```powershell
mvn.cmd -B package
Set-Location ../donjoy-frontend
npm.cmd ci --registry=https://registry.npmjs.org
npm.cmd test
npm.cmd run build
Set-Location ..
node scripts/start.mjs --demo
```

看到 `Donjoy ready` 后打开 [http://127.0.0.1:5173](http://127.0.0.1:5173)，点击登录，选择「使用本机体验账号」。脚本仅监听本机，前端将 `/api` 请求代理到后端 8081 端口。按 Ctrl+C 停止服务。

体验账号共享订单历史。去掉 `--demo` 可关闭体验入口。另开终端，在仓库根目录运行 `node scripts/check.mjs`，检查页面资源、附近检索、次日排期和匿名订单访问限制。

## 测试与复现

常规构建包含 **37 项后端测试**，使用 H2 和临时 Redis。`npm.cmd test` 运行 **7 项前端测试**。双实例集成测试需另外执行。

以下结果来自本机两个独立 JVM，共用临时 MySQL 8.0.46 数据库和 Redis 5.0.14.1。

| 测试场景 | 本次结果 |
| --- | --- |
| 12 个工作线程模拟 32 名用户抢订同一时段 | 1 笔成功，31 笔返回时段冲突 |
| 同一请求号交替按正序、逆序提交时段 12 次 | 仅生成 1 笔订单 |
| 重复模拟支付 6 次、重复提交同一笔退款 6 次 | 仅 1 笔成功支付，退款合计 14 元，已退时段可重新预约 |
| 在第二个时段注入数据库约束异常 | 订单、预约明细、占位三张表均无残留记录 |
| 预热后对同一场馆详情分别发起 600 次请求 | 关闭缓存时执行 600 次详情 SQL，开启缓存时执行 0 次 |

缓存对照使用 8 个线程，每组预热 40 次，再运行两轮，每轮 300 次。统计范围仅限场馆详情 SQL，结果不代表整个平台的生产负载表现。

如需复现，先完成后端打包，使用独立的本机测试环境，在 `donjoy-backend` 目录运行以下命令。测试账号需要创建和删除临时数据库的权限。[集成测试](donjoy-backend/src/test/java/dev/donjoy/BookingClusterIT.java)会创建随机命名的测试库和独立 Redis 键前缀，结束时清理。

```powershell
mvn.cmd -B "-Dtest=BookingClusterIT" test
```

## 目录与来源

- [donjoy-backend](donjoy-backend/) 包含 Java 服务、数据库脚本、配置模板与测试。
- [donjoy-frontend](donjoy-frontend/) 包含独立的 Vite 前端与预约流程测试。
- [scripts](scripts/) 提供本地启动和运行检查脚本。
- [deploy](deploy/) 提供可选的 Nginx 与 Compose 示例，本地运行无需 Docker。

项目基于黑马程序员「黑马点评」课程工程改造，沿用了部分用户与登录代码。场馆排期、分时预约、模拟支付退款、场馆缓存、前端和双实例测试围绕订场场景实现。
