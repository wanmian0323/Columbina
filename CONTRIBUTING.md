# 参与 Columbina

任何人都可以 Fork 本仓库、创建分支并向 `main` 提交 Pull Request。
欢迎问题报告、文档、界面、测试和兼容性修复。公开仓库不代表匿名用户
可以直接写入主分支；未被邀请的贡献者没有写入权限。

1. 阅读 README 的构建说明和已知限制。
2. 在自己的 Fork 中创建功能分支，小范围提交。
3. 运行相关测试；界面改动附上截图，游戏相关改动注明适配版本。
4. 提交 PR，说明原因、验证方式、风险和第三方来源。
5. 等待仓库所有者 `@wanmian0323` 审核，通过后由维护者合并。

`CODEOWNERS` 将所有文件的审阅责任指向仓库所有者。主分支保护要求
至少一条批准、代码所有者审阅，新增提交使旧批准失效，并要求对话解决。
另外要求 `Public source checks` 检查通过；它只验证源码身份及常见敏感信息，
不能替代 Android 编译、功能回归或人工审核。
管理员保留维护权限，避免只有一位维护者时无法处理自己的改动；这不是
向外部贡献者开放绕过审核权限。不要向陌生人授予仓库写入或管理员权限。

不要提交真实账号、令牌、Cookie、密钥、签名口令、设备私人日志、
游戏安装包、完整游戏资源或未经授权分发的素材。测试使用合成账号。
公开 PR 不自动获得发行签名密钥；正式 APK 由维护者本地签名后发布。

## 本地测试

目前构建与主机测试脚本使用 Windows 工具链。设置 `JAVA_HOME` 为 JDK 17、
`ANDROID_HOME` 为 Android SDK、`ANDROID_NDK_HOME` 为 NDK 27.0.12077973。
将 Python 3、JDK 和 MinGW-w64 的 `g++` 放到 PATH，或设置 `CXX` 指向
`g++.exe`。

```powershell
python tools/build_native.py
python tools/test_qr_login.py --jdk $env:JAVA_HOME
python tools/test_input.py
python tests/test_hub_api.py
python tests/test_hub_auth.py
python tests/test_hub_state.py --jdk $env:JAVA_HOME
python tests/test_hub_ui.py
.\gradlew.bat --no-daemon --console=plain :app:assembleDebug
```

API 测试的 `--live` 仅用于匿名公开内容读取与未确认二维码检查，
不是自动登录或真实账号签到。常规贡献不要求运行带私有游戏样本的
ABI / SDK 静态验证，也不需要发行私钥。
