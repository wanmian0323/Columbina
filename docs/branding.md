# Columbina 名称与图标

从 1.7.0 起，项目、APK、LSPosed 模块及局内 ImGui 标题使用 `Columbina`；
Android applicationId / namespace / Java 包名为 `Columbina.Hyposelenia`。

`app/src/main/res/drawable-nodpi/ic_columbina.jpg` 是仓库所有者提供并指定
用于本项目应用图标的原始图片。本项目没有重绘、裁剪或修改该文件。
Android 启动器可能按设备自身规则缩放或遮罩显示它。

原图 SHA-256：
`84a3f3d448b2bc4c4171cfc089d1112f4fe82fc74b12b730a8bfca3cea25ffe3`

图片作者及原始授权未提供。此图标不属于项目代码许可范围，也不声称
拥有第三方角色或美术版权；复用、再分发前请自行确认相应权利。
如有署名或权利问题，请通过仓库 Issue 联系维护者。

更改包名会使其成为独立 Android 应用，不能覆盖旧包名
`wanmian.hook.mihayou`。旧应用的加密账号不会自动迁移，请在新应用内
重新授权。原局内设置名 `mihayou-helper-imgui` 和原生库内部文件名保留，
避免仅因品牌改名丢失游戏侧偏好。使用新旧两个版本时不要重复启用同一
优化功能。

历史文档中的旧名称和校验值保留为当时版本记录，不代表当前身份。
