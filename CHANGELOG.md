# 更新日志

## 0.19.11 — 2026-12-17

- Core 允许父级释放器提前同步关闭子作用域，每项资源只释放一次。关闭或重建自身和祖先仍会被拒绝。UI 菜单会话恢复直接关闭子作用域。

## 0.19.10 — 2026-12-17

- Core 关闭或重建作用域时等待已开始的同步回调结束，再在锁外取消整棵子树的任务并逆序释放资源，避免数据库排空与完成回调互等。内置同步执行器在排空期间拒绝新任务。
- Data 和 JDBC 的挂起读写及事务仅取消观察，已受理的排队操作继续执行。真实排空超时仍报告失败。

## 0.19.9 — 2026-12-16

- UI 新增 `CloseReason.OPEN_CANCELLED`：开窗被其他插件取消时，`MenuRenderer.open` 返回已关闭的会话，`openReactive` 返回 `isCurrent() == false` 的会话，不再抛 `menu was replaced while opening`、不记渲染错误，也不残留活跃窗口或子 Scope。
- `MenuSession` 与 `ReactiveMenuSession` 新增 `closeReason()`，可区分开窗被取消、被同步替换与玩家离线。
- `CommandPanels` 的未捕获故障只向执行者发送「操作未能完成，请稍后再试。」，不再回显插件名与 `IllegalArgumentException`/`IllegalStateException` 原文；预期拒绝改用 `CommandRejectedException`。

## 0.19.8 — 2026-11-16

- UI 投放区使用单次状态转换处理光标整叠交换；准入条件失效或拒绝新物品时保留原槽与光标，原有物品仍可取回。

## 0.19.7 — 2026-10-30

- 公共模块改由 `https://maven.kzheart.me/releases` 发布，保留组件独立版本、PGP 签名、完整验证与正式版本不可覆盖约束；中断后仅允许按相同字节续传。

## 0.19.6 — 2026-10-26

- PostgreSQL KV 会话使用同一事务与数据库锁初始化两张内部表，避免多进程或独立提供器首次连接空库时并发建表冲突；已有数据及业务事务不重放。

## 0.19.5 — 2026-10-19

- Core 提供已受理操作观察入口，区分源取消与观察协程取消。
- UI 提供标准命令面板安装器，集中帮助样式与常用字段。
- Pool 提供 PostgreSQL 业务库预设，统一事务超时与 schema 锁。

## 0.19.4（2026-10-19）

- Script 修复跨加载器 OpenResult 的字段 ABI：保留旧 TabooLib 容器实际读取的 `successful` / `value` 字段及现有可空 getter，避免 Adyeshach 注册解析器时因缺字段失败。

## 0.19.3（2026-10-18）

- UI 修正 `ChatPanel.Builder.once()` 的 Kotlin 可见性，Java 与 Kotlin 消费者均可使用现有一次性确认机制；JVM 方法签名及一次性动作行为不变。

## 0.19.2（2026-10-18）

- Script 为自定义读取器提供 `QuestAction.unquotedLiteral` 公共工厂，复用内部词元动作并保留容错块的孤立字面量校验，避免宿主依赖内部解析器类型。

## 0.19.1（2026-10-18）

- 修复 JDBC KV 提供器关闭期间的晚到连接：未发布会话在打开线程完成物理关闭后才令 `open()` 失败，关闭异常保留在失败阶段；会话登记与关闭互斥，普通释放仍排空已接受事务，不在事务回调内提前关连接或等待自身。

## 0.19.0（2026-10-17）

- 同步独立构建插件的 `data { pool() }` 选择、Paper 宿主/API 发布门禁与消费者 JVM 目标文档；连接池 runtime 闭包仅显式选择时引入并隔离。

- 修复 LISTEN 的 `ready()` 同步 continuation 等待自身关闭时 receiver/reaper 互等；与通知回调统一拒绝关闭自等待，仍允许异步发起关闭。

