# 第三方来源与许可

项目自身代码许可与第三方许可分别适用；没有重新授权第三方作品。

| 内容 | 固定版本 / 来源 | 许可及位置 |
| --- | --- | --- |
| FufuLauncher 账号与官方资讯协议参考 | `dd761a0a4e51e5e6dcf9aadf0d81e4c154eeda30` | MIT，`app/src/main/assets/licenses/FufuLauncher.txt` |
| Dear ImGui | `v1.91.9b`，源代码随仓库提供 | MIT，`third_party/imgui/LICENSE.txt` |
| Dobby | `21f07a5ce184cda9346afb8009c07fe7e47390d0`，ARM64 静态库 | Apache-2.0，`third_party/dobby/LICENSE` |
| Noto Sans CJK SC 字体子集 | 重命名为 Mihayou Menu | SIL OFL 1.1，`third_party/fonts/LICENSE.txt` |
| ZXing core | `3.5.3`，Gradle 解析 | Apache-2.0，`app/src/main/assets/licenses/ZXing.txt` |
| Xposed API | `82`，仅编译依赖，不打进 APK | Apache-2.0，见 `app/libs/NOTICE.md` |
| Gradle Wrapper | `8.14.3` | Apache-2.0，`gradle/wrapper/LICENSE.txt` |
| 应用图标 | 仓库所有者提供的原图 | 不包含在代码许可中，见 `docs/branding.md` |

测试依赖 JUnit、Robolectric、org.json 仅用于开发测试，不包含在正式 APK。
官方游戏壁纸、活动和公告在运行时通过官方接口获取，不作为项目原创资产
提供；其权利属于各自权利人。

输入与扫码基础代码的历史来源、改动与哈希保留在
`docs/import-provenance.json` 和 `docs/input-import-provenance.json`。
历史文档中的本机路径已去除机器目录部分；不会随仓库提供私有样本。

Dobby 静态库可自行重新构建：检出上表的固定上游提交，设置 NDK r27、
CMake 和 Ninja 后，运行 `tools/build_dobby.ps1 -SourceDir <上游检出目录>`。
脚本校验提交和工作区、保留 API 头一致性，并去除编译机器路径。
