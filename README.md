# 自动签到助手

Android 原生多平台签到管理应用，采用 Kotlin、Jetpack Compose、Room 与 WorkManager。

## 当前阶段（1.3.0）

- Room 保存网站 / Android App 平台配置和执行记录。
- WorkManager 支持联网条件下的约 6 小时周期调度、手动触发与取消。
- 新增统一 `CheckinAdapter` 执行接口与 `CheckinAdapterRegistry` 注册表，按平台类型分发网站 / Android App 适配器。
- Worker 调用适配器并将统一结果写入 Room；单个平台适配器异常会记录失败并继续处理其他平台。
- 当前内置安全空操作适配器：只验证 Worker → Registry → Adapter → Room 链路，不联网、不登录、不点击、不执行真实签到。
- 未知平台类型会明确记录为“不支持”。
- 自动调度开关状态保存在本机。

## 后续计划

- 逐个平台接入用户明确授权的网站签到流程或官方允许接口。
- 用户主动授权后，再接入 Android 无障碍服务；执行前展示清晰权限用途。
- 增加加密凭据存储、适配器配置校验、执行超时和更细致的失败分类。
- 完善 WorkManager 实际状态与设置开关的恢复同步。

## 安全边界

- 不绕过验证码、人机验证、二次验证或访问控制。
- 不将密码、Cookie、Token 写入日志或提交到仓库。
- 只对用户拥有或明确获准操作的平台执行签到。
- 自动化执行前检查平台规则及服务条款。
- 目前没有任何真实网站或 App 签到能力；界面中的“未执行”是实际状态，不代表签到成功。

## 构建

需要 JDK 17 与 Android SDK 35。

```bash
gradle assembleDebug
```
