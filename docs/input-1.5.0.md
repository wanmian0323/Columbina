# 1.5.0：账号签到、官方资讯与 APK UI

版本 `1.5.0`，versionCode `16`，模块名仍为「手游优化助手」，
包名仍为 `wanmian.hook.mihayou`。发布基线为 1.4.5。

## 范围

APK 新增四页：总览、发现、账号、设置。账号与资讯不依赖 LSPosed。
既有键鼠、FOV、派蒙、UID、传送功能继续保留在游戏内 ImGui，
没有改动原生库、游戏输入注入或游戏扫码登录协议。
原生库 SHA-256 与 1.4.5 一致：

`a0e5bb5ddc7117b5e6a2579f8df1629a5aec1848363e13a417552ab3eaea540e`

没有移植 Windows 启动器外壳、游戏下载/更新、云同步、HoYoLAB 国际服签到、
自动浏览/点赞/分享任务、自动刷新 stoken 或后台定时签到。
账号中心的官方网页登录不是游戏内扫码登录，不从游戏读取账号凭据。

## 来源与许可

参考仓库：`https://github.com/FufuLauncher/FufuLauncher`

固定提交：`dd761a0a4e51e5e6dcf9aadf0d81e4c154eeda30`。
2026-11-21 检出该提交作为移植参考，不表示后续上游接口不会变化。

直接参照的源码路径：

- `FufuLauncher/Services/Checkin/MiyousheGameCheckinService.cs`
- `FufuLauncher/Services/Checkin/CommunityCheckinService.cs`
- `FufuLauncher/Services/Checkin/CloudGameCheckinService.cs`
- `FufuLauncher/Services/Checkin/UnifiedCheckinService.cs`
- `FufuLauncher/Models/Checkin/MiyousheCheckinGame.cs`
- `FufuLauncher/Models/MihoyoBBS/Tools.cs`
- `FufuLauncher/Services/Background/HoyoverseContentService.cs`
- `FufuLauncher/Services/GameAnnouncement/GameAnnouncementService.cs`
- `FufuLauncher/Services/GameAnnouncement/GameAnnouncementRegex.cs`
- `FufuLauncher/Constants/ApiEndpoints.cs`

保留 MIT 完整许可与作者归属，在
`app/src/main/assets/licenses/FufuLauncher.txt`；APK 设置页可查看。
UI 重新为手机/平板编写，没有复制 Windows XAML。

## 签到与账号

`HubApi.java` 实现纯 Java 请求与结果处理，可直接在主机测试。
六款国服游戏配置沿用对应的 activity ID、API 路径、DS 与请求头。
角色身份以 `game_biz + region + uid` 去重，不仅依据 UID。

1. 官方网页登录或者用户主动导入自己的 Cookie。
2. 去除非必要 Cookie 字段，拒绝 CR/LF、冲突账号 ID、非法字符。
3. 查询绑定角色，验证通过后加密保存；最多 20 个账号。
4. 用户主动选择角色与附加项目，手动签到当前账号或确认后签到全部账号。
5. 先查状态；已经签到不重复 POST。POST 后必须回查确认，才显示成功。
6. 奖励日历使用累计天数；可选奖励查询失败不推翻已经确认的签到结果。
7. 验证码、登录过期、首次绑定、限流分别提示，不把无法确认当作成功。

米游社原神社区使用额外 `stoken + mid`，完成后查询签到状态；
云原神仅向官方钱包接口发送独立 `combo_token`。没有观测到新增时长时，
显示「本次未检测到新增时长」，不据此声称“今日已签”。

`HubController.java` 使用进程内单例、应用 Context、弱界面引用及独立
账号/资讯单线程队列。账号操作有忙碌互斥，界面重建不重启签到。
每个结果及时保存，每账号最多保留 60 条；写盘失败回到最近一次成功提交的
内存状态。输出给 UI 的账号字段采用白名单和独立数组快照，不包含 Cookie
或 combo token。

## 凭据边界