- Data 新增基于现有 `StorageSession` / `DataCodec` 的类型化 KV 及受限事务视图，缺失值明确返回 empty/null，编码值不允许 null。
- JDBC 新增 `Databases.open` / `Database` 受管资源、Kotlin 薄挂起读写入口、集中参数绑定与生命周期受限的 `SqlRow`；复用有界 SQL 执行器、同连接事务及外部迁移门禁，关闭排空后才释放自有数据源，取消打开也回收晚到资源。
- 新增按需制品 `klib-data-pool`，以 Java 8 兼容的 Apache Commons DBCP 2.14.0 薄适配提供有界连接池，不向现有 KV 后端传递池依赖。
- PostgreSQL 新增专用物理连接 LISTEN 会话、有界重连与串行通知队列；订阅和重订阅显式通知业务重读，关闭连接后排空已接受回调，溢出与关闭超时准确报告，不承诺断线消息重放。
- 修复状态菜单的结构刷新被排队导航吞掉：导航过期或留在当前页时自动补刷最新标题、尺寸和动作，沿用原窗口 Scope 合并与取消规则。

- UI 新增 `MenuLayout` 配置布局和完整功能字符绑定，加载／编译错误带精确路径，列表容量直接来自布局并复用现有分页与原子配置快照。
- UI 新增 `MenuPage` 和物品栏父子页导航；状态驱动标题或尺寸变化经下一 tick 导航重建窗口，保留状态、归还投放物并重建窗口订阅。旧窗口读取、导航和关闭事件不会作用到新 holder，关闭前仍保护物品。

- 修复完整物品模式中宿主组件 codec 将 custom_data 的同型数字列表转为数组；导出和重建均保留原始 NBT 类型，其他组件继续由宿主校验。

- 第三方改编来源与归属集中到相关模块的许可证资源，随 JAR 保留完整 MIT 条款；移除顶层重复声明并同步许可检查和文档入口。

- 将 Core、Command、Config、Lang、Item、UI、Hook、存储、Compat、Script 与 Remote 的执行实现迁入 Kotlin，共用生命周期、任务、解析和资源处理；保留必要的 Java SPI、注解、开放继承及薄二进制边界，Java 仍使用原有工厂、Builder、SAM 与 `CompletionStage`。
- Kotlin 标准库、核心协程和配置反射纳入现有模块依赖；Gradle 插件默认接入 Kotlin/JVM 与私有运行时，不要求额外 Kotlin 扩展模块。反射重定位限官方 kotlin-reflect 2.4.21；Guard 的跨加载器类型、条目和 multi-release 限制保持不变。
- Item 移除 Item-NBT-API 依赖，提供 `NbtTag`、`NbtCompound`、`NbtList` 和 `NativeItemTags` 原生读写，覆盖全部 12 种 NBT 数据类型；旧根标签与现代 `minecraft:custom_data` 分别处理，写入完整替换当前槽位，其他现代组件保持不变。
- 类型化标签继续优先 PDC；只有原生布局可用时回读旧标签，PDC 写回成功后才删除旧键。原生 NBT 内置实现；默认入口保持标签槽位语义，独立 `readItem` / `createItem` 提供当前服务端完整物品与持久化 components 快照，不执行跨数据版本 DataFixer。
- NBT 模型新增精确类型读取、缺失默认值、显式数值转换、Boolean/UUID、同型列表编辑与带转义/索引的原子路径修改；严格递归 Map/List 转换保留原 `from` 合同。
- 新增独立 `NbtCodec`，复用标准二进制核心并提供 SNBT 与类型后缀 JSON 文本格式；明确深度、大小和元素预算，拒绝混型、重复键、溢出及尾随输入。
- 公共模块物理目录归组为 `libraries`、`storage`、`platform`、`runtime`，Gradle 逻辑项目名、Maven 坐标与按需模块选择保持不变；目录映射由单一清单维护。
- 修复旧服务端为同一菜单生成不同 Inventory 包装时误判会话过期：通过每次打开唯一的 holder 身份校验，保留玩家、关闭和替换门禁。

- 配置新增可选择的未知键拒绝策略与精确路径诊断；聚合候选快照以基线身份原子提交，拒绝过期、重复及跨实例候选。
- 外部物品新增五态安全预览与防御性复制，默认不调用真实生成；Zap 接入公开预览，CraftEngine 提供显式就绪的薄适配，并对无安全预览 API 明确返回不支持。

