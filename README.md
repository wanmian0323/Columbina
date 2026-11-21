# Columbina

原生 Android 启动器、账号签到与官方资讯，以及游戏内 ImGui 优化菜单。

包名 **`Columbina.Hyposelenia`**，应用和模块名称均为 **Columbina**。
当前版本 `1.7.0` / versionCode `19`，游戏优化作用域仍为国服官服
`com.miHoYo.Yuanshen`。

[下载安装包](https://github.com/wanmian0323/Columbina/releases) ·
[参与贡献](CONTRIBUTING.md) · [安全报告](SECURITY.md) ·
[第三方声明](THIRD_PARTY_NOTICES.md)

图标使用仓库所有者提供的原图，未重绘。品牌说明见 [docs/branding.md](docs/branding.md)。
新包名是独立应用，不能覆盖安装旧版「手游优化助手」；账号需要在新应用中
重新授权，旧应用的加密账号不会自动迁移。局内功能仍在 ImGui 内设置。

欢迎任何人 Fork 并提交 PR，主分支由 `@wanmian0323` 审核和维护；
不向陌生人开放直接写入权限。正式签名 APK、完整源码包和 SHA-256
校验清单在 Releases 提供，发行私钥不进仓库。

项目自身源码暂未指定许可证；公开仓库及接受 PR 不等于额外授权任意复用。
第三方内容继续遵循原有许可证，图标不包含在代码许可内。

本项目不是米哈游官方产品。仅在自己有权使用的设备和账号上使用，
自行确认游戏服务条款及使用风险。原生功能只适配下文指定的游戏版本，
构建和主机测试通过不等于所有游戏功能均已完成真机验证。

## APK：账号签到与官方内容

打开 APK 后提供原生「启动」「账号」「资讯」「设置」四页。首页以官方游戏
壁纸、账号签到卡片和启动按钮为中心；竖屏底部导航、宽屏侧栏，窄屏启动按钮
固定在导航上方。提供切页过渡、按钮按压、底部弹层和横幅淡入轮播，并可减少
动画或关闭在线壁纸。主界面完全移除 HTML/JavaScript/WebView，
仅官方登录、资讯详情和公告正文使用隔离网页。无需启用 LSPosed
即可使用 APK 内的账号与资讯功能；LSPosed 只用于原有的游戏内功能。

1. 在「账号」点添加，推荐「米游社扫码登录」，用米游社 App 扫描并确认，
   然后点「保存并启用社区签到」，同时取得游戏和社区所需凭据。
   同一手机可截图后在米游社扫一扫中选择相册识别，也可用另一设备扫码。
   保留「米哈游官方网页登录」和已有 Cookie 导入。只使用自己的账号。
2. 保存前查询官方绑定角色，验证凭据；支持添加、切换和移除多个账号。
3. 按角色勾选签到项目，点「为此账号签到」；也可确认后为全部账号签到。
   支持原神、崩坏：星穹铁道、绝区零、崩坏3、崩坏学园2、未定事件簿国服。
   每项显示服务端回查的结果、累计天数、奖励日历与最近记录。
4. 已有账号在「更多签到项目」点「扫码获取社区凭据」，完成扫码并保存；
   云原神点「登录获取云原神凭据」，在内置官方弹窗登录同一个账号，识别
   后点保存。若未出现登录框，点官方页面「开始游戏」打开登录入口，
   无需排队或进入游戏。进入钱包页可能已领取当日免费时长。
   两种入口都会核对米哈游账号 ID，不一致时拒绝保存，不再要求手动导出
   `stoken` / `mid` / `combo_token`。手动填写云凭据仅作为可选备用。
5. 「资讯」按资讯、活动、公告、千星奇域筛选，并支持标题搜索。
   官方横幅、活动链接和公告正文直接来自官方接口，列表缓存 30 分钟，
   也可手动刷新。断网保留上次列表；正文未做完整离线缓存。

签到由用户手动发起，本版没有后台定时签到。遇到安全验证、首次角色绑定
或登录失效，按提示去官方页面处理或重新导入，不跳过验证。
APK 内签到账号与游戏扫码登录彼此独立，不读取或自动复用游戏凭据。

保存的账号资料使用 AndroidKeyStore + AES-GCM 加密，不开启应用备份，
不做云同步。登录网页使用独立、无本地 JavaScript 桥的 WebView；
关闭网页及下次启动时清理网页 Cookie 与 WebStorage。网页登录期间仍有
WebView 自身的会话存储，进程异常结束时在下次启动清理，不能等同于
浏览器硬件级无痕存储。游戏签到请求只发送到固定官方 API；公开内容
请求不携带账号凭据。仅新增 `INTERNET` 权限，不申请存储或悬浮窗权限。

账号协议与资讯逻辑移植自 FufuLauncher 的固定源码版本，Android UI、
本地加密存储及生命周期处理为本项目实现。MIT 许可已随 APK 打包，
可在「设置 → 开源与致谢」查看。二维码由 ZXing core 3.5.3 在本机生成，
其 Apache-2.0 许可也随 APK 附带。范围及来源见 `docs/input-1.5.0.md`
和 `docs/input-1.5.1.md`；原生改版与共存策略见 `docs/input-1.6.0.md`。

## 游戏内使用

1. 安装模块，在 LSPosed 中启用「Columbina」，作用域勾选原神官服。
   完全退出并重新打开游戏。
2. 进入游戏后点左侧「助手」按钮，或按 F9 / Insert 呼出 ImGui 面板。
   右上角关闭、F9 / Insert 或 Esc 可收起面板。
3. 在「输入」「画面」「其他」「状态」四页内选择功能。支持触屏和鼠标；
   数值控件直接拖动，选项即时应用并自动保存。
4. 面板打开时释放游戏鼠标捕获并停止向角色传递快捷键；收起后恢复正常游戏输入。
5. 键鼠、广角和其他游戏优化控件仍在局内 ImGui 菜单；不搬回 APK。
   APK「设置 → 局内优化菜单」保留启用方法和说明。
6. 扫码入口在游戏账号登录页左下角。由账号所有者扫码并在自己的设备确认。

允许与 ModGlass、旧 `wanmian.kook.mihayou` 等模块共存，不要求取消其他
模块作用域。已识别的 ARM64 Hook 可串联，保留原调用链；不扫描包名、
不卸载或关闭其他模块。相同功能同时开启仍可能互相覆盖，建议按需关闭
一边的重复功能。未知游戏版本和未知指令改写仍拒绝接管，避免调用错误
地址；这不是保证所有模块/加载顺序均兼容，尚未完成双模块真机实测。

## 局内功能

| 菜单页 | 选项 |
| --- | --- |
| 输入 | 键鼠 / 端游布局；鼠标灵敏度 0–100 |
| 画面 | 固定广角 FOV 30–120；目标帧率 FPS 30–165；禁雾；禁用剧情/事件镜头移动 |
| 其他 | 秒传送（去黑白屏与过渡延迟）；派蒙跟随；隐藏右下角 UID；隐藏资料页 UID |
| 状态 | 适配与运行状态、局内操作说明 |

首次使用各功能默认关闭。设置保存在游戏私有的 `mihayou-helper-imgui`
偏好文件中；下次进入自动读取，清除游戏数据也会清除设置。
该版使用独立的局内配置，首次使用请在局内重新选择原先 APK 页面的选项。

游戏快捷键：M 打开地图后，左键按住拖动；正常视角 Esc 打开派蒙；
Tab 转盘，Alt 释放鼠标，F8 临时切换本次键鼠。
关闭 FOV、FPS、雾气和 UID 后按对象身份与当前状态检查恢复模块接管的设置。

## 实现

LSPosed 在 Unity Activity 恢复时注入透明的 GLSurfaceView，由同进程
`libmihayou_input.so` 内的 Dear ImGui 与 OpenGL ES 3 后端绘制。
菜单使用自己的 EGL 上下文；Android 负责透明 Surface 合成。
触摸/鼠标只在 ImGui 实际窗口范围内被接管，手势归属从按下保持到抬起或取消。
游戏 Surface 搜索明确跳过菜单 Surface。

菜单在主线程发布完整、校验过的设置快照，原游戏 tick 执行功能。
背景单线程按顺序读写设置，保存经过短暂合并。暂停、失焦和销毁时清理输入；
GL 上下文重建时重建菜单与字体。菜单收起时降为低频绘制。

Dear ImGui 固定为上游 `v1.91.9b`，MIT 许可证及来源见
`third_party/imgui`。内嵌中文字体为 OFL 授权的 Noto Sans CJK SC 子集，
许可证见 `third_party/fonts`。常规构建无需从网络下载菜单库或字体。

原游戏适配仍为国服 `7.2.0_48751704_49008628`，原生 Build ID：
`6d85e3141bcd6b508f3e853bab508cc407278eac`。
不匹配时在菜单状态页提示并停止原生功能。

扫码协议与 SDK 衔接沿用已验证实现；本次不修改扫码登录。
M 地图单指触摸、相机 FOV 管线、底层事件镜头
`0xa090d1c` 及其他功能详见之前的 `docs/input-1.3.4.md`。
历次发布记录保留在 `docs`，其中旧名称和校验值是历史记录。
本机快照、游戏样本及临时验证文件不上传。

1.4.1 修正此前对相机参数的错误解释：FlushStateData 接收非装箱的值类型参数，
FOV 在 +0x00，+0x10 实际是 Dutch 倾斜角。现在复制完整 360 字节参数，仅修改
副本里的 FOV，再交给原相机函数；调用方数据不变。画面页和状态页显示目标 FOV
及游戏相机的实际读回值。先开启固定广角，再拖动数值到 100–110 可明显比较视野。
对应 native 读写与参数长度增加 6 条真实 ELF 守卫，详见 docs/input-1.4.1.md。

1.4.2 在「其他」页加入默认关闭的「秒传送」。对命中的新 TransmitRequest，
设置 showBlackScreen=false、useWhiteScreen=false、disableTPAudio=true、
loadCtxCloseDelay=0，保留目标、回调与游戏原处理流程。状态页显示请求处理命中次数。
这不是跳过服务器确认或资源加载；不经过这些请求入口的流程也不受该开关影响。
关闭仅影响后续请求，不回滚已排队的传送。详见 docs/input-1.4.2.md。

1.4.3 补上上一版漏掉的独立标准白色加载页与进度条显示控制：
进入场景后，同一「秒传送」开关会隐藏 MonoLoadingCanvas 自身的 Canvas，
或将自身已有 CanvasGroup 的透明度设为 0；不会关闭加载对象或跳过完成回调。
首次登录加载页保留，关闭开关后按对象身份恢复原渲染状态。
状态页额外显示「加载页识别 / 隐藏写入 / 无独立画布」，不再把传送请求命中当作 UI 已隐藏。
只处理加载根对象自身的画布/组，不隐藏共享 HUD，也不会自动添加组件。
实机未验证，详见 docs/input-1.4.3.md。

1.4.4 补上「识别增长但隐藏无写入」的一条覆盖缺口：不再要求加载脚本同节点
必须有 Canvas/CanvasGroup，优先收集其子树的 CanvasRenderer 并屏蔽实际颜色透明度。
拦截已登记加载绘制组件的底层 SetColor，防止动画恢复可见；普通 HUD 绘制透传。
关闭后恢复游戏最近要求的透明度，不修改 RGB、加载时序或完成回调。
状态页新增「渲染目标 / 动画拦截 / 写入失败」，说明见 docs/input-1.4.4.md。

1.4.5 针对「加载页已隐藏，但移动/UI 还要等待小动画」补上已确认的收尾等待：
两种标准加载上下文在进度达到 1 后安排的 0.5 秒关闭等待改为 0，仍由游戏原协程
执行原关闭回调，不直接强制解锁输入。只匹配这两种已核对的回调、目标类型与计时，
不改资源进度、服务器确认或其他 UI 计时。取消 CanvasGroup.alpha 隐藏兜底，
避免干扰淡入完成条件；子渲染组件隐藏保留。状态页新增「加载收尾延迟缩短」，
需实机验证是否覆盖当前传送路径，详见 docs/input-1.4.5.md。

## 构建与验证

目前构建脚本使用 Windows。需要 JDK 17、Android SDK（platforms;android-37.0、
build-tools;36.0.0）、NDK 27.0.12077973、Python 3，主机 C++ 测试另需 MinGW-w64。
工程已包含 Dobby、ImGui、字体、Xposed 编译 API 和 Gradle Wrapper。
Gradle/Android 构建依赖首次使用时按正常流程解析。
设置 `JAVA_HOME`、`ANDROID_HOME`、`ANDROID_NDK_HOME` 指向各工具链目录。

```powershell
python tools/build_native.py --ndk $env:ANDROID_NDK_HOME
.\gradlew.bat --no-daemon --console=plain :app:assembleDebug
# 不提供签名配置时，assembleRelease 产出未签名 APK。
.\gradlew.bat --no-daemon --console=plain :app:assembleRelease
python tools/test_input.py
python tools/test_qr_login.py
python tests/test_hub_api.py --live
python tests/test_hub_state.py
python tests/test_hub_auth.py --live
python tests/test_hub_ui.py --public-art
node tests/test_cloud_login_page.cjs
python tools/verify_qr_sdk.py --apk <官方游戏静态DEX样本>
python tests/verify_keyboard_abi.py <对应国服libyuanshen.so> --output .build/verification/keyboard-abi.json
python tools/verify_apk.py --sdk <SDK目录> --jdk <JDK17目录> --apk <签名APK>
```

账号/API 测试使用 `tools/test_qr_login.py` 下载并校验过的固定 org.json
测试依赖。主界面测试使用 Robolectric 4.16.1 与原生 Skia 渲染，执行实际
Android View 代码并输出 PNG；`--public-art` 仅下载官方公共壁纸用于测试。
其中账号数据是合成数据，不是真实签到截图，也不等同于设备截图。
匿名云登录网页单独使用 Node.js、Playwright 与 Edge 验证。

需要签名时向 Gradle 传入 `-PsigningProperties=<工程外配置>`，
配置包含 `storeFile`、`keyAlias`；口令通过 `MIHAYOU_KEYSTORE_PASSWORD` /
`MIHAYOU_KEY_PASSWORD` 环境变量提供，保留这些兼容性变量名。
Windows 维护者可使用 `tools/build_release.ps1 -SigningProperties <配置>
-PasswordFile <DPAPI口令文件>`；脚本不包含任何私人目录或密钥。
自行生成的密钥与正式发行密钥不同，不能覆盖正式版本。
完整源码包可通过 `tools/package_source.ps1 -OutputPath <新ZIP路径>` 生成。
见 [CONTRIBUTING.md](CONTRIBUTING.md) 的测试环境说明。

主机测试实际驱动 ImGui 按钮、滑条、各页面复选框，检查设置映射、
菜单边界、横竖屏重定位与中文字体；并运行原有输入、图形和扫码回归。
编译、主机测试、游戏 ELF 守卫、签名与打包验证不能替代实机测试。
局内菜单显示、系统合成和实际游戏功能仍需匹配设备测试确认。
1.5.1 通过公开资讯与公告接口只读验证、71 项账号/API 测试、52 项账号
生命周期/存储主机测试、64 项凭据获取测试及 43 项界面测试。真实验证
社区二维码创建/未扫码查询，以及云原神公开登录弹窗加载。存储测试使用 JVM 密钥库替身，
并不等于 AndroidKeyStore 实机验证。官方网页登录、真实账号签到、验证码
以及 Android WebView 捕获云凭据仍待设备验证；当前没有使用真实账号做自动测试。

1.6.0 新增原生启动器改版与模块共存策略：470 项原生控件/动画/布局断言
（14 组测试，含原生 Skia 截图）、93 项共存指令策略断言，
账号/API 76 项，账号存储 52 项，凭据获取 64 项，原游戏扫码 126 项；
包含共存测试的局内回归合计 13,261 项。签名 APK 保持仅 INTERNET 权限。
双模块共存、原生界面的实际触感与真账号授权仍没有真机验证。
