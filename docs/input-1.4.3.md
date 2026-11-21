# 1.4.3：补充独立加载页的显示控制

用户明确反馈：白色传送加载页及进度条仍显示。1.4.2 只改写 TransmitRequest，
未处理独立 MonoLoadingCanvas，所以请求字段测试通过不等于加载 UI 隐藏成功。

## 新实现

继续使用局内「其他 → 秒传送」的同一个开关，无新增 APK 设置页，模块名不变。
前版四字段改写仍保留，但加载 UI 控制不依赖那些请求入口是否被地图传送调用。

- 模块实际检测到一次可用场景后，才启用标准加载页显示控制；首次登录加载页不隐藏。
- 在原 Unity tick 上以至多每 100ms 的频率查询存活的 MonoLoadingCanvas；
  新对象的 Start 生命周期 hook 在执行完原函数后立即尝试处理，补充缓存加载页的扫描路径。
- 只操作组件同一 GameObject 上的 Canvas.enabled；不存在时使用其已有 CanvasGroup.alpha。
- 不关闭 GameObject，不关闭 MonoLoadingCanvas，不攀爬到父级共享画布，不添加组件，
  不改加载进度、协程、完成条件、任务回调或网络确认。
- 原 Start 生命周期函数在开关关闭、未初始化、失败状态下仍然执行。
- 按 owner/target 的托管地址和 native 身份保存最多 16 份可见性所有权。
  关闭后恢复原值，CanvasGroup 恢复原来的透明度而不是强制 1。
  对象已销毁/替换或外部改变可见性时不作错误恢复；临时读回失败保留所有权以便安全重试。
- 只隐藏标准 MonoLoadingCanvas，不保证其他活动专用加载 UI 或独立过渡遮罩也被覆盖。
  如果根节点没有自己的 Canvas/CanvasGroup，则记录「无独立画布」，不冒险禁用共享 HUD。

隐藏 UI 不等于加快实际资源加载。加载过程中输入锁定、场景切换等待仍由原游戏控制。
进入场景后启用开关时，之后的标准加载页（例如场景切换）都会受影响，
并非只匹配一种传送事件。已排队请求不回滚；显示状态由自己的恢复逻辑管理。

## 匹配版本及证据

仍仅适配 Build ID 6d85e3141bcd6b508f3e853bab508cc407278eac。

- 用户 dump 的 MonoLoadingCanvas 有背景图、提示文字、进度条等独立字段。
- Start：0xd9c7e8c；不 hook 只有八字节的 getter，避免覆盖相邻函数。
- GMHHPKCLNBG.SetupView 的 0xc2707c4 ADRP X8 与 0xc2707c8 LDR X1
  组合定位 MonoLoadingCanvas class handle 槽 0x158345a8，随后传给 GetComponentFastPathClass。
- 运行时先校验 class name，调用 Il2CppRuntimeClassHandle.ToTypeInternal(0x8f8749c)，
  再调用 Resources.FindObjectsOfTypeAll(0x109d9480)。返回数组长度限 128，逐项校验 class/native 身份，
  排除 inactive prefab。组件类型句柄未就绪时仅记录并稍后重试。
- 使用 Component.GetComponent(string) 0x80e5bc4、Component.get_gameObject 0x80e5b50、
  GameObject.activeInHierarchy 0x9577a00、Behaviour.enabled 0x9dd52c8/0x9dd52cc、
  CanvasGroup.alpha 0x124f5da0/0x124f5dbc；共新增 19 条实际 ELF 指令守卫。

## 验证与实机反馈

tests/test_loading_ui.py 编译生产控制器及原样提取的 Start hook，
覆盖初次登录保留、进入场景后隐藏、独立启用、缓存与新建对象、后台切场景、
恢复原透明度、已隐藏与 inactive 对象、替换/销毁、外部改值、写入/读回失败重试、
边界容量及生命周期透传，共 123 项断言。

状态页新增「加载页识别 / 隐藏写入 / 无独立画布」；计数是观察与写入次数，非页面数量。
底层日志另有 scans、missingType 等定位项。资源扫描与原生写入仅在游戏线程执行。

主机测试与匹配 ELF 校验不是实机确认。尚无连接设备，仍需在实际传送时检查：
页面是否隐藏、隐藏写入是否增长、开关关闭是否恢复、传送完成后输入是否正常。
