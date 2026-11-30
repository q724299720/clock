# SmartClock (Timely)

SmartClock 是一款面向中文生活与个人财务场景的**本地优先（Local-First）智能提醒与账单助手**，由三部分组成：

- **Android 客户端（`app/`）**：Kotlin + Jetpack Compose + Room + Hilt 构建的离线优先提醒与本地账单分析应用
- **PHP 后端（`server-php/`）**：提供账号体系、多端提醒同步、日志审计与管理台接口
- **管理台前端（`admin-web/`）**：Vue 3 + Vite + Element Plus 构建的 Web 管理后台

---

## 核心功能

### 1. 智能提醒与日程管理
- **全周期调度**：一次性、每日、每周、每月、每年及公历/农历纪念日提醒，支持提前提醒与单次覆盖（`OVERRIDE_NEXT`）
- **自然语言快速新建**：一句话快捷输入面板，快速解析时间与重复规则
- **多形态提醒策略**：强提醒全屏闹钟（支持铃声选择与音量渐强）、轻提醒、稍后提醒、实时倒计时运行态
- **日历与桌面联动**：月/周/日视图（含农历、节气与到期账单角标）、桌面小组件、已过期批量管理与本地回收站撤销
- **本地优先 + 登录后云同步**：游客模式离线可用，登录后支持 `bootstrap / push / pull` 增量同步；后台管理台支持远程新建与编辑提醒

### 2. 本地短信 + 邮箱账单自动提醒（隐私不出本机）
- **双源融合识别**：
  - 本地读取最近 12 个月短信，提取信用卡账单、贷款利息、水电燃气、话费宽带及实时消费流水
  - 支持 IMAP SSL 只读收取邮箱（内置 QQ、163、126、Outlook、Gmail 及自定义 IMAP），解析中英文 HTML 电子账单、会员订阅与域名/云服务续费通知
  - 自动过滤验证码、营销推广与非计费类安全/账号通知
- **三层自动核销与证据链**：
  - 支持显式已还清、自动扣款、同机构多笔累计还款，以及跨行借记卡同额支取尾款核销
  - 自动核销后同步关闭对应待付提醒，点击任意账单可查看完整时间线证据链；支持单条删除不再提醒与机构屏蔽
- **每日定时自动整理 + 前台补扫**：
  - 默认每日 `09:30` 自动同步短信与邮件（时间可自定义），新账单默认自动创建到期前 1 天 `19:00` 提醒
  - 针对严格后台限制系统内置前台静默补扫兜底，确保不遗漏当日整理
- **首页与日历联动**：首页展示近期待付账单横幅，日历页标记到期账单角标与当日到期清单

### 3. 信用卡账单日与「今日最佳刷卡」
- **账单日三层识别**：手动校准优先 → 短信/邮件提取账单日 → 历史多期账单众数自动推算
- **今日刷卡首选排行**：默认严格按「距账单日已过天数最短」排第一，自动规避「今日恰好为账单日」的当日入账陷阱，同时展示预计免息天数与还款日，并支持一键切换「免息期最长」排序
- **首页单行提示 + 账单页置顶推荐**：打开首页与账单页即可一眼看到今日首选刷卡银行；支持手动校准、隐藏已销卡与新增信用卡
- **免年费刷卡进度追踪**：按自然年统计各银行刷卡笔数，支持自定义年度免年费目标

### 4. 账单统计与深度分析
- **信用卡 + 储蓄卡多维度统计**：默认展示「信用卡逐笔」，支持一键切换「总消费（信+储）」「储蓄卡消费」「信用卡月账单」；储蓄卡消费自动剔除还信用卡、还贷款、理财及收入入账，并提供「包含储蓄卡对外转账」按需开关
- **未来 30 天现金流与未出账估算**：按近 7 天 / 8–14 天 / 15–30 天展示待付压力，并结合各卡账单日实时估算已刷未出账金额
- **全口径支出构成**：将信用卡、贷款利息、水电燃气、话费宽带与会员/域名全部纳入月度与年度盘子，区分弹性刷卡与刚性固定账单比例
- **逐笔 vs 月账单口径对账**：自动识别仅发月账单、无逐笔短信的银行，计算智能补齐总消费
- **12 个月交互式趋势图与年度总结**：原生 Canvas 柱状图叠放月均消费虚线与月度预算水位线，点击柱子直接切换月份
- **月度消费预算与节奏预警**：对比已花比例与当月已过天数，给出健康/偏快/超支提示
- **大额消费 Top 5 与金额分段画像**：快速定位拉高月度支出的大额交易及小额高频占比
- **离线场景归类与全局搜索聚合**：基于本地规则按消费场景分类，支持按银行、商户、尾号、月份或金额阈值（如 `>1000`）实时搜索并聚合总额

---

## 仓库结构

```text
app/            Android 客户端（Kotlin + Jetpack Compose + Room + Hilt + WorkManager）
server-php/     PHP 后端（API、认证同步、日志与管理后台接口）
admin-web/      后台管理台前端（Vue 3 + Vite + Element Plus）
ops/            Nginx 反向代理与部署配置模板
server/         早期 Spring Boot 后端实现（历史参考）
pic/            界面设计参考素材
```

---

## 技术栈

- **Android**：Kotlin、Jetpack Compose (Material 3)、Room（非破坏式增量迁移，当前 v9）、Hilt、WorkManager、DataStore、OkHttp + Gson、AndroidMail (IMAP SSL)、Jsoup
- **后端**：PHP 8.2+、PDO + MySQL、JWT Access/Refresh Token
- **管理台**：Vue 3、Vite、Element Plus

---

## 本地开发与构建

### 1. Android 客户端

复制配置模板并填写接口地址（切勿提交包含真实密钥的本地配置）：

```bash
cp local.defaults.properties.example local.defaults.properties
```

在 `local.defaults.properties` 中配置：

```properties
API_BASE_URL=https://your-domain.example.com
```

运行单元测试与构建：

```bash
# Linux / macOS
./gradlew :app:testDebugUnitTest :app:assembleDebug

# Windows PowerShell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

> Release / R8 混淆构建的签名信息通过本地 `local.defaults.properties` 或 CI 环境变量（GitHub Secrets）注入，不会写入仓库。

### 2. PHP 后端

```bash
cp server-php/.env.example server-php/.env
```

按需填写 `.env` 中的数据库连接、JWT 密钥与管理员凭证，并导入数据库结构 [server-php/database/schema.sql](server-php/database/schema.sql)。

### 3. 管理台前端

```bash
cd admin-web
npm install
npm run build
```

---

## 部署

推荐使用 **Linux + Nginx + PHP 8.2+ + MySQL**（如宝塔 PHP 站点与静态管理台共站部署），详细步骤与配置模板见：

- [宝塔CentOS后端部署说明.md](宝塔CentOS后端部署说明.md)
- [ops/nginx/smartclock.conf](ops/nginx/smartclock.conf)

---

## 隐私与安全设计

- **账单与流水 100% 本机处理**：短信内容、邮件正文、账单摘要与消费明细仅保存在本地 Room 数据库，绝不上传至同步服务器；自动创建的提醒仅同步标题与时间，不附带原始短信/邮件正文。
- **凭证硬件加密存储**：邮箱授权码与登录会话凭证均通过 Android Keystore AES-GCM 加密后本地持久化。
- **严禁提交敏感文件**：`.gitignore` 已忽略 `local.properties`、`local.defaults.properties`、`.env`、`*.jks` / `*.keystore`、本地数据库文件及临时调试产物；CI 构建使用 GitHub Secrets 注入配置与签名密钥。
