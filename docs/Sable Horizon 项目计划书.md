# Sable Horizon 项目计划书

版本：v0.3，固定线路列车原型完成后的实施范围  
更新日期：2026 年 11 月 30 日  
模组名称：Sable Horizon  
Mod ID：`sablehorizon`  
项目目录：`Creat : Sable Horizon`

本项目为 Sable 的物理化 SubLevel 提供脱离主世界区块加载与 ticking 的运行管理，已新增模拟铁道列车在已知固定线路上的离线沿轨原型。基础平台为 Minecraft 1.21.1、NeoForge 21.1.267、Java 21。

**按用户决定，Distant Horizons 兼容与 LOD 远景功能已取消。** 相关渲染适配、网格与 impostor、远景网络、配置项、性能指标及专门兼容测试全部移出范围。结构显示与正常范围内的同步继续由 Sable/Create 原有机制负责，不扩大可见距离。

当前 `0.2.0-prototype.1` 已通过 9 项加速 GameTest：机械、直轨、水平弯道、带坡弯道和双车厢完成 6000 tick；断轨、线路末端、车钩变化和大坐标运动异常可触发整组保存/卸载保护。该结果对应游戏时间，不等同于真实墙钟五分钟或性能达标。保存恢复、完整生命周期和性能阈值仍待实现或验证，详见 [测试报告](原型测试报告.md)。

## 一 项目需求和范围

| 编号 | 当前需求 | 实现与验收边界 |
| --- | --- | --- |
| FR1 | 主世界区块不加载或不 ticking 时，结构继续物理运行，内部机械继续工作 | 沿用 Sable 固定步长；禁止重复 tick、主世界实体补 tick、直接或间接强加载 |
| FR2 | ACTIVE、DORMANT、FROZEN；锚定、上限、LRU 与失效结构清理 | 关联组统一管理，回收默认不删除玩家结构；完整状态机待实现 |
| FR3 | 保存、重启恢复、失败隔离，移除 Horizon 后存档可加载 | 原结构由 Sable 保存；Horizon 仅附加可忽略的管理数据 |
| FR4 | 已取消，保留原编号供需求追踪 | 不开发远景渲染或几何传输 |
| FR5 | 服务器权威与原生客户端同步 | 复用现有追踪；验证玩家接近、重连和跨维度后的状态一致性；仅确有必要时增加版本化管理包 |
| FR6 | 配置与管理命令 | `status/list/anchor/unanchor/purge/reload`；取消全部远景相关配置 |
| FR7 | 运行诊断 | 记录 tick、区块状态、关联刚体、轨道数据缺失、耗时和降级原因 |
| FR8 | 模拟铁道物理化列车沿已知线路穿过未加载区块 | 固定线路直轨、弯道、坡道、双车厢已通过原型测试；道岔、信号、车站和动态编组暂拒绝接管 |

所有物理与世界操作在服务器线程执行。内部 Plot 可保留，但结构所在位置的主世界区块不能由 Horizon 加载。后台任务只能处理已复制的不可变数据，不读取实时世界。优先官方扩展点，内部接口与 mixin 集中隔离；未知目标版本在接管结构前禁用不匹配的能力。

未加载地形没有完整实时方块、流体与实体信息。轨道图可支持已知线路约束，但不能替代任意环境碰撞。ACTIVE 保持原物理步长，性能降频优先作用于管理和诊断；无法可靠抢占已进入的同步或 native 调用，必须通过有界准入和后续熔断控制风险。

## 二 目标版本与当前工程

| 组件 | 当前基线或候选 | 验证情况 |
| --- | --- | --- |
| Minecraft | 1.21.1 | 原型编译与 GameTest 通过 |
| NeoForge | 21.1.267 | 原型专服启动与禁用注入降级测试通过 |
| Java | 21 | 复用父工作区 `.tools/jdk-21/Contents/Home`，编译和运行已验证 |
| Sable | NeoForge 2.0.6 | 发布包 metadata、卸载类字节与原生 Rapier 已检查；其他版本关闭当前注入 |
| Create | 6.0.10 | 发布包检查与脱离运行磨石测试通过 |
| Simurail | 官方 0.1.4+mc1.21.1 | 实际原始 JAR 与关键 API 哈希已锁定，固定线路组合 GameTest 通过 |
| Create Simulated | NeoForge 1.3.1 | 原始 JAR 已核验，与 Simurail 组合 GameTest 通过 |
| Aeronautics | bundled 1.3.3 候选 | 飞艇测试场景可选，尚未完成原型飞行验收 |