- UI 新增独立状态会话、作用域订阅、带状态代际的最新异步读取、合并刷新与下一 tick 导航；关闭、替换、退出和外部取消及时释放观察。
- 菜单按完整 ItemStack 差量写入槽位，成功后更新动作表；保留投放区所有权，部分渲染失败关闭会话，补 Shop/Codex 场景消费者与 Java/Kotlin 合同测试。
- JDBC 新增独立有界 SQL 执行器、显式行映射和同连接事务；连接释放失败与提交结果不确定性显式报告，关闭排空已接受工作。
- SQL 迁移增加外部引擎启动门禁与精确目标版本校验；KV 迁移拒绝负版本和比声明更新的结构，保留稀疏正整数版本。
- Scope 新增代际绑定的 `submitSync` 结果原语，Java 阶段桥接与 Kotlin 主线程派发共享终态保证；关闭、排队取消和拒绝不会遗留受管 Future，终态释放源回调引用。
- 旧 `syncExecutor` 关闭后明确拒绝新任务；已排队的不透明 JDK 组合任务仍需迁到 `submitSync` 或 `AsyncTasks`，聊天与告示牌输入已迁移。
- 原生 Kotlin API 直接内置现有模块，提供层级命令/菜单、物品属性与 typed 标签操作符、构造器配置和异步存储/脚本挂起调用；withSession 自动管理异步会话释放。
- 配置映射支持 Kotlin 主构造器、默认参数与递归 nullability，共享 Java 字段元数据并保留原子重载。
- 旧版 NBT 回退按原生桥实际平台能力启用，避免新版 PDC 标签删除/缺失读取触发不支持的 NBT 调用。
- 会话取消清理转入后台 IO，避免阻塞主线程；KClass 标量映射使用装箱类型，脚本提供显式取消执行器。
- Scope 协程按构建代际隔离，关闭时取消旧代并拒绝失效资源访问。
- 共享现代侧边栏数据包实现，保留实际版本选择与旧版文本规则；Java 8 检查改为编译/API/产物边界而非禁止 Kotlin。

## 0.18.0（2026-10-11）

- JDBC 新增绑定指定类加载器驱动的 `JdbcDataSources.driver`，连接属性使用防御性副本，不通过全局驱动注册表选驱动。
- MySQL、PostgreSQL 存储提供器支持外部 `DataSource`，明确会话、提供器与数据源的资源所有权。

## 0.17.0（2026-10-07）

- 新增 `preferSignInput`：可让短文本/数字默认弹出虚拟告示牌，长内容或明确禁止告示牌的字段仍用聊天；输入中切换方式会正确替换提示并保留原按钮权限，页脚显示实际输入方式。

## 0.16.1（2026-10-07）

- 业务输出返回按钮安排在命令主线程派发之后，避免命令自身清屏把返回入口顶掉；暂停输出期间点击旧按钮仍恢复面板并显示失效或权限提示。

## 0.16.0（2026-10-07）

- 聊天面板改为 Adyeshach 风格的紧凑分组：导航紧跟正文、尾部留白、收起时有展开提示；以原版字体的字宽预算处理中文长按钮、行与状态，保留悬停和点击事件。新增 `width` 选项，按钮默认金色、当前值白色。
- 新增 `ChatCommandMenu`：分组入口、逐项修改参数、实时选择与筛选、会话草稿、一次性确认；原业务权限与命令校验保留。
- 新增 `session.output(...)`：保留原命令与异步业务输出，返回后继续原菜单，不因重画隐藏结果或丢失字段。

## 0.15.1（2026-10-07）

- 聊天面板：动作或输入回调里直接调用 `panels.open(...)` 重新打开时不再在下一 tick 重复发送整页，且保留本次动作通过 `notice`/`status` 设置的状态行。

## 0.15.0（2026-10-06）

- UI 重写聊天面板（不兼容旧 API）：`ChatPanel` 改为带 id 的页面定义，内容由页面函数在每次显示、点击、翻页和输入完成后按实时状态重建，不再重放打开时的旧模型。
- 按钮改为稳定地址 `/<命令> <页面 id> <按钮 id>`，取消一次性令牌与固定 2 分钟有效期；旧按钮点击时按实时页面路由，按钮消失、页面失效、缺少权限或会话过期都会提示玩家并记录 `chat-panel` 调试日志，权限与 guard 每次点击重新检查。
- 动作执行后下一 tick 重画当前页；整页一条消息并补满固定行数（默认 20 行），布局为标题、正文、状态行、导航行。新增 `ChatPanelView` 分组、一行多按钮、悬停、按钮当前值与 (R) 重置，`session.status(...)` 与 `panels.notice(...)` 把结果显示在面板内。
- 会话支持页面跳转与返回、按空闲时间过期（默认 15 分钟）、`once()` 一次性确认页；关闭时发送空屏把面板文字顶走。
- 面板内输入改用 `ChatPanelInput`：输入期间面板保持显示并提供预填与取消，提交、取消或超时后回到原页；Paper 服务端可切换为虚拟告示牌输入，可通过 `ChatPanelSignInput` 替换实现。
- 新增 `ChatPanelOptions` 与 `ChatPanelText`，可调整行数、空闲时间、发送方式、告示牌输入和全部内置文案。
- 重构 README 的项目介绍、核心能力、接入导航与模块索引，新增项目标识与状态徽章，并同步文档入口及 Wiki 首页。

