# 1.4.4：直接屏蔽加载子树的绘制

用户反馈 1.4.3「加载页识别增长，但隐藏写入为零」。计数本身不足以确认具体是哪一步失败；
检查代码确认了一条覆盖缺口：原实现只在 MonoLoadingCanvas 自己的节点寻找 Canvas/CanvasGroup，
即使识别到了加载脚本，也可能无法处理子树中的背景、文字与进度条绘制组件。

## 显示屏蔽

继续使用局内「其他 → 秒传送」开关，模块名、包名、作用域、偏好键不变。

1. 从已经声明并校验类型的背景 Image / 提示 Text 字段取得实际 CanvasRenderer，
   使用其真实 class handle 解析 Type，再查询该加载根对象的所有 active 子 CanvasRenderer。
   不依赖根节点有 Canvas/CanvasGroup，不攀爬到共享父级 HUD。
2. 对每个已验证的渲染组件，保留 RGB，只将颜色 alpha 设为 0。
   写入调用游戏本来的原生 SetColor 后端，保留其脏标记及重绘通知，不是直接裸写内存。
3. 在同一个底层后端拦截已登记渲染组件的动画/重绘颜色更新，继续输出 alpha=0，
   同时记录游戏最近请求的 alpha；关闭后恢复该值，避免恢复旧的动画状态。
4. 其他渲染组件、非游戏 tick 线程、关闭或未初始化状态一律透传。
   仅游戏线程读写控制器；内存映射检查缓存按至多每 16ms 刷新，避免逐颜色更新扫描 maps。
5. 完整身份仍包括 loading owner 的托管/native 身份和 renderer 的托管/native 身份。
   最多记录 256 个绘制目标，不逐出仍存活且由模块接管的对象。
6. 找不到渲染目标时保留上一版同节点 Canvas/CanvasGroup 兜底。

不关闭加载 GameObject/MonoBehaviour，不伪造进度，不跳过协程或完成回调。
首次登录阶段仍需先检测到可用场景才启用；后台资源加载与服务器确认不会因此变快。

## 为什么没有把全部时间写成零

loadCtxCloseDelay 在 1.4.2 已被清零，但它是该请求的加载上下文关闭延迟，
不等于独立加载页的完整显示时长，也不覆盖所有地图传送路径。
本次选择直接屏蔽已识别加载子树的绘制，不猜测并清零加载状态机的未知字段。

## ABI 与证据

同一匹配 Build ID：6d85e3141bcd6b508f3e853bab508cc407278eac。

- Graphic.get_canvasRenderer：0xcc5e038。
- Component.GetComponentsInChildren(Type,bool)：0x80e5ca4。
- CanvasRenderer.GetColor：0x124f5e34 的 LDP S0,S1,[X8,#0x48] 和
  LDP S2,S3,[X8,#0x50] 证明实际 native RGBA 依次位于 +0x48,+0x4c,+0x50,+0x54。
- CanvasRenderer.SetColor 的 0x124f5dfc/0x124f5e00/0x124f5e04
  将颜色地址和 native 对象送到 0xfb0cec4。
- 0xfb0cec4 的 ADRP/ADD/BR 解析为 0x5d12040。
- hook 0x5d12040 的真实后端，而不是只 hook 可能被编译器内联的 managed wrapper。
  该后端接收 X0=native CanvasRenderer，X1=Color*，不是装箱参数。
- 底层使用颜色参数副本，只修改副本 alpha，调用方 Color 不变。
- 该组新增 26 条实际 ELF 守卫，总 loading UI 守卫为 45 条；验证脚本还解码后端跳转地址。

## 计数与验证

状态页现在分开报告：加载页识别、渲染目标、隐藏写入、动画拦截、写入失败、无绘制目标。
识别与渲染目标为观察次数，不是唯一页面/组件个数；隐藏写入需实际读回成功，
动画拦截为请求 alpha 被覆盖的次数，两者不等于资源加载耗时。

主机测试编译生产控制器和原样提取的 Start / native SetColor hook，覆盖：
无根画布且含多个子绘制组件、动画反写、最新 alpha 恢复、RGB/调用方参数不变、
外部 HUD 透传、非游戏线程透传、关闭/初始化/失败透传、对象替换/销毁、读写失败及容量边界。

测试、对应 ELF 和签名检查不是实机效果确认。本次仍没有连接设备，需实测隐藏效果、
关闭恢复及传送后的正常输入。如果仍无效果，请提供整行计数而非仅加载页识别一项。
