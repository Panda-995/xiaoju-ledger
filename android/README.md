# 小橘记账 Android

小橘记账 0.2.2-test，沿用 V3 的视觉与导航。采用 Java 和 Android 原生 View、Canvas、Animator 实现。APK 内含 50 个从 V3 图稿导出的图形资源，独立启动，无 WebView、演示账本或外部运行库。操作指南见 [测试说明](测试说明.md)。

## 构建

Windows、PowerShell、JDK 21 和 Android SDK Platform 35、Build Tools 35.0.0。将 JDK 的 bin 加入 PATH，设置 ANDROID_HOME 后在当前目录运行以下命令。

```powershell
.\build.ps1 -Sdk $env:ANDROID_HOME
```

脚本使用 aapt2、javac、D8、zipalign 和 apksigner，生成 `build/HomeLedger-0.2.2-test.apk` 并校验签名。首次构建会创建本地测试签名 `build/local-test.jks`，后续覆盖安装请保留同一文件。不要将其提交、分发或用于正式发布。源码压缩包不含密钥，自行构建将生成另一份签名。

版本号取自 `app/src/main/AndroidManifest.xml`。每次更新请增加 versionCode，修改 versionName，并把新记录放在 [releases.json](app/src/main/assets/releases.json) 顶部。应用的「关于」和仓库首页会共用这些内容。构建脚本会检查版本一致性。

## 数据和接口

- Main 负责登录、导航、原生弹层、动效、报表、计划和文件选择。网络和数据库写入使用串行执行器。应用仅使用系统文件选择器访问用户指定的文件。
- Ledger 集中处理金额、收支口径、余额重算和周期推进。金额以分存储。收支和账户变动对照项目服务端的 `src/lib/txn.js` 与 `src/db.js`。
- Profiles 在私有 SQLite 中按账号存一份加密资料，用分段读取规避单行 CursorWindow 限制。账号名称、最近使用的用户名、站点地址和外观偏好为明文元数据。Vault 用 PBKDF2-HMAC-SHA256 派生本机密钥，并用 AES-GCM 加密。WebDAV 设置在本机加密资料内。同步与备份文件仅含所选账本。
- Sync 使用基础版本、本机版本与远端版本，按表及记录 ID 对比。流水删除有回收站标记。汇总余额和自动借贷台账合并后重算。每次同步传输整本加密快照，适合小规模账本，尚未分片。
- DavJob 通过 Android JobScheduler 注册持久化网络任务，目标周期为 30 分钟，间隔窗口 10 分钟，任意网络和非计费网络分开调度。DavQueue 使用独立的设备密钥加密同步副本及配置，只对主动启用的账本生效。队列没有本机账号密码或整份用户资料的解锁密钥。前台写入会替换队列版本，后台完成前检查版本并在下次登录或返回前台时收取结果。新建使用 If-None-Match，更新使用 If-Match，冲突由前台处理。关闭同步后清理设备副本。
- HomeApi 和 Http 对接现有服务端提交 dd38fa5。认证时读取登录表单和 CSRF，按账号选择账本并创建设备令牌。密码登录的 Cookie 只在内存中保存。管理表单的结构变化可能需要同步更新解析代码。令牌继续登录默认使用开放 API，在账号与连接内再次验证密码可恢复会话管理功能。重定向不会自动转发凭据。服务端写入失败不会自动重试。
- Csv 实现移动端导出、UTF-8 与 GB18030 解析、微信和支付宝常见 CSV 映射、网页 type_key 解析与预览去重。账号密码方式连接时支持服务端账单预览和确认导入。

## 回归

需要将本目录放在小橘记账仓库的 android 子目录，先安装服务端项目依赖，并准备 Node.js 22.13 或更高版本、Maven 3.9、JDK 和 SDK。构建应用后在 android 目录执行以下命令。

```powershell
.\tests\prepare.ps1
.\tests\check.ps1 -Sdk $env:ANDROID_HOME
```

依赖准备脚本使用 Maven Central 和 Google Maven，下载测试专用的 Robolectric 4.14.1、Android 15 测试环境与 org.json 到仓库的 .tmp/android-check。测试使用临时数据目录及随机口令，在回环地址启动现有服务端和具备条件写入能力的 WebDAV 测试端点。界面截图存入同一测试工作目录，不会打入 APK。

- Test.java 核对 14 类交易的账户余额、收支合计、增改删恢复、订阅、周期任务、储蓄目标、预算、标签、部分还款、同步合并、旧 ETag 拒写和错误口令。
- AppQA.java 覆盖十组 Android 框架测试，包括密码与账号隔离、记账和导航、双账号同步与恢复、真实服务端登录与写入、成员邀请和吊销、通知、导入、断连与令牌失效、跨期统计、加密大记录重登、月底推进、日程去重、照片备份，以及 320dp 夜间小屏和关闭动效。新增本地 CSV 导入、预算、AA 分账、目标、账本与站点管理、模拟模型列表、后台同步和停用清理。
- UI 回归在 320×568 dp 下设置 1.35 倍字体，注入 26 dp 状态栏、24 dp 导航栏和 232 dp 输入法占位，检查大额收支显示、95 笔同日流水、弹层标题、最后一排按键、未保存确认及键盘切换。手势回归派发触摸事件，覆盖纵向滑动、取消、切换操作行、返回收起和搜索详情返回。780×360 dp 横屏用例覆盖双栏布局和保存。
- 预览来自 Android 原生视图在测试框架中的渲染，输入法用系统占位模拟。测试环境启动 Activity 时可见资源编号 0 的框架警告，未观察到用例失败或截图图标缺失。编译器也会提示部分 Android API 已弃用。
- 后台用例验证 JobScheduler 注册和同步逻辑，使用 JVM 临时密钥替代 AndroidKeyStore。没有在真机上等待休眠调度。测试环境不包含设备硬件密钥、实际 Android 安装流程、外部 AI 服务或用户的网络存储。清洁环境重新下载全部依赖的脚本尚未做独立全量回归。本轮采用已准备好的本地依赖验收。