## 0.14.1（2026-10-05）

- 修复 Paper 匿名 Spigot 实现类的反射访问失败：从公开父类或接口解析发送方法，保留帮助的 RGB、悬停、命令预填和分页点击事件。

## 0.14.0 - 2026-10-05

- Command 与 Lang 修复现代 Bungee ChatColor 非枚举导致富消息整体退回纯文本的问题；颜色按公共常量读取，恢复分页、悬停与预填，并补齐复制等点击动作。
- Command 新增典雅、简洁、面板、经典四套 `CommandHelpStyle` 预设、YAML `CommandHelpStyles.parse` 和自定义布局/配色/分页，根/路由可使用动态提供器随配置重载更新样式。
- 帮助保留全部有效参数写法、从有描述的祖先继承用途；参数不完整时同时输出完整用法和说明，并可点击预填。内置 help 使用可选页码，根帮助与翻页使用同一页容量。
- 新增 `CommandHelpEntry` 与 `HelpRenderer.renderEntries`，支持业务自行过滤权限后汇总独立短命令、分组、悬停和实际翻页命令。

## 0.13.0 - 2026-10-05

- Command 新增 `CommandErrorHandler`、模块安装错误策略和根/路由 `errorHandler(...)`：普通业务异常默认仅记录并返回 FAILED，不再自动发送统一“命令执行出错”或回显异常信息；最近路由覆盖根及模块策略。内置异步 reload 保留原命令上下文，严重 Error 仍继续抛出，参数与权限错误保持命令规则。
- 聊天面板也支持业务 `errorHandler(...)`；未配置时只记录并结束失败会话，不发送固定错误提示。

- UI 新增 `BukkitChatPanels`、`ChatPanel`、`ChatPanelButton` 和 `ChatPanelSession`：支持字段/列表行、分页、悬停、点击回调、玩家权限命令、预填当前值、剪贴板复制与可选 F/潜行+F 保存取消。
- 聊天按钮绑定玩家实例、当前页 UUID 和绝对有效期；刷新、重复点击、退出和作用域关闭使旧按钮失效。每次操作及聊天输入完成时重新检查权限与业务 guard，异步输入通过所属 Scope 回到主线程。
- 面板复用现有 Lang 富文本和 BukkitChatPrompts，不保存业务草稿、不授予 OP、不以控制台代执行玩家命令；UI 公开依赖 Command（含 Lang），安装时需在启动阶段先安装命令模块。

## 0.12.0 - 2026-10-05

- Command 改为启动声明模型：支持公开命令生命周期 API 的 Paper 通过 `JavaPlugin.onEnable` 中的 `LifecycleEvents.COMMANDS` 安装 `BasicCommand` 原始参数入口；无该 API 的 Bukkit/Paper 保留启动期 `CommandMap` 注册。通过宿主能力发现保持公共 Java 8 制品，不引入 Java 21 硬依赖。
- 删除依赖 NMS `COMMAND_SENDING_POOL`、`processQueue` 的协调机制及 `CommandMutationGate`、`ServerCommandSync`。配置重载不重建命令；作用域关闭立即停用执行、补全和权限检查，物理节点可能保留到服务端生命周期重建或重启，不再承诺运行时新增根或即时物理注销。
- 默认冲突策略仍为 `REJECT`；显式 `REPLACE_UNQUALIFIED` 仅接管裸标签，不覆盖其他插件命名空间，关闭后不承诺恢复原绑定。现代 Paper 使用实际插件名的命名空间，`discover` 前缀仅用于旧 Bukkit 注册路径；同一插件不得混用其他注册器管理相同标签。
- 新增显式宿主的 `BukkitCommandRegistrar.discover(plugin, prefix[, policy])`；`CommandModule.install(plugin)` 直接使用已知宿主，不依赖 Klib 与插件共享 ClassLoader。
- Brigadier 仅在 `AsyncPlayerSendCommandsEvent` 的同步回调中修改玩家树副本，并逐节点过滤权限。原始参数服务端分发保留中文标签、含冒号参数、本地化错误和大小写不敏感的 literal 匹配。
- Core 的 `Scope.syncExecutor()` 复用同步任务句柄，作用域关闭会取消尚在排队的回调；保持原有同步排队顺序，不增加额外 tick 延迟。