`source/` 已有独立 Gradle 工程、metadata、Java 源码和隔离的 GameTest 夹具。构建与运行使用临时英文 staging 路径，完成后将产物收集到 `artifacts/`、运行数据收集到 `runtime/`。源码中没有编译产物或玩家存档。依赖和 SHA-256 见 `dependencies/lock.json`、`dependencies/rail-lock.json`，构建入口为 `tools/dev.sh`。

初次公开源码调研时 Sable main 标记为 2.0.7；这只是设计参考，不代表当前已适配的发布版本。当前补丁依据实际 2.0.6 类字节，不跟随 main 自动放宽支持范围。

## 三 前置模组需求

| 组件 | 用途与安装规则 |
| --- | --- |
| Sable NeoForge 2.0.6 | Horizon 核心必需，提供 SubLevel、物理、存储与原生同步 |
| Create 6.0.10 | 当前发布 metadata 的硬依赖，提供内部机械与轨道图 |
| Simurail 0.1.4 + Create Simulated 1.3.1 | 列车适配需要；无这两项时基础脱离运行已测试 |
| Aeronautics | 飞艇场景需要，不作为列车适配的当然前置 |
| Veil、Sable Companion、Rapier | 本地 Sable 包已内置，不重复安装 |
| Flywheel、Ponder、Registrate | 本地 Create 包已内置，不重复安装 |
| Sodium、Embeddium、Iris 等 | 不是 Horizon 前置，满足上游版本约束后另行测试 |

Horizon 继续以 Sable 为硬依赖，列车和飞艇功能分别隔离适配。专用服务器不加载客户端图形类。当前原型测试时客户端与服务端安装匹配的功能所需模组，不能将缺少原本必需模组的客户端列为可加入保证。

## 四 Sable API 调研与可行性

以下接口清单起于公开源码调研。原型现已对 Sable 2.0.6 发布包的两个卸载相关类进行字节核验，并通过真实 Rapier 与 Create 机械的 GameTest；其他生命周期、保存和恢复接口仍须逐项验证。

| 能力 | 已发现入口 | 可用性与方案 |
| --- | --- | --- |
| 容器访问 | `SubLevelContainer.getContainer(level)`、`ServerSubLevelContainer.getAllSubLevels()` | 用于按维度登记与查询结构 |
| 生命周期 | `SubLevelObserver.onSubLevelAdded/onSubLevelRemoved/tick`；`SableSubLevelContainerReadyEvent` | 优先用于增删、初始化和恢复协调；订阅方式仍需核验目标构建 |
| 物理事件 | `SablePrePhysicsTickEvent`、`SablePostPhysicsTickEvent` | 用于计时和安全同步点，不能因此再调用一次物理 tick |
| 物理执行 | `SubLevelPhysicsSystem`、`PhysicsPipeline` | 当前源码按 `1 / 20 / substepsPerTick` 分步；保留上游固定步长 |
| 机械执行 | `BlockEntitySubLevelActor.sable$tick`、内部 Plot 和其他方块 tick 链 | Actor 回调已确认；不能把它等同于全部 Create 机械、红石与流体 tick |
| 存储 | `SubLevelSerializer.toData/fromData/fullyLoad`、`SubLevelStorage`、holding map | 属于需要版本隔离的实现接口；优先沿用 Sable 的原生存储 |
| 网络 | `SubLevelTrackingSystem`、`getTrackingPlayers()`、原生追踪与姿态包 | 沿用原生完整追踪，验证卸载区域运行后重新进入追踪范围的同步 |
| 渲染 | `ClientSubLevel`、`sublevel.render`、原生客户端渲染路径 | 近距复用；没有在本轮确认通用“导出完整模型”稳定接口 |
| 结构保留 | `addForceLoadTicket`、`removeForceLoadTicket`、`collectForceLoadedSubLevels` | 接口存在，但当前实现不满足本项目禁止主世界强加载的约束 |