- `HubVault.java`：AndroidKeyStore 的 AES 密钥，AES/GCM/NoPadding，
  每次保存独立 IV，固定 AAD。已有密文但密钥不可用时不重新生成覆盖。
- 仅在本应用私有目录保存加密账号文件，`allowBackup=false`。
  移除账号删除该账号的本机凭据与记录，不注销官方账号。
- 登录在无本地 JS 桥的官方 WebView 中完成，不提取密码；只有用户点
  「已登录，保存账号」才读取该网页登录 Cookie 并校验绑定角色。
- CookieManager/网页存储在关闭官方页面及下次打开 APK 时清理，网页登录
  关闭缓存。WebView 会话可能在进程被杀前暂存，不能保证浏览器数据始终
  只有加密副本；密钥丢失/清除应用数据后需要重新登录。
- 主界面只加载 APK 打包的本地资产，独立官方浏览器不暴露 `Hub` 桥；
  公告正文 WebView 不启用 JavaScript。主页面 CSP 禁止外部脚本与 iframe。
- 公开资讯、公告和横幅请求不带账号凭据，API 请求为固定官方主机，
  仅允许 HTTPS，不自动跟随携带凭据的重定向。
- 没有新增分析统计、第三方账号服务器、明文日志、远程账号同步。
  官方登录可能使用官方页面的极验验证码资源；不提供自动解验证码。

系统返回在 Android 13+ 使用 OnBackInvokedDispatcher；
较旧 Android 保留返回键处理。网页先后退，首页二次返回退出。
对话框关闭时注销回调并销毁 WebView。

## 内容与 UI

- 启动器 `getGameContent` 的官方资讯、活动、公告与横幅。
- 国服 `getAnnList` / `getAnnContent` 的游戏公告、活动公告、千星奇域，
  标题、起止时间和完整正文。时间标记规范化不破坏正文表格。
- 发现页分类和标题搜索，独立安全浏览器打开官方文章与活动。
- 公开列表缓存 30 分钟，手动刷新，失败保留上次数据并显示状态。
- 深色翡翠绿/中性色主题；手机底部导航、宽屏侧栏，320–1100 px 布局测试。
  空账号、离线、加载、忙碌、签到失败和奖励日历均有对应界面。

## 验证与未验证

本次实际运行：

- `tests/test_hub_api.py --live`：71 项断言。真实读取公开资讯、公告列表
  和正文；账号路径使用合成响应验证实际 Java 请求/结果逻辑。
- `tests/test_hub_state.py`：41 项断言。运行实际 Controller 和 Vault；
  测试密文/随机 IV/篡改拒绝、凭据隔离、导入验证、忙碌互斥、界面重建、
  失败回滚、多账号签到、角色禁用、历史上限、移除。
  Android Context/SharedPreferences/Handler/密钥提供者是 JVM 测试替身，
  不表示已验证设备硬件密钥库。
- `tests/test_hub_ui.cjs`：37 项断言。运行实际打包网页资产，覆盖导航、
  筛选、账号切换、事件路由、忙碌按钮、返回、转义、离线与四个宽度。
  截图中的账号和领取记录均为测试数据，公开资讯来自真实接口。
- 原输入/画面/ImGui/传送 13,168 项与扫码 126 项回归。
- Release 构建、原签名证书校验、APK 中资产/权限/原生库及源码哈希校验。

**没有连接 Android 实机，也没有真实账号登录和签到验证。** 官方页面
是否能提供有效 Cookie、WebView 验证码流程、真实签到奖励、手机状态栏/
返回手势及加密存储均需要设备确认。公开接口可读不等于账号签到已实测。
设备上的异常请提供不含 Cookie/token 的错误提示，不要公开账号凭据。

仅新增 `android.permission.INTERNET`；仍只有 MainActivity，没有新增
后台服务、广播接收器、ContentProvider 或悬浮窗权限。
发布包、源码和测试哈希记录见 `docs/release-1.5.0.json`。