## 0.11.4 - 2026-10-05

- Item 新增 ZaphkielPlus 通用适配器，以 `zap:ID` 生成、识别物品；通过实际插件对象取得公共服务，停用期间保留只读身份识别。
- 外部物品生成支持玩家上下文与逐件批量准备；Zap 数量生成要求逐件创建，避免复制实例身份及随机结果。

## 0.11.3 - 2026-10-05

- Command 在服务端真正消费队列后才启动异步构建器排他窗口及超时计时，避免耗时较长的插件启动阶段误丢命令。

- Command 新增显式 `CommandRegistrationPolicy.REPLACE_UNQUALIFIED`：在实际注册的安全窗口捕获并替换裸标签，保留其他插件命名空间，失败回滚；关闭后仅恢复仍活动且未被后来持有者占用的原绑定。默认冲突拒绝行为保持不变。

## 0.11.2 - 2026-10-04

- 修复 `BukkitScriptHost.apply(...)` 错误拒绝异步纯表达式上下文构建的问题：安装仅复制构造期冻结的服务引用，可从任意线程作用于调用方独占的新构建器；变量和发送者上下文保持隔离。
- 安装与宿主关闭状态切换串行，关闭后拒绝新安装；所有实际 Bukkit 服务及 JavaScript 调用继续检查主线程和关闭状态，未放宽线程访问边界。

## 0.11.1 - 2026-10-05

- Command 将 Paper 命令注册/注销与客户端刷新统一协调：异步等待在途构建器释放旧节点，主线程批量变更并合并刷新，避免作用域关闭时并发修改命令树。
- 待完成的命令注册可取消；绑定关闭立即禁止执行、权限检查与补全，节点清理使用服务端队列而非已停用插件的调度器。全服停止不刷新客户端，未消费排他任务过期释放且拒绝迟到写入。

## 0.11.0 - 2026-10-04

- 新增真正只编译的 `validate(source, context)`，不执行动作、模板或宿主服务，避免通过执行哨兵模拟预检。
- Script 新增 `ScopedScriptRuntime`，把原生执行与 detached async 子动作归属到作用域，支持配置重载取消、调用方取消、关闭后续接门禁和完成后的资源释放。
- 修复 `await` 的异常及取消传播，避免等待链永久挂起，并保证流程动作的异步输入在指定执行器续接；`all`/`any` 改为保留原生动作树，支持嵌套 check、权限及业务动作，保持依次求值全部输入的策略。嵌套玩家动作使用原生 `ScriptSenderQuery`/`PlayerQuery` 校验，自定义宿主应安装完整玩家服务。
- 修复具名脚本前置注释识别；明确 exit 会结束作用域持有的 detached async，避免完成主结果后继续持有等待。
- Script 新增显式 `KetherCompatibility.installLegacyCases(...)`，可选接受 `else ->` 和旧显示映射的大写多词标签，不改变默认解析或容错选项。
- Script 新增 `BukkitScriptHost`，缓存带主线程及关闭检查的宿主服务；原生侧边栏和外部共享侧边栏回调均显式启用，按所有权恢复计分板。
- 新增 `ScriptJavaScriptEngines` 与懒加载 JavaScript 工厂接入，不捆绑 Nashorn、不提高公共库或运行时依赖的 Java 8 边界。

## 0.10.1 - 2026-10-05

- Command 新增 `@Command(help = true)`，从注解路由生成权限过滤的 `help [page]`，保留自定义帮助与根命令行为。
- 修复注解命令的可见性计算：内置帮助处理器没有额外访问条件时仍可见，避免 `help` 被误隐藏。

- 校正 GitHub Wiki 的模块、作用域和平台说明，与当前源码及已发布 API 保持一致；UI 聊天输入示例显式使用同步执行器消费结果，避免完成后才注册的回调在错误线程访问 Bukkit。

## 0.10.0 - 2026-10-04

- PostgreSQL 集成测试不再复用构建缓存，避免把未配置数据库时的跳过报告当作已连接数据库的验证结果。

