# 1.4.5：缩短加载完成后的关闭等待

用户确认上一版加载 UI 已隐藏，但移动与其他 UI 仍需等一个短动画结束。
隐藏绘制与关闭加载上下文是两个步骤；本版只针对已经从匹配 ELF 确认的完成后等待，
不把实际加载耗时视作可随意归零的动画时长。

## 本次处理

继续使用局内 ImGui「其他 → 秒传送」开关，默认、模块名、包名和存储格式不变。

- CILHGKEIOOJ.IMOMDNKLNAD（0x9ef7824）以及
  LOBFMJEGLMP.IMOMDNKLNAD（0x8a43a54）传入的 float 是进度，不是时间。
  两者比较进度 >= 1 后，构造各自关闭回调，并使用 0.5 秒安排该回调。
- Hook 原计时入口 GILLKADNODB.BPIEOKGIHNG（0xc23af30），只有 manager 类型正确、
  单播 Action 的 method_ptr 和 m_target 类型都匹配、tracked=true、时长恰好为 0.5，
  且功能已启用并曾进入场景时，才将该次时长改为 0。
- 两个回调分别为 CILHGKEIOOJ.HECEHLKKMBH（0x9ef7978）和
  LOBFMJEGLMP.EADNPDCHAKP（0x8a43b84），均直接跳转到原上下文关闭入口 0xad6a618。
- 完整保留原 manager、Action、tracked、MethodInfo、原 Coroutine 返回值。
  不直接调用回调，不绕过资源完成条件，不写全局输入解锁标志。
  原协程仍构造并 yield WaitForSeconds(0)，并非同栈立即关闭或保证零帧延迟。
- 首次登录、其他上下文/委托、其他时长、关闭开关、初始化失败或非游戏线程均透传。

## 去掉会干扰状态判断的隐藏兜底

OHMFJJLBADE.ILLHEDAHBCE（0xad66b30）在淡入阶段使用 CanvasGroup.alpha >= 1
作为完成条件之一。因此，不再把同节点 CanvasGroup.alpha 固定为 0 来隐藏加载页。
保留已由用户确认有效的子 CanvasRenderer 颜色隐藏及自身 Canvas.enabled 兜底；
不禁用加载 GameObject、MonoBehaviour、Animator 或共享 HUD。

## ABI 与验证

仅支持 Build ID：6d85e3141bcd6b508f3e853bab508cc407278eac。
新增 32 条实际 ELF 指令守卫，涵盖计时入口、进度比较、Action 字段写入、
0.5 秒常量、计时调用、关闭回调跳转与协程等待/回调执行片段。
ABI 检查同时解码两个 BL，确认目标为 0xc23af30；解码两个 B，确认关闭目标为 0xad6a618。
System.Delegate.method_ptr / m_target 以及 MulticastDelegate.delegates
分别为 +0x10 / +0x20 / +0x68，与用户提供的对应声明和构造代码一致。

新增测试编译生产过滤器和实际 loadingSchedule hook，检查准确匹配、全部开关状态、
原调用次数/参数/返回值、错误目标、泛型/多播/空/不可读委托、非游戏线程、初始登录、
其他时长（含 NaN）以及 128 种无关定时回调透传；共 722 条断言。

局内状态新增「加载收尾延迟缩短 N 次（0.5 秒 → 0）」。若计数增长但仍不能移动，
说明不能仅凭这项计数判断所有输入等待都已消除；可能仍有资源、服务器或其他未覆盖
的过渡流程，应结合具体路径继续排查，而不是直接强行释放输入。

本机无连接游戏设备。构建、签名、ELF 和主机测试不等于实机效果验证。
请升级后彻底重启游戏，开启同一开关，分别测试同区域与跨区域传送，确认加载完成后
移动/UI 的恢复、关闭功能后的正常传送，以及首次登录是否正常。
