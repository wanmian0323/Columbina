# 1.5.1：在 APK 内获取社区和云原神凭据

版本 `1.5.1` / versionCode `17`，名称与包名不变，沿用原签名。
从 1.5.0 覆盖升级，保留原 AndroidKeyStore 与账号文件格式。
原有游戏扫码登录、局内 ImGui 和 native 库均不修改。

## 用户操作

- 新账号：账号 → 添加 → 米游社扫码登录 → 米游社 App 扫描并确认 →
  返回助手点「保存并启用社区签到」。
- 已有账号：账号 → 更多签到项目 → 扫码获取社区凭据 → 扫码确认并保存。
  只接受当前账号 ID 的登录结果；不是游戏 UID。
- 同一手机可对登录二维码截图，切换米游社扫一扫后从相册识别；
  也可以使用另一设备扫码。二维码只用于短期登录，不要公开分享。
- 云原神：账号 → 登录获取云原神凭据 → 官方登录弹窗登录同一个账号。
  未弹出登录时可点官方页面「开始游戏」。识别成功后直接点「保存并启用
  云原神签到」，无需排队或进入游戏，也不用导出 token。
- 只有用户明确点保存才写入本地加密账号文件并开启对应项目。社区登录
  保存不会顺便执行签到；云原神网页及保存前的钱包校验可能触发其官方
  每日免费时长发放，界面已说明。
- 刷新、返回或关闭可以取消尚未保存的获取流程。系统重建界面时取消当前
  临时获取会话，重新打开再获取；已点保存的账号任务仍由 Controller 完成。

## 代码与协议

`HubAuthApi.java`：纯 Java 的独立凭据获取实现，不复用或改动游戏的
`QrLoginProtocol` / SDK 上下文。

社区扫码按照 FufuLauncher 的 AppQrLogin 发起官方
`/account/ma-cn-passport/app/createQRLogin`，仅轮询相应 query 接口。
二维码限定官方 host、path、fragment、ticket 与 token_types=1。
返回状态验证 app_id 与 client_type；必须是 Confirmed 才提取 stoken。
不调用 scanQRLogin / confirmQRLogin 代替账号所有者确认。

凭据交换使用官方 `getCookieAccountInfoBySToken` 和 `getLTokenBySToken`。
保存社区 `stoken/mid/stuid` 以及游戏签到需要的 Cookie/ltoken；v2 后缀和
关联 mid 按返回 token 类型处理。交换前核对扫码账号 ID，返回 UID 存在时
再次核对，保存前还需查询绑定角色。没有复制上游“自动确认另一个 web QR”
的备用路径，直接交换失败时显示错误供用户重试，不伪造完整凭据。
本应用保存随机设备标识供自己的扫码会话使用，不读取游戏或其他 App 数据，
不生成假的服务端设备指纹。已验证不带指纹的二维码创建和未扫码查询，
确认后的交换仍待真实账号验证。

`HubLogin.java`：独立原生对话框。

- 二维码使用 ZXing core 3.5.3 本机编码，不发送到第三方二维码服务。
- 约 3 分钟期限，每 3 秒查询；显式刷新取消旧任务，所有异步回调带会话代数，
  旧响应不能更新新界面或保存。关闭会话停止轮询。
- 仅二维码等待阶段允许截图，方便同一手机扫码；确认取得凭据后清空二维码
  并设置 FLAG_SECURE。没有导出、剪贴板复制或日志打印凭据。
- 云原神使用独立无 JS 桥的官方 WebView，采用桌面 UA 显示网页登录入口。
  只观察官方钱包 host + 精确 path 的 GET 请求，读取其 x-rpc-combo_token。
  Cookie 中账号 ID 必须唯一且与当前账号一致，格式异常或串号立即拒绝。
- 每次云网页登录使用新 WebView，并先清理 Cookie/WebStorage，避免旧会话
  混用。关闭后销毁视图和清理网页数据。主页面只收到是否具备凭据的布尔值。
- 云保存前以取得的凭据访问官方钱包验证，再写入原 AES-GCM Vault。
  不读取浏览器全局资料、不扫描文件、不读取其他 App 私有文件或密码。

`HubController.java` / `HubVault.java`：

- 导入社区凭据可绑定既有账号，保留备注和记录；普通网页登录更新时不抹掉
  该账号已有的社区授权。
- 成功保存回调与失败提示均返回原生获取页，不把 token 送入主页面。
- 普通游戏 Cookie 失效时，仍尝试该账号独立启用的云原神项目，不清空原角色。
- 原有忙碌互斥、写盘回滚、密文格式与密钥继续使用。

## 参考与许可

FufuLauncher 固定提交：
`dd761a0a4e51e5e6dcf9aadf0d81e4c154eeda30`。
新增参照：

- `FufuLauncher/Views/Windows/LoginQrWindow.AppQrLogin.cs`
- `FufuLauncher/Views/Windows/LoginQrWindow.V2Exchange.cs`
- `FufuLauncher/Services/MiHoYo/Passport/PassportClient.cs`
- `FufuLauncher/Views/Windows/CloudCredentialWindow.xaml.cs`
- `FufuLauncher/Services/Checkin/CloudCredentialIdentity.cs`
- `FufuLauncher/Constants/MiHoYo/HeaderConstants.cs`
- `FufuLauncher/Constants/MiHoYo/HeaderSalts.cs`

MIT 许可保留在 `assets/licenses/FufuLauncher.txt`。
二维码编码依赖 `com.google.zxing:core:3.5.3`，Apache-2.0 许可随 APK 附带，
`assets/licenses/ZXing.txt`，没有修改其源码。解析后的 core JAR SHA-256：

`8d8064c1636fdaef7189dd9055c7d59950a8940a12f2293956446ec3c109fd82`

## 验证与限制

- 64 项凭据获取主机断言：二维码配置、ticket/类型绑定、账号错配、过期/
  取消、确认状态、token 交换、字段格式、云钱包精确匹配和请求头处理。
- 实际调用官方二维码创建与未扫码查询成功；测试未扫码、不确认、不使用
  真实账号，也不在测试报告保存二维码 ticket 或凭据。
- 52 项账号生命周期/存储测试：增加社区授权、备注保留、普通登录更新、
  云账号错配、验证后保存、失效游戏 Cookie 下的独立云签到。
- 43 项网页 UI 断言：新增两个入口与当前账号绑定、忙碌禁用。
- 71 项账号/API、13,168 项原局内功能、126 项原游戏扫码回归。
- 桌面 Edge 的匿名官方云页面测试：加载 `user.mihoyo.com` 官方登录 iframe，
  无登录提交。网页检查最初误判为缺少主页面登录按钮，改为检查实际 iframe
  后通过。非必需微信分享资源被允许列表阻止，不影响已观测的登录框加载。
- Release 构建和原签名、APK 权限/资产/原生库/源码哈希核对。

仍没有连接 Android 设备。社区扫码确认后的真实 token 交换、真实社区签到、
Android WebView 云登录及请求头捕获、验证码、Keystore 和系统返回操作，
都尚未完成带账号的设备端验证。匿名页面可加载和请求模拟测试不能替代
完整登录实测。未自动跳过验证码；官方限制会显示错误。

APK 仍只声明 INTERNET 权限，未增加相机、存储、无障碍、悬浮窗或后台服务。
完整源码保留前一版本记录；发布结果见 `docs/release-1.5.1.json`。