- Lang 新增 `BukkitAdventure`，显式连接 Paper 自带的 Adventure；内嵌重定位不再污染调用宿主 API 的参数类型，支持富文本、物品名/lore、书本与菜单标题。
- UI 新增 `MenuInventoryFactory` 与 `MenuRenderer.install` 工厂重载，保留框架的点击保护、会话和资源回收；校验工厂返回的 holder 与尺寸。
- 注解命令的根名、别名、字面量支持 Unicode 字母与数字，中文别名与原命令共享权限、补全和生命周期。

## 0.9.2 - 2026-10-03

- 修复 Bukkit Kether 容器发现扫描无关插件公开方法、因其可选依赖（如 WorldGuard）未安装而触发 `NoClassDefFoundError`；现在先按插件入口类名筛选 兼容脚本容器。

## 0.9.1 - 2026-10-03

- 修复安装 脚本互操作适配器 时，引号中的空白文本（如 `" "`）被交给远端解析而报 `action must not be blank`。
- 容错模式下引号括起的文本总是字面量，不再被同名语句解析（例如列表中的 `"or"` 不会成为 Klib 的 `or` 语句）。

## 0.9.0 - 2026-10-03

- `klib-script` 补齐内置 Kether 语句：`wait`/`sleep`、`exit`/`stop`/`terminate`、`pause`、`for`、`while`、`map`、`repeat`、`break`、`seq`、`call`、`goto`、`async`/`await`/`await_all`/`await_any`、`import`/`release`、`optional`、`pass`、`vars`、`log`/`warn`/`error`、`array` 与 `arr-*` 系列、`size`/`length`、`split`、`range`、`shuffle`/`reverse`/`mutable`、`join [ ... ] by`、`uncolored`、`scale`、`format`、`printed`、`match`、`time`/`date`、`day of`、`year`/`month`/`hour`/`minute`/`second`、`actionbar`、`broadcast`/`bc`、`players`、`switch`、`title`/`subtitle`、`location`/`loc`、`sound`/`stopsound`、`itemstack`、`material`、`scoreboard`、`js`/`javascript`/`$`；`tell` 增加 `send`/`message` 别名与 `@sender` 替换。
- 新增 `&变量[键]`、`动作[键]` 属性读取与 `get property 键 from 动作`，内置 String、Map、List、数组与正则 Matcher 属性，宿主 `ScriptPropertyAccess` 优先；`set &对象[键]` 同样支持这些内置类型。
- `player` 按原框架操作名表匹配多词属性（如 `block x`、`on ground`），支持 `to`/`add`/`sub` 写入；`command` 支持 `as|by|with player/op/console` 与 `@sender`。
- 新增宿主服务 `ScriptPlatform`、`ScriptLogger`、`JavaScriptEvaluator`，以及 `PlayerQuery.write`、`CommandSink.dispatchAsOperator`、`ScriptSenderQuery.isOnline` 默认方法；`BukkitScriptServices.apply(builder, plugin)` 一次安装全部 Bukkit 默认实现。
- `KetherScriptEngine` 新增四参数构造器，`toleranceParser` 为 true 时与原框架默认行为一致，未注册词元按字面量处理；默认仍为严格解析。安装 脚本互操作适配器 时，同服容器都不认领的词元同样按字面量处理。
- 行为变化：`element`、`elem`、`async` 等成为内置语句，原先依赖它们作为字面量或远端语句名的脚本需改用 `*element` 等写法。

## 0.8.11 - 2026-10-02

- `MountedCommand` 的挂载子命令支持多级路径（如 `"quest data"`），用于挂载本身嵌套在另一处理器子命令下的处理器。

## 0.8.10 - 2026-10-02

- `klib-command` 新增 `MountedCommand.of(command, handler, literal, aliases...)`：在同一次 `register(...)` 中把注解处理器的全部路由挂到另一根命令的子命令（及其别名）下，处理器自身根命令不受影响；权限、Check 与补全沿用处理器声明，不支持嵌套挂载。

## 0.8.9 - 2026-10-02

- `QuestReader.source(begin, end)` 返回指定游标范围的原始脚本文本（包含匿名块的花括号），供需要保存后续动作源码的解析器使用；未持有源码的读取器抛出 `UnsupportedOperationException`，现有解析行为不变。

## 0.8.8 - 2026-10-02

- `klib-compat` 新增 `Capabilities.SIDEBAR` 与 `me.kzheart.klib.compat.sidebar.Sidebars`：按玩家发送数据包侧边栏，不替换玩家的 Bukkit 记分板，更新只发送差异，玩家退出时丢弃状态、作用域关闭时移除；四个 `compat-v*` 实现均公开该能力。所需许可声明随实现资源分发。
- 侧边栏在 Paper 1.12.2、1.16.5、1.18.2、1.20.4、1.21.1、1.21.4、1.21.11、26.1.2 与 26.2 上用真实客户端验证；`klib-compat` 只在编译期使用 Spigot API 与 `klib-core`，发布依赖不变。

