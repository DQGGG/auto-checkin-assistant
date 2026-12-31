# 自动签到助手

Android 原生多平台签到管理应用。项目采用 Kotlin + Jetpack Compose，目标是通过独立平台适配器支持网站签到和 Android App 本机自动操作。

## 当前状态

**第一阶段基础工程骨架**。当前只包含四个基础页面和构建配置，尚未实现真实签到、登录凭据保存、无障碍操作或后台调度。

## 技术规划

- Android 原生：Kotlin、Jetpack Compose
- 本地数据：Room（后续阶段接入）
- 网站签到：优先使用平台允许的 HTTP/API 或网页流程
- App 操作：用户主动授权的 Android AccessibilityService
- 定时调度：WorkManager；需要精确时间时评估 AlarmManager 与权限要求
- 发布：GitHub Actions 构建 APK、GitHub Releases 发布

## 安全边界

- 不绕过验证码、人机验证、二次验证或访问控制。
- 不将密码、Cookie、Token 写入日志或提交到仓库。
- 登录凭据和会话优先保存在设备本地加密存储。
- 只对用户拥有或明确获准操作的平台执行签到。
- 自动化执行前应检查平台规则及服务条款。

## 构建

需要 JDK 17 与 Android SDK 35。

```bash
gradle assembleDebug
```

APK 输出位置：`app/build/outputs/apk/debug/app-debug.apk`

## 项目结构规划

```text
app/src/main/java/com/dqggg/autocheckinassistant/
├── data/                 # Room 数据库、实体、DAO
├── domain/               # 任务模型与用例
├── platform/             # 网站与 App 平台适配器
├── scheduler/            # WorkManager / AlarmManager
├── security/             # 加密存储与授权管理
└── ui/                   # Compose 页面
```

## 版本

- 1.0.0-stage1：初始化工程骨架与四个基础页面。
