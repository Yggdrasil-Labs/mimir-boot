# Changelog

## [2.5.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.4.0...v2.5.0) (2026-12-30)


### ✨ Features

* **common,starters:** 新增受管 MDC 作用域并收敛跨模块 MDC 恢复 ([40019cb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/40019cbfc6a91383e0c6958f58cd170941bdd4b2))
* **dubbo:** 追踪集群调用与提供端异步终态 ([4cfe2be](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4cfe2bec5c86ae4363ea6a26a3fc1be227648d03))
* **feign:** 按实际发送追踪调用并保留既有治理 ([660ea49](https://github.com/Yggdrasil-Labs/mimir-boot/commit/660ea49d81d82a26a70f7933f4de8c3e1bfa88fe))
* **rpc-core:** 增加协议追踪策略与调用句柄 ([20b2e08](https://github.com/Yggdrasil-Labs/mimir-boot/commit/20b2e08316fba3a51dfd903c57f8b8b61a7f04e0))
* **tracing:** 接入 MVC、Feign、Dubbo 与异步任务追踪，支持 OTLP 导出 ([#360](https://github.com/Yggdrasil-Labs/mimir-boot/issues/360)) ([f6638ca](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f6638ca1bc28e7a1e757527945e581e00edd7976))
* **tracing:** 接入分布式追踪与 OTLP 导出 ([74c5efe](https://github.com/Yggdrasil-Labs/mimir-boot/commit/74c5efe996f2122389df4cff160ac5023bef4c78))
* **tracing:** 新增链路追踪 Starter 与 OTLP 启动校验 ([e0852a3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e0852a3ba98a32c791433cebaf082caffd9863d3))
* **web:** 为请求身份和日志上下文增加追踪扩展点 ([241e3f8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/241e3f88fd180f3c21bbaf716712ccfb738f0e85))


### 🐛 Bug Fixes

* **build,engineering,ci:** 对齐 BOM 依赖与部署继承模型并加固工程门禁及工作流 ([68b816d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/68b816d4abb7e4b59fb9f1a29582352c8d7ec01c))
* **code-quality:** 修复 PMD 7 数组引用属性与墙钟耗时右值 XPath 规则 ([8dff6c0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8dff6c0c3f8b061e9fb4a0682c19df9adcd67da3))
* **code-quality:** 补齐私有形参检查并保留序列化回调 ([9ee6f72](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9ee6f72379a40f4372ae302af7a198c2171a4ba1))
* **common,test:** 加固公共分页日志工具与测试辅助类的并发及边界校验 ([317af28](https://github.com/Yggdrasil-Labs/mimir-boot/commit/317af2833a3f5a1a2b6092855e83a013fac74ec4))
* **common,test:** 补齐公共组件与测试模块弃用注解、Javadoc 边界及模块说明 ([945ce40](https://github.com/Yggdrasil-Labs/mimir-boot/commit/945ce40fc51307679708be2860386bce7a5808e9))
* **common,web:** 补填追踪 ID 时保留响应子类的序列化行为 ([ec41473](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ec41473026ca2b7ccefc20b48a70aad99b22a334))
* **dubbo:** 隔离消费端异步完成回调线程残留的 requestId ([d486368](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d48636826cf5613cf8fb817b822cfe12ebee761c))
* **engineering:** 校验 Dependabot 的 Maven 精确忽略坐标 ([8e912b6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8e912b63c22fefe85414c4d9e5459694af39426c))
* **engineering:** 检查工程脚本中未引用的内部函数 ([e9ee78b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e9ee78ba7442ccaabdfa0c28e2d6c46a30984c4c))
* **engineering:** 统一运行 ID 生成并按语法树检查墙钟运算 ([b1a48c4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b1a48c4f337841927817a8b47ac06007891f2438))
* **engineering:** 解析文档链接时先按原始井号拆分路径与锚点 ([c17b3fe](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c17b3fe1fb5b235f16aa87cbcc37c81244b37756))
* **exception,web:** 区分路径变量转换空值与模板缺失的响应状态 ([81c45eb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/81c45eba92bb40a62833aa356f59e87f04a53941))
* **exception:** 保留错误响应中的中文路径变量名 ([f9c5241](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f9c5241eae6b9b997eb3c8f64401680aea6ebc57))
* **exception:** 分离绑定错误响应名称与日志清理 ([29d62ee](https://github.com/Yggdrasil-Labs/mimir-boot/commit/29d62eecb18c8f7a8ff408e0becf3ec3686c52d3))
* **feign:** 补齐 Feign 原生观察同步分支的 IOException 终态处理 ([c78821b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c78821b64f8377d6910ce91af475fbc820662759))
* **framework:** 修复全仓审查缺陷、加固工程门禁与发布工作流并同步文档体系 ([#378](https://github.com/Yggdrasil-Labs/mimir-boot/issues/378)) ([cd9cecf](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cd9cecf9e9071e17a49e716116b46c156c173215))
* **log,tracing:** 统一 MDC 传播开关并兼容旧版装饰器 ([b39f0ba](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b39f0bae56e59d6198f85e0662f45cdaa278a8eb))
* **log:** 将独立日志模式异步超时延迟至 onComplete 定稿 ([0305eef](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0305eef19bd5adb9ea0e3a0b4109e12df0587d96))
* **mybatis-processor:** 改用 TypeElement 构造实体类型名避免大小写猜测失败 ([d249348](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d24934807035bf854f484572b7514606ef952f9d))
* **mybatis,nacos:** 修复 SQL 脱敏、加解密契约、增量注解处理与 Nacos 刷新同步 ([8ed3fb0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8ed3fb032653811d1a0eb461243e3a54cafa3705))
* **mybatis,nacos:** 补齐弃用配置元数据与注解契约并梳理持久层及 Nacos 文档 ([2f46014](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2f46014f586342646bb4ea39aab7a338d621915f))
* **mybatis:** 在分页转换前校验偏移量溢出 ([959c726](https://github.com/Yggdrasil-Labs/mimir-boot/commit/959c72612bf7d0c88b72119748995034f64295d9))
* **mybatis:** 更新实体时覆盖托管审计字段避免沿用旧操作者 ([6e0c9fb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6e0c9fba6a612394c686640f673d7a5fbba93a59))
* **mybatis:** 统一 SQL 日志开关的布尔绑定与装配 ([44d78a7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/44d78a7724b6bbefff3f793bd6d3f8f36633b769))
* **nacos:** 逐段严格校验加密标记拒绝混合残缺配置值 ([81c42f9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/81c42f92bbae3cab8a722f1cfe7c5e88ef4d5ac0))
* **quality:** 区分时间戳字符串拼接与墙钟数值运算 ([0eda71e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0eda71ee21534b551f8b9b8b95d50d6bac947ede))
* **rpc-core:** 补齐迁移示例的异常终态与清理 ([bfca9d9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bfca9d93dad2056f4f417c633dc05aec6ef1e764))
* **rpc,tracing:** 修复钩子逆序异常保留、MDC 作用域关闭与 Dubbo 并发附件写时复制 ([4fd2cc0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4fd2cc05b053bc03a3d541ef15b19703e40c7084))
* **rpc:** 使用单调时钟计算调用耗时 ([b671d5a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b671d5adb240532ab0c81cec9b68c5c7fcdc64c9))
* **starters:** 修复异步追踪与请求隔离，完善参数校验并升级依赖和构建工具 ([#373](https://github.com/Yggdrasil-Labs/mimir-boot/issues/373)) ([0b97668](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0b9766831e952c07f44f7ad73e58418e26ef4445))
* **test,nacos,rpc:** 修复 Sonar 新代码门禁问题并收敛 Dubbo 附件锁粒度 ([9403e8a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9403e8a2f86508ee63edc57ab0622c82b9b618bf))
* **test:** 按 Logger 维度追踪活动捕获器防止乱序清理污染日志状态 ([063abdb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/063abdba7e64f3f7d14d2f7d7b6d287fdc0af02b))
* **test:** 消除时间相关测试的偶发失败 ([e101bff](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e101bffc24bbaa5a0ca5c5b638ac86c47f4d11fe))
* **test:** 禁止跨层包重叠并按唯一归属统计架构分层防空跑层数 ([45eb4d5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/45eb4d513d417b4a9d901c0a2492f9e74d8222bb))
* **test:** 移除剩余真实墙钟夹逼断言并补充测试 PMD 规则 ([349090c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/349090c34d65175bf0f3e759d24530ec3e9ff327))
* **tooling:** 使用单调时钟控制进程退出等待 ([dd1b061](https://github.com/Yggdrasil-Labs/mimir-boot/commit/dd1b0614c7be00928ea68573e6bafd8b39769b7e))
* **tracing,log:** 识别旧 MDC 装饰器避免覆盖异步追踪身份 ([c8342ed](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c8342edeaae88ddfe755a4fc186b750a6a3d7382))
* **tracing,rpc:** 统一追踪开关布尔绑定语义以消除装配分歧 ([dfcc658](https://github.com/Yggdrasil-Labs/mimir-boot/commit/dfcc65860e774510d9f497d67390c3682884f22b))
* **tracing:** 保护观察终态回调防止错误通知异常跳过停止 ([87aa4e2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/87aa4e23606e8db3484b12f2b10c95f14a65d76c))
* **tracing:** 修复链路追踪可靠性问题并补充 PMD 规则 ([5c56383](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5c563837378e2f6387983a0f03c6c19ba18c986c))
* **web,common,starters:** 收口 Web 配置元数据并清理 SonarCloud 异味 ([15e7e2e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/15e7e2ea61acdeab805de5951e97e8b0b1026402))
* **web,exception,log:** 修复跨域源校验、绑定异常脱敏与键值日志脱敏边界 ([01c4d9c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/01c4d9ca5acdc32fe8daa2deb769da251b27b6ff))
* **web,exception,log:** 补齐配置元数据与弃用标记并梳理日志、Web 及异常处理文档 ([0ae73d8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0ae73d879358a859b9708dc11ae9b309c869548c))
* **web:** 兼容旧 GMT 格式并校验固定时区偏移 ([60b72dd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/60b72dd38102ebd0aa088c695713d3209fd97568))
* **web:** 禁止原地写入共享响应体以避免跨请求串用 traceId ([4523c92](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4523c92d66e9c9657db9a2740fa1639df6cf6fa3))
* **web:** 统一 Jackson 严格日期解析、未知属性优先级与启动期时区校验 ([8773af7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8773af7e5d74996bbecde0363a8643b54b146d3b))
* 消除时间相关测试偶发失败并修正耗时计量 ([#355](https://github.com/Yggdrasil-Labs/mimir-boot/issues/355)) ([0c554b4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0c554b4aaa2dd52fb01128868ae8620349526889))


### 📝 Documentation

* **architecture:** 补齐模块归属表并明确新 Starter 分包约束 ([5922ac2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5922ac220d775a81cb07f6c2a8152ea0e2633626))
* **build,quality,engineering:** 校准 POM 描述注释与 BOM、质量规则及工程工具文档 ([9d8f3c7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9d8f3c76b2b75c9a91f9d3b90a18df5cd414a1ac))
* **common:** 将受管 Jackson 输出规则指向 Web 文档 ([b4d7ced](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b4d7ced6d08b75a6c9d43ec67b3640eb5c377862))
* **common:** 更新 IPage 转 COLA 分页说明指向 MyBatis Starter 现行实现 ([c7e26fb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c7e26fb1c2f8b88fd28ec0d45b6c0e1bf5093ebe))
* **governance,tracing:** 同步全局工程规范、模块说明与 v2.5.0 调用链文档 ([6ac98f4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6ac98f48291f6e4ef880f2929e58c8df13f83579))
* **governance,tracing:** 同步全局架构规范、工程指南与 v2.5.0 追踪规格设计文档 ([a228a64](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a228a6445a6123471b843292dec6e891c953fe4b))
* **java:** 补齐生产源码抑制注释理由 ([a566784](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a5667844fd7d22667960043eff0bbbdd5e753fb9))
* **rpc,tracing:** 补齐链路追踪与 Dubbo 协议边界说明并统一 RPC 模块文档体例 ([cf7f7ac](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cf7f7acc36be0c50482f838b013891f9cd9d2813))
* **tracing:** 更新架构导航与版本验收记录 ([275d3ca](https://github.com/Yggdrasil-Labs/mimir-boot/commit/275d3ca95bd033f1869cecdca20810c91a9a92cc))
* **v2.4.0:** 归档版本文档并保留专项验收追踪 ([74689ee](https://github.com/Yggdrasil-Labs/mimir-boot/commit/74689ee0588ba207d7e51b1f894f999a6b62413c))
* **v2.5.0:** 记录分布式链路追踪方案 ([53b64c7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/53b64c71d7d87031d0aed4451a0cbde29fd88195))


### ♻️ Code Refactoring

* **common,log,mybatis,tracing:** 清理冗余构造器、快照标记和不可达分支 ([31f519d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/31f519d80c18bf9e68188666ca25c87417470338))
* **tracing:** 将 tracing.tracing 包重命名为 tracing.core ([1094324](https://github.com/Yggdrasil-Labs/mimir-boot/commit/10943244287da50c93f9beb6fd9a896382a83faf))


### ✅ Tests

* **common,log:** 加强响应和日志时间戳断言 ([2cd1a22](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2cd1a228100aec45c800bc38f01adf537b75c67f))
* **exception,feign,mybatis:** 清理无效辅助方法并加强行为断言 ([f5fedd1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f5fedd1868291975110ce3c706f3cc848075f343))
* **exception:** 防止日志清理断言在无事件时通过 ([d2daec6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d2daec6c6812cca754b5a775d050acb2844dd58d))
* **tracing:** 修复异步执行器装饰器单测的线程时序竞态 ([31092f1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/31092f1027e87d6910125baec02b4046a09e2fe8))
* **tracing:** 修复异步执行器装饰器单测的线程时序竞态 ([#384](https://github.com/Yggdrasil-Labs/mimir-boot/issues/384)) ([58a3dc9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/58a3dc9319ddea4df6825cf811154f4e2c0042ed))


### 🔨 Build System

* **bom:** 升级 MyBatis-Plus、Fastjson2 和 iText ([2ec3594](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2ec35947c0fa4b21672c4eb0a944cc754ac458c9))
* **engineering:** 收敛 Starter 清单并强化工具契约与单调时钟检查 ([1d282cd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1d282cd027813a963454e192a61cc9b39cdb586f))
* **engineering:** 新增 BOM 兼容、PMD 文档一致性与抑制理由契约校验 ([7cbc67d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7cbc67dd4529b2dd4e8feb838fa15febea62d7a5))
* **maven:** 升级 Wrapper 和构建插件并保留 Maven 3.8 兼容性 ([5fbe6b2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5fbe6b233312082d962015c9d5bbd6671b96161c))
* **quality:** 新增墙钟耗时与直接修改 MDC 的 PMD 规则 ([89a5afb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/89a5afbfe4d32d24344e8774d19f840e33632584))
* **quality:** 跳过已缓存快照依赖的更新检查 ([d2e55d3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d2e55d364953bdbdc4d56e946a1e0d27f4254561))
* **scripts:** 统一工作树构建与质量检查互斥锁 ([181544f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/181544f7a157cdbc5a052a40202b4da158783d8f))
* **tracing:** 升级 Dubbo、Protobuf 和 OTLP 测试依赖 ([2390fd7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2390fd7ee12099d0af3432b9c016425e038e2241))


### 👷 Continuous Integration

* **deps:** bump actions/checkout from 6.1.0 to 7.0.1 ([#380](https://github.com/Yggdrasil-Labs/mimir-boot/issues/380)) ([94149f6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/94149f698393c97cd242c0068212f21f85820d09))
* **deps:** bump actions/checkout in /.github/actions/checkout-setup ([#381](https://github.com/Yggdrasil-Labs/mimir-boot/issues/381)) ([cb99c24](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cb99c243861ee8174ad60fd08fcd7233b2b7b943))
* **deps:** bump softprops/action-gh-release ([#377](https://github.com/Yggdrasil-Labs/mimir-boot/issues/377)) ([d3d2da5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d3d2da5651847fc624a9cacf7efbdff35ae9aa3b))
* **deps:** bump the github-actions-minor-patch group across 1 directory with 2 updates ([#374](https://github.com/Yggdrasil-Labs/mimir-boot/issues/374)) ([05739a4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/05739a42b622b6db95756f4d0794688463efb36d))
* **deps:** bump the github-actions-minor-patch group with 2 updates ([#344](https://github.com/Yggdrasil-Labs/mimir-boot/issues/344)) ([0d641c5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0d641c59aa02ff4be614851c6de3206b6eee4585))
* **deps:** 对齐 Dependabot 忽略坐标并清理已交回 Boot 管理的驱动项 ([fc120d5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fc120d50802c209f17f3508d160639cd2b501184))
* **engineering:** 升级工作流和文档检查依赖 ([f652be6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f652be69009e8b09133e74b2b6a3706d0ed406a3))
* **release:** 恢复 Release Please 状态标签并在打标后自动切换 ([a5a65ab](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a5a65ab8a93b368cd9f4ef8cf8c34587e0f54333))
* **release:** 恢复 Release Please 状态标签并在打标后自动切换 ([#385](https://github.com/Yggdrasil-Labs/mimir-boot/issues/385)) ([955b36a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/955b36a09414435894f9a06eee9ecc8a6c5377f4))


### 🔧 Miscellaneous Chores

* bump version to 2.4.1-SNAPSHOT for next development cycle ([2f54ff2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2f54ff20e37b1c79aa39008718f6cbe5f9de8df0))
* bump version to 2.4.1-SNAPSHOT for next development cycle ([c7457e1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c7457e1c1cd13a73945514bd2287b70311fabc92))
* **deps-dev:** bump eslint-scope in /tools/engineering ([#379](https://github.com/Yggdrasil-Labs/mimir-boot/issues/379)) ([465b5e0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/465b5e0096d574e1a2d96f79b9850e07db774c7f))
* **deps-dev:** bump the engineering-npm-minor-patch group across 1 directory with 5 updates ([#376](https://github.com/Yggdrasil-Labs/mimir-boot/issues/376)) ([ba857a1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ba857a1dfb87aff3c7debb2bb57a3bed996de924))
* **deps:** bump org.apache.commons:commons-lang3 from 3.21.0 to 3.22.0 ([#347](https://github.com/Yggdrasil-Labs/mimir-boot/issues/347)) ([c97cf6b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c97cf6be47b4edc55490a4cd43c9f2367a42ad9f))
* **main:** release 2.4.0 ([#343](https://github.com/Yggdrasil-Labs/mimir-boot/issues/343)) ([e000e3a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e000e3ae46d710209dc07f44c718e0401d9b62e1))

## [2.4.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.3.0...v2.4.0) (2026-11-19)


### ✨ Features

* **bom:** 托管可选 JSON 日志编码器 ([837345b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/837345beb63893a1f96929509102c24eb1f9accc))
* **common:** 新增错误定义工厂、分页映射、COLA 转换与批量结果 ([ff7c44e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ff7c44ee84b53f873748574e4ea479b5af7b4419))
* **exception:** 完善异常响应与校验契约 ([41dc1f8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/41dc1f8e91a4742c04f9cbdfb9a340e747f04b89))
* **log:** 增加日志预设与上下文传播 ([0d7bd94](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0d7bd94c902ed6d116db38119de1f3af5a0c74a4))
* **log:** 实现可选 JSON 日志治理 ([63b20b8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/63b20b84ddca02d1073b553062c7cafd28ad6b91))
* **mybatis:** 增加可选 COLA 分页转换 ([1f699d3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1f699d3aa6c462c7ee6f8d50d95ec4a14fb80fb8))
* **mybatis:** 增加慢 SQL 观测并隔离分页配置 ([e00ece9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e00ece94a5d58ac43d5451366625c5e3a64b9bb7))
* **processor:** 支持源版本跟随编译器并修正冲突说明 ([cfacdc9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cfacdc908038d861192d146cd29729005efb5704))
* **quality:** 为测试源码接入独立 PMD 门禁 ([4290a67](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4290a67cfb348ae51045baa3781ca8b9ff6794b4))
* **quality:** 扩展测试 PMD 错误检查规则 ([8e1ff74](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8e1ff749023c5b322bb20a3a5b8625922622eefe))
* **quality:** 接入独立测试 CPD 门禁 ([91ac2c4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/91ac2c45c33026b2ef84e3fe774d2531634ef225))
* **rpc:** 预告旧接口移除并完善迁移支持 ([bb4ff0d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bb4ff0d01b1d267eac9a56aabc44e5c8e61e54c4))
* **test:** 增加可选架构规则库与模块依赖检查 ([4b5cba7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4b5cba7f8669fb42815487bff1a975916efe7f11))
* **v2.4.0:** 实现 JSON 日志治理并完成 Web/Log 收尾 ([#348](https://github.com/Yggdrasil-Labs/mimir-boot/issues/348)) ([3c05125](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3c0512540b1d3089aa4ffbad89368d28bf822b51))
* **web:** 响应头回传 X-Request-Id ([d89d34e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d89d34ef60b91a6770e00932c7f6e25e20c93fa8))
* **web:** 完善绑定序列化与异常响应增强 ([a289a55](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a289a55766365826fad80e29336814e9cb4eb652))


### 🐛 Bug Fixes

* **exception:** 修复缺失绑定字段的路径解析空指针 ([79d11f3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/79d11f3332605ae3374c3ae6f410c32274516912))
* **exception:** 请求绑定异常按 Spring 语义返回 400 ([de5eb60](https://github.com/Yggdrasil-Labs/mimir-boot/commit/de5eb6088f9a4089df1fc7cae3dd22dda2c1253c))
* **log:** 使用原子引用发布扩展注册快照 ([fd2c6be](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fd2c6beb7a6aef7865e9ac05398709de8a3a308f))
* **log:** 修复日志集成测试异步关闭竞态 ([33657c7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/33657c76e3e6310920bbd36b49ca04a6e68788b5))
* **log:** 修正旧日志滚动周期并完成 MDC 工具收尾 ([b91d4a9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b91d4a988501a0d554442e35953ba26b71dbaf5d))
* **log:** 标明仅用于自动关闭的测试资源 ([a929694](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a929694e957f7efbd48cf45a6244517914e58eed))
* **log:** 清理日志扩展与输出相关质量告警 ([b30724e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b30724ed82de00e831d5b28d2896d7aba754c367))
* **quality:** 修复 Sonar 缺陷并启用 PR 门禁 ([#342](https://github.com/Yggdrasil-Labs/mimir-boot/issues/342)) ([8dc9d3f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8dc9d3f3bb7122155e463394a48b3caafeda3a5f))
* **release:** 修复 Central 发布兼容性与公开制品验证 ([fc27369](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fc27369cb695a3de4009193332728819c217d518))
* **test:** 修复包名校验的长输入栈溢出 ([bf01288](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bf01288281831401f402b94e644186f8f098e5a8))


### 📝 Documentation

* **archive:** 归档 v2.3.0 需求与交付记录 ([8d33639](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8d336399a61e66a51d08c836376049ef83062030))
* **log:** 补齐 JSON 日志治理方案 ([e31eb9f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e31eb9f897032ed0601144294ecaf25dc2c37ab5))
* **mybatis:** 补充慢 SQL 与分页使用说明 ([389cdfd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/389cdfd2b09dfdc85ed63869ba0497b741e40af9))
* **planning:** 完善 v2.4.0 需求规划文档 ([e4a7d78](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e4a7d78bcf2c26e9994f050c408905fceefb0dd2))
* **planning:** 整理 v2.4.0 版本级头脑风暴与规划记录 ([369d7c1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/369d7c1f7435ba387df1509a5d89ab1d3471a282))
* **planning:** 更新日志与 RPC 实施记录 ([18a1778](https://github.com/Yggdrasil-Labs/mimir-boot/commit/18a1778205ec5ea10c258116625fa1ac0000e7b2))
* **planning:** 登记 BOM、Processor、Common 实施与验证记录 ([7cd4684](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7cd4684acb31b6fe6caccce589044bc79ba87991))
* **quality:** 同步质量工具链设计与验收记录 ([12f45ee](https://github.com/Yggdrasil-Labs/mimir-boot/commit/12f45ee0d1bba5b83948f1492400707ddf814fd2))
* **quality:** 记录代码质量工具链方案 ([f93cb7c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f93cb7c5bf6f0b7d5bd1e2f148a816cef0f7d29b))
* **release:** 整理 v2.4.0 交付状态与测试基线 ([ed1022c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ed1022c76b9bc8605f9a3851bb6cecd336b138ed))
* **release:** 记录 Web 与异常模块实施验证 ([316fae8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/316fae8fd268ff377f5fe88cc02835f6d84f1196))
* **release:** 记录测试优化与并行验收结果 ([74c5986](https://github.com/Yggdrasil-Labs/mimir-boot/commit/74c5986035ccd9ca82fcb4026ec34e761cd096dc))
* **v2.4.0:** 关闭 TD-049、TD-050 并记录专项验收 ([edb92fa](https://github.com/Yggdrasil-Labs/mimir-boot/commit/edb92fa6290712aca2430c81c81b8894e9317178))
* **v2.4.0:** 同步日志治理实现与验收记录 ([3a94ba0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3a94ba07cc1799f272de4883698b5ad91c44422b))
* **v2.4.0:** 补齐新增需求与兼容性方案 ([3e216ea](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3e216eabeb3307e43fc75e32ed825091dbab8f23))
* **v2.4.0:** 记录 requestId 回传与日志收尾的实施结果 ([d250a2c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d250a2cc9cd5ea3429027a983c526a94b57542e5))


### ♻️ Code Refactoring

* **java:** 简化质量告警涉及的内部实现 ([d82f6fb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d82f6fb6d1ae7cdf82bc7658c55a729400854d57))
* **java:** 规范资源关闭与空实现说明 ([49510c8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/49510c82226e954f19ef2695988f99505cc024f4))
* **quality:** 整理现有代码以满足静态检查 ([556afa0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/556afa03a1e9c3f0bd54f3e84ca435270c48904d))


### ⚡ Performance Improvements

* **quality:** 按可用 CPU 并行构建模块 ([da64145](https://github.com/Yggdrasil-Labs/mimir-boot/commit/da641451f9e52f01fc8d4be9307e4886ff5450c2))
* **test:** 缩短测试启动与关闭耗时 ([3ae58b9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3ae58b95a5ef70f0ff5f9a889f2868e960533c3a))


### ✅ Tests

* **log,web:** 补齐滚动清理与 requestId 回传的集成验收 ([57f7de2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/57f7de24090b8b803e10d957fb8f3fc3a50faec4))
* **quality:** 提炼重复测试准备与断言 ([c371957](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c37195734ffe1e161bb9b124bc47715072bad1e5))
* **quality:** 简化日志与 MyBatis 测试断言 ([5bb5cd1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5bb5cd15de611bf79e881a243f1d1583b7f89aad))
* 强化行为断言并整理重复测试 ([7927743](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7927743d59f37eed1fd8715cf4dc6f1906ffeddd))


### 🔨 Build System

* **bom:** 托管 binding、OOXML 与 COLA DTO 配套版本 ([5b26e85](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5b26e8538b93b046d5cbde3ef7c03a223e8c970b))
* **parent:** 完善构建配置与发布契约 ([e1588d2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e1588d2e941d41966e7edc14ab5721c577347f61))
* **quality:** 启用补充 PMD 检测规则 ([1b4d1d4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1b4d1d445cf36d1b960468090b5cb1cafeda55ae))
* **quality:** 接入独立质量插件与发布门禁 ([790baca](https://github.com/Yggdrasil-Labs/mimir-boot/commit/790baca2f0139a4ad850bc76bba065abb158de4d))


### 👷 Continuous Integration

* **deps:** bump the github-actions-minor-patch group with 2 updates ([#344](https://github.com/Yggdrasil-Labs/mimir-boot/issues/344)) ([a8247d2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a8247d25519f765931406a66ff4866504e5b6d66))
* **deps:** 升级 setup-java 至 6.1.0 ([#332](https://github.com/Yggdrasil-Labs/mimir-boot/issues/332)) ([02345a2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/02345a2f1a897a59d86f0886112055fc00e6ad45))
* **release:** 加固标签工作流来源校验 ([7a312e8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7a312e89d7f20f04deff8b61d7667dea5321bd66))
* **sonar:** 启用可信 PR 检查并对齐开发规范 ([d9c5e2c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d9c5e2cace1e948c152da3a8d728b17869af3381))


### 🔧 Miscellaneous Chores

* bump version to 2.3.1-SNAPSHOT for next development cycle ([f34fcf3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f34fcf33e26f6ae15ccbe695987c2be17d103b96))
* **deps-dev:** bump the engineering-npm-minor-patch group across 1 directory with 2 updates ([1e13b27](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1e13b270ff04ba049e6f4d2aa9b5f8a8f34d10ef))
* **deps-dev:** bump the engineering-npm-minor-patch group across 1 directory with 2 updates ([14ddc69](https://github.com/Yggdrasil-Labs/mimir-boot/commit/14ddc69ad72b2ae68be545b8df77c74dc7fa5801))
* **deps-dev:** bump the engineering-npm-minor-patch group across 1 directory with 2 updates ([#335](https://github.com/Yggdrasil-Labs/mimir-boot/issues/335)) ([915e6c1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/915e6c1e478cfd77b9a16a6c2ff6fe5c04b66dde))
* **deps-dev:** 升级 compile-testing 至 0.24.0 ([#328](https://github.com/Yggdrasil-Labs/mimir-boot/issues/328)) ([29708ce](https://github.com/Yggdrasil-Labs/mimir-boot/commit/29708ce1c53964610d6f037a30b34a35316d08df))
* **deps:** bump com.alibaba.fastjson2:fastjson2 ([5ccaed5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5ccaed5922af2fe401e4e9636d44da7fb78839cd))
* **deps:** bump com.alibaba.fastjson2:fastjson2 ([8f78068](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8f78068d61c47e9bac71bc9f902d0095f2b1a62f))
* **deps:** bump com.alibaba.fastjson2:fastjson2 from 2.0.65 to 2.0.66 in the utilities group across 1 directory ([#333](https://github.com/Yggdrasil-Labs/mimir-boot/issues/333)) ([f0529d0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f0529d0be4fbe0e15f464bccf99b43f9c8fb5965))
* **deps:** bump com.esotericsoftware:kryo from 5.6.2 to 5.7.1 ([27fb1aa](https://github.com/Yggdrasil-Labs/mimir-boot/commit/27fb1aa027dc6f552af904c1572c8b391f1b2241))
* **deps:** bump com.esotericsoftware:kryo from 5.6.2 to 5.7.1 ([#320](https://github.com/Yggdrasil-Labs/mimir-boot/issues/320)) ([1d9ea49](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1d9ea49232611dedd4ad3331a5549ad763858f85))
* **deps:** bump com.google.guava:guava from 33.7.2-jre to 33.8.0-jre ([778c493](https://github.com/Yggdrasil-Labs/mimir-boot/commit/778c4930d385c428df556c9270ab75e9ccac663d))
* **deps:** bump com.google.guava:guava from 33.7.2-jre to 33.8.0-jre ([a6ba35e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a6ba35ef73dc6650d13e4f9be10317747e4e25c8))
* **deps:** bump com.google.guava:guava from 33.7.2-jre to 33.8.0-jre ([#340](https://github.com/Yggdrasil-Labs/mimir-boot/issues/340)) ([85c6f9e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/85c6f9ec7393d2ee342e2095bb15a679589b8b54))
* **deps:** bump com.xuxueli:xxl-job-core ([6cae5a2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6cae5a294c5234860592817bb29c574474bf6d1b))
* **deps:** bump com.xuxueli:xxl-job-core ([09180b1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/09180b11ccddec05bc2ebbb74dee0f6cf4e96e72))
* **deps:** bump com.xuxueli:xxl-job-core from 3.4.2 to 3.5.0 in the scheduling group across 1 directory ([#326](https://github.com/Yggdrasil-Labs/mimir-boot/issues/326)) ([45ff42b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/45ff42b4b1306c00c8deba1a107c42095be20734))
* **deps:** bump okhttp.version from 5.5.0 to 5.5.1 ([316c236](https://github.com/Yggdrasil-Labs/mimir-boot/commit/316c23633bc3bc888693adb531efa9b5b33eac8c))
* **deps:** bump okhttp.version from 5.5.0 to 5.5.1 ([c1f5b48](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c1f5b481a8a82aa7ebe867a89e113de100f6ec16))
* **deps:** bump okhttp.version from 5.5.0 to 5.5.1 ([#338](https://github.com/Yggdrasil-Labs/mimir-boot/issues/338)) ([1dcb5e0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1dcb5e0b6d26ac636000dfd5fe87bba76f326428))
* **deps:** bump org.apache.commons:commons-lang3 from 3.21.0 to 3.22.0 ([#347](https://github.com/Yggdrasil-Labs/mimir-boot/issues/347)) ([5378832](https://github.com/Yggdrasil-Labs/mimir-boot/commit/537883266ef9c2eb5bee4672878f051bd8c0e8d9))
* **deps:** bump org.sonatype.central:central-publishing-maven-plugin ([0746601](https://github.com/Yggdrasil-Labs/mimir-boot/commit/07466010fd0fd35ce021108b331705ffdfc0aac6))
* **deps:** bump org.sonatype.central:central-publishing-maven-plugin ([d7c5adf](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d7c5adff9dc8a750a761136575337266546ab82b))
* **deps:** bump org.sonatype.central:central-publishing-maven-plugin from 0.11.0 to 0.12.0 ([#329](https://github.com/Yggdrasil-Labs/mimir-boot/issues/329)) ([bd16aab](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bd16aaba03ba97e1b92db4d18c938ec47b7dde1a))
* **deps:** bump the database group with 2 updates ([c7c5aab](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c7c5aab2329f63bb9e5ae5498f2b63b1f613f61a))
* **deps:** bump the database group with 2 updates ([3524987](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3524987b22839299ed6a76558de26c70058ffdc3))
* **deps:** bump the database group with 2 updates ([#336](https://github.com/Yggdrasil-Labs/mimir-boot/issues/336)) ([420a7c2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/420a7c2dc2b3e1a31f6771a620e6290f17981c00))
* **deps:** bump the maven-plugins group across 1 directory with 9 updates ([e3099e5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e3099e59ab51312397a5c0a2c16fb08e966a3394))
* **deps:** bump the maven-plugins group across 1 directory with 9 updates ([9fbf8be](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9fbf8bed9f1a330eb2cb222a0ff063b68f8c0998))
* **deps:** bump the maven-plugins group across 1 directory with 9 updates ([#341](https://github.com/Yggdrasil-Labs/mimir-boot/issues/341)) ([7b08e62](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7b08e62f7509236f7bc94733df374dde092d2410))
* **deps:** 升级 Hutool 至 5.8.48 ([#325](https://github.com/Yggdrasil-Labs/mimir-boot/issues/325)) ([e38ca80](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e38ca80f590190f0a5882cce2dd448d057b5086a))
* **deps:** 升级 Spotless 与 Versions Maven 插件 ([#327](https://github.com/Yggdrasil-Labs/mimir-boot/issues/327)) ([eca9ef6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/eca9ef6034f087a8cd4f1f30ff235892d8eabd35))

## [2.3.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.2.1...v2.3.0) (2026-10-12)


### ✨ Features

* **docs:** 增加文档一致性检查与结果汇总 ([a2a1663](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a2a1663baeb054a368c348e32987e72fc7726b0c))
* **quality:** 统一质量检查调度与快照验证 ([b2c1040](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b2c1040045c25d3c7a60a8825494d18528f70e4f))


### 🐛 Bug Fixes

* **bom:** 修复当前 Boot 基线的依赖兼容性 ([9de2cc0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9de2cc054b7c355ca13643b4375d3db370d98b5f))
* **bom:** 对齐 Springdoc 与 Boot 基线并限制自动升级 ([5c013a8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5c013a8aa1bb242c4c7026613c68a2f5b2575b48))
* **bom:** 补齐 OkHttp JVM 依赖管理 ([f30858b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f30858b66479e22fa675979b36143cff2b997db1))
* **build:** 修正 Java 质量门禁 ([56a58da](https://github.com/Yggdrasil-Labs/mimir-boot/commit/56a58dafe29d0c4380f97ac53686c89fc12ba5cb))
* **ci:** 兼容质量门禁的 Maven 参数环境 ([1195356](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1195356d4f31b46dfe827874880666975566d22d))
* **common:** 统一分页参数校正边界 ([4595527](https://github.com/Yggdrasil-Labs/mimir-boot/commit/45955272b4fa2b1278bab47cc71aee7f5f418f30))
* **deps:** 升级 Guava 至 33.7.2 修复反序列化内存分配漏洞 ([20e8948](https://github.com/Yggdrasil-Labs/mimir-boot/commit/20e8948b0d62ee7ee1d5471a2b868886c902e8bc))
* **docs:** 排除文档检查测试夹具 ([63f060b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/63f060bdb570ce811886c88796c34c8d659532ec))
* **engineering:** 修复文档工具依赖漏洞并补齐更新治理 ([2c28a3a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2c28a3abc55cdbcb6442a8b1ff187674730be225))
* **log:** 补齐字段型敏感信息脱敏 ([a73c5c1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a73c5c196cae3fc4710efb2f818ca411b725af6b))
* **mongodb:** 对齐驱动族版本并补齐消费者验收 ([6c4d70a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6c4d70a7a7d79c4baac5044f0e33097f6ee7780c))
* **mybatis:** 隔离字段加密处理器的自动注册 ([d0f961d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d0f961df337e2e1e08de3b58e7f1f438aea8869e))
* **nacos:** 修正配置归属测试的类型判断 ([7bfb70a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7bfb70ab74e678eda02ac5c2406c415032e6c2b5))
* **nacos:** 同步删除配置源与解密变更键 ([065c8a4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/065c8a4124dcbfc504eacb2c609c3ff45f5b66d0))
* **nacos:** 尊重刷新自动配置排除与类型条件 ([8dec161](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8dec161e443ef5f095536d400c8c08e4f0850489))
* **nacos:** 清理加密前缀删除后的解密覆盖层 ([472f59f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/472f59f2120ea3c77be5caae22d20b5ece7de4db))
* **parent:** 修复发布父 POM 属性覆盖 ([baafc35](https://github.com/Yggdrasil-Labs/mimir-boot/commit/baafc35588dc0d5ee9d936506f37d2a75850771d))
* **quality:** 修复发布验收缓存与重试稳定性 ([16063e9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/16063e9c35f8ab42998f09e88bd08e4879683ddf))
* **quality:** 修复测试选择器与成员类的报告漏检 ([e332fcf](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e332fcfb3248b5b91888ff60fc695103d81c4746))
* **quality:** 固定构建范围并禁用 Maven 启动配置注入 ([1b0c4be](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1b0c4be08e88960e1923f9389394c8106593b0a2))
* **quality:** 将本地门禁切换为离线快速验收 ([be8b429](https://github.com/Yggdrasil-Labs/mimir-boot/commit/be8b4299998f812b0d5926ee5e42b8119f031d0f))
* **quality:** 按有效构建模型核验源码范围与构建产物 ([41d8b7a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/41d8b7aeffab862e58ba1fbf5dbdeac2575c3f96))
* **quality:** 按测试类核验报告并完善有效模型边界 ([75f34c2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/75f34c2e06981ba52ffab79001c4b1b8c81899ac))
* **quality:** 显示文档报告写入失败原因 ([f3c5782](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f3c57822eac01ffc0a4506ec3de50c337faf4758))
* **quality:** 核验测试报告摘要与 XML 结构 ([d8bede4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d8bede4cd484c0a573ce3a306e8fecf2de95a69c))
* **quality:** 精简构建门禁并收敛复审边界 ([14ea663](https://github.com/Yggdrasil-Labs/mimir-boot/commit/14ea6637693206345211a3eb3488d92a9a5898a3))
* **quality:** 阻断嵌套测试过滤并明确参数边界 ([ee61615](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ee61615c625d7e1e97639f805e5be922d9e92e3b))
* **quality:** 限定 Java 产物清理路径 ([8687742](https://github.com/Yggdrasil-Labs/mimir-boot/commit/86877429566d26a20cd9a2c1c13f33d8caf73015))
* **release:** 以公开制品校验作为发布收尾门禁 ([f14a1f6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f14a1f676f4f0db32416bf36112aac325cbe610b))
* **rpc:** 修复旧追踪桥的 MDC 作用域回滚 ([35f8979](https://github.com/Yggdrasil-Labs/mimir-boot/commit/35f8979a83e0bb014aadfc1840d846b74da02a8d))
* **test:** 保证自定义清理后清空测试环境 ([40e61b8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/40e61b8525ea61a65a09b32f5f35eb9c563246d8))
* **test:** 统一日志断言索引边界诊断 ([e601ce3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e601ce32a74e181ad18cdda9355a10e476c1e08e))


### 📝 Documentation

* **debt:** 拆分 Nacos 框架修复与消费者迁移 ([679a55c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/679a55cd9f6e9fa6ceaf06b7ce8da5d38c9013e4))
* **debt:** 统一技术债台账与完成记录归属 ([bdcac51](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bdcac51a5bccee269228bf9f2f1a03580b255f86))
* **debt:** 补齐 TD-039 真实 Nacos 验收证据 ([a8389b0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a8389b09ed59722981ecedf47f739f4b263b76d3))
* **debt:** 记录 TD-039 复审修复与验收边界 ([486d803](https://github.com/Yggdrasil-Labs/mimir-boot/commit/486d803de464026dfad3f6383887dbdca4dce8e8))
* **debt:** 记录事件链验收与配置删除剩余边界 ([7ed569d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7ed569ddee8d0edb2ec4ad1012c52e7f5745c491))
* **debt:** 记录整体复查修复与本地验收 ([96c75b6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/96c75b617eba83a5b644e9f5512df029e29a20d3))
* **debt:** 记录运行时修复与本地验收边界 ([d45f847](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d45f84749f14e553cb28ad3b5d4fe855648e2d56))
* **debt:** 记录配置源同步与剩余验收边界 ([e71fb72](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e71fb72dd1f0a360c8860bf1f2f27e52b17bc0e7))
* **debt:** 记录配置重建接入与剩余迁移边界 ([e994d42](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e994d423256420526b249b513ccd65e07bfce779))
* **governance:** 建立文档治理实施方案 ([f5e3871](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f5e387106f260b6f122ff5d74fa3803897bf1d4c))
* **governance:** 归档 v2.2.1 文档 ([c11b51e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c11b51eee70397748e448cba8ee20f883b6d9a02))
* **governance:** 重整项目文档治理体系 ([4941d41](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4941d41bf87bb7d1b74ced5f501223b70336ccdb))
* **quality:** 同步推送契约与专项复核证据 ([cf467b8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cf467b860f2723d784db1b80ed5b693953398b1c))
* **quality:** 记录最终验收并关闭覆盖率与格式门禁债务 ([dbb6a23](https://github.com/Yggdrasil-Labs/mimir-boot/commit/dbb6a23622a7e3bc13d1ec37a522a5081e55f41e))
* **readme:** 优化根 README GitHub 展示 ([769be76](https://github.com/Yggdrasil-Labs/mimir-boot/commit/769be76a6b1111e54aa32f85c159b45fb4401303))
* **readme:** 精简根 README 冗余内容 ([91fed88](https://github.com/Yggdrasil-Labs/mimir-boot/commit/91fed883ac7983f52a6523d0c9f8aa5c7e590efa))
* **tech-debt:** 系统化技术债务追踪 ([bb7b25e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bb7b25e0798ac61a02b7134cbb4b4a5d3d0fb4b8))
* **test:** 同步清理钩子顺序说明 ([99524a2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/99524a2696492340c8ece631005f755fa52551d8))
* **v2.3.0:** 新增日志脱敏与 MongoDB 方案 ([08ebe7e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/08ebe7e392197f79824411b72d065cbead51e3e4))
* 修复文档复核问题 ([6275137](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6275137bd17b3c5543ed852ee3abec4bb9af16fb))
* 修正文档漂移并统一维护约定 ([6cd3013](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6cd30130cee2d3fd9e2faa5bff3048ffcaf4942f))
* 校准文档与实现边界 ([ba28c47](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ba28c47e22dccfb5379d6c6bbf9f942fdb5ba5ca))
* 校准模块文档与实际实现 ([316393e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/316393ec70b5298dee4fd608cd54f0604dbdcd05))


### ♻️ Code Refactoring

* **quality:** 分层整理检查工具并精简文档策略 ([6ae7790](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6ae779007b02884f9345182f115e1d1a3facebec))
* **quality:** 统一工程质量门禁与发布验收工具 ([ed8cdde](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ed8cdde5e613c6b211977d4d281a8c687cbd4c49))
* **tools:** 清理专项验收逻辑并强化工具准入约束 ([377818c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/377818c55e64d52b57930b536b068072d3166e7b))


### ✅ Tests

* **common:** 补齐分页校正的独立回归覆盖 ([2e833cd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2e833cd14ba851e3dc0c50771efa374fe5be0929))
* **nacos:** 明确整源消失的刷新契约边界 ([2e63052](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2e630527ae5f180cc3b43f71e1c17029f937c348))
* **nacos:** 校验真实刷新失败的解密原因 ([fa50d70](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fa50d7079f668d68606e255d28ad2662ae5ea92d))
* **nacos:** 等待真实配置发布与删除可见性 ([a768cc6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a768cc6113c33d60363240c16960e01229210db1))
* **nacos:** 精简重复回归并收敛验收摘要 ([89dc73e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/89dc73ee80164f9d17f02487777be3280e66efeb))
* **nacos:** 补齐事件桥接与消费方生命周期回归 ([f5966d1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f5966d187b4b4d33e2cc916303dd9dede36dd79f))
* **nacos:** 验证显式刷新作用域的配置删除语义 ([2f7be65](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2f7be65824b10ae2e0f681e0b14ae68fa5279503))


### 🔨 Build System

* **docs:** 建立 Maven 托管文档检查入口 ([33192a3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/33192a3bbce0f7f223cffc090a360dee7e6424c0))
* **engineering:** 升级 Maven 与 Spotless 并适配消费者门禁 ([7f0cd86](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7f0cd8617f65107b03f249700c6fe55295b51a9a))


### 👷 Continuous Integration

* **deps:** 升级制品上传 Action 至 7.0.2 ([3c7feca](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3c7feca591dff21afa99071ec56a85be239ad4d6))
* **quality:** 复用本地质量检查与结果报告 ([f411638](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f411638a4e55d0e3f0e4b8ce76c65b6829a763ef))
* **quality:** 收敛本地与持续集成质量门禁 ([4579ce1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4579ce1f3a5527fee5474c9a86abe68e2f8efda2))


### 🔧 Miscellaneous Chores

* bump version to 2.2.2-SNAPSHOT for next development cycle ([1f5a4db](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1f5a4dbefc85d197b8b39be6d89519a77f2769db))
* **ci:** 升级 CI 与 Maven 构建工具版本 ([a2cf5b9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a2cf5b92d36ee1023bca0af570db168c99ce1f3e))
* **deps-dev:** 升级文档解析器至 markdown-it 15.0.2 ([233a2da](https://github.com/Yggdrasil-Labs/mimir-boot/commit/233a2dacbc8c7e83893d83b0040596f79a1df9a0))
* **deps:** 升级 Commons Lang 至 3.21.0 ([0d81485](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0d81485c20d1449b58a548dc2b8adbe51306c586))
* **deps:** 升级 Elasticsearch Java 客户端至 9.5.5 ([bc9b521](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bc9b521784d404fda5f467b6b8871e3ee4786562))
* **deps:** 升级 fastjson2 与 SLF4J 版本 ([0c144bc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0c144bc0c1be8ae305ea8a9aff9fd43a5a4e27da))
* **deps:** 升级 protobuf-java 至 4.36.2 ([f55b646](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f55b646e9761cdf228e99a6de87be5e5f98e0876))
* **deps:** 升级 SLF4J 日志桥至 2.0.20 ([f2c1dc5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f2c1dc5bfe626e2fc2a5b23af61574a42f69bc34))
* **plan:** 初始化文档治理实施台账 ([5cb9d0e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5cb9d0e7d8cbd4f959daea8c392ebf51032f4408))
* **plan:** 启动 Java 质量门禁任务 ([fa27d2e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fa27d2ee8d80f6e06927b1e63f823bf10977c0d8))
* **plan:** 启动共享质量调度任务 ([2484aec](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2484aec88b18549b908f1adac88d4cd02225f5b9))
* **plan:** 启动文档规则检查任务 ([db2366c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/db2366c6b8f77ac9fd58f9e2c91aa76d386da5ca))
* **plan:** 并行启动本地门禁与 CI 收敛 ([905772c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/905772c76a9267ba1ef635e857ed1932e6a9330c))
* **plan:** 记录 CI 质量入口实施结果 ([cff406d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cff406d54b9a544ff1d407c0d2bd6f32b0c8a2e0))
* **plan:** 记录 Java 质量门禁实施结果 ([68f3771](https://github.com/Yggdrasil-Labs/mimir-boot/commit/68f3771222619a7d99b7f3dde0c10603f819fa9a))
* **plan:** 记录共享质量调度实施结果 ([61867cf](https://github.com/Yggdrasil-Labs/mimir-boot/commit/61867cf9e0b4e8d8862beec876946b3ae3e067c0))
* **plan:** 记录文档工具链实施结果 ([158da24](https://github.com/Yggdrasil-Labs/mimir-boot/commit/158da2490c07c158184564a159aabb3ae9c0a269))
* **plan:** 记录文档规则检查结果 ([b17a78a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b17a78acf798e047369e3a3fd04213624c8ef5cf))
* **tools:** 移除独立测试脚本并固化工具保留范围 ([f9530fc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f9530fc661f1af35b22a12c0e0731fc610766cf1))

## [2.2.1](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.2.0...v2.2.1) (2026-09-12)


### 🐛 Bug Fixes

* **common:** 修复分页 Long 边界 ([a937d6b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a937d6bb397641f605d08acb9817c8928d5b089a))
* **common:** 修复分页与枚举兼容契约 ([29e645b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/29e645b4a8f546c501e18f88fe8757029a5e1f33))
* **feign:** 收敛空地址与失败日志安全 ([6df8ee0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6df8ee0ceee8811defe60ec7deb5f192a6d754b1))
* **feign:** 移除观测地址凭证 ([20067b6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/20067b6fe02e71d70908b8a327866abd1e4ad546))
* **log:** 修复脱敏审查缺陷 ([e45e457](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e45e45734fc664480e8415c2780461f338f1bbd4))
* **log:** 完善异常链脱敏输出 ([aa52fa8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/aa52fa81a9f892ab3965b776758d4297d74dda85))
* **log:** 完善异步访问日志终态 ([c3162b8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c3162b84a3a92ce08cbfb869c2ee664c68127300))
* **log:** 完善消息与异常链脱敏 ([6bde77b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6bde77b752dd515f47cc569361b5f505c2de33e6))
* **log:** 完善脱敏与配置刷新边界 ([3a97c62](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3a97c62a84973a4b06a06307e4844bbd5ad3459f))
* **log:** 收敛异步访问日志终态 ([ac47c3f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ac47c3fe94ecc6f79557c41df72cf23969bae94c))
* **mybatis:** 修复发布制品 Mapper 发现 ([e84073c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e84073c0a49a715ec4fe246428781ca86d4a2575))
* **mybatis:** 修复日志审计与密文迁移边界 ([c6006b2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c6006b293fcb7f983aba97ef0a00ff5558f19df6))
* **mybatis:** 扩展 SQL 敏感字段脱敏 ([a329d24](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a329d2458f68fc46b7ff364ba2998b50b01ab6a3))
* **nacos:** 修复解密门控与遗留密文告警 ([5e71294](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5e7129408cbe14e3c6d4031e879c29a28c80cad4))
* **release:** 修复稳定版制品校验并补充契约测试 ([a89b560](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a89b560790ff0c9d539f1cd510dffffebc9838ca))
* **rpc-dubbo:** 修复支持快照的并发发布 ([3730dd5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3730dd500fb1eb974abb2b43c4ba8dc71d8efd38))
* **rpc:** 修复异步上下文与元数据边界 ([bf493b6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bf493b634fc7d001cc2584f46b94cd780bf8f148))
* **rpc:** 固定适配器自动装配顺序 ([7e126b0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7e126b0b7bd8d96bb7873c87c8f9575b0503cd14))
* **rpc:** 收敛适配器自动装配条件 ([8a2e872](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8a2e87243189a627ef81fe9dd90ba44ea1cf4f86))
* **starters:** 修复日志安全与请求链路一致性 ([9874ea4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9874ea4493f6323efe674de2418e30014ee215df))
* **starters:** 收紧刷新解密与请求头元数据边界 ([2dd1b83](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2dd1b83bb87e1a4904cfc761a1bd0e0d4920624d))
* **test:** 移除危险默认值并收敛测试工具 ([bb651cd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bb651cdd575694f02419449deee392c63cd08e1c))
* **web:** 保持异步请求链路标识 ([1e7c377](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1e7c377ccb15e7cd5cbbcde8fb664233805daac9))
* **web:** 接入响应增强并保留下游 MVC 定制能力 ([30c47c8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/30c47c88196d97d20b8d84faefa4e790b11b318d))
* **web:** 清理异步请求 MDC 上下文 ([4bd5cd0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4bd5cd00de729f847fa905b69d6cc003e92bd6f5))
* 修复发布产物契约与Dubbo异步追踪 ([1d5a2ba](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1d5a2ba3b1339c33bd0ca8c6c11099cd3167b1d5))


### 📝 Documentation

* **architecture:** 提交技术债修复约束同步 RFC ([6930084](https://github.com/Yggdrasil-Labs/mimir-boot/commit/69300844bfc004fb5a866d6c921bcfdfa59e02d0))
* **archive:** 归档 v2.2.0 版本文档 ([8015d14](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8015d14c24566b8e7549bb8fd9f16761e268900b))
* **governance:** 记录技术债 RFC 批准 ([fc0a4c4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fc0a4c4bb7d9a91e9d53cd8e113b45376c813f42))
* **log:** 校正环境日志输出说明 ([a1a7861](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a1a7861742be5884e8705f47b20f09647698e4a4))
* **tech-debt:** 发布技术债修复验收状态 ([9e459a7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9e459a7cb47ad31f7269aee6e58e6ce30fb316fe))
* **tech-debt:** 同步技术债修复与迁移说明 ([08229e1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/08229e137cf9e058276e1331673f41796b59c952))
* **tech-debt:** 完善 v2.2.1 技术债实施方案 ([78ee0d4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/78ee0d4a2f11cb09eda477abb8860b1634770f64))
* **tech-debt:** 完成技术债实施台账 ([f77bdbd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f77bdbd1c8f377efab9629e2a09e5042bb55acb5))
* **tech-debt:** 按代码复核修正技术债方案 ([0191830](https://github.com/Yggdrasil-Labs/mimir-boot/commit/019183093e58e88757967ad03d2c35aeaee17419))
* **tech-debt:** 登记高风险待修复项 ([020a736](https://github.com/Yggdrasil-Labs/mimir-boot/commit/020a7362fec513259c9937e9f0431217f7ce5459))
* **v2.2.1:** 初始化底座质量强化执行账本 ([89154df](https://github.com/Yggdrasil-Labs/mimir-boot/commit/89154dfc81982b0700b9f1a1aab9110ea61adfba))
* **v2.2.1:** 回填 Feign 实施证据 ([c79bc4f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c79bc4fe5de0504a1bef3c8d21fb1e86644b5b00))
* **v2.2.1:** 回填 Loggable 实施证据 ([4a8227c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4a8227c7e879c013b624faa8d963fa2cc69369f7))
* **v2.2.1:** 回填 Mapper 实施证据 ([2ed482f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2ed482fe60e6db0f9eb30db3a2b450db45b914d5))
* **v2.2.1:** 回填 MDC 实施证据 ([f45c347](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f45c34728a59c2fd62aed42de23d205d8596c43b))
* **v2.2.1:** 回填 RPC 实施证据 ([5adf4b9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5adf4b93b1e27019a7f35a32828ba9421c7f2066))
* **v2.2.1:** 回填分页实施证据 ([dccdcac](https://github.com/Yggdrasil-Labs/mimir-boot/commit/dccdcacf69e6a04c222f307e19fd4cf37ace18dc))
* **v2.2.1:** 回填终审补丁提交账本 ([9766238](https://github.com/Yggdrasil-Labs/mimir-boot/commit/976623831f34314eef51f6b20ed32bd6f1950a83))
* **v2.2.1:** 回填脱敏实施证据 ([0516620](https://github.com/Yggdrasil-Labs/mimir-boot/commit/051662037ba02cd41e88209cc4d7aa1baf7297ab))
* **v2.2.1:** 回填访问日志实施证据 ([6313d12](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6313d12d54cc6743cd9882f0852d5322936b431b))
* **v2.2.1:** 建立技术债修复方案 ([0733a1c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0733a1c069b5da0220a29fe1780f34f13f8fa0fe))
* **v2.2.1:** 新增底座质量强化实施计划 ([3596025](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3596025c80c446eb99d58a891163bdd0f2b202ae))
* **v2.2.1:** 补全 T9 提交账本 ([ff10dbb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ff10dbb07bbe91f842c525da2c35cf2a0c2b82be))
* **v2.2.1:** 记录底座质量强化最终复验 ([3356017](https://github.com/Yggdrasil-Labs/mimir-boot/commit/335601713edb485ab2b0e1616e28e08511ffabec))
* **v2.2.1:** 闭环底座质量强化证据 ([007de8e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/007de8e7e79203b870397188b33d14354809e638))


### ♻️ Code Refactoring

* **common:** 弃用无消费者的 Loggable ([9b646ff](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9b646ff07a12a2dccba1f54bc6d590a489e0280f))
* **quality:** 清理 Sonar 代码质量问题 ([f45df64](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f45df64fd49059d091119d6fbe5d224373ec2aa5))


### ✅ Tests

* **common:** 校验 Loggable 迁移文档承诺 ([2ad47e0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2ad47e0c02fe0431ad7dd54787fcc09b7d6420d4))
* **dubbo:** 补充异步追踪故障回归覆盖 ([1e9513b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1e9513b236d0e41ebd21045ab3075dff5c780da2))
* **exception:** 覆盖解析异常日志脱敏 ([2990d73](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2990d73227317a7d0d57aa11921ae7adfd13e75c))
* **mybatis:** 收敛 Mapper 探测器契约测试 ([0002261](https://github.com/Yggdrasil-Labs/mimir-boot/commit/00022617db9738d2aecfd5debe47ce6917866fde))
* **mybatis:** 适配动态 Mapper 发现 ([782c293](https://github.com/Yggdrasil-Labs/mimir-boot/commit/782c29356d45c87938e93e033242639bc7bba88e))
* **web:** 覆盖真实异步 MDC 重派发 ([31343b7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/31343b7fd4d70855de1b40441679c5b6fec5b551))
* 补强异步上下文与发布验证边界 ([4e428e6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4e428e6ab080775c2d7403230921ec5684c9729f))


### 🔨 Build System

* **bom:** 升级 Lombok 与 Protobuf ([2e546ca](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2e546cab4289d922bdf905fd79d349e60da234d3))
* **parent:** 升级 Maven 构建插件 ([789b878](https://github.com/Yggdrasil-Labs/mimir-boot/commit/789b878bda4c74b930e9fd66ff8962fc541668da))
* **release:** 修复发布制品继承与部署配置 ([8e602d8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8e602d89d259d6a096fb8c0e24314ad790cf239b))
* 修复签名默认值与依赖元数据 ([a5dba88](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a5dba884503a0381c8d02818729861f01ca28e00))


### 👷 Continuous Integration

* **release:** 接入发布消费者验收门禁 ([af1bf75](https://github.com/Yggdrasil-Labs/mimir-boot/commit/af1bf755d84a55da59e9738bc2fb716510f4acb8))
* **release:** 更新 GitHub 发布动作 ([11afb07](https://github.com/Yggdrasil-Labs/mimir-boot/commit/11afb07e632471cf4dee3b0c6555b474d689bed7))


### 🔧 Miscellaneous Chores

* bump version to 2.2.1-SNAPSHOT for next development cycle ([17610c9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/17610c965caa91bc823ecd2476523d6b37606994))
* **deps:** 升级 Springdoc OpenAPI 至 2.9.1 ([b0885b5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b0885b53d6bb65bb19d99e3e9608afd6368c85bd))
* **deps:** 升级基础依赖与构建工具 ([5a6a623](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5a6a62321fe8b1afae045bd3c4fa1d2d6909dda5))
* **tech-debt:** 收敛技术债收尾门禁 ([d3df82e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d3df82e153b22533eb964f16a30e49fffd6a652e))

## [2.2.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.1.1...v2.2.0) (2026-08-16)


### ✨ Features

* **exception:** 补齐 Spring 6 客户端异常映射 ([85ab48d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/85ab48d8e3bd8327fb8621ce90acbf059db925da))
* **rpc:** 提供默认 MDC 上下文传播 ([6e0b5e0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6e0b5e081d64fd735aaa8c518f1e7c4521d58811))


### 🐛 Bug Fixes

* **bom:** 修正使用示例的发布坐标 ([5ae63fa](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5ae63fa969f7a37878287c26561ac5dfa1a4e0d2))
* **build:** 纳入 Maven Wrapper 启动包 ([44f764e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/44f764e2db176c2e001aa3b6f1cc39ed195675cf))
* **ci:** 拒绝被跳过的集成测试 ([7d270ef](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7d270eff9002798d9dae5de2e39132bc51935be1))
* **ci:** 移除预检对 rg 的依赖 ([a08f2f0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a08f2f02b81634dac1beaca80cdbd7698a143296))
* **governance:** 收紧预检并清理一次性验收脚本 ([fb3dc6e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fb3dc6e0013a1edd40ef1612ffe4cb0c0c53cf67))
* **mybatis-processor:** 修复 MyBatis-Plus 服务代码生成 ([c760846](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c7608464c14c9b7cee1a5f7556ec6c68b7fbae41))
* **nacos:** 确保密文刷新先于配置重绑定 ([347b179](https://github.com/Yggdrasil-Labs/mimir-boot/commit/347b17931a07e0531ab94639857035c06c20bbcb))
* **release:** 修复 GitHub Packages 发布生命周期 ([2a74b31](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2a74b315632ec88af0f843a3d49601f4e8078ada))
* **release:** 修复发布补偿前置条件 ([d031e42](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d031e42fdc290ec731d465fd87623a97ef7fa0d3))
* **release:** 恢复 GPR 同会话发布 ([349d30f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/349d30f5ab8884e0572adab8802d03ecaefb1cd2))
* **rpc:** 修复 Sonar 可靠性告警 ([f28a6e0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f28a6e0562c99e6ce66f5dd9c157698f23edbe37))
* **rpc:** 区分同步与异步 Hook 生命周期 ([f99f3f0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f99f3f0dcb980830248d9d01faeec02533b1a94e))
* **rpc:** 统一失败关闭与最佳努力清理语义 ([1449d95](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1449d95863a84753eae448ac41ba5ee8b2f9c829))
* **rpc:** 补齐生命周期异常与并发验证 ([3ff1d16](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3ff1d168ebfd1a8b90050481f6d1cdc36e7d5fb8))
* **sonar:** 修复资源生命周期与命名告警 ([2644c22](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2644c225fa5e5df152c0d238091672291c686055))
* **starter:** 保留 Jackson 扩展并让用户 Bean 优先 ([6b7d7ec](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6b7d7ec736ab4d548b2dfb0dc85aa29ad65f4d57))
* **test:** 下游开放 JUnit Suite 并移除容器强依赖 ([76c6357](https://github.com/Yggdrasil-Labs/mimir-boot/commit/76c6357d080bb2d9843b09e26c2d1d697b7461d7))
* **web:** 收紧客户端 IP 信任并恢复 MDC 所有权 ([04beb2e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/04beb2ec0876fc9486847ed872721eea8b9266ce))


### 📝 Documentation

* **archive:** 归档 v2.1.0 和 v2.1.1 版本文档 ([f8f87a0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f8f87a079741f58a2a95444f3feefed5555a8f3c))
* **governance:** 修正治理完成度与验收边界 ([2195eda](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2195edab814b392d3a3f87fe0c2217a95f3b6211))
* **governance:** 同步 v2.1.2 治理验证结果 ([0b22d73](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0b22d73e3519fb00ded52967e8b1beff10022267))
* **governance:** 固化 v2.1.2 项目治理方案 ([766ae3b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/766ae3b35ef7de8127f1aeb26a1719b9cf97a23b))
* **governance:** 收口治理文档状态与发布坐标 ([0315b3f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0315b3f4184298dd11f277a320fe583c543c5e0a))
* **governance:** 更新 v2.1.2 版本文档和治理清单 ([c2551e6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c2551e6cb89afce635b833ce2d9935486ca2f605))
* **web:** 补充受控代理迁移边界 ([6302090](https://github.com/Yggdrasil-Labs/mimir-boot/commit/630209048350ec025e7d2291b09d674c90715212))


### 🔨 Build System

* **parent:** 启用集成测试门禁并统一 Boot 版本 ([43d491b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/43d491b614c2372665c30df526c7440e5aefab51))


### 👷 Continuous Integration

* **core:** 建立轻量同源预检并复用单次构建 ([c3949c5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c3949c596cc66e4ae64d83525a2a925a4472eeb4))
* **deps:** 将 spotless 与 Maven 发行版/Wrapper 纳入 maven-plugins 分组 ([0634d4c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0634d4c0c17cb88c4ad2807b5689260688a3eb83))
* **deps:** 更新 GitHub Actions 至 checkout v6.1.0、setup-java v5.7.0、markdownlint v24.2.0 ([cbf6e92](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cbf6e925504ac7a2504dd95ebc7859cca80ea0af))
* **release:** 合并发布前检并保留独立补偿 ([6c85cdc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6c85cdc8775ae19d21c6de791a0cc2e30279188e))
* **release:** 完善自动发布与失败补偿 ([5e6793a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5e6793a300d8416c2285d731f0f2e8743d1de503))


### 🔧 Miscellaneous Chores

* bump version to 2.1.2-SNAPSHOT for next development cycle ([06ea0e8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/06ea0e8d2cd81803906e0490dbbf373184e451c8))
* **deps:** 升级 BOM 中 fastjson2、springdoc 与 commons-collections4 ([090ca25](https://github.com/Yggdrasil-Labs/mimir-boot/commit/090ca256df84f8c49476e80b59476b4646b84bd1))
* **deps:** 升级 maven-wrapper 至 3.3.4 并采用 Maven 3.9.16 ([67b5836](https://github.com/Yggdrasil-Labs/mimir-boot/commit/67b5836621e388be6e334016e9254ddffcd54e2e))
* **deps:** 升级 spotless-maven-plugin 至 3.9.0 ([a17687a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a17687aa0afe16563cdcff3a3789a7319f929018))
* **governance:** 分组 Actions 更新并标注 BOM 支持等级 ([2c86334](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2c8633439523cd38181e28f6e47a706047a796b7))

## [2.1.1](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.1.0...v2.1.1) (2026-07-26)


### 🐛 Bug Fixes

* **dubbo:** 修复双端追踪上下文传播 ([6637e92](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6637e92a2e935e63f3bd7d0f7c5bb78cbdd241e8))
* **feign:** 保留客户端委托链路 ([2dd81f6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2dd81f6448b453f0138622ea44bacd8713a42790))
* **log:** 修复访问日志流式响应 ([1a2806c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1a2806cd2831b7f27824ce3e7090acdd3c66731c))
* **mybatis:** 加强 SQL 参数脱敏 ([63b1426](https://github.com/Yggdrasil-Labs/mimir-boot/commit/63b14267d1f0fc5b8f349536e52cb6c7353220ac))
* **mybatis:** 强制稳定字段加密密钥 ([8eb68d8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8eb68d888386e0c43352f653baac335f26f0e216))
* **nacos:** 加固配置认证解密 ([0ee8253](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0ee825393be36a773797838bda191151c0a6fe6c))
* **nacos:** 启动期解密 Nacos 配置 ([7e54514](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7e545149a1d8639cdaf67ebcdc47394e2ec7599d))
* **starters:** 修复 Dubbo 异步生命周期与文档漂移 ([ebbe764](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ebbe7644bf8ce13447f716aef23a414a36c76cfa))
* **starters:** 修复敏感日志与追踪空值问题 ([cfa1c4a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cfa1c4a44828a5a36f263511d64313d54184f0f0))
* **test:** 恢复 MimirBootTest 兼容属性 ([ba84427](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ba84427c1373210c8c8343baa9d5e40edf9814f4))
* **web:** 修复 Trace 边界并恢复旧配置 API ([d04e6bc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d04e6bc614df117c8859a413760996339db0eea8))
* **web:** 收紧 CORS 默认策略 ([5da69c1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5da69c183d10c13b59951b5ce7cea74bf902949c))


### 📝 Documentation

* **governance:** 刷新质量纪律与归档状态 ([5585306](https://github.com/Yggdrasil-Labs/mimir-boot/commit/55853062c1e74ff829e98884fefc296c8cd48c04))
* **review:** 同步已修复问题状态 ([ff0e509](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ff0e509317d992b1d957a76ceb657932d1cfa608))
* **review:** 完成能力复审清单收口 ([3e9b781](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3e9b781616326c3fde9700870f5fcbce492d0483))
* 同步安全边界和复审记录 ([ddbd8ff](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ddbd8ffa7a3150ad4b686b6cb65e3d5dd7243dac))


### ♻️ Code Refactoring

* **ci:** release workflow 重构 — 提取 composite action，消除安全反模式，更新文档 ([29a3780](https://github.com/Yggdrasil-Labs/mimir-boot/commit/29a3780b7f75487573239bb26b33ca25a65d2f0e))


### ✅ Tests

* **web:** 修复反射类型比较规则 ([12f2a02](https://github.com/Yggdrasil-Labs/mimir-boot/commit/12f2a02012b67b20a97cf77da7b2fe44d4d37b1e))


### 🔨 Build System

* **maven:** 收紧覆盖率并固化发布插件 ([cbe37a6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cbe37a6bf97b88e9c82b9a829203fd424f409c9c))


### 👷 Continuous Integration

* **deps:** bump actions/setup-java from 5.3.0 to 5.4.0 ([2662b88](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2662b8808a963855dfb47784f3119fb68d3a4904))
* **deps:** bump actions/setup-java from 5.4.0 to 5.6.0 ([d990171](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d990171b5a1866e797a7045271eb9846cba0d36a))
* **deps:** bump actions/setup-java from 5.4.0 to 5.6.0 ([bdc4cf2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bdc4cf2478071c25832adf99c019dff7da5560ac))
* **deps:** bump DavidAnson/markdownlint-cli2-action from 19.1.0 to 23.2.0 ([0fd2f61](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0fd2f61ee99cb3a9f87379a2fb6647e82fd40aa5))
* **deps:** bump DavidAnson/markdownlint-cli2-action from 23.2.0 to 24.1.0 ([d0e6a97](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d0e6a978217f98d4bb6eb45c7995a886a83e5a8b))
* **deps:** bump DavidAnson/markdownlint-cli2-action from 23.2.0 to 24.1.0 ([40cdc59](https://github.com/Yggdrasil-Labs/mimir-boot/commit/40cdc597e632e93b769a40497b38a0a5b6120a51))
* **deps:** bump softprops/action-gh-release from 3.0.1 to 3.0.2 ([aba55ce](https://github.com/Yggdrasil-Labs/mimir-boot/commit/aba55ceaa1fcd31c32853e9914a660b01026a14c))
* **deps:** bump softprops/action-gh-release from 3.0.1 to 3.0.2 ([8c203da](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8c203da408783549fa51cb81a01aa55c118e0af0))


### 🔧 Miscellaneous Chores

* bump version to 2.1.1-SNAPSHOT for next development cycle ([d72e46a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d72e46a4a6f01ccd274648f767cf2de2626bdb63))
* **deps-dev:** bump spring-boot-maven-plugin from 3.5.15 to 3.5.16 ([0814341](https://github.com/Yggdrasil-Labs/mimir-boot/commit/08143414b7244c959bfd85af789923085e3e847d))
* **deps:** bump cn.hutool:hutool-all from 5.8.46 to 5.8.47 in the utilities group ([8ac7047](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8ac7047a0bfec0b3123373ec0f6c76f0f88e3fd7))
* **deps:** bump cn.hutool:hutool-all in the utilities group ([aaf749e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/aaf749ed298c3314e1f0c3705700754b788a4687))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin ([fb826e5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fb826e552c6a5dd3c7783afb1f4bcf614246ebf1))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin from 3.7.0 to 3.8.0 ([edeb6d8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/edeb6d86dbb27109f961332754a82a96a2d85b5a))
* **deps:** bump org.codehaus.mojo:flatten-maven-plugin ([#277](https://github.com/Yggdrasil-Labs/mimir-boot/issues/277)) ([a3b38a9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a3b38a9f621f855261bc8cd50511f61fa9369726))
* **deps:** bump the database group across 1 directory with 2 updates ([#271](https://github.com/Yggdrasil-Labs/mimir-boot/issues/271)) ([460a880](https://github.com/Yggdrasil-Labs/mimir-boot/commit/460a88006709731c5acc2a1944cbb035f54fbecc))
* 添加 .worktrees/ 到 gitignore ([7a1405d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7a1405ddcbb86f13d552c0de09d6b6b10ad60409))

## [2.1.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.0.4...v2.1.0) (2026-06-28)


### ✨ Features

* **ci:** 添加 markdownlint 配置文件 ([2b16f67](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2b16f67a6329194bf87f03d40e83a0ba64387ecd))
* **exception:** 异常处理器支持响应格式适配 ([6fe0b10](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6fe0b1079e95ca73ba8463514a2ed88ff18543b7))


### 🐛 Bug Fixes

* **ci:** 修复 markdownlint-cli2-action SHA 引用无效 ([3f62332](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3f6233261a52b485abe43562d5a3f1c9af9acf7b))
* **ci:** 修复 SonarCloud 覆盖率上报，合并 build 为单步 verify，添加 markdownlint ([641b9b9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/641b9b9b1e712f0a2a45f7dc1b8a81f9471f2310))
* **nacos:** 修复 ConfigCryptoUtilsTest.testDecryptWithWrongKey 测试不稳定 ([c36ae93](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c36ae930902044154a29283f53ac534762f07779))
* **pom:** 引入test starter后，可以直接使用常用测试能力。close: [#226](https://github.com/Yggdrasil-Labs/mimir-boot/issues/226) ([20f033a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/20f033ad0267a5fc046bb1784a0aef28d99ff3d3))


### 📝 Documentation

* **common:** 补齐 ErrorCode 枚举 Javadoc ([5720240](https://github.com/Yggdrasil-Labs/mimir-boot/commit/57202405d362d2656b430f42f3a2482dbbd9c446))
* **init:** 按 docs-init skill 最佳实践重建文档体系 ([ec0861a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ec0861a01d289c7bdbb9e9f499aa389957fede32))
* **plan:** 新增 quality-refinement 迭代方案 ([dfb2d38](https://github.com/Yggdrasil-Labs/mimir-boot/commit/dfb2d382de0c707bc4374797d791e3bebf147d1e))
* 归档 exception-handler-adapter，清理技术债 ([fde926d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fde926d0f4223487b4b4c7760b936fb3c4e63560))
* 新增文档体系，包含 AGENTS、ARCHITECTURE、DESIGN、PLANS 等文件，重构文档结构以提升可导航性和可维护性 ([25e3563](https://github.com/Yggdrasil-Labs/mimir-boot/commit/25e3563905b50ab39e774a99a46a68856594e724))
* 清理 README 中不存在的规划模块，改为未来方向段落 ([f9fa42e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f9fa42ec0adbfde69480ab05eb69f17dd6931138))
* 精简根 README 特性展示段，去重代码示例 ([a6988c0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a6988c0923eb93b3a221eec84498db701a627011))


### ✅ Tests

* **exception:** 补齐 MimirExceptionHandler fallback 和 null-safe 分支覆盖 ([7728000](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7728000721f6c519fb8e3107148ae27e56f8c433))
* **web,exception:** 补充 AutoConfiguration 集成测试 ([497954c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/497954c850b9710a36ae0127e31ca7fd1aac7e1e))
* **web,exception:** 补齐 AutoConfiguration 集成测试覆盖 ([9635615](https://github.com/Yggdrasil-Labs/mimir-boot/commit/963561586ae07eda42f779d9055cb1136bfdac01))


### 👷 Continuous Integration

* **deps:** bump actions/checkout from 6.0.2 to 7.0.0 ([b00af14](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b00af14dc710939d96b11e48c890e5f74a1ff848))
* **deps:** bump actions/checkout from 6.0.2 to 7.0.0 ([60d7dcf](https://github.com/Yggdrasil-Labs/mimir-boot/commit/60d7dcf065e27679baf40d9a70f04a7cf206f319))
* **deps:** bump actions/github-script from 8.0.0 to 9.0.0 ([5b1de62](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5b1de62ea7329ca03dc696bd627c5631e39c577a))
* **deps:** bump actions/setup-java from 5.2.0 to 5.3.0 ([5aabb21](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5aabb2108541cf01210ee8c9af3ed49633b8b69d))
* **deps:** bump actions/setup-java from 5.2.0 to 5.3.0 ([351c67c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/351c67ce955d23bea76c99a5138cb2502340a3d4))
* **deps:** bump actions/upload-artifact from 6.0.0 to 7.0.0 ([5fdf19c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5fdf19c54501e4e80b1e62f8446a4d4a6890a7e5))
* **deps:** bump actions/upload-artifact from 7.0.0 to 7.0.1 ([b3cd6bf](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b3cd6bfdb09a632a552e1edcd52abd03a62782f0))
* **deps:** bump googleapis/release-please-action from 4.4.0 to 4.4.1 ([67c277f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/67c277f05f419a3b9c96669c10c6691f59042a13))
* **deps:** bump googleapis/release-please-action from 4.4.1 to 5.0.0 ([c6dc9a3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c6dc9a3db6b03a668f37ebeccb95530f994e7862))
* **deps:** bump softprops/action-gh-release from 1 to 3 ([954248b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/954248bb3979f66a78ff2b0ba323f05d4cf20252))
* **deps:** bump softprops/action-gh-release from 3.0.0 to 3.0.1 ([3219168](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3219168192ebd33fdd26b9b6d83e1a4b42338d2e))
* **deps:** bump softprops/action-gh-release from 3.0.0 to 3.0.1 ([d465ffe](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d465ffe32aba19a23adcb016d16b16b9769a1566))
* **deps:** 优化 dependabot 规则，阻止不兼容的 major/minor 升级 ([ba07745](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ba07745cf7430740ea7c824f9481fa853497b01b))


### 🔧 Miscellaneous Chores

* bump version to 2.0.5-SNAPSHOT for next development cycle ([dbe8f50](https://github.com/Yggdrasil-Labs/mimir-boot/commit/dbe8f50febc144f55af2029d3197e25b6047eaae))
* **ci:** 统一 workflow action 版本注释 ([8b6b569](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8b6b569f33c8a88cc1d7903dd463f431e4ae2144))
* **deps-dev:** bump org.springframework.boot:spring-boot-maven-plugin ([4590954](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4590954004cd67775123a952367757b39af21743))
* **deps-dev:** bump org.springframework.boot:spring-boot-maven-plugin from 3.5.7 to 3.5.15 in the maven-plugins group ([de370b4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/de370b4f38b694814aaccddce25130aa8057e99b))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin ([fd7e736](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fd7e736ff996e83889c606865b7201a606e9c8cc))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin ([c247705](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c24770597b148e06388db0cb46aa3c18f317f773))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin ([33b543e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/33b543e5e52fdb5db40323a1bec08cd14aad8672))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin from 3.5.1 to 3.7.0 ([33363be](https://github.com/Yggdrasil-Labs/mimir-boot/commit/33363be874826cbfc1441a9baee4804e447cf6f4))
* **deps:** bump com.google.guava:guava from 33.5.0-jre to 33.6.0-jre ([4928729](https://github.com/Yggdrasil-Labs/mimir-boot/commit/492872903f3e97ab07bd58de3a75982dec251756))
* **deps:** bump com.google.protobuf:protobuf-java ([39e070a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/39e070ab6d73e675e23c71a8cea2da652cca5531))
* **deps:** bump com.google.protobuf:protobuf-java ([e1007fe](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e1007fe80891b7b8ec28b9b706996d55a6dae660))
* **deps:** bump com.google.protobuf:protobuf-java from 4.34.1 to 4.35.1 ([8596394](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8596394b8fa0c5dd847a7894531beab57fb3914a))
* **deps:** bump com.itextpdf:itext-core from 8.0.2 to 8.0.5 ([775eb62](https://github.com/Yggdrasil-Labs/mimir-boot/commit/775eb6210a88ac546cbf720f8574fd5ec6a36be9))
* **deps:** bump com.itextpdf:itext-core from 8.0.2 to 8.0.5 ([d227692](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d22769263036dc17dd418f99ed56df1ca4a70a50))
* **deps:** bump com.squareup.okhttp3:okhttp from 5.3.2 to 5.4.0 ([37d6f9c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/37d6f9cb1767a90e5e78e4f1d0aee36b0e33c9de))
* **deps:** bump com.squareup.okhttp3:okhttp from 5.3.2 to 5.4.0 ([1d5ac3b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1d5ac3be3294695e860be0b89ce49c40e9159004))
* **deps:** bump com.xuxueli:xxl-job-core from 3.4.0 to 3.4.2 in the scheduling group ([9ddbcfe](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9ddbcfe7765dfa4e46cf3560dbac24c5e3043be9))
* **deps:** bump com.xuxueli:xxl-job-core in the scheduling group ([837a6a4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/837a6a423772eec0bb8b1d718f76e2a6c6c3ac94))
* **deps:** bump com.xuxueli:xxl-job-core in the scheduling group ([fc4a385](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fc4a3855d21f0abd0272387e7dc6fb130e83acbf))
* **deps:** bump org.projectlombok:lombok in the utilities group ([648ccdd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/648ccdd9dcaa1a651e0cc003597a89bd4cddfe27))
* **deps:** bump org.sonarsource.scanner.maven:sonar-maven-plugin ([e27a109](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e27a1093580357f4ed4f0d7e53133cc3821c5aa4))
* **deps:** bump org.sonatype.central:central-publishing-maven-plugin ([04a1b90](https://github.com/Yggdrasil-Labs/mimir-boot/commit/04a1b90b3ce168b06d8bb9da20dd026ebc0a3c76))
* **deps:** bump org.sonatype.central:central-publishing-maven-plugin from 0.10.0 to 0.11.0 ([7bc0e00](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7bc0e002b47b22acf1c722dbe716b2c3d313ccad))
* **deps:** bump org.springdoc:springdoc-openapi-starter-webmvc-ui ([8c34357](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8c34357889c413dede81a49b5d900945494aeeee))
* **deps:** bump org.springdoc:springdoc-openapi-starter-webmvc-ui from 2.8.13 to 2.8.17 ([31c9aae](https://github.com/Yggdrasil-Labs/mimir-boot/commit/31c9aae47e441163d42140d38d6f9adae5f7be84))
* **deps:** bump slf4j.version from 2.0.17 to 2.0.18 ([ad5b0c9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ad5b0c91fa466ba78ca710a37fff657aebe51913))
* **deps:** bump slf4j.version from 2.0.17 to 2.0.18 ([cd764ea](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cd764ea0d6761cf168891ddbdae67dac40e64845))
* **deps:** bump the caching group with 2 updates ([e443ab5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e443ab5bdcc47fe6d16be3ff9beb01bf37b410b4))
* **deps:** bump the caching group with 2 updates ([5817a96](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5817a9644a563a89edd07111004c88f3db76211c))
* **deps:** bump the maven-plugins group across 1 directory with 6 updates ([06abdcb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/06abdcb89643f3e01719088eac0fc9f44a32be61))
* **deps:** bump the maven-plugins group across 1 directory with 6 updates ([7989cc1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7989cc16ab695bb5e25836506c67d21f5a81b1ca))
* **deps:** bump the utilities group across 1 directory with 2 updates ([34e013e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/34e013e128bbc27b13398f5159128fbd7fbc0a8e))
* **deps:** bump the utilities group across 1 directory with 2 updates ([fbd59b9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/fbd59b98548a49adae89977eeb1aa84ceacabc21))


### 💄 Code Style

* **docs:** 修复全项目 markdown lint 错误并配置 markdownlint-cli2 ([3273c8b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3273c8b4e59e0c5f311b136bc40781bc1f221973))

## [2.0.4](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.0.3...v2.0.4) (2026-03-23)


### ✅ Tests

* **IpUtils:** 为标头方法添加空值和奇数长度检查 ([4a92fec](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4a92fec5d0f19f2c3fe4eeb9058c3135ab293963))


### 👷 Continuous Integration

* **deps:** bump actions/checkout from 6.0.1 to 6.0.2 ([2e9483b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2e9483b6f20b93b36b98f3db71208f5113d2b721))
* **deps:** bump actions/setup-java from 5.1.0 to 5.2.0 ([98a9c30](https://github.com/Yggdrasil-Labs/mimir-boot/commit/98a9c302be6e53da284f59d4617aa4bad954f769))
* **release:** 允许手动触发release时也会执行update-dev-version ([9cac6f8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9cac6f8fa6ea49eba6edddb9d00ee69ddbd88bba))
* **release:** 将包目标添加到 Maven 部署命令以确保在部署之前构建 JAR ([3776fce](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3776fce04429c9fbe15e581e6dd37c7648944343))
* **release:** 更新 Maven 命令以使用 -Dmaven.test.skip=true 跳过测试 ([9925031](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9925031f03cb872642ef98db38ce2736c8dfcae6))


### 🔧 Miscellaneous Chores

* **deps:** bump com.alibaba.fastjson2:fastjson2 in the utilities group ([90e7ebb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/90e7ebb54cb0b9eda38c836a62567a432394071e))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin ([4339fb9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4339fb93eac9543864e26b4c97b81f4f8078d9f1))
* **deps:** bump com.google.protobuf:protobuf-java ([00e7062](https://github.com/Yggdrasil-Labs/mimir-boot/commit/00e70629096f60eef899ec4aa81b1f501d9042b9))
* **deps:** bump com.google.protobuf:protobuf-java ([cc9754f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cc9754ff5ed122df4095b3bbc335ac9baf04d604))
* **deps:** bump org.apache.maven.plugins:maven-compiler-plugin ([abb0957](https://github.com/Yggdrasil-Labs/mimir-boot/commit/abb0957c86babc168e6bff9e17d31371dbc38d17))
* **deps:** bump the maven-plugins group across 1 directory with 3 updates ([9437da9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9437da962a0e8cb4e6d0663cd8898abf0d1b2bb0))
* **deps:** bump the utilities group with 2 updates ([27fe840](https://github.com/Yggdrasil-Labs/mimir-boot/commit/27fe8406b7a3fc50c736add16222e46fc3081b58))
* **pom:** 优化Maven配置，继承parent的子项目默认不发布到Maven Central ([612d1c2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/612d1c200fd5056882bc153cba9ff0528ea59cb8))

## [2.0.3](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.0.2...v2.0.3) (2026-01-25)


### 👷 Continuous Integration

* **release:** skip GPG signing during verification and improve key import logging ([18e9711](https://github.com/Yggdrasil-Labs/mimir-boot/commit/18e9711ef4c3f92c34d571ff2de7db5d0f066881))
* **release:** 工作流支持手动执行发布 ([0dd2543](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0dd25439f6521047582aae6a5598a8ff86f235b6))
* **release:** 手动发布时使用对应tag版本代码发布 ([91b8553](https://github.com/Yggdrasil-Labs/mimir-boot/commit/91b8553dd28cd12cd4d969fc3af72cf7c21ad2cc))
* **release:** 更改验证步骤以使用包以避免 GPG 签名 ([8d2a70f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8d2a70f8efbdbe7d36a28e2fc7855fe291a84c5c))


### 🔧 Miscellaneous Chores

* 使parent默认不发布，避免其他项目继承时会尝试发布到Maven Central ([7dd8fff](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7dd8fffd7316dc8ee87b94b0e49c74e9bdc5108d))
* 修改工作流顺序；修改版号 ([4ff3a54](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4ff3a54938cd3fb591be4359fd9674c7b68d8c4d))

## [2.0.2](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.0.1...v2.0.2) (2026-01-24)


### 🔧 Miscellaneous Chores

* add CI profile to skip GPG signing in CI/CD environment ([e27d3d7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e27d3d7a95265178e62b55e5f74dc6e88dee365c))
* add project URLs to POM files and configure distribution management for Maven Central ([53f154a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/53f154a5541ce31805ab720533793ebe95f5a3e9))
* bump version to 2.0.2-SNAPSHOT for next development cycle ([a6dd244](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a6dd2442cb60cc10d9e17aec54212b29136f24aa))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin ([d5a6dae](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d5a6dae8ddc0c2e440deb3d6b109e2c334ad58eb))
* **deps:** bump the maven-plugins group with 4 updates ([d813c29](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d813c29af8a0d50cb93b2c5f1eb5e8725b500308))
* enhance CI configuration to ensure GPG signing is skipped during artifact verification ([80069bc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/80069bc0bea09abc24edc285aaaba2c64780eb09))
* update Maven configuration for Central publishing and add source/javadoc plugins ([3be7290](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3be72904d8f63c8b371011545988ef7c182d3e18))
* 优化通过CI发布到Maven的工作流 ([c127237](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c12723753d847447da937a54529615f7cf981303))
* 移除不必要的仓库设置，如果有需要，应该通过setting.xml设置 ([b5a9ec4](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b5a9ec4fd483543bd8351bdcc89fc5dd6b94bb82))

## [2.0.1](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v2.0.0...v2.0.1) (2026-01-20)


### 🐛 Bug Fixes

* Avoid expanding secrets in a run block. ([94d7cda](https://github.com/Yggdrasil-Labs/mimir-boot/commit/94d7cda551cf72b83c9291e6d9b9be050bf125ae))


### 🔧 Miscellaneous Chores

* bump version to 2.0.1-SNAPSHOT for next development cycle ([1b47530](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1b47530a1a4f4f4417f473e16faf01ea32c3cf11))
* 支持发布到Maven central ([9374793](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9374793303728c623e79e2d0b7bb477414c5871f))
* 配置 Maven GPG 插件以默认跳过签名 ([7f4423c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7f4423cea1705dd65baca2677fd23a5314f0a7f0))

## [2.0.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v1.6.0...v2.0.0) (2026-01-17)


### ⚠ BREAKING CHANGES

* **build:** 所有 Maven 模块的 groupId 从 com.yggdrasil.labs 变更为 io.github.yggdrasil-labs。使用旧 groupId 的项目需要更新依赖引用。已发布的版本保留旧 groupId，新版本使用新 groupId。

### 🔧 Miscellaneous Chores

* **build:** 变更 Maven groupId 为 io.github.yggdrasil-labs ([db8ee4f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/db8ee4fde6f6c09379cb496190f127ad6acb5bd8))
* bump version to 1.6.1-SNAPSHOT for next development cycle ([14225af](https://github.com/Yggdrasil-Labs/mimir-boot/commit/14225af1ab43c26579d758f71bda15a90a03777f))
* **deps:** 部分依赖升级 ([aa3bbc6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/aa3bbc6b41fee4726908ad9b57798a5ae0816ba5))

## [1.6.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v1.5.0...v1.6.0) (2025-12-27)


### ✨ Features

* 新增 RPC治理模块 ([251dd38](https://github.com/Yggdrasil-Labs/mimir-boot/commit/251dd38bac6cca305a215346e9c99e42cb3c284b))


### 🐛 Bug Fixes

* 使用动词原形而不是过去式 ([b82dc0b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b82dc0b72533c5d8fe119bb039f868984a41126c))
* 修复sonar cloud issue ([cf7fc2d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cf7fc2daf827075be9853d4dfea66f9d98ba11a3))


### ✅ Tests

* 补充dubbo、feign模块单元测试 ([445605a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/445605a126080358b9469c1487a7e79843fe47e6))
* 补充dubbo、feign模块单元测试 ([ad7c831](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ad7c831434ef0bc2849b5ec412babb8a592390b6))
* 补充rpc-core模块单元测试 ([0597625](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0597625d2535ed6314eeb6237222def26864d128))
* 降低单元测试覆盖率指标到60% ([aec4b68](https://github.com/Yggdrasil-Labs/mimir-boot/commit/aec4b68b01503097346790c939aaab94c7ee5f94))


### 🔧 Miscellaneous Chores

* bump version to 1.5.1-SNAPSHOT for next development cycle ([6cf8623](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6cf8623c3f76ca43449b9ddeeed688101cd531c1))

## [1.5.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v1.4.2...v1.5.0) (2025-12-20)


### ✨ Features

* 加密功能默认关闭，支持参数控制显示开启 ([f07a48d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f07a48de851a2025b734626854cbdd98f68c0bf4))


### 🐛 Bug Fixes

* spotless apply应该在maven的process-sources阶段 ([85020be](https://github.com/Yggdrasil-Labs/mimir-boot/commit/85020bef008461f556a2df68159094f34b779264))
* SQL日志打印的参数是密文 ([4f84584](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4f8458459cf70a20cc8bc4dd4d8c3653d5d2576e))


### 🔧 Miscellaneous Chores

* bump version to 1.4.3-SNAPSHOT for next development cycle ([11af2c5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/11af2c5f1a95df2ffc380634d24d42d43f48796e))
* **deps:** bump the testing group with 4 updates ([4041d6c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4041d6c6d8ab88847ca2320061097dff772dfa96))
* 调整log配置文件 ([2804a32](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2804a32df72608f5b9737dae09bf8131f04a3f1b))

## [1.4.2](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v1.4.1...v1.4.2) (2025-12-15)


### 🐛 Bug Fixes

* 修改access.log慢接口为3000ms ([504d8a0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/504d8a0550d3580ba5727a6a749bcaa0fa826bb1))
* 修改在mask复杂对象时堆栈溢出的问题 ([6b209ce](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6b209ce1344020536e22646c7db2791f749ea73e))
* 取消自动注册为全局处理器，只有显式使用才行 ([aa03d2d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/aa03d2d6ecd7126fd00be195e0fb7cf58438bc8e))
* 复杂对象导致堆栈溢出的问题 ([1582782](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1582782aa9b9ba47176140e0db8bbc5c4de1c296))


### ♻️ Code Refactoring

* 调整日志级别为DEBUG ([b51b16d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b51b16d539bc743a63e546e6fa06af10d032eb87))


### 👷 Continuous Integration

* **deps:** bump actions/upload-artifact from 5.0.0 to 6.0.0 ([ed9228a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ed9228afd292fd4ff1f68de9210e1528499b6686))
* **deps:** bump googleapis/release-please-action from 4.2.0 to 4.4.0 ([297d496](https://github.com/Yggdrasil-Labs/mimir-boot/commit/297d496d81386fa0a8df37347e568ededf5b8e26))
* 修改判断逻辑，避免误升级 ([8cb695e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8cb695e3e76d73f2516cf75a3471a9fb031f14b7))


### 🔧 Miscellaneous Chores

* bump version to 1.4.2-SNAPSHOT for next development cycle ([c01abcb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c01abcbf87d0ef31d0b2a985bf5c0a02757e3a6c))

## [1.4.1](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v1.4.0...v1.4.1) (2025-12-14)


### 👷 Continuous Integration

* 补充发布到GitHub Packages ([2ce2b6e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2ce2b6e82e3231619b67cbbd491a922ddb2285bf))


### 🔧 Miscellaneous Chores

* bump version to 1.4.1-SNAPSHOT for next development cycle ([c91ea96](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c91ea96ab7fbfcb356a1598c351c6b9849d62ada))

## [1.4.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/v1.3.0...v1.4.0) (2025-12-14)


### ✨ Features

* access.log支持指定路径不记录访问日志，减少日志杂音 ([7b4d8a9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7b4d8a9cbec4a7b4e1d8ff61da1ed1d528ed888e))
* 默认mybatis使用slf4j，不使用StdOutImpl ([194095c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/194095c47f7cbf1c0858122a4ad6cf89e97cad20))


### 👷 Continuous Integration

* 🐛 Bug: 优化Release与Release Please工作流 ([cb80936](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cb80936b20538a2ea888f4d20f9d0ac816554dc6)), closes [#160](https://github.com/Yggdrasil-Labs/mimir-boot/issues/160)


### 🔧 Miscellaneous Chores

* 更新开发版本号 ([42384d3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/42384d35ac79ede082a64eb22b3d2362810c0faa))

## [1.3.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/mimir-boot-v1.2.1...mimir-boot-v1.3.0) (2025-12-13)


### ✨ Features

* 增加校验依赖 ([8a5a110](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8a5a110ad7cd7cb1def8f107e8ce90ce2fadce47))


### 🐛 Bug Fixes

* 修复access.log不打印的问题 ([36a26cb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/36a26cb5ec9109e03ae9c908816329219448b3c9))
* 修复sql json不生效的问题 ([e31e17a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e31e17a41813ec36e27637f7e92cfee966b439b4))


### ♻️ Code Refactoring

* 使用lambda表达式 ([e84c444](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e84c4449dda786ab3d8ad8c1316f2d73bf80f12f))


### 👷 Continuous Integration

* **deps:** bump actions/github-script from 7.1.0 to 8.0.0 ([4e4b132](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4e4b13266e3dcc191cbf7b78f23e5e53287bc846))
* **deps:** bump actions/setup-java from 4.8.0 to 5.1.0 ([6d4c1b6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6d4c1b697c3812096cd94974c60e7c6c68465a70))
* **deps:** bump actions/upload-artifact from 4.6.2 to 5.0.0 ([94c4478](https://github.com/Yggdrasil-Labs/mimir-boot/commit/94c4478ab904a912b2b7d631db5b67750f1e8b64))
* **release:** ✨ Feature: Release note 的标题增加图标 ([cf726d1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cf726d1ef7e48dc655b985048bb61f47188684bb)), closes [#155](https://github.com/Yggdrasil-Labs/mimir-boot/issues/155)
* **release:** 合并更新dev version 与 更新bootstrap-sha 到同一个任务 ([c626631](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c6266311f4795a8335153443dd7be68a391ad6e7))
* 删掉没用的配置 ([893ffe7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/893ffe7c5731b33dbe4aa9e34915019b4aa5db52))
* 解决工作流的安全告警 ([8cd3ad2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8cd3ad213c555b403cf7e0a0d719e59d562041a1))
* 解决工作流的安全告警 ([02b32d7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/02b32d7c96a3d084be10ae048b0213374330bb56))
* 解决工作流的安全告警 ([b23955a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b23955a6f65efd2d9581ef42085254b998931d84))
* 解决工作流的安全告警 ([9ed224c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9ed224cbed21f98cdf38ee1922d8f3c2e3dadef2))
* 解决工作流的安全告警 ([334b6c9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/334b6c9e29c3c7b435175e94d5def54dce9c573a))
* 解决工作流的安全告警 ([ade07f7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ade07f71efda75e960aff45ad4a22191833e1c2f))


### 🔧 Miscellaneous Chores

* **deps:** bump cn.hutool:hutool-all in the utilities group ([5db1486](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5db1486af645e161bbfa22d58e81423b9e078589))
* **deps:** bump com.google.protobuf:protobuf-java ([87a462c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/87a462c83f36b15355bfc4bc31ba4201cab5f124))
* **deps:** bump com.xuxueli:xxl-job-core in the scheduling group ([56be46e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/56be46e3d0ce741ca9648e4fbc83fc196d8e01fe))
* **deps:** bump org.apache.poi:poi from 5.5.0 to 5.5.1 ([cea5928](https://github.com/Yggdrasil-Labs/mimir-boot/commit/cea5928dc1a8bfba251102ec884c2f0a3800243d))
* **deps:** bump org.sonarsource.scanner.maven:sonar-maven-plugin ([75f1e9e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/75f1e9eaa14c743f52795df5d5cef76e3b114ed5))
* **deps:** bump the database group with 2 updates ([3546a68](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3546a68b22cf9100fdc2eadf7d4f9ba23135b2f0))
* update bootstrap-sha to 03b5cc5 after release ([4d7afb2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4d7afb28cbe84c3656e83fc350102e1d3169c1b6))
* 编译时格式化，统一使用AOSP风格 ([d4a83d2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/d4a83d29c96fb0b04d5c19cc56b5d5751c961ef7))

## [1.2.1](https://github.com/Yggdrasil-Labs/mimir-boot/compare/mimir-boot-v1.2.0...mimir-boot-v1.2.1) (2025-11-29)


### Bug Fixes

* 修复未加载分页插件问题 ([f84df1c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f84df1cb56764d0cc28db572899ded69112f10d4))
* 加载顺序问题导致MybatisPlusAutoConfiguration未能正确加载；修复部分配置前缀错误 ([f842b17](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f842b17df20df148c31dcc33c50f8188910cccb5))


### Documentation

* 增加dubbo、feign相关的模块规划 ([8f0c255](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8f0c255f2a4a55cefd7a97eb603159f8a1e28e21))
* 更换徽章 ([814ee77](https://github.com/Yggdrasil-Labs/mimir-boot/commit/814ee77ca87c61dfe51c965410bd37d5a212c06e))


### Tests

* 补充New Code 单元测试 ([f347a6a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f347a6a00051863d2efe69b11fe9f96d68cb1eb0))
* 补充New Code 单元测试 ([473328f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/473328fb23ccbd639f55aa7707a4464d8fc308e2))


### Continuous Integration

* **ci:** 不让sonarcloud检查覆盖率 ([a08e59c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a08e59ca804b9002c6916e492c85c7af69e1addd))
* **ci:** 修复流水线报错 No plugin found for prefix 'sonar' ([947581a](https://github.com/Yggdrasil-Labs/mimir-boot/commit/947581a08b3c7a6bb72bd59a796ad8f49327b8b3))
* **ci:** 在根模块中添加sonar插件 ([6d91f72](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6d91f72d7105db7eb734c21d1bc3051bc91521b1))
* **ci:** 流水线问题修复 ([bbe2dbc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/bbe2dbc8af5dccc177da1bbb751f9085dc3f808e))
* **ci:** 流水线问题修复 ([8a07e99](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8a07e993b5b6f2790b5ea408516911315a2725a7))
* **ci:** 添加 JaCoCo 覆盖率报告路径配置 ([c481f0b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c481f0bc3abce7fcab42bfdde32c84ebc15e815b))
* **ci:** 添加 JaCoCo 覆盖率报告路径配置 ([ee691af](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ee691af3a180b99ee0e5b91475e598e4a91472d8))
* **dependabot:** eviewers 和 assignees 都设置为 YoungerYang-Y ([818ce9b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/818ce9bb7b2c7bf9ebd3b2ef18b78f1dd62c77f8))
* **deps:** bump actions/checkout from 5 to 6 ([b721da2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b721da2308d260b4f6facf6e67b01ae67af905b4))
* 自动发布后自动更新bootstrap-sha指向最新的版本hash ([f213f76](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f213f76c6542e511ce3aed6a3fa867bcdca5214a))


### Miscellaneous Chores

* bump version to 1.2.1-SNAPSHOT for next development cycle ([a508c54](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a508c5402d4309b6eab9de390f48175dbd27e9c8))
* **deps:** bump com.xuxueli:xxl-job-core in the scheduling group ([b8de5d8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b8de5d8c0c1dba2c53f1f6596b5dbf47d5aa685b))
* **deps:** bump org.codehaus.mojo:versions-maven-plugin ([6c8a71b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6c8a71bfdc035b8169b42acecc1287910984de04))
* **deps:** bump org.sonarsource.scanner.maven:sonar-maven-plugin ([940b890](https://github.com/Yggdrasil-Labs/mimir-boot/commit/940b890519fc41da53f00973c9ae786e9c9fdf7c))
* update .gitignore to include AI-related directories ([ea81f6c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ea81f6c11c77cd8b05feb81af32b09343ee98a82))

## [1.2.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/mimir-boot-v1.1.0...mimir-boot-v1.2.0) (2025-11-22)


### Features

* starter-test模块的能力增强 ([9a174ec](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9a174ecbd4a66adcb342bb7411d2f0b740b01387))
* 增加starter-test，提供统一的测试依赖管理、测试基类、测试工具 ([4e5c513](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4e5c5131ab4cffeb28d45f1e2390a7c08ccacb3f))
* 如果实体类是包含DO后缀的，Mapper、Service的名字要去除DO ([3b036fc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3b036fc7a1db98c443b0ddf604335d156bd3ef3c))
* 支持默认扫描com.yggdrasil.labs.**.mapper包下的Mapper ([09e93f3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/09e93f3fce6712ad80f2db4a6612da7b9fbcfbee))
* 生成的Mapper加上@Mapper注解，非com.yggdrasil.labs.**.mapper目录也能自动扫描 ([c2d1780](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c2d1780205e149cfc892ddcdb8023a3322647ec2))
* 默认扫描包 com.yggdrasil.labs.**.mapper ([96304b0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/96304b05341e1f0a89435cead4ff5189ebb6013f))


### Bug Fixes

* Sonar找不到单元测试报告 ([7ccbbb8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7ccbbb8fca5a2353d9a263f70114eaa6ce6cffe2))
* Sonar找不到单元测试报告 ([1b67c5b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1b67c5b9d7608df031f477a651feac374fa6f3ef))
* Springboot 3.X 应该使用mybatis-plus-spring-boot3-starter ([c0d1cda](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c0d1cda203a346b6aa684716b7aed9e5a6f3df35))
* 压缩日志统一放在“年-月”目录下归档 ([e7e8de8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e7e8de818cd7a0668559962e7f4bbdd3bc4c70ea))
* 统一参数前缀为mimir.boot ([1073b25](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1073b2546d0ba6768c6d083fe1f56155d812184c))


### Documentation

* 给每个模块完善README ([aeba7a8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/aeba7a8e7cb792b6743e3ee204ba2fcf332d3a8c))
* 给每个模块补充description ([4896bad](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4896bad7969f2a691a4c60e1485511f9eb94b184))
* 给每个模块补充description ([786057e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/786057e2b58f530bb50e7d1004aab55f03caced1))
* 补充mimir-boot-parent的README ([9c3a65d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9c3a65d9681f77fc7e1935ee2b6113a5f4155585))


### Code Refactoring

* 仅用于测试，忽略这些问题 ([825d0a0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/825d0a028180515ae09e0285de89548f2bf0019e))
* 关闭automaticAnalysis ([328dc45](https://github.com/Yggdrasil-Labs/mimir-boot/commit/328dc45e0adf1257e999b9d309ebd24c0498ec26))
* 开启ci automaticAnalysis ([2634f7c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2634f7cbfad2e12287673a86be4a140950af7f7b))


### Tests

* exception模块基于mimir-boot-starter-test改造单元测试 ([f094f9c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f094f9c94ce579a431ce0cee6bb58bb8d2daaebd))
* log模块基于mimir-boot-starter-test改造单元测试 ([da405a5](https://github.com/Yggdrasil-Labs/mimir-boot/commit/da405a583176335ded0fb6e53f27683af445e56d))
* mybatis-processor模块基于mimir-boot-starter-test改造单元测试 ([5404f00](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5404f00bd8f1052616fe040c20a4bf1ac4cd04de))
* mybatis模块基于mimir-boot-starter-test改造单元测试 ([ada6490](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ada6490ab047fb334046027d710274949299f020))
* nacos模块基于mimir-boot-starter-test改造单元测试 ([92ed1fd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/92ed1fdba09cf7c319db86a6feb3f8f5caf9b1c9))
* nacos模块基于mimir-boot-starter-test改造单元测试 ([893a1fd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/893a1fdf8860b1dc9625e707e3cd1fa7ec5eb519))
* starter-test补充单元测试 ([5d98f64](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5d98f64b1a65f69abf1ce070f405ad17107b02e2))
* web模块基于mimir-boot-starter-test改造单元测试 ([b85832f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b85832f39008d7fabe1d59cdde36714a61c15a18))


### Continuous Integration

* bootstrap-sha 指向第一个提交 ([b8fd87c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b8fd87c75829bb08ffb6377f07654682bf175365))
* **ci:** refactor ci action ([9e9c28d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9e9c28d4602eb127949f4a716293400407456ea4))
* **ci:** sonar 关闭ci的自动分析 ([0a30ffb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0a30ffbf65602c19a790a1f67f4c4b7e4c49a3f8))
* **ci:** sonar 启用自动分析 ([b2aed27](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b2aed27ae797d317bdefe360166209748b9577e7))
* **ci:** sonar 问题修复 ([079efbb](https://github.com/Yggdrasil-Labs/mimir-boot/commit/079efbb46145b9c2e22bb4106ba060cf0b988d07))
* **ci:** SonarQube Maven插件自动发现测试报告 ([7b3c73c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7b3c73c97a644988f4d8888acb48664b6b28ef15))
* **ci:** 参考官方demo，简化sonar analyze ([394f4f9](https://github.com/Yggdrasil-Labs/mimir-boot/commit/394f4f943919cf4a65134fafe58ed9b6e573b2da))
* **ci:** 普通PR才进行质量检查 ([69b780e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/69b780e0b8e4543c6a882e43d68270b8de47487f))
* **create-tag:** 创建Tag时优先从.release-please-manifest.json中提取版本号 ([5957c50](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5957c505cf62930cd9fe2e43ea0700b9e4b2f2bb))
* **dependabot:** 每周六进行依赖更新扫描 ([744b9c2](https://github.com/Yggdrasil-Labs/mimir-boot/commit/744b9c221f520d2367e7eba4683acfad13d22602))
* dependabot的PR不需要sonar分析；example跳过maven deploy ([5030ae0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5030ae035667bca2a283cb266beef4bba6602572))
* **deps:** bump actions/checkout from 4 to 5 ([684af77](https://github.com/Yggdrasil-Labs/mimir-boot/commit/684af77aafcdd62d66f9b4f09cc871eebb60a29b))
* **release-please:** bootstrap-sha从v1.0.0开始计算 ([6877d17](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6877d17c98be4440185f9756c4460a56bb9bb590))
* **release-please:** release type使用sample，java在快照版本不会更新CHANGELOG ([39361e7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/39361e766808496345e246da1a0671a5722a0cb7))
* **release-please:** tag格式为v{version} ([0aa19ba](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0aa19ba0ef34f929a10e263ad4855138686463a6))
* 让release-please自动计算下一个版号 ([a58e3fa](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a58e3fa756329f15893b89c80738e6ab3cd45846))


### Miscellaneous Chores

* bom管理mybaits、web、nacos等依赖版本 ([46e957b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/46e957b15438d26c5406f5667be7502fb79b8115))
* bump version to 1.0.1-SNAPSHOT for next development cycle ([62a801e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/62a801e55264207ff3a9c29e894125f2105408ba))
* bump version to 1.0.2-SNAPSHOT for next development cycle ([7a26eb6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7a26eb6f54c02ceaba6a0e7689c6a7c179e8a21e))
* bump version to 1.1.1-SNAPSHOT for next development cycle ([a2885af](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a2885affbbc13374c7ec483a9beed384530b330e))
* **deps:** bump com.diffplug.spotless:spotless-maven-plugin ([70f4280](https://github.com/Yggdrasil-Labs/mimir-boot/commit/70f4280923c3952d7f40f0afed64d9ddd48d50df))
* **deps:** bump com.google.protobuf:protobuf-java ([b9a3904](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b9a390464d8a1c3dc98f3335281a6e6297310781))
* **deps:** bump com.squareup.okhttp3:okhttp from 5.2.1 to 5.3.1 ([c0e9044](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c0e90445e2827e20cd234c7bb68f0e8606086e0d))
* **deps:** bump com.squareup.okhttp3:okhttp from 5.3.1 to 5.3.2 ([dff4636](https://github.com/Yggdrasil-Labs/mimir-boot/commit/dff4636eed1b7a6877cf3652c28f2dcf20b424fd))
* **deps:** bump org.apache.commons:commons-lang3 from 3.19.0 to 3.20.0 ([16a77dd](https://github.com/Yggdrasil-Labs/mimir-boot/commit/16a77dd69c8d5db31108f976d09fb64d9ca8e41c))
* **deps:** bump org.apache.poi:poi from 5.4.1 to 5.5.0 ([9b3a263](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9b3a2631e7426fc8f17844d6aa16cb26234ae571))
* **deps:** bump the maven-plugins group across 1 directory with 2 updates ([4bfa5de](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4bfa5de0744183b687ed26777bed923646304ff7))
* **deps:** 使用官方mybatis-plus-bom管理mybatis相关依赖 ([8bd6002](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8bd600227761f231dc5bb46efda3f981ea5f6645))
* **main:** release mimir-boot 1.1.0 ([a56594c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a56594cec7af3934d30d6ad28b768e245aafcd67))
* **main:** release mimir-boot 1.1.0 ([b54a651](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b54a6512680c5fa493b2e8e11822e0b17a946cf9))
* **main:** release mimir-boot 1.2.0 ([f2249c6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/f2249c60b5440d99a7ff2ae9cd5253991b9aa9b8))
* maven profiles的最佳实践 ([e090cc1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e090cc134a092b9398e417a90ab732e7fce0b318))
* 回滚版本相关修改，准备重新发布 ([a7baa75](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a7baa751f126a2a52afcfafd5bca423315793074))
* 清理examples相关内容 ([ffca964](https://github.com/Yggdrasil-Labs/mimir-boot/commit/ffca96466694529346ab255c60570109f393022b))
* 移除examples模块 ([4e74ec0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/4e74ec0405404dbb588cc5b9f6c97daa9bf8c7ac))

## [1.1.0](https://github.com/Yggdrasil-Labs/mimir-boot/compare/mimir-boot-v1.0.0...mimir-boot-v1.1.0) (2025-11-16)


### Features

* 如果实体类是包含DO后缀的，Mapper、Service的名字要去除DO ([3b036fc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3b036fc7a1db98c443b0ddf604335d156bd3ef3c))
* 支持默认扫描com.yggdrasil.labs.**.mapper包下的Mapper ([09e93f3](https://github.com/Yggdrasil-Labs/mimir-boot/commit/09e93f3fce6712ad80f2db4a6612da7b9fbcfbee))
* 生成的Mapper加上@Mapper注解，非com.yggdrasil.labs.**.mapper目录也能自动扫描 ([c2d1780](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c2d1780205e149cfc892ddcdb8023a3322647ec2))
* 默认扫描包 com.yggdrasil.labs.**.mapper ([96304b0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/96304b05341e1f0a89435cead4ff5189ebb6013f))


### Bug Fixes

* Springboot 3.X 应该使用mybatis-plus-spring-boot3-starter ([c0d1cda](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c0d1cda203a346b6aa684716b7aed9e5a6f3df35))
* 压缩日志统一放在“年-月”目录下归档 ([e7e8de8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e7e8de818cd7a0668559962e7f4bbdd3bc4c70ea))
* 统一参数前缀为mimir.boot ([1073b25](https://github.com/Yggdrasil-Labs/mimir-boot/commit/1073b2546d0ba6768c6d083fe1f56155d812184c))


### Documentation

* 补充mimir-boot-parent的README ([9c3a65d](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9c3a65d9681f77fc7e1935ee2b6113a5f4155585))


### Continuous Integration

* bootstrap-sha 指向第一个提交 ([b8fd87c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b8fd87c75829bb08ffb6377f07654682bf175365))
* **create-tag:** 创建Tag时优先从.release-please-manifest.json中提取版本号 ([5957c50](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5957c505cf62930cd9fe2e43ea0700b9e4b2f2bb))
* dependabot的PR不需要sonar分析；example跳过maven deploy ([5030ae0](https://github.com/Yggdrasil-Labs/mimir-boot/commit/5030ae035667bca2a283cb266beef4bba6602572))
* **release-please:** bootstrap-sha从v1.0.0开始计算 ([6877d17](https://github.com/Yggdrasil-Labs/mimir-boot/commit/6877d17c98be4440185f9756c4460a56bb9bb590))
* **release-please:** release type使用sample，java在快照版本不会更新CHANGELOG ([39361e7](https://github.com/Yggdrasil-Labs/mimir-boot/commit/39361e766808496345e246da1a0671a5722a0cb7))
* **release-please:** tag格式为v{version} ([0aa19ba](https://github.com/Yggdrasil-Labs/mimir-boot/commit/0aa19ba0ef34f929a10e263ad4855138686463a6))
* 让release-please自动计算下一个版号 ([a58e3fa](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a58e3fa756329f15893b89c80738e6ab3cd45846))


### Miscellaneous Chores

* bom管理mybaits、web、nacos等依赖版本 ([46e957b](https://github.com/Yggdrasil-Labs/mimir-boot/commit/46e957b15438d26c5406f5667be7502fb79b8115))
* bump version to 1.0.1-SNAPSHOT for next development cycle ([62a801e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/62a801e55264207ff3a9c29e894125f2105408ba))
* bump version to 1.0.2-SNAPSHOT for next development cycle ([7a26eb6](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7a26eb6f54c02ceaba6a0e7689c6a7c179e8a21e))
* **deps:** 使用官方mybatis-plus-bom管理mybatis相关依赖 ([8bd6002](https://github.com/Yggdrasil-Labs/mimir-boot/commit/8bd600227761f231dc5bb46efda3f981ea5f6645))
* **main:** release mimir-boot 1.1.0 ([b54a651](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b54a6512680c5fa493b2e8e11822e0b17a946cf9))
* maven profiles的最佳实践 ([e090cc1](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e090cc134a092b9398e417a90ab732e7fce0b318))
* 回滚版本相关修改，准备重新发布 ([a7baa75](https://github.com/Yggdrasil-Labs/mimir-boot/commit/a7baa751f126a2a52afcfafd5bca423315793074))

## 1.0.0 (2025-11-09)


### Continuous Integration

* 发布前先构建jar包 ([2ce642e](https://github.com/Yggdrasil-Labs/mimir-boot/commit/2ce642ecc72aa6d66b009b788aaab5635fa49b2a))
* 排查example模块，重新发布 ([e6d16fc](https://github.com/Yggdrasil-Labs/mimir-boot/commit/e6d16fc0150b782120e15418a129b1253f87d0d9))
* 排除examples模块，不发布 ([9cbe07c](https://github.com/Yggdrasil-Labs/mimir-boot/commit/9cbe07ca2fe189f4ebaf694973a5ea5e704f02c3))


### Miscellaneous Chores

* bump version to 1.0.1-SNAPSHOT for next development cycle ([c46173f](https://github.com/Yggdrasil-Labs/mimir-boot/commit/c46173fdd0a37e709357d1bf2a5a173bdf61ecb3))
* **main:** release mimir-boot 1.0.0 ([7a695f8](https://github.com/Yggdrasil-Labs/mimir-boot/commit/7a695f89ba1a856fe8e5b0ef40643e050ae2641f))
* **main:** release mimir-boot 1.0.0 ([3d20699](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3d20699d0f11287d09be2ad551ec45b8f41cc7a1))
* update revision to 1.0.0 for release ([3111142](https://github.com/Yggdrasil-Labs/mimir-boot/commit/3111142d9d62d3ea72dc5c9e43a98b79c8481f0a))
* update revision to 1.0.0 for release ([b279485](https://github.com/Yggdrasil-Labs/mimir-boot/commit/b279485d35d2181456d7d2e26f9787da5a8eec6a))