生命周期来源：[SubLevelObserver](https://raw.githubusercontent.com/ryanhcode/sable/main/common/src/main/java/dev/ryanhcode/sable/api/sublevel/SubLevelObserver.java)、[事件目录](https://github.com/ryanhcode/sable/tree/main/common/src/main/java/dev/ryanhcode/sable/api/event)。

### 1 原生强加载票据不能直接采用

已检查的 Sable 2.0.6 发布包及调研源码中，结构票据进入 `PhysicsChunkTicketManager.update` 后，对票据结构调用 `inhabitChunk`。该方法创建 `FullChunkStatus.ENTITY_TICKING` 级别区块票据，加入 distance manager 与 ticking tracker，并调用 `getChunk(..., FULL, true)`。这会加载主世界区块，并可能带来主世界实体 ticking。

因此，“Horizon 只调用 Sable API，自己不调用 force-load”仍然可能违反要求。必须同时证明间接调用链没有增加主世界区块票据。[物理区块票据实现](https://raw.githubusercontent.com/ryanhcode/sable/main/common/src/main/java/dev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicketManager.java)

### 2 持久化接入方法

原型已用集中 mixin 处理物理票据管理和 holding map 两条卸载路径，并跳过不存在的主世界碰撞 section；现阶段只支持手动登记的 SubLevel 及登记时的关联组，已覆盖 Simurail 明确归属的辅助刚体，动态关联变化采用整组退出保护。以下边界继续作为后续适配与验收要求。

优先向上游扩展点靠拢，提供“保留 SubLevel、保留其 Plot、跳过主世界卸载关联、只查询已加载碰撞环境”的策略接口。如果锁定版本无该接口，建立集中版本适配，最小化修改以下边界：

1. 仅对 Horizon 已接管的 UUID 阻止因主世界区块状态而转入 holding/unload。
2. 同步处理 holding map 的区块卸载路径；只拦截物理票据管理器一处不足以证明结构不会被其他路径卸载。
3. 不为这些结构创建主世界 `ENTITY_TICKING` 票据，也不抢占其他模组已有票据。
4. 所有主世界碰撞查询先检查区块是否已加载；禁止落入会隐式加载区块的 `getChunk` 路径。
5. 结构 Plot、内部方块实体、计划刻和 Create 机械保留原生执行路径；逐项确认这些路径是否依赖主世界玩家距离。
6. 拆分、合并、绳索、轴承等关联结构按加载依赖组处理，避免一半保留、一半卸载。

卸载链证据见 [holding map](https://raw.githubusercontent.com/ryanhcode/sable/main/common/src/main/java/dev/ryanhcode/sable/sublevel/storage/holding/SubLevelHoldingChunkMap.java)。本方案只提出拦截边界，不预先保证“一个 mixin 就能完成”。

### 3 固定步长与时间语义

ACTIVE 结构继续参加同一个 Sable 物理管线，每个服务器游戏 tick 恰好执行一次原生逻辑周期，并按原有子步数量推进。Horizon 的调度器只管理状态、预算和待办队列，不再单独推进同一刚体。

原始需求中的“固定步长累积器”应接入这一唯一时钟：对管理任务累计游戏 tick；物理部分沿用上游子步。只有上游明确提供独立离线管线且不会重复运行时，才考虑独立累积器。服务器掉 TPS 时遵循游戏时间，不以墙钟无限补算；停服期间默认不模拟。若要求掉 TPS 仍按真实秒运动，需要另立改变游戏时间语义的需求。

当前固定步长与 Actor 顺序见[物理系统实现](https://raw.githubusercontent.com/ryanhcode/sable/main/common/src/main/java/dev/ryanhcode/sable/sublevel/system/SubLevelPhysicsSystem.java)。

### 4 未加载地形的处理

当前原型不自动接管结构，仅通过 `anchor <uuid> allow_missing_terrain` 显式开启受限继续运行模式；列车路线与连接异常已有保存/卸载保护，但通用未知地形冻结和完整环境碰撞尚未实现。

后续正式策略建议默认 `unknownTerrainPolicy=freeze`：结构的预测运动范围超出可用碰撞环境时保存最近一致状态并进入 FROZEN，记录 `UNKNOWN_TERRAIN`，环境恢复后再验证唤醒。该模式优先避免结构穿入未知地形，但不能通过所有持续飞行场景。

扩展方向是“有界静态碰撞缓存”：在地形正常加载期间提取不可变碰撞快照，卸载后供离线结构使用。它不等同实时地形，只能用于明确允许过期数据的场景；需要上游支持静态碰撞输入、缓存失效和重新接触校验，列为独立可行性验证。

若启用 `continue_without_unknown_terrain`，结构可继续接受原生重力、推力和内部约束，但不保证与未知地形、流体及未加载世界实体交互。该模式不是完整 FR1 的替代验收结果。

## 五 模拟铁道离线沿轨方案

当前已实现受限固定线路原型。Simurail 的直轨查询会跳过未加载区块，重新寻轨可能丢失轨道；转向架的辅助刚体也会被原生卸载逻辑回收。Horizon 分别处理轨道数据和归属刚体，保持原生动力、制动与轮轨约束。

1. 使用官方 `TrackSegments.addSegmentFinder` 注册优先级 10000 的查找器，仅对已接管且脚下区块未加载的结构提供轨道段。
2. 接管时按 Create `TrackGraph` 生成有界空间索引；复用 `TrackSegmentHelper.fromTrackEdge`、`StraightTrackSegment`、`CurvedTrackSegment`，不读取缺失区块。
3. 通过两个版本锁定的 accessor 获取辅助刚体父结构及转向架连接，仅保留归属已接管结构的物理对象。
4. 图节点数、边身份、几何和受支持条件改变时退出；已知末端前按保守距离保存/卸载。不是平顺制动或经标定的制动模型。
5. 接管前验证转向架、车钩目标均在接管组内，禁用自身 forceLoad、导航器和远距探测；接管后的连接变化整组退出。
6. 连续检测到速度与位移明显不符时记录 `PHYSICS_MOTION_MISMATCH` 并交回原生存储。已复现大坐标精度异常，尚未修复上游根因。

当前整张图必须同维度、静态且无分支，不能包含信号、车站、交叉、跨维度边或移动轨道。单图最多 8192 段、32768 个索引单元和 65536 个引用；单组最多 32 个转向架。图、成员、缓存引用在解除接管和维度卸载时清理。

已知 Create 图不一定包含全部实际铺设轨道。原型不扩展未登记线路，不扫描未知区块，也不自动接受接管后的新线路。完整登记的直轨、弯道、坡道和真实车钩连接的双车厢已完成 6000 tick 原型测试。道岔、信号、时刻表、动态编组以及任意障碍、流体和其他列车碰撞未验收。

## 六 生命周期与资源管理

以下为后续完整生命周期设计。当前实现运行期手动接管、解除接管、数量上限、失效记录清理及列车故障后的原生保存/卸载保护；完整 DORMANT、LRU 和自动恢复待实现。当前 FROZEN 是 Horizon 停止保留的管理记录，世界区块重载后 Sable 仍可按自身规则加载结构。

| 状态 | 行为 | 进入与退出条件 |
| --- | --- | --- |
| ACTIVE | 按 Sable 原步长运行；持续登记预算与诊断 | 有近距玩家，或设置“持续运行锚定”，且环境与预算满足要求 |
| DORMANT | 保留一致状态；具备安全条件时暂停，管理和广播降频 | 无相关玩家、无锚点并超过 `dormantAfterSeconds`；玩家接近或重新锚定后请求恢复 |
| FROZEN | 停止本项目继续推进该结构，保存原因与最近有效快照 | 环境未知、超预算、加载失败、依赖不兼容或人工管理；恢复须通过原因检查 |

“锚定”表示申请持续运行资格，不是把飞艇固定在世界坐标，也不覆盖 FROZEN 的安全条件。任意正在运动或受关联约束的结构不能直接改变刚体为静态；若上游不支持独立暂停，应通过其正常保存和卸载机制冻结整个依赖组，不能写零速度伪装休眠。

`maxPersistentSubLevels` 限制被保留在运行资源中的结构数量，并同时记录依赖组内实际刚体数量。超限先从无锚点、无相关玩家的 DORMANT 组按最后交互时间 LRU 释放；保护中的组不够时拒绝新增并告警，不静默撤销已有锚定。

空结构和已确认销毁的结构自动解除登记、清理管理记录、轨道缓存引用和订阅。临时查不到 UUID 不等于结构已销毁：卸载、迁移和重启阶段先重试或隔离，不立即删除记录。

## 七 保存恢复与网络设计

Horizon 管理数据保存恢复属于后续阶段；本次仅使用原生 holding storage 保护退出，不等于已完成崩溃或重启恢复验收。

### 1 保存和恢复

完整结构由 Sable 原存储负责，Horizon 在世界独立目录 `sablehorizon/` 保存 schemaVersion、维度、UUID、锚点、所有者或管理者、状态、原因、最后交互时间与快照 revision。该目录是规划路径。

Horizon 不注册必须留在世界中的自定义方块或实体，首期用命令锚定，减少卸载模组后的残留影响。移除 Horizon 后，Sable 结构应恢复为 Sable 正常生命周期；这项保证以继续保留 Sable/Create/Aeronautics 为前提。

写入采用临时文件、校验、同文件系统原子替换、保留最近有效代；磁盘支持时执行必要 flush。异步线程只写已经复制的不可变数据。数据代次关联世界标识和 Sable 状态；Horizon 元数据不得把缺失的原生结构重新创造出来。

恢复在容器 ready 后排队，按维度和依赖组逐批处理。已加载 UUID 只关联、不重复创建；失败条目进入隔离清单，其余继续。异常中途创建的对象要回滚；不能仅捕获异常而留下半加载刚体。重启恢复默认不补算停机时间。

Sable 现有序列化包含 Plot、姿态、依赖、速度与 user data，但速度存在保存阈值且恢复受上游配置影响。因此“状态一致”需明确数值误差和上游恢复配置，不能预先承诺逐位相同。[原生序列化实现](https://raw.githubusercontent.com/ryanhcode/sable/main/common/src/main/java/dev/ryanhcode/sable/sublevel/storage/serialization/SubLevelSerializer.java)

Horizon 附加数据可以做崩溃隔离和原子提交；整个 Sable 存储是否具备跨文件一致性仍需审计。若上游一次 Plot 反序列化或保存本身超过 500 ms，Horizon 仅在外部排队不能解决，必须取得可分步接口或列为验收阻塞。

### 2 网络同步

沿用 Sable 的近距完整追踪与 Create/Simurail 现有显示路径。玩家重新接近列车时，需要测试最新姿态、内部机械状态、转向架和车钩的同步，不为保持服务器运行而扩大客户端完整追踪范围。

如果后续确有必要传输管理状态，采用可选能力握手、协议版本、世界会话、维度、UUID 与状态 revision，限定包长和发送预算。未协商成功的客户端不接收自定义包。列车物理与路线判断始终由服务器权威执行，客户端插值仅用于显示。

## 八 源码划分与兼容层

| 项目目录 | 职责 |
| --- | --- |
| `source/src/main/java/.../server` | 运行管理、命令、后续保存和整列车管理 |
| `source/src/main/java/.../compat` | 上游能力与类字节检查，按版本封装 Simurail 轨道图、连接与辅助刚体适配 |
| `source/src/main/java/.../mixin` | 集中的最小保留与非加载查询补丁 |
| `source/src/gametest` | 真实物理与机械测试夹具，排除在发布 JAR 之外 |
| `artifacts/` | 构建产物与通过日志 |
| `runtime/` | 隔离测试世界、运行数据和日志 |

后续客户端调试代码只由客户端入口加载，专服和公共类型不得引用客户端类。当前原型以两个 Sable 卸载类的 SHA-256 决定核心注入，以列车 ABI 清单决定可选的两个 accessor 与轨道适配；启动参数 `-Dsablehorizon.disableMixins=true` 可关闭注入。运行时无法卸载已应用的 mixin，不用 `/reload` 承担此职责。

关闭或不匹配时回到 Sable 原生卸载策略，不保证仍能脱离运行；不撤销其他模组或 Sable 自身已有的票据。

## 九 配置与命令

### 1 后续配置草案

下列为设计项，不表示当前原型已经生成可热更新配置。原型目前的上限为每维度 10 个登记 SubLevel。

| 配置键 | 建议初值 | 含义 |
| --- | --- | --- |
| `enabled` | true | 运行管理总开关，关闭前有序保存与交接 |
| `maxPersistentSubLevels` | 10 | 驻留 SubLevel 上限，列车还需计入辅助刚体预算 |
| `dormantAfterSeconds` | 300 | 无玩家、无锚点后等待休眠的游戏时间 |
| `tickRateNear` | 20 | 每游戏秒近距管理检查次数，不覆盖物理频率 |
| `tickRateFar` | 2 | 每游戏秒远距管理检查次数，ACTIVE 仍按原步长运行 |
| `debug` | false | 运行诊断与客户端调试 |
| `restoreOnStartup` | true | 恢复管理资格，不补算停机时间 |
| `unknownTerrainPolicy` | freeze | 正式策略设计，未知环境下冻结；当前原型使用显式受限模式 |
| `enableSableMixins` | true | 启动项设计；原型实际通过 JVM 参数禁用 |
| `serverWorkBudgetMs` | 1.0 | 调度目标，不是抢占 native 调用的硬截止时间 |
| `trackCacheMaxBytes` | 待基准确定 | 轨道缓存容量上限，需与实际路线长度一同测试 |

### 2 命令

原型已实现 `status`、`list`、`anchor <uuid> allow_missing_terrain` 和 `unanchor <uuid>`。修改命令要求权限等级 2。`purge`、`reload`、分页、所有权检查与通用冻结/恢复策略仍待实现。

后续 `purge` 默认只清理确认失效的管理记录和缓存，不删除有效结构。`reload` 只更新可热更新配置，启动参数变化应提示重启。状态输出需区分结构未加载、轨道数据不足、辅助刚体缺失与版本不支持。

## 十 兼容矩阵

| 组合或场景 | 状态 |
| --- | --- |
| MC 1.21.1 + NeoForge 21.1.267 + Sable 2.0.6 + Create 6.0.10 | 底层物理与磨石脱离 GameTest 通过，仍需实际游戏与性能验收 |
| 上述组合 + 官方 Simurail 0.1.4 + Create Simulated 1.3.1 | 固定线路直轨、弯道、坡道、双车厢及故障保护 GameTest 通过；客户端实机未验收 |
| 基础组合不安装 Simurail / Simulated | 基础机械脱离运行与启动通过；列车夹具跳过 |
| 上述基础组合 + Aeronautics | 飞艇场景待测试 |
| 无客户端图形环境的原生物理 GameTest 专服 | 已启动并通过测试，30 分钟真实时间稳定性未测试 |
| 禁用 Horizon mixin | 启动降级测试通过 |
| 其他 Sable 版本或修改过目标类 | 当前类字节检查不匹配时关闭原型接管能力 |
| Flywheel | 使用 Create 内置版本；专服通过不代表客户端渲染已验收 |
| Sodium、Embeddium、Iris、Oculus 等 | 非必需，具体目标版本需满足上游约束后逐一测试 |
| 其他 force-load 模组 | 不依赖、不撤销其票据；独立无加载验收场景需排除其影响 |
| Fabric、Forge 或其他 Minecraft 版本 | 不纳入本期支持 |

## 十一 分阶段实现计划

按验收推进，不以未经验证的日期承诺发布。

| 阶段 | 工作与门槛 | 当前状态 |
| --- | --- | --- |
| P0 依赖与基础工程 | 实际 JAR、哈希、Java 21、专服与发布包核验 | Sable/Create 与列车原始 JAR 组合已核验 |
| P1 最小脱离运行 | 唯一原生 tick、无主世界票据、内部机械继续工作、解除接管正常 | 6000 tick 加速 GameTest 通过；真实飞艇未验收 |
| P2 模拟铁道固定线路 | 整列车及辅助刚体保留；直轨、弯道、坡道、多节车厢；数据不足停车 | 受限原型与 6000 tick 加速测试通过；实机和复杂列车待验收 |
| P3 保存恢复与生命周期 | 原生保存协调、附加管理数据、恢复、失败隔离、DORMANT/FROZEN、LRU | 待实现 |
| P4 性能与同步 | 管理预算、轨道缓存上限、10/100 结构压力、玩家重返范围时同步 | 待验证 |
| P5 兼容与交付 | 专服长跑、相关优化模组、安装配置文档、lang 与发布 metadata | 按通过的版本和场景逐项交付 |

P2 首先证明单列车在轨道所在区块确实卸载后，转向架仍受正确约束并沿原线路前进。若只能依靠区块票据或无法保留关联刚体，则暂停扩大场景，先解决上游扩展边界；不能用传送或隐藏强加载替代验收。

## 十二 性能与验收方案

### 1 性能目标

| 指标 | 目标与测量方式 |
| --- | --- |
| 空闲主线程开销 | ≤ 0.05 ms/tick，无管理结构时避免全世界扫描 |
| 10 结构基准增量 | 20 TPS，200–1000 方块/结构，50% 休眠；P95 ≤ 1.0、P99 ≤ 2.0 ms/tick |
| 100 结构压力 | 无持续 MSPT 超标或泄漏，记录实际活跃结构及辅助刚体数；冻结不能计为持续运行 |
| 保存加载 | 无单次 > 500 ms 主线程阻塞，分别统计 Horizon 与上游不可分步调用 |
| 轨道缓存 | 有界容量、失效和回收；上限与精度按基准确定 |
| 原生同步与重返范围 | 记录已有网络开销、同步尖峰和状态一致性；不增加完整追踪半径 |

这些性能指标尚未通过测量。Horizon 自身和保留结构后新增的 Sable/Create/Simurail 工作都计入总增量，不能只统计管理器开销。

### 2 场景验收

1. **底层脱离运行**：记录整个包围盒的主世界区块状态、票据、物理姿态与内部机械产物；冻结期间不计为持续运行。
2. **固定线路列车**：从已加载区域进入卸载区块，连续经过直轨、弯道和坡道，检查方向、速度、轮轨约束和多节车厢的车钩。
3. **路线失效**：删轨、断轨、图更新、缓存缺失或分支不明，验证提前制动或整列冻结；不能幽灵通行或隐式加载区块。
4. **加载边界往返**：玩家远离、返回、传送和维度切换，确认服务器状态与客户端重新追踪一致。
5. **生命周期**：锚定、解锚、休眠、唤醒、上限、LRU、销毁清理和关联组切换。
6. **恢复一致性与故障注入**：UUID、库存、位置姿态、速度容差、路线版本、锚点与关联组；损坏条目隔离，备份恢复不重复创建。
7. **专服**：真实时间至少 30 分钟运行，记录 TPS、MSPT、异常和保存结果。
8. **10/100 结构压力**：记录硬件、JVM、模组哈希、GC、内存、网络与耗时分位数，多轮增删检查资源释放。
9. **安全降级**：禁用或不匹配的补丁不接管结构，原生游戏仍可加载运行。
10. **移除 Horizon**：保留原前置并从备份加载世界，结构仍由 Sable 管理，附加文件可忽略。

完整报告包含原始日志、复现步骤、分位数定义、失败记录和已知限制。当前已通过项目以现有原型测试报告为准，列车测试不提前标为完成。

## 十三 主要风险与处置

| 风险 | 处置 |
| --- | --- |
| 隐式主世界加载 | 审计完整查询链，使用真实区块状态与票据验收 |
| 轨道重新识别丢失或缓存过期 | 复用已知轨道图，版本失效与数据不足时有界停车或冻结 |
| 转向架辅助刚体被回收 | 明确父结构归属并按整列保留，不全局阻止回收 |
| 部分车厢休眠、动态拆分或车钩变化 | 依赖组一致切换，新增变化逐项验证 |
| 轨道约束与环境碰撞不等价 | 不宣称解决未知障碍、流体或任意环境的实时碰撞 |
| 原生保存或 native 调用过长 | 有界准入、按组恢复和事后熔断，明确不可抢占限制 |
| 上游版本与实际字节不同 | 锁定发布包，能力检查失败时安全关闭接管 |
| 缓存、队列或订阅泄漏 | 设置全局预算，维度卸载、解锚和结构删除时清理 |

## 十四 最终方案

采用服务器权威、Sable 唯一物理时钟、最小版本适配的实现。当前已完成底层脱离运行与受限固定线路列车原型；下一阶段补保存恢复和完整生命周期，再做性能与实机兼容验收。图形显示和正常范围同步沿用上游机制。

列车适配需要同时覆盖轨道数据和整列关联物理对象。已知轨道足够时沿原线路按原生物理运行，前方数据失效或不足时保存/卸载退出持续运行；不强加载主世界区块，不 tick 主世界实体，不把轨道缓存当作完整实时世界。

交付保留源码与可复现构建、配置与命令、lang、metadata、依赖与兼容矩阵、性能报告、存档恢复和已知限制文档。仅将实际通过的版本和场景列为支持。