## 0.8.7 - 2026-10-02

- 统一 Java 源码、测试与示例的类型引用：显式 import 后使用简单类名，嵌套类型使用 Outer.Inner，仅真实同名冲突保留必要限定名；公共类型名称、签名与执行行为保持不变。

## 0.8.5 - 2026-10-02

- `ValueDocument` 可持有第三方格式已解析的原值树，保留标量类型、键顺序、缺失与显式 null、可变子节和文档所属 writer；现有 YAML AST 契约保持不变。
- `ConfigNode` 新增原样名称、列表元素视图和子节文本能力；mapper 的 POJO、列表、映射和数组支持两种后端，保留 YAML 错误位置。
- `ValueDocument.ofWithNodeWriter` 与 `ConfigNode.sameNode` 为格式 writer 提供节点身份，区分同路径替换的新节、旧持有视图及列表内映射，原 path writer 契约保留。

## 0.8.4 - 2026-10-02

- `KetherScriptEngine.evalChecked` 区分同步编译异常与异步执行失败，复用同一编译缓存，现有 `eval` 契约保持不变。
- `ScriptContext.Builder.senderVariable` 可从当前帧可见变量动态读取执行者，支持切换、显式 null 与移除；固定 sender 仍为默认行为。
- `ConfigNode.createSection` 在已有映射内创建或替换空子节，保留原样键和父文档可见性。

## 0.8.3 - 2026-10-02

- `klib-script` 的 `check` 改为双嵌套动作解析，补齐原比较运算符、null 与独立布尔文本，保留公开的 `=` 别名。
- 新增只读 `player` 查询；`papi`/`placeholder` 接完整动作，玩家和占位符查询通过显式宿主服务提供，异步续接回到宿主执行器。PAPI 多词参数需加引号且不再接受非玩家；比较改用原类型推断/数值强制转换算法。

## 0.8.2 - 2026-10-02

- `klib-script` 新增 `ScriptFrames`：原生动作访问宿主服务和实时分层变量，普通动作、嵌套脚本与原生 Frame 的写入相互可见；求值结束写回调用方上下文，保留显式 null，排除内部键。
- 新增 `ScriptTemplates.renderImmediate`：按最内层求值与反斜线转义处理文本模板，未完成或 null 值输出 `null`；现有 `inline` 等待语义保持不变。
- 补充动作树形式的 `math`、`round`、`random`、`set ... to ...`、`permission` 与 `sender`，对象属性和发送者信息通过显式宿主服务提供。

## 0.8.1 - 2026-10-02

- 修复 `klib-script` 的 `command` 扁平词元读取错误：命令参数可求值 `inline *"..."`、变量及嵌套动作，保留已有无星号文本写法、多语句边界和自定义同名语句注册；异步参数完成后由宿主续接执行器派发命令。

## 0.8.0 - 2026-10-01

- 新增 `klib-data-postgresql` 与 `PostgreSqlStorageProvider`，支持 PostgreSQL 字节存储、原子覆盖写和事务迁移，运行时引入 pgJDBC 42.7.13。
- JDBC 方言补充 PostgreSQL `BYTEA`、`ON CONFLICT` 与秒级连接超时。
- CI 与发布门禁使用真实 PostgreSQL 验证读写、迁移回滚和重新打开后的持久化。

## 0.7.0 - 2026-10-01

### 新功能

- `klib-script` 支持 `tell colored inline` 嵌套动作、`case` 条件分支、`calc` / `calculate` JEXL 表达式以及 `invoke` JEXL 脚本。动态表达式与内联脚本共用上下文和异步续接调度。
- `QuestReader.nextValue()` 为完整语句解析器提供动作或字面量参数读取；独立未知动作和嵌套动作错误仍然失败。
- 脚本模块传递引入 Commons JEXL 3.2.1 和 Commons Logging 1.2，打包时须按模块文档配置重定位。

### 修复

- `if` 没有 `else` 时不再吞掉后续独立语句。内联脚本变量写入同步回外层执行帧。

## 0.6.0 - 2026-09-24

### 新功能

