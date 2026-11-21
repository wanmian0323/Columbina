# 1.4.2：局内秒传送开关

模块名仍为「手游优化助手」，包名和作用域不变。功能仅在局内 ImGui 的「其他」页选择，
默认关闭，沿用游戏私有偏好保存。前版广角修复及其他输入、扫码功能保留。

## 行为与边界

对命中的新 MoleMole.TransmitRequest 修改四项：

| 字段 | 未装箱偏移 | 开启时的值 |
| --- | --- | --- |
| showBlackScreen | 0x8C | false |
| useWhiteScreen | 0x8D | false |
| disableTPAudio | 0x8E | true |
| loadCtxCloseDelay | 0xA0 | 0.0f |

只移除请求携带的屏幕过渡、传送音效和加载上下文关闭延迟。
不会强制设置玩家位置，不修改目标场景、任务数据、回调、网络请求或加载完成条件，
不伪造成功返回。无法承诺跨区域传送完全零等待；资源加载与服务器确认仍按原游戏执行。
不经过下面三个入口的流程不受影响，其他系统单独触发的遮罩或固定等待也未全局禁用。

开关关闭后，不再改写后续请求；不保留请求指针，不尝试回滚已开始或已排队的传送。
状态页的「请求处理命中」为本次进程内 hook 改写累计次数，不是完成传送次数，
同一请求经过不同分支可能累计多次。持续「等待新传送请求」说明尚未命中，不代表已生效。

## 对应版本与 ABI 证据

用户提供声明文件：com.miHoYo.Yuanshen.cs（本机样本，不随仓库分发）。
本机匹配 ELF：libyuanshen.so（本机样本，不随仓库分发）。
Build ID：6d85e3141bcd6b508f3e853bab508cc407278eac。

TransmitRequest 为 192 字节（0xC0）的未装箱值类型，三个 ref 入口在 x1 接收原始载荷地址：

- GIMMAGGAOMN.HJHKADEPODH(ref TransmitRequest)，RVA 0x82cdc50：排队前复制请求。
- TransmitPlayerByClientOnly(ref TransmitRequest)，RVA 0xabbf444。
- TransmitPlayerByServer(ref TransmitRequest)，RVA 0xabbf924。

指令校验包含入口各四条指令、参数寄存器、请求复制长度与字段读取，共 23 条：

- 0x82cdc94 / 0xabbf588 / 0xabbfb1c：MOV W2,#0xC0。
- 0xabbf4e0：LDRB W25,[X22,#0x8C]，读取黑屏标志。
- 0xabbfa14：LDRB W22,[X19,#0x8D]，读取白屏标志。
- 0xabbf518 / 0xabbfadc：读取未装箱 +0x8E 的音效标志。
- 0xabbfa94：LDR S0,[X19,#0xA0]，读取关闭延迟。

不添加对象头的 +0x10。对于 ref 参数，在原始载荷上只写三个字节和一个 float，
将同一个指针交给原函数，保留原函数的 ref 写回和返回值。不会用短命栈副本替换 ref 参数。
未完成初始化、版本不匹配或部分 hook 失败时，已安装 hook 全部透传，不写请求。

## 菜单与设置通路

菜单 options 从 12 扩展为 13 个 float（revision + 12 个选项），索引 12 为新开关。
渲染回传随后附加 open、left、top、right、bottom，共 18 个 float；两端使用计数常量。
旧 12-float 设置输入仍可读取，新功能默认关闭。JNI configure 同步增加一个 boolean。
Java apply/stop/异步加载取消/失败状态均包含新开关；单独开启该功能也会启动原生适配。

## 验证

- tests/test_transmit_features.py 编译实际生产请求写入函数和三个 hook 包装函数，
  检查字段位置、所有其他字节、越界哨兵、开关切换、空指针、排队副本、ref 写回、
  原始返回值以及未初始化和失败透传，共 285 项断言。
- Java 设置回归覆盖默认关闭、保存、重读、旧快照和非法值。
- 实际 Dear ImGui 交互测试点击新开关的启用和关闭，验证打包映射和布局。
- 游戏 ELF 的 23 条新增指令守卫按实际文件核验；签名 APK 仍检查单一作用域、零权限、
  单一 ARM64 库、签名证书和 16 KiB 对齐。

上述都是主机验证，不是实机游戏验证。尚未验证实际传送遮罩表现、耗时或全部传送路径。
实机应在开启后进行一次新传送，再看状态页是否出现请求命中；
若仍等待，说明该实际路径未经过当前入口，需要日志定位，不能仅凭勾选判定成功。