- `klib-core` 新增 `Cooldowns`：任意键的线程安全冷却表，支持原子获取、缩短、延长、按条件清除，
  `perPlayer(scope)` 在玩家退出时自动移除。
- `klib-core` 新增 `WeightedPool`、`IntRange`、`DoubleRange` 与 `Chance`；非法权重在构建时失败，
  区间解析支持 `1-5`、`1~5` 与负数。`klib-config` 将两种区间注册为内置配置类型。
- `ItemBuilder` 新增 `customModelData`、`unbreakable`、`glow`、`skullOwner`，`Items` 新增 `playerHead()`
  与 `customModelData(item)`；低版本缺失的属性通过反射兼容。
- `klib-item` 新增 `ExternalItems`，以 `prefix:id` 统一生成与识别 MMOItems、NeigeItems、ItemsAdder 和
  MythicMobs 物品，全部通过反射适配，并提供挂钩状态报告。
- `klib-hook` 新增 `me.kzheart.klib.hook.cost`：从配置字符串解析消耗与奖励，先检查后扣除，
  中途失败自动逆序退还，并报告无法退还的部分。

## 0.5.0 - 2026-09-23

### 新功能

- `KPlugin` 新增无参 `setup()` 与实例绑定的 `commands()`、`configs()`、`events()`、`tasks()`、`components()`。
- 新增 `KComponent` 功能组件与 `@OnStart`、`@OnStop` 生命周期注解。
- 新增命令、配置、事件、任务和菜单的注解声明入口，详见 `docs/annotations.md`。

## 0.4.0 - 2026-08-21

### 破坏性变更

- 将数据存储拆为 `klib-data`、`klib-data-json`、`klib-data-jdbc`、
  `klib-data-sqlite` 和 `klib-data-mysql`。基础数据模块不再传递引入 Gson、SQLite、
  MySQL Connector/J 或 Protobuf；JSON 与 SQLite 使用宿主运行时，MySQL 驱动必须显式选择。
- `SQLiteStorageProvider` 移至 `me.kzheart.klib.data.sqlite`，`MySqlStorageProvider`
  移至 `me.kzheart.klib.data.mysql`，JDBC 公共类型移至 `me.kzheart.klib.data.jdbc`。
- `klib-item` 与 `klib-ui` 不再把 Spigot API 写入发布依赖元数据。

## 0.3.0 - 2026-08-20

### 新功能

- 新增 `GuardKetherInterop`，支持云端商品与门户插件双向共享 Kether Action。
- 为跨 ClassLoader 调用增加值边界、句柄生命周期与作用域自动清理。
- 扩展 Kether OpenContainer 的 owner-aware Action 移除能力。

### Guard API 0.2.0

- 新增 `me.kzheart.klib.guard.kether` 公共 Broker 协议。
- `PluginHost` 新增商品代次与 Kether Broker 能力。
- 该版本对旧 `PluginHost` 实现不兼容，Guard runtime 与云端商品需要同步升级。

## 0.2.0 - 2026-08-18

### 破坏性变更

- Klib 普通模块、Gradle 插件和 Guard API 改为独立版本源，不再假定三者版本相同。
- 推荐的 Gradle 插件接入删除字符串式模块选择，统一使用可由 IDE 补全的类型安全 DSL，例如
  `modules { command(); data() }`。

### 新功能

- 普通模块升级到 `0.2.0`，增加 Maven Central POM、源码包、Javadoc 包、校验和与 PGP 签名接线。
- 新增 Apache-2.0 的最小 `klib-guard-api:0.1.0` 编译期模块，只暴露商品生命周期契约。
- 公共库、Gradle 插件和 Guard runtime 拆分为独立仓库，公共库不再依赖私有源码或构建缓存。

## 0.1.1 - 2026-08-16

### 破坏性变更

- `klib-remote` 从旧诊断、心跳和版本查询接口切换为 Remote v1；旧 API 不再保留。

### 新功能

- 首次正式发布面向 Bukkit/Paper 的 Java 8 Klib 公共模块，覆盖生命周期与调度、配置、语言、命令、
  物品、数据存储、UI、Kether、外部插件 Hook 和 Minecraft 版本能力查询。
- 新增 Remote v1 Java 客户端：支持结构化日志、Incident、操作链、远端 fail-closed 策略和有界离线队列。

### 修复

- 修复 Windows 首次写入默认配置和提交 JSON 存储事务时，目录物理刷盘可能触发
  `AccessDeniedException` 的问题；继续保留临时文件写入与原子替换。
