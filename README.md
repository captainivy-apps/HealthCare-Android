# HealthCare-Android · 健康关爱

> 面向老年慢病患者的自我健康管理 App：**按时吃药、按时复查、吃得对**。
> 家属通过扫码绑定，即可远程查看长辈的关键健康数据。
> 核心原则：**看得清、点得准、记得住、不怕忘**。

## 0. 已确认的产品决策

| 决策项 | 结论 |
|---|---|
| 客户端 | 纯原生 Android：Kotlin + Jetpack Compose，含**长辈端**与**家属端**两个 App |
| 账号体系 | **无账号**。设备本地生成密钥对，家属端扫长辈端二维码完成绑定 |
| 数据策略 | 长辈端**本地优先**，断网可完整使用；开启家属共享后由端侧加密同步到云端 |
| 云端服务 | 自研 **Go** 后台 + **MySQL 8**，只做设备/绑定/数据同步，不做诊断与内容分发 |
| 后台部署 | **Docker 双容器**：`healthcare-server`（Go 服务）与 `healthcare-mysql`（MySQL 8.4）各占一个容器，由 `docker compose up -d --build` 一键启动；MySQL 仅在内网可达，数据卷持久化 |
| 接口形式 | 后台提供 **HTTP JSON API**，全部路由挂在 `/<SERVER_BASE_PATH>` 下，`SERVER_BASE_PATH` 默认 `healthcare`（即 `/healthcare/v1/...`），可配置为其他路径或 `/` |
| 后台配置 | 所有选项集中在 `server/.env`（模板 `server/.env.example`），包括端口、base path、MySQL、绑定码有效期、限流、公网地址等 |
| 病种范围 | 一次覆盖八大病种：高血压、2 型糖尿病、高脂血症、高尿酸血症/痛风、慢性肾脏病、冠心病、骨质疏松、肥胖 |
| 家属端权限 | 只读查看；不能修改长辈的用药、打卡、复查等数据；长辈可随时撤销绑定并清空云端数据 |

## 1. 产品概述

### 1.1 背景与问题
- 老年慢病患者常同时服用 3~8 种药物，漏服、重复服药（同成分不同商品名）、错误时间服药（饭前/饭后）问题高发。
- 纸质处方、手写便签易丢失，子女不在身边时，老人更容易忘记复查和开药。
- 子女想关心父母是否按时吃药，但打电话询问容易变成"报喜不报忧"；老人也不愿天天被追问。
- 网上养生信息鱼龙混杂，不同慢病（高血压、糖尿病、痛风、慢性肾病）的饮食建议甚至互相冲突。
- 主流健康 App 功能多、字号小、路径深、术语多，老年人学习成本高；要求注册登录、授权手机号更是第一道门槛。

### 1.2 目标用户
| 角色 | 描述 | 核心诉求 |
|---|---|---|
| 长辈（主要用户，60 岁以上） | 视力与记忆力下降，不熟悉智能手机，多为轻中度慢病，独居或与老伴同住 | 简单、清晰、不会出错；操作不求人 |
| 家属（子女/照护者） | 不同住或工作繁忙，使用智能手机熟练 | 扫码即用、随时看到父母有没有按时吃药、复查与余药提醒 |
| 内容运营与审核方 | 药师、临床医师、营养师 | 内容可溯源、可版本管理 |

### 1.3 设计原则
1. **长辈端一屏一事**：每页只做一件事，主操作永远在屏幕底部、整行大按钮。
2. **大字大声**：长辈端正文默认字号 ≥ 18sp（正文建议 20~22sp），支持放大至 200%；关键信息支持语音朗读。
3. **两步完成打卡**：首页或通知栏直接点"已服用"，不需打开多层页面。
4. **本地优先**：提醒、打卡、饮食查询全部本地完成；家庭共享只是"附加能力"，断网或后台服务不可用时长辈端所有核心功能不受影响。
5. **扫码即绑定**：无注册、无登录、无手机号。长辈展示二维码，家属扫一扫，绑定完成。
6. **防错优先**：删除需二次确认且可撤销；提醒不会悄悄消失；漏服不会被自动抹掉。
7. **不做诊断**：只做记录、提醒和基于权威资料的科普建议，涉及用药调整一律提示"请咨询医生或药师"。

### 1.4 范围界定
- **长辈端一期**：手动录入用药、定时提醒、服药打卡与漏服记录、余药与续方提醒、复查提醒、八大病种饮食原则、食物库、今日怎么吃、药食相互作用提示、大字模式与语音朗读、紧急呼叫、就诊摘要导出、**家属共享管理（生成绑定二维码、共享范围设置、已绑定家属列表与撤销）**、后台数据同步。
- **家属端一期**：扫码绑定、长辈列表、数据总览（今日服药状态、漏服、近 7/30 天依从率、复查安排、余药不足提醒、药单）、关键事件本地通知、解绑。
- **二期**：端侧 OCR 药盒识别、离线语音录入、复查报告拍照归档、长辈端本地加密备份/换机恢复、家属端多长辈对比、接入厂商推送通道（可选）。
- **明确不做**：在线问诊、药品销售、处方开具、剂量自动调整、疾病诊断；不建立账号/手机号/密码体系；家属端不做编辑。

## 2. 功能需求

### 2.1 长辈端：用药提醒与记录

**F1 手动录入用药**（路径 ≤ 5 步）
- 字段：药品名称（必填）、规格、每次剂量（如"1片"）、服用时间（可多个，如早 7:30、晚 19:30）、与进餐关系（饭前/饭后/随餐/睡前/不限）、重复周期（每天/隔天/每周几）、开始与结束日期、疗程天数、备注、药品照片（可选）。
- 常用药名自动补全、同成分不同商品名提示（录入"拜新同"提示成分为硝苯地平），降低重复用药风险。
- 支持"一次就诊"批量添加多盒药，统一设置疗程。

**F2 定时提醒**
- 本地通知 + 响铃 + 震动；锁屏可唤醒显示大字提醒："早上 7:30 · 氨氯地平 1片 · 饭后"。
- 通知上三个大按钮：**已服用**、**稍后提醒（10 分钟 / 30 分钟）**、**跳过本次**。
- 未处理时按设置重复响铃（如每 5 分钟一次，最长持续时间可配）；超过宽限期（默认 2 小时）自动标记"可能漏服"，首页红色醒目展示，等待补录。
- 锁屏预览默认不显示病名等敏感信息（可关闭）。
- 权限引导：通知权限、精确闹钟权限、厂商自启动/电池优化白名单，均提供图文说明 + 一键跳转；未授权时首页持续提示且提醒降级。

**F3 服药记录**
- 首页时间轴展示今日（待服/已服/已跳过/可能漏服）；可查看昨天、前天。
- 漏服可补录，区分"按时服用/延迟服用/实际未服"。
- 按药统计近 7 天、30 天依从率，用大字百分比 + 简单环形图，不堆砌图表。

**F4 复查提醒**
- 录入：复查项目（如"糖化血红蛋白"）、医院、科室、日期、提前提醒（默认提前 3 天和 1 天）、备注。
- 复查当天提醒清单："需要空腹""带医保卡和既往报告"。
- 完成后标记并可一键设置下次复查时间。

**F5 余药与续方提醒（简化版）**
- 可选填写当前余量与每日消耗量，余量不足 7 天时提醒"该去开药了"；不填则隐藏，不增加录入负担。

### 2.2 长辈端：慢病饮食建议（八大病种一次覆盖）

**病种清单**：高血压、2 型糖尿病、高脂血症、高尿酸血症/痛风、慢性肾脏病、冠心病、骨质疏松、肥胖。用户可多选，支持多病共存。

**F6 我的慢病档案**
- 选择病种（多选）；填写过敏/忌口食物、饮食偏好（素食、不吃牛羊、吞咽困难偏软食等）。
- 多病共存时合并约束；需要个体化（如慢性肾病限蛋白/限钾）时只给原则并提示"按医生或营养师方案执行"。

**F7 疾病饮食原则**
- 每个病种 6~10 条短建议："多吃什么、少吃什么、每餐大概多少"，每条标注权威来源与年份。
- 示例：高血压 → 每日食盐 < 5g、增蔬果、限酒；**服用 ACEI/ARB/保钾利尿剂或肾功能不全者慎用低钠高钾盐**。
- 示例：糖尿病 → 主食定量、粗细搭配、低 GI 优先、规律进餐、水果适量选低糖；高尿酸 → 限高嘌呤（动物内脏、浓肉汤、部分海鲜）、限酒（尤其啤酒）、多饮水；慢性肾脏病 → 限盐、优质低蛋白、控磷控钾（遵医嘱）；骨质疏松 → 足量钙与维生素 D、适度蛋白、戒烟限酒；肥胖 → 控制总能量、三餐合理、减少含糖饮料。

**F8 食物库**
- 分类浏览（谷薯、蔬菜、水果、肉蛋奶、豆制品、坚果、调味品），大字搜索 + 拼音搜索。
- 食物详情：营养成分（每 100g，来自《中国食物成分表》）、慢病标签（低 GI、高钾、高嘌呤、高钠等）、传统食养用途与常见做法（标注"非治疗作用"）、适合的搭配、哪些人需要少吃、与用户正在服用的药物是否有相互作用提示。
- "推荐/适量/慎吃"使用颜色 + 图标 + 文字三重标识，不单靠颜色。

**F9 今日怎么吃**
- 按病种给出一日三餐示例搭配，可一键替换同类食材（"粳米饭 → 杂粮饭""菠菜 → 油麦菜"）。
- 用直观量词（手掌、拳头、一捧）提示每餐结构：主食 + 蔬菜 + 优质蛋白。
- 仅做通用人群建议，不计算个体化热量/蛋白处方。

**F10 药食相互作用提示（谨慎保守）**
- 当录入药物命中已知规则时，在饮食页和药品详情给出提示，例如：
  - 华法林 —— 保持富含维生素 K 的绿叶菜摄入稳定，不要突然大量增减；
  - 他汀类、部分钙通道阻滞剂 —— 避免大量吃西柚/喝西柚汁；
  - 二甲双胍、部分降糖药 —— 避免饮酒；
  - 左甲状腺素 —— 与豆制品、钙剂、铁剂错开服用；
  - ACEI/ARB、保钾利尿剂或肾功能不全 —— 慎用低钠高钾盐及大量高钾食物；
  - 双膦酸盐 —— 与钙剂、牛奶错开服用。
- 每条规则包含严重程度、建议文案、证据等级与出处；仅覆盖已审核的高置信条目，不做推理扩展。

### 2.3 长辈端：其它必要功能

- **F11 紧急联系**：首页大字"呼叫家人""拨打 120"；只负责拨号，不冒充急救调度系统。"家人"号码为本地录入。
- **F12 设置**：字号（大/特大/超大）、语音朗读、响铃时长、宽限期、锁屏显示内容、就诊摘要导出（可打印 HTML/PDF，经系统分享面板由用户自行发送）、清空全部数据（含云端数据）。
- **F13 适老化与无障碍**：遵循工信部《移动互联网应用（APP）适老化通用设计规范》；兼容 TalkBack；系统字体放大至 200% 不截断；图标必须配文字；不依赖双击、长按、滑动等精细手势。

### 2.4 长辈端：家属共享管理（F14）

- **开启/关闭家属查看**：总开关，默认关闭；首次开启时用大字通俗说明"哪些数据会传到云端、谁能看到、可随时关闭并删除"。
- **生成绑定二维码**：全屏大字二维码 + 剩余有效时间倒计时（10 分钟）；每次进入页面重新生成，旧码立即作废；页面提示"请勿截图发给不信任的人"。
- **共享范围（分项开关）**：
  | 开关 | 默认 | 内容 |
  |---|---|---|
  | 服药情况 | 开 | 药单、服药时间表、打卡/漏服/跳过记录、依从率 |
  | 复查安排 | 开 | 复查项目、日期、完成状态 |
  | 余药提醒 | 开 | 余药不足提示（含药品名） |
  | 基本档案 | 关 | 昵称、年龄、病种 |
  | 饮食建议 | 关 | 不共享饮食偏好与查询记录 |
  - 开关变更立即生效并同步到家属端；关闭某项后家属端本地对应数据随即清除（服务端保留数据以便再次开启，长辈可一键清空云端数据）。
- **已绑定家属列表**：显示设备名称（如"小米 14 · 家属端"）、绑定时间、最近同步时间；每个设备一个红色"解除绑定"大按钮 + 二次确认；支持"全部解绑"。
- **绑定确认**（可选项，默认关）：开启后，家属扫码需长辈在弹窗中点击"允许"才生效，防止二维码被偷拍后直接绑定。
- **同步状态**：首页/设置页用小字显示"家属数据已于 x 分钟前同步"或"等待联网同步"，不打扰主流程。

### 2.5 家属端 App（只读）

**G1 扫码绑定**
- 首次打开即进入扫码页（相机权限说明 + 手动输入绑定码的备用入口），无需注册登录。
- 扫描长辈端二维码后，显示确认页"绑定后您将可以查看对方共享的健康数据"，点击"确认绑定"完成；若长辈开启了绑定确认，提示"等待长辈确认"。
- 一个家属端可绑定多位长辈；同一位长辈可被多台家属设备绑定。

**G2 长辈列表 / 首页**
- 卡片展示每位长辈：昵称或"长辈 1"、最近数据更新时间、今日服药完成情况（如"已服 3/4"）、醒目异常角标（漏服/即将复查/余药不足）。
- 数据非实时：进入 App 自动拉取最新数据；后台每 15 分钟同步一次（WorkManager 最小周期），页面明确显示"数据更新于 x 分钟前"。

**G3 数据总览（单长辈）**
- **今日用药**：按时间列出 已服/待服/可能漏服/已跳过，显示药名、剂量、计划时间。
- **依从率**：近 7 天、30 天大字百分比 + 环形图，可下钻查看漏服明细。
- **复查**：即将到来的复查项目、日期、医院、是否已完成；逾期未完成的标红。
- **余药**：余量不足 7 天的药品清单。
- **药单**：当前在服药物列表及用法用量。
- **基本档案**：仅当长辈共享时展示。
- 所有页面只读，无编辑入口。

**G4 提醒**
- 家属端本地检测关键事件并发送通知：出现"可能漏服"、复查前 3 天/1 天/当天、余药不足。同一事件只提醒一次。
- 后台同步由 WorkManager 周期任务完成，受国产 ROM 限制可能延迟，需在设置页引导家属开启自启动/电池白名单；App 在前台时每 60 秒刷新一次。

**G5 解绑**
- 家属端可主动解除与某位长辈的绑定；解绑后立即清除本地镜像数据。长辈端解除后，家属端下次请求被拒并自动清空本地数据。

## 3. 内容与权威资料

### 3.1 资料来源（写入 `content_source` 表，逐条可追溯）
| 内容类型 | 权威来源 |
|---|---|
| 药品作用、用法、不良反应、禁忌 | 国家药监局核准的**药品说明书**（按通用名 + 剂型整理）；《中华人民共和国药典》仅用于药材/饮片标准参考，不作为患者科普文案 |
| 疾病饮食原则 | 国家卫生健康委系列**食养指南**（成人糖尿病、高血压、高脂血症、痛风及高尿酸血症、慢性肾脏病、肥胖、骨质疏松等 2023/2024 版）；《中国居民膳食指南（2022）》（中国营养学会） |
| 营养数据 | 《中国食物成分表》（标准版第 6 版） |
| 药食相互作用 | 药品说明书、临床用药须知及权威药学数据库；每条标注证据强度 |
| 疾病诊疗原则（校对用） | 对应中国指南/专家共识（如《中国高血压防治指南》《中国 2 型糖尿病防治指南》） |

### 3.2 内容生产与质控
- 内容以**内容包**维护：JSON/CSV 源文件 → 校验脚本 → 生成预置数据库。每条含 `source_id`、`evidence_level`、`reviewer`、`review_date`、`version`。
- 上线前须经**药师 + 临床医师 + 营养师**审核并留痕；文案避免绝对化，不出现"治愈""替代药物"等表述。
- 食物"功效"限定为营养成分与食养指南中的传统食养表述，不做疾病治疗宣称（《食品安全法》《广告法》要求普通食品不得宣称疗效）。
- 相关页面底部固定免责声明："本应用提供健康管理辅助，不构成医疗建议，不能替代医生诊疗。用药调整请咨询医生或药师。"
- 合规边界：仅做健康管理与记录，属非医疗器械类健康应用；不引入诊断、处方或个体化治疗方案。
- 内容随安装包预置并本地化，不依赖云端下发；云端只存储用户数据。

### 3.3 内容规模（MVP 目标）
- 病种 8 个，每个 6~10 条饮食原则；
- 食物 250~300 种（覆盖常见食材），每类 3~5 个替换选项；
- 常用药品通用名 120~150 个（按说明书整理）；
- 药食相互作用规则 40~60 条（仅高置信条目）；
- 复查项目模板 15~20 个（用户可自行修改）。

## 4. 总体架构

```
┌─────────────────────── 长辈端 App（Android）───────────────────────┐
│ Jetpack Compose · Room（唯一数据源，本地优先）                       │
│   用药/复查/余药 · 饮食引擎 + 预置内容库 · 提醒调度 · 共享管理        │
│ Sync Worker（WorkManager）── 仅在开启家属查看且有网时运行            │
└───────────────┬──────────────────────────────────────────────────┘
                │ HTTPS · Ed25519 请求签名 · JSON
┌───────────────▼──────────────────────────────────────────────────┐
│                 云端后台服务（Go + MySQL 8）                       │
│  /v1/devices  设备公钥注册        /v1/bind-codes  生成一次性绑定码   │
│  /v1/bindings 绑定/解绑/确认      /v1/sync/push   长辈推送变更       │
│  /v1/elders/{id}/snapshot|changes 家属拉取                          │
│  职责：设备身份、绑定关系与权限、数据暂存与增量同步、限流与审计日志   │
└───────────────▲──────────────────────────────────────────────────┘
                │ HTTPS · Ed25519 请求签名 · JSON（15 分钟轮询 / 前台 60s）
┌───────────────┴──────────────────────────────────────────────────┐
│                   家属端 App（Android）                            │
│ 相机扫码绑定 · 本地只读镜像缓存 · 依从率/异常事件本地计算            │
│ WorkManager 周期拉取 · 本地通知（漏服/复查/余药）                   │
└──────────────────────────────────────────────────────────────────┘
```

关键点：
- **长辈端是健康数据的唯一写入方**，本地 Room 为主库；云端只是同步中转与备份，家属端是只读镜像。不存在多端写冲突。
- 云端不参与提醒调度：闹钟、通知完全在长辈端本地；断网、服务器宕机都不影响吃药提醒和打卡。
- 家属端的异常判断（漏服、复查到期、余药不足）基于镜像数据在本地计算，服务端保持简单，不引入定时计算任务。
- 药品/食物等权威内容随 App 预置，不经云端传输。

## 5. 长辈端技术方案

### 5.1 技术栈
| 层 | 选型 |
|---|---|
| 语言与 UI | Kotlin 2.x、Jetpack Compose、Material 3（自定义大字号类型系统） |
| 架构 | 单 Activity、MVVM + UDF（ViewModel 暴露 `StateFlow<UiState>`，事件单向） |
| 导航 | Navigation Compose（类型安全路由） |
| 持久化 | Room（SQLite）+ KSP 保存用户数据；Gradle 调试偏好用 SharedPreferences；权威内容以 JSON 资源随包内置并解析为内存对象 |
| 依赖注入 | 轻量手动容器 `AppContainer`（Application 持有），不引入 Hilt |
| 异步 | Coroutines + Flow |
| 提醒 | AlarmManager（`setAlarmClock`）+ Notification + BroadcastReceiver；WorkManager 负责同步与维护 |
| 网络 | OkHttp + kotlinx.serialization；Ed25519 软件密钥对，私钥种子由 Android Keystore 中的 AES-GCM 密钥加密保存，每次请求签名 |
| 语音 | 系统 `TextToSpeech` 朗读；二期端侧 `SpeechRecognizer` |
| 图片 | Coil（药品照片）；二期 CameraX + ML Kit 端侧中文 OCR |
| 测试 | JUnit、MockK、Turbine、Room 迁移测试、Robolectric、Compose UI Test、MockWebServer、Macrobenchmark、Baseline Profile |
| 构建 | Gradle KTS（8.7）、AGP 8.5.2、Kotlin 1.9.24、Compose Compiler 1.5.14、minSdk 26、target/compile 34 |

### 5.2 工程结构（单仓库）
```
:app                     长辈端 App：界面、Room 数据、提醒、同步、共享管理
:family-app              家属端 App：扫码绑定、长辈列表、只读总览、轮询通知
:core                    两端共享：设备密钥与请求签名、ApiClient/DTO、饮食内容模型与规则引擎
server/                  Go 后台服务（独立构建，见第 7 章）
content/                 内容源文件 content.json 与生成脚本 generate_content.py
```
- `:app` 内按包拆分：`data/`（Room 实体、DAO、Repository）、`reminder/`（提醒调度、通知、开机重建）、`sync/`（同步引擎、WorkManager）、`ui/`（Compose 页面与 ViewModel）。
- `:family-app` 内按包拆分：`data/`（只读镜像缓存、依从率/提醒计算）、`sync/`（轮询 Worker、本地通知）、`ui/`（扫码、首页、详情）。
- 界面适老组件（`BigButton`、`SectionCard` 等）集中在 `app/ui/Theme.kt`；内容解析与规则引擎在 `core/content/`，两端未来可复用。

### 5.3 本地数据模型（核心表）
```
user_profile(id, nickname, birth_year, sex, height_cm, weight_kg, timezone, allergies, diet_prefs)
condition(code, name, intro)                     -- 病种字典（8 个）
user_condition(user_id, condition_code)          -- 用户病种（多选）
diet_rule(id, condition_code, level[RECOMMEND/LIMIT/AVOID], title, content, source_id)
diet_tag(code, name)                             -- 如 LOW_GI / HIGH_PURINE / HIGH_K / HIGH_NA
food(id, name, pinyin, category, kcal, nutrient_json, serving_tip, preparation, source_id)
food_tag(food_id, tag_code)
food_swap(food_id, swap_food_id, note)           -- 同类替换
food_restriction(food_id, condition_code, level, note, source_id)
interaction(id, drug_keyword, food_keyword, severity, advice, evidence_level, source_id, reviewed_at)
medication(id, name, generic_name, spec, instruction, photo_uri, prescriber, start_date, end_date,
           stock_qty, daily_use, refill_threshold, active, note)
medication_schedule(id, medication_id, time_of_day, meal_relation, repeat_mask, interval_days,
                    start_date, end_date, enabled)
medication_log(id, schedule_id, planned_at, local_date, local_time,
               status[TAKEN/LATE/SKIPPED/MISSED/PENDING_RECORD], acted_at, note)
followup(id, title, hospital, dept, due_date, remind_days_csv, note, done_at)
content_meta(key, version, updated_at)
content_source(id, title, publisher, edition, url, year)
```
用户数据表统一附带同步元数据：`updated_at`（本地修改时间）、`version`（本地单调递增修订号）、`deleted`（软删除墓碑），由 DAO 写操作自动维护，供同步使用。就餐提醒不单独建表：由 `medication_schedule` + `medication_log` + `followup` 推导，避免状态不一致。`planned_at` 存 epochMillis，同时存 `local_date`、`local_time`，防止改时区后历史错位。

### 5.4 提醒调度设计（最关键的技术点）
1. **计算下次触发**：`ReminderScheduler` 为每个启用的 schedule 计算下一次触发；多时间点各自生成 alarm，`requestCode = hash(scheduleId, timeIndex)`。纯函数、可注入 `Clock`，充分单测。
2. **调度实现**：`AlarmManager.setAlarmClock()` —— 系统待机下仍可靠触发，状态栏显示闹钟图标。Android 12+ 需 `SCHEDULE_EXACT_ALARM`（`canScheduleExactAlarms()` 检查）；未授权时跳系统设置并说明原因，用户拒绝则降级为 WorkManager 近似调度，首页提示"提醒可能延迟"。
3. **触发链路**：`AlarmReceiver`（`goAsync`）→ 写"待处理提醒"状态 → 发高优先级通知（`IMPORTANCE_HIGH`，响铃、震动、锁屏可见，闹钟音频属性），可选 `fullScreenIntent` 亮屏；按已播触发时间去重 → 立即安排该时间点的下一次触发。**无论用户是否点击，下一轮一定已排好**，链路不断。
4. **通知操作**：`PendingIntent` 携带 `(scheduleId, plannedAt, action)` 直接写 `medication_log`。Snooze 调度一次性 alarm（+10/30 分钟），不改周期。
5. **漏服判定**：展示时用 `now > plannedAt + gracePeriod` 且无 log 判定 MISSED，不依赖后台任务与网络，关机期间同样不漏判。
6. **系统事件**：监听 `BOOT_COMPLETED`、`TIME_SET`、`TIMEZONE_CHANGED`、`MY_PACKAGE_REPLACED`，重算并重排全部未来提醒；按 `local_time` 处理时区/时间修改。
7. **厂商 ROM**：小米/华为/OPPO/vivo/荣耀/三星等提供图文引导（自启动、后台运行、关闭电池优化），逐机型真机验证。
8. **权限清单**：`POST_NOTIFICATIONS`、`SCHEDULE_EXACT_ALARM`、`RECEIVE_BOOT_COMPLETED`、`VIBRATE`、`USE_FULL_SCREEN_INTENT`（需符合 Play"闹钟或提醒"类别）、`INTERNET`、`ACCESS_NETWORK_STATE`（仅同步用）。不申请位置、通讯录、相机（二期 OCR 时才申请相机）。**未开启家属共享时不发起任何网络请求。**

### 5.5 饮食建议引擎（规则驱动，非生成式）
- 输入：`user_condition`（多病种） + 过敏/偏好 + 当前用药（相互作用匹配）。
- 流程：
  1. 病种映射为饮食约束标签（糖尿病 → `LOW_GI`、`SUGAR_LIMIT`；高血压 → `LOW_NA`、`DASH_STYLE`；痛风 → `LOW_PURINE`；慢性肾病 → 限蛋白/限钾/限磷；骨质疏松 → `CALCIUM_RICH`、`VITAMIN_D`；肥胖 → `ENERGY_CONTROL` 等）。
  2. 合并多病种约束；冲突或需个体化时只展示原则并提示"按医嘱/营养师方案"。
  3. 食物按标签输出三档：推荐 / 适量 / 慎吃，附一句话理由与来源。
  4. "今日怎么吃"从餐次模板出发（谷薯 + 深色蔬菜 + 优质蛋白 + 奶/水果），结合忌口过滤后给出替换列表。
- `interaction` 基于通用名/药名关键词匹配（华法林、二甲双胍、左甲状腺素、他汀等），保守策略：命中即展示，不阻断操作。
- 全程本地确定性计算，不接入大模型。

### 5.6 预置内容库与版本更新（实现方式）
- `content/generate_content.py` 维护权威内容源并生成 `content/content.json`；发布时复制为 `app/src/main/assets/content.json`（当前内容版本 `version: 1`）。
- 应用启动后由 `ContentPack` 解析为内存对象（`conditions`、`foods`、`interactions`、`mealTemplates`、`followupTemplates`），不占用数据库、不联网；用户数据与内容完全分离，更新应用即更新内容。
- 每条规则、食物、相互作用都带 `source` 字段并在界面展示；页面底部展示统一免责声明。
- 当前内置规模：**8 个病种、49 条饮食原则、258 种食物、134 个药品通用名、72 条药食相互作用、8 套一日三餐示例、21 个复查项目模板**，已达到并部分超过规划条目数。
- 结构化审校已完成并可重复执行：`python3 content/validate_content.py` 校验条目数、必填字段、名称去重、标签词表、拼音格式与来源可追溯性；审校记录见 `content/REVIEW.md`。**具备资质的执业药师、临床医师、营养师签字审校仍待完成**，在完成前内容应视为“结构化整理的首版资料”。

## 6. 家属端 App 方案

### 6.1 技术选型
与长辈端共享 `:core` 模块（设备密钥、请求签名、ApiClient、DTO）：Kotlin + Compose、OkHttp、kotlinx.serialization、WorkManager、CameraX + ML Kit 端侧条码识别（离线可用）。UI 面向中青年，沿用清晰卡片与强调色，重点突出"异常红色"。

### 6.2 本地只读镜像与同步
- 家属端把每位长辈的数据以 JSON 快照形式缓存在应用私有 SharedPreferences（按 `elder_id` 分开，存放在 `family_prefs` 中），并保存 `seq` 游标与共享设置；不另建 Room 数据库，减少首次启动与包体积开销。
- 首次绑定调用 `snapshot` 全量初始化，之后用 `changes?since_seq` 增量合并；服务端返回 410（游标过期）时自动回退到 `snapshot`。所有对象以长辈端生成的 UUID 为主键，按 `entity + entity_id` 覆盖或删除（墓碑）。
- 每次拉取后按服务端返回的最新共享范围在本地清除已关闭共享的实体（关闭服药则清除药单/时间表/服药记录，关闭基本档案则清除档案），保证界面与长辈端开关一致。
- 无网络时展示缓存数据，并在界面标注数据更新时间；长辈解除绑定后接口返回 403，家属端提示并刷新列表。

### 6.3 后台刷新与通知
- 周期任务：`PeriodicWorkRequest` 15 分钟，网络约束 `CONNECTED`，指数退避；每次拉取完成后计算事件并与 `notified_event_keys` 去重，触发本地通知（点击进入对应详情页）。
- 前台：每 60 秒静默刷新一次；手动下拉刷新。
- 不使用 FCM/厂商推送作为一期依赖（国内设备可用性不一）；二期可选接入厂商通道提升到达速度。
- 国产 ROM 后台限制：引导页提供自启动/电池优化设置入口；即使后台被限制，打开 App 即刷新，并在界面标注数据新鲜度。

### 6.4 页面
```
扫码绑定页 ──▶ 确认绑定 ──▶ 等待长辈确认（如开启）
长辈列表（首页）── 每位长辈一张卡片：今日服药 3/4 · 漏服 1 · 复查临近 · 数据更新于 x 分钟前
 └─ 长辈总览 ── 今日用药 / 依从率（7天·30天） / 复查 / 余药不足 / 药单 / 基本档案
 └─ 设置     ── 刷新频率说明、后台权限引导、解除绑定、隐私说明
```

## 7. 云端后台服务（Go + MySQL）

### 7.1 职责边界
只做四件事：**设备身份（公钥）**、**绑定关系与共享授权**、**长辈数据接收与暂存**、**家属只读拉取**。不存储内容资料，不做诊断建议，不保存手机号/姓名等多余个人信息。

### 7.2 技术栈与目录
| 项 | 选型 |
|---|---|
| 语言 | Go 1.23 |
| HTTP | chi 路由 + 标准库 `net/http`，中间件：RequestID、Recover、日志、限流、签名校验 |
| 数据库 | MySQL 8（InnoDB、utf8mb4）；标准库 `database/sql` + 手写 SQL；内嵌 SQL 迁移脚本启动时自动执行（`schema_migrations` 记录版本） |
| 校验 | 按实体白名单手工校验；`DisallowUnknownFields` 严格解析 JSON |
| 日志/监控 | 标准库 `slog`（JSON）；自实现 Prometheus 文本格式 `/metrics` |
| 测试 | Go `testing` + `httptest` + 真实 MySQL 集成测试（`TEST_MYSQL_DSN`，覆盖注册鉴权、绑定并发、共享过滤、游标压缩、清空数据） |
| 部署 | 多阶段 Dockerfile（运行阶段为 `debian:bookworm-slim`，仅含 Go 服务）+ `docker-compose.yml` 编排 `healthcare-server` 与 `mysql:8.4` 两个容器，依赖已 `vendor` 以便离线构建 |

```
server/
  cmd/server/main.go           启动入口：加载配置 → 等待/迁移 MySQL → HTTP 服务 → 维护任务
  internal/config/             全部配置来自环境变量（.env）
  internal/auth/               Ed25519 验签、注册签名、时间窗、nonce 格式校验
  internal/store/              设备、绑定、共享设置、同步对象/变更日志的 SQL 与事务
  internal/store/migrations/   0001_init.sql（go:embed 内嵌迁移）
  internal/api/                chi 路由、handler、鉴权中间件、限流、错误响应
  internal/metrics/            Prometheus 文本指标
  Dockerfile  docker-compose.yml  .env.example  Makefile  api/openapi.yaml
```
配置全部通过 `server/.env` 提供，常用项：`HTTP_PORT`、`HOST_PORT`、`SERVER_BASE_PATH`（默认 `healthcare`）、`PUBLIC_BASE_URL`、`MYSQL_DATABASE/USER/PASSWORD/ROOT_PASSWORD`、`MYSQL_DSN`、`BIND_CODE_TTL`、`SIGN_MAX_SKEW`、`NONCE_TTL`、`RATE_LIMIT_PER_MINUTE`、`BIND_REDEEM_PER_HOUR`、`CHANGES_RETENTION`、`MAX_BODY_BYTES`、`HTTP_READ_TIMEOUT`、`HTTP_WRITE_TIMEOUT`。未设置的选项均有安全默认值。

### 7.3 设备身份与请求鉴权（无账号的核心）
- 首次启动时，两端各自生成 **Ed25519** 密钥对（BouncyCastle 软件实现，兼容 Android 8.0+）；32 字节私钥种子使用 **Android Keystore** 中不可导出的 AES-256-GCM 密钥加密后保存在应用私有存储，服务端只保存公钥。
- 注册：`POST /v1/devices/register`，请求体含 `role`（elder/family）、`platform`、`public_key`、并对服务端下发的注册挑战或请求体自签名以证明持有私钥；服务端返回 `device_id`（UUID）。设备公钥即身份，无密码、无手机号。
- 后续每个请求携带：`X-Device-Id`、`X-Timestamp`、`X-Nonce`、`X-Signature`，签名内容为 `METHOD \n PATH \n SHA256(body) \n timestamp \n nonce`。
- 服务端校验：设备存在且未吊销 → 时间戳偏差 ≤ 300s → nonce 未使用过（`request_nonces` 表，TTL 10 分钟，定时清理）→ Ed25519 验签通过。
- 全程强制 HTTPS（TLS 1.2+）；服务端仅存公钥。限流：单设备 120 次/分钟；绑定码兑换每 IP/设备 10 次/小时。
- 无账号体系的已知代价：卸载/换机后 `device_id` 变化，原有绑定与云端数据无法自动找回——长辈需重新展示二维码绑定；二期提供"本地加密备份文件导入/导出"缓解换机问题。

### 7.4 扫码绑定流程
1. 长辈端进入"家属查看"，首次使用先注册设备；点击"生成绑定二维码"调用 `POST /v1/bind-codes`。
2. 服务端生成 32 字节随机码（Base32 展示），只存 `SHA256(code)`，TTL 10 分钟、仅可使用一次，返回 `code` 与过期时间。
3. 长辈端全屏展示二维码，内容为 `healthcare://bind?v=1&s=<api-base-url>&c=<code>`；每次进入页面旧码作废重发。
4. 家属端扫码解析后，确认为长辈端注册的设备，调用 `POST /v1/bindings/redeem {code}`（家属设备签名）。
5. 服务端事务内 `SELECT ... FOR UPDATE` 锁定绑定码记录：校验未过期、未使用、哈希一致 → 创建 `bindings` 记录 → 标记 `used_at`。若长辈开启"需长辈确认"，绑定状态为 `pending`，否则为 `active`。
6. 返回 `elder_id`、长辈昵称（若共享）、共享范围；长辈端收到新绑定后强提醒并刷新家属设备列表（若为 `pending` 则弹出"允许/拒绝"大字确认）。
7. 家属端随即拉取 `snapshot` 开始展示数据。
8. 任一方解除绑定即写入 `revoked_at`；长辈端解除后服务端拒绝家属后续请求（403），家属端自动清空镜像。长辈端可在设置中"清空云端数据"，物理删除该 `elder_id` 下全部同步数据并吊销所有绑定。

二维码安全说明：绑定码是 10 分钟有效的一次性凭证而非长期密钥；数据库仅存哈希；通过 HTTPS 传输；限制兑换频率；长辈端可随时撤销全部家属设备，故截图泄露的风险窗口极小。

### 7.5 数据同步协议
- **同步实体白名单**：`profile`（仅共享字段）、`medication`、`medication_schedule`、`medication_log`、`followup`。饮食偏好、饮食查询记录、紧急联系人不上云。
- **版本与幂等**：每个实体带 `id`（客户端 UUID）、`version`（长辈端单调修订号）、`deleted`、`payload`。长辈端仅有一个写入者，服务端按 `(elder_id, entity, entity_id)` 比较 `version`，仅当新版本更大时 upsert，否则忽略（幂等，重试安全）。
- **推送**（长辈端）：`POST /v1/sync/push`，`changes` 每批 ≤ 200 条。服务端在单个事务中 upsert `sync_objects` 并为每条变更追加 `sync_changes`（自增 `seq` 作为全局顺序），返回已接受的最大 `seq`。长辈端记录 `last_pushed_seq`，成功后标记本地队列已同步；网络失败由 WorkManager 指数退避重试。
- **拉取**（家属端）：`GET /v1/elders/{elder_id}/changes?since_seq=<n>&limit=200`，返回按 `seq` 升序的变更与 `next_seq`；`since_seq=0` 或游标已被压缩清理时返回 `410`，客户端改调 `snapshot` 全量重建。
- **顺序与时间**：以服务端 `seq` 为唯一顺序来源，不信任客户端时钟排序；业务时间（计划服药时间等）以长辈端生成的 `local_date/local_time` 字符串保存，家属端按长辈 `timezone` 解释展示。
- **共享范围过滤**：数据全量存储于服务端（便于长辈重新开启开关后历史仍可看），但拉取接口每次按 `share_settings` 实时裁剪——未共享的实体绝不下发；家属端收到范围缩减后删除本地对应镜像。
- **变更日志保留**：`sync_changes` 保留 90 天并定期归档/压缩，记录 `compaction_seq`；更早的游标统一走 `snapshot`。
- **触发时机**：长辈端本地写入后 5 秒防抖入队；App 回到前台、网络恢复（`NetworkCallback`）、周期任务时触发同步。所有同步失败只影响家属端可见性，不影响本地记录。

### 7.6 MySQL 表设计
```sql
-- 设备（两端共用，公钥即身份）
devices(id CHAR(36) PK, role ENUM('elder','family') NOT NULL, platform VARCHAR(16),
        pubkey VARBINARY(32) NOT NULL UNIQUE, created_at DATETIME(3) NOT NULL,
        last_seen_at DATETIME(3), revoked_at DATETIME(3) NULL)

-- 一次性绑定码（只存哈希）
bind_codes(id CHAR(36) PK, code_hash BINARY(32) NOT NULL UNIQUE,
           elder_device_id CHAR(36) NOT NULL, expires_at DATETIME(3) NOT NULL,
           used_at DATETIME(3) NULL, created_at DATETIME(3) NOT NULL,
           KEY idx_elder(elder_device_id))
-- 注：重新生成码时将同长辈未使用的旧码置为失效

-- 绑定关系（长辈 1 : N 家属设备）
bindings(id CHAR(36) PK, elder_device_id CHAR(36) NOT NULL, family_device_id CHAR(36) NOT NULL,
         status ENUM('pending','active','revoked') NOT NULL, elder_label VARCHAR(64),
         created_at DATETIME(3) NOT NULL, confirmed_at DATETIME(3), revoked_at DATETIME(3),
         KEY idx_elder(elder_device_id, status), KEY idx_family(family_device_id, status))
-- 同对设备仅允许一条非 revoked 记录，由服务层事务校验

-- 长辈共享设置
share_settings(elder_device_id CHAR(36) PK, share_meds TINYINT(1) DEFAULT 1,
               share_followups TINYINT(1) DEFAULT 1, share_stock TINYINT(1) DEFAULT 1,
               share_profile TINYINT(1) DEFAULT 0, share_diet TINYINT(1) DEFAULT 0,
               require_confirm TINYINT(1) DEFAULT 0, updated_at DATETIME(3))

-- 最新对象快照
sync_objects(elder_id CHAR(36) NOT NULL, entity VARCHAR(32) NOT NULL, entity_id CHAR(36) NOT NULL,
             version BIGINT NOT NULL, deleted TINYINT(1) NOT NULL DEFAULT 0,
             payload JSON NOT NULL, updated_at DATETIME(3) NOT NULL,
             PRIMARY KEY (elder_id, entity, entity_id))

-- 增量变更日志（增量拉取来源）
sync_changes(seq BIGINT UNSIGNED AUTO_INCREMENT PK, elder_id CHAR(36) NOT NULL,
             entity VARCHAR(32) NOT NULL, entity_id CHAR(36) NOT NULL,
             version BIGINT NOT NULL, deleted TINYINT(1) NOT NULL, payload JSON NOT NULL,
             created_at DATETIME(3) NOT NULL, KEY idx_elder_seq(elder_id, seq))

-- 请求防重放
request_nonces(device_id CHAR(36) NOT NULL, nonce BINARY(16) NOT NULL,
               expires_at DATETIME(3) NOT NULL, PRIMARY KEY (device_id, nonce), KEY idx_exp(expires_at))
```

### 7.7 API 一览
所有路径均相对于 `/<SERVER_BASE_PATH>`（默认 `/healthcare`）。

| 方法 | 路径 | 调用方 | 说明 |
|---|---|---|---|
| POST | `/v1/devices/register` | 两端 | 注册设备公钥，返回 `device_id` |
| POST | `/v1/bind-codes` | 长辈 | 生成一次性绑定码（10 分钟有效） |
| POST | `/v1/bindings/redeem` | 家属 | 用绑定码兑换绑定 |
| GET | `/v1/bindings` | 两端 | 长辈看已绑家属；家属看待确认/已绑定长辈 |
| POST | `/v1/bindings/{id}/confirm` | 长辈 | 确认或拒绝 `pending` 绑定 |
| DELETE | `/v1/bindings/{id}` | 两端 | 解除绑定（长辈解除=撤销访问） |
| PUT | `/v1/share-settings` | 长辈 | 更新共享范围与确认开关 |
| DELETE | `/v1/elders/me/data` | 长辈 | 清空云端数据并吊销全部绑定 |
| POST | `/v1/sync/push` | 长辈 | 批量推送实体变更，返回最新 `seq` |
| GET | `/v1/elders/{id}/snapshot` | 家属 | 拉取全量共享数据（按共享范围过滤） |
| GET | `/v1/elders/{id}/changes?since_seq=` | 家属 | 增量拉取；游标失效返回 410 |
| GET | `/healthz` `/readyz` `/metrics` | 运维 | 健康检查与指标 |

错误响应统一为 `{"code":"BIND_CODE_EXPIRED","message":"...","request_id":"..."}`，中文文案由客户端按 `code` 映射，避免服务端耦合 UI。

### 7.8 部署（Docker 双容器：Go 服务 + MySQL）与配置
```bash
cd server
cp .env.example .env      # 按需修改端口、base path、MySQL 密码等
docker compose up -d --build
curl http://<服务器IP>:19355/healthcare/healthz
```
- **双容器编排**：`docker-compose.yml` 定义两个 service：
  - `mysql`（容器名 `healthcare-mysql`，镜像 `mysql:8.4`）：首次启动时按 `.env` 中的 `MYSQL_DATABASE` / `MYSQL_USER` / `MYSQL_PASSWORD` / `MYSQL_ROOT_PASSWORD` 初始化业务库与账号；数据保存在命名卷 `healthcare_mysql_data`（`/var/lib/mysql`）；**3306 不发布到宿主机**，仅在 compose 内部网络可达，并配置 `mysqladmin ping` 健康检查。需要本机客户端连接时可取消 compose 中 `ports` 注释仅绑定 `127.0.0.1`。
  - `healthcare`（容器名 `healthcare-server`）：`Dockerfile` 多阶段构建，运行阶段为 `debian:bookworm-slim`，只包含 Go 可执行文件；compose 通过 `environment` 将 `MYSQL_HOST` 覆盖为服务名 `mysql`，并在 `depends_on: condition: service_healthy` 下等 MySQL 健康后启动。服务启动时先连接目标库并执行迁移，连不上数据库会退出并由 `restart: unless-stopped` 重试。
  - 查看状态：`docker compose ps`（两个容器均应为 `healthy`）；查看日志：`docker compose logs -f healthcare` / `docker compose logs -f mysql`。
- **腾讯云国内镜像源**：
  - 基础镜像 `golang:1.23-bookworm`、`debian:bookworm-slim`、`mysql:8.4` 默认通过 `DOCKER_IMAGE_REGISTRY=mirror.ccs.tencentyun.com/library`（`.env` 可配）从腾讯云内网镜像拉取。
  - 运行阶段 Debian 的 `apt` 源替换为 `https://mirrors.cloud.tencent.com`（`/etc/apt/sources.list.d/debian.sources`），并先从构建阶段复制 CA 证书以支持 HTTPS（腾讯镜像 HTTP 会 302 到 HTTPS）。
  - Go 依赖已全部 `vendor` 到 `server/vendor/`，构建阶段不访问 Go 模块代理，无需额外配置 GOPROXY。
  - 若构建机不在腾讯云内网、无法解析 `mirror.ccs.tencentyun.com`，把 `.env` 中的 `DOCKER_IMAGE_REGISTRY` 改为 `docker.io/library`（或 `docker.m.daocloud.io/library` 等其他镜像源）后重新执行 `docker compose up -d --build` 即可；`apt` 腾讯源公网可用。
- **HTTP 接口**：容器直接暴露 HTTP 端口（默认 `HOST_PORT=19355` 映射到容器内 `HTTP_PORT=8080`），不内置 TLS 终结。生产环境建议在前面加 Nginx/Caddy 做 HTTPS 反向代理并设置 `PUBLIC_BASE_URL`（例如 `https://health.example.cn`），客户端扫码后二维码中的后台地址即为 `PUBLIC_BASE_URL + "/" + SERVER_BASE_PATH`；不设置时二维码中的地址由请求的 `Host`/`X-Forwarded-Proto` 推导。
- **base path 配置**：`SERVER_BASE_PATH` 默认 `healthcare`，所有 API 路径为 `/healthcare/v1/...`，健康检查为 `/healthcare/healthz`；改为其他值（如 `hc`）即变成 `/hc/v1/...`；设为 `/` 时路由挂在根路径（`/v1/...`）。该值同时影响客户端签名所用路径，扫码绑定后客户端自动使用二维码里的完整地址，无需额外配置。
- **`.env` 主要选项**：
  | 变量 | 默认 | 说明 |
  |---|---|---|
  | `HOST_PORT` / `HTTP_PORT` | 19355 / 8080 | 宿主机发布端口（默认 19355）/ 容器内服务监听端口 |
  | `SERVER_BASE_PATH` | `healthcare` | API 路由前缀 |
  | `PUBLIC_BASE_URL` | 空 | 对外可访问的源地址（协议+域名，不含 base path），用于生成二维码 |
  | `ALLOW_PROXY_STRIPPED_PREFIX` | `false` | 反向代理（如 tfproxy `EntryPass`）转发时会剥掉 `/healthcare` 前缀，设为 `true` 后后端同时挂载根路径，并在验签时自动补回 `/<SERVER_BASE_PATH>`；未开启、`SERVER_BASE_PATH=/` 或路径已带前缀时行为不变 |
  | `MYSQL_HOST` / `MYSQL_PORT` | 127.0.0.1 / 3306 | 本地 `go run` 时的连接地址；compose 中 `MYSQL_HOST` 会被覆盖为 `mysql`，`MYSQL_PORT` 保持 3306 |
| `MYSQL_DATABASE` / `MYSQL_USER` / `MYSQL_PASSWORD` / `MYSQL_ROOT_PASSWORD` | healthcare / … | MySQL 容器首次初始化数据卷时创建；修改后仅对新卷生效 |
  | `MYSQL_DSN` | 空 | 可选，填写后完全覆盖上面的 MySQL 连接配置（用于外部数据库；此时仍会启动 mysql 容器但服务不连它） |
  | `BIND_CODE_TTL` | 600 | 绑定码有效期（秒） |
  | `SIGN_MAX_SKEW` / `NONCE_TTL` | 300 / 600 | 签名时间窗 / nonce 保留时间（秒） |
  | `RATE_LIMIT_PER_MINUTE` / `BIND_REDEEM_PER_HOUR` | 120 / 10 | 单设备每分钟请求上限 / 单 IP 每小时兑换绑定码上限 |
  | `CHANGES_RETENTION` | 7776000 | 变更日志保留秒数（90 天），过期后压缩 |
  | `MAX_BODY_BYTES` / `HTTP_READ_TIMEOUT` / `HTTP_WRITE_TIMEOUT` | 1MB / 15s / 20s | 请求体上限与超时 |
- **运维**：数据卷定期 `mysqldump` 备份；单实例即可支撑数千级设备，服务几乎无状态（nonce 入 MySQL）；`/metrics` 暴露请求量、绑定数、同步量、验签失败数等指标；日志不打印请求体与业务载荷，仅记录方法、路径、状态码与耗时。国内部署使用自有域名并完成 ICP 备案，数据存放境内。

## 8. 隐私、安全与合规

- **数据分类**：服药记录、病种属于敏感个人信息。开启家属共享属于向第三方（家属）提供数据，长辈端须单独同意，并以通俗语言说明共享内容、接收方（已绑定家属设备）、保存位置（云端）及撤回方式（一键解绑 + 清空云端）。
- **最小必要**：不上云手机号、姓名、紧急联系人、饮食记录；昵称可选且仅用于展示；药品照片仅存本机，不同步。
- **长辈端本地**：Room 位于应用私有目录；最近任务预览默认遮蔽（`FLAG_SECURE` 或遮罩，可关）；不集成广告/统计 SDK；未开启家庭共享时无任何网络流量。
- **传输与云端**：后台原生提供 HTTP 接口，**生产环境必须通过 HTTPS 反向代理对外**（本文开发/联调阶段为方便局域网使用允许明文 HTTP，`usesCleartextTraffic` 发布前应关闭）；服务端不存私钥；绑定码仅存哈希；MySQL 启用磁盘加密或云盘加密，账号最小权限；应用层数据不写日志。
- **授权管理**：长辈随时可撤销单个/全部家属设备；撤销后家属端立即失去访问权限并清除本地数据；长辈可一键物理删除云端数据。
- **设备丢失**：无账号体系下，设备本身即凭证；长辈端可通过"全部解绑 + 清空云端"阻断家属访问，家属端可在设置中解绑。App 不保存额外明文凭证。
- **二期推送/OCR**：OCR 与语音识别必须端侧完成；若引入推送通道，仅传设备令牌与通用提醒文案，不传健康内容。
- **合规边界**：仅做健康管理与记录，属非医疗器械类健康应用；不引入诊断、处方或个体化治疗方案；作为网络服务运营方需落实《个人信息保护法》《数据安全法》及网络安全等级保护相关要求，上线前完成隐私政策、用户协议与个人信息收集清单。

## 9. 测试与验收

### 9.1 测试策略
- **长辈端单元测试**：提醒时间计算（跨月/跨年/隔天/疗程结束/时区变更/宽限期）、多病种约束合并、相互作用匹配、依从率统计。
- **长辈端仪器测试**：Room 迁移；AlarmManager 调度与触发；通知 Action 写记录；开机/改时间重建；同步元数据（version/deleted）自动维护。
- **长辈端 UI 测试**：核心路径（录入→提醒→打卡→补录；选病种→饮食建议→食物详情；生成二维码→撤销家属）；200% 字体缩放截图回归。
- **同步与网络测试**：MockWebServer 测 push 重试幂等、pull 分页、410 转 snapshot、令牌失效；断网下全功能可用。
- **服务端测试**：Go 单元测试 + testcontainers 集成测试（真实 MySQL）：验签/时间窗/重放拒绝、绑定码单次使用与并发兑换、pending 确认、解绑后数据不可访问、共享范围过滤、push 版本比较幂等、change 游标分页、清空数据。
- **家属端测试**：扫码解析、镜像应用、解绑清理、本地事件去重与通知。
- **专项测试**：TalkBack 朗读顺序、色盲模拟、低视力老人可用性测试（8~12 人）、主流厂商 ROM 真机矩阵（熄屏待机 12 小时提醒到达率）、家属端后台 15 分钟同步到达率。
- **内容测试**：来源完整率 100%、审校留痕齐全、免责声明存在。

### 9.2 验收标准（节选）
| 场景 | 标准 |
|---|---|
| 新建一条用药提醒 | 新用户独立完成，平均 ≤ 5 步 |
| 服药打卡 | 从通知到完成 ≤ 2 次点击 |
| 提醒到达 | 熄屏待机 12 小时，精确闹钟模式误差 ≤ 1 分钟，到达率 100%，与网络无关 |
| 扫码绑定 | 无障碍用户按引导完成绑定 ≤ 3 步；绑定码 10 分钟过期、仅可用一次；过期/重复兑换返回明确错误 |
| 家属查看 | 绑定后 1 分钟内可见全量数据；长辈打卡后家属端最迟 15 分钟（后台）或打开即见最新数据 |
| 共享控制 | 关闭某项后家属端无法再拉取且本地对应数据被清除；解绑后家属端数据被清空、接口返回 403 |
| 隐私 | 未开启家属查看时无网络请求；上云数据仅限白名单实体；日志无业务载荷 |
| 饮食建议 | 八大病种建议均有出处；食物详情含营养、慎吃提示与来源；多病种并存不出现矛盾建议 |
| 适老化 | 默认字号 ≥ 18sp，放大至 200% 不截断；主按钮高度 ≥ 64dp；TalkBack 全流程可用 |
| 服务可用性 | 单实例 99.5%；备份可恢复演练通过 |

### 9.3 成功指标（上线后）
- 用药提醒 7 日依从打卡率、漏服后补录率；
- 复查提醒按时完成率；
- 绑定成功率、绑定后 7 日家属端活跃率、家属查看后的长辈打卡率变化；
- 核心任务可用性测试成功率 ≥ 90%，SUS ≥ 75；崩溃率 < 0.5%，无提醒丢失投诉。

## 10. 迭代计划（建议）

| 阶段 | 内容 | 周期 |
|---|---|---|
| M0 内容与设计 | 八大病种食养内容、食物/药品/相互作用源文件与审核流程、适老设计规范、原型与老人可用性走查 | 3 周 |
| M1 用药闭环 | 长辈端数据层、录入向导、提醒调度、通知打卡、补录、余药、复查提醒 | 3 周 |
| M2 饮食模块 | 内容库导入、八病种饮食原则、食物库、今日怎么吃、相互作用提示 | 3 周 |
| M3 云端与家属端 | Go 服务（设备/绑定/同步/共享设置）、MySQL 迁移与部署、家属端扫码/总览/轮询通知、长辈端共享管理与同步队列 | 4 周 |
| M4 适老与打磨 | 语音朗读、权限引导、厂商 ROM 适配、无障碍与合规检查、摘要导出、压测与备份演练 | 2 周 |
| 二期 | 端侧 OCR、离线语音录入、报告归档、本地加密备份/换机恢复、厂商推送通道 | — |

## 11. 风险与对策
| 风险 | 对策 |
|---|---|
| 国产 ROM 杀后台/延迟提醒 | `setAlarmClock` + 权限/白名单引导 + 真机矩阵；降级策略 + 首页补录 |
| 国产 ROM 限制家属端后台同步 | WorkManager 15 分钟 + 打开即刷新 + 数据新鲜度提示 + 权限引导；二期接厂商推送 |
| 二维码被截图或偷拍 | 10 分钟 TTL、一次性、仅存哈希、限流；默认即时绑定但强提醒长辈、可一键撤销；可选开启"需长辈确认" |
| 无账号导致换机/重装丢失绑定与数据 | 明确产品预期；二期提供本地加密备份导入/导出；长辈重新展示二维码即可重新绑定 |
| 云端故障或不可用 | 长辈端本地优先，提醒/打卡/饮食不受影响；同步队列断点续传；健康检查与备份恢复演练 |
| 云端数据泄露 | 最小化上云字段；仅公钥与哈希存储；HTTPS + 磁盘加密；严格共享范围过滤与权限校验；日志脱敏 |
| 八个病种内容量大、审校压力高 | 统一内容模板与约束标签；分病种并行编写、统一三方审校；CI 校验来源完整性 |
| 多病共存饮食建议冲突 | 只输出原则与慎吃提示，个体化交医生/营养师；冲突时明确提示 |
| 药品信息出错或过时 | 以官方说明书为准，保留来源与版本，随版本更新内容包 |
| 老人不会用或误操作 | 大字大按钮、单页单任务、可撤销、语音朗读、现场可用性测试 |
| 合规（敏感个人信息上云） | 单独同意、隐私政策、境内存储、撤回机制、可删除；不诊断、不售药、不调剂量；普通食品不宣称疗效 |
| 通知权限被拒 | 首次启动引导 + 状态检测；未授权时首页持续提示并给出开启路径 |

## 12. 开发约定（草案）
- 代码风格遵循 Kotlin 官方规范，长辈端 Compose 组件一律走 `:core:designsystem` 的适老组件，禁止在 feature 中直接写小号字。
- 任何用户可见的医疗/营养文案必须来自内容库并带 `source_id`，禁止硬编码在代码或字符串资源中。
- 新增客户端数据库字段必须提供 Room 迁移与迁移测试；禁止 `fallbackToDestructiveMigration`。服务端结构变更必须通过 `golang-migrate` 迁移脚本，禁止手改线上库。
- 同步相关改动必须同时补充：客户端序列化兼容测试、服务端契约测试、共享范围过滤用例。
- PR 检查清单：适老字号与触控尺寸、TalkBack 文案、网络请求仅在同步路径、无敏感数据进入日志、相关单测/UI/集成测试。

## 13. 已实现代码与运行指南

### 13.1 仓库目录
```
app/                       长辈端 Android App（可独立安装）
family-app/                家属端 Android App
core/                      两端共享：DeviceIdentity、ApiClient、内容模型与 DietEngine
content/                   content.json 源文件 + generate_content.py 生成脚本
server/                    Go 后台（源码 + 迁移 + 测试 + Docker 双容器部署：server + mysql）
README.md                  本文档
```

### 13.2 后台：构建、测试与运行
```bash
# 一键部署（HTTP，默认 http://<host>:19355/healthcare；Go 服务与 MySQL 各一个容器）
cd server && cp .env.example .env && docker compose up -d --build
docker compose logs -f
curl http://127.0.0.1:19355/healthcare/healthz
curl http://127.0.0.1:19355/healthcare/metrics

# 本地开发运行（需本机 MySQL）
cd server && go run ./cmd/server

# 单元/集成测试（无 TEST_MYSQL_DSN 时集成用例自动跳过）
cd server && go test ./...
createdb healthcare_test  # 或 mysql -uroot -e "CREATE DATABASE healthcare_test"
TEST_MYSQL_DSN='root@tcp(127.0.0.1:3306)/healthcare_test?parseTime=true&multiStatements=true&charset=utf8mb4&loc=UTC' go test -count=1 ./...
```
接口前缀由 `SERVER_BASE_PATH` 控制，默认 `healthcare`：`POST /healthcare/v1/devices/register`、`POST /healthcare/v1/bind-codes`、`POST /healthcare/v1/bindings/redeem`、`GET /healthcare/v1/bindings`、`POST /healthcare/v1/bindings/{id}/confirm`、`DELETE /healthcare/v1/bindings/{id}`、`GET|PUT /healthcare/v1/share-settings`、`DELETE /healthcare/v1/elders/me/data`、`POST /healthcare/v1/sync/push`、`GET /healthcare/v1/elders/{id}/snapshot`、`GET /healthcare/v1/elders/{id}/changes?since_seq=`，以及 `GET /healthcare/healthz|readyz|metrics`。

### 13.3 Android：构建与安装
```bash
# 长辈端默认连接线上服务 https://s.galaxyrover.com/healthcare；如需改地址用 -P 指定：
./gradlew :app:assembleDebug -Phealthcare.apiBase=https://s.galaxyrover.com/healthcare
./gradlew :family-app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
#       family-app/build/outputs/apk/debug/family-app-debug.apk
```
- 长辈端 API 地址在构建时写入 `BuildConfig.API_BASE_URL`，默认 `https://s.galaxyrover.com/healthcare`（构建时可用 `-Phealthcare.apiBase=...` 覆盖）。
- 家属端无需预置后台地址：扫长辈端二维码时从二维码的 `s` 参数获取完整后台地址（含 base path）；手动输入时的默认地址为 `https://s.galaxyrover.com/healthcare`。
- 联调流程：启动 server → 安装并打开长辈端（录入用药 → 我的 → 开启家属查看 → 生成二维码）→ 安装并打开家属端 → 扫码 → 确认绑定 → 查看长辈今日用药、依从率、复查、余药和药单。
- 当前为开发构建：允许明文 HTTP 以方便局域网联调；正式发布需配置 HTTPS、关闭明文流量、配置签名与正式隐私政策。

### 13.4 当前实现清单
| 模块 | 已实现 |
|---|---|
| 长辈端用药 | 手动录入（药名/通用名/规格/剂量/多个提醒时间/进餐关系/疗程/余药）、药单列表与删除、今日时间轴、通知/锁屏全屏提醒 + "已服用/稍后10分钟/稍后30分钟/跳过"、漏服判定与补录、7/30 天依从率、余药不足提醒 |
| 长辈端复查 | 复查列表、21 个常见复查模板快速填充、日期/科室/医院/提前天数/注意事项、完成标记与删除；复查报告拍照归档（仅本机，见第 14 章） |
| 长辈端饮食 | 八大病种多选并保存、病种饮食原则（推荐/限制/避免 + 来源 + 朗读）、一日三餐示例、药食相互作用提示（基于已录入药名匹配）、258 种食物搜索（名称/拼音/分类）+ 详情（营养、慎吃、搭配替换、来源）+ 朗读、134 个药品通用名查询（作用/不良反应/注意事项）+ 朗读 |
| 长辈端适老 | 大字号主题（默认正文 20sp、主按钮 64dp 高）、可切换标准/大/特大字号、全屏大按钮流程、语音朗读、紧急呼叫 120、通知/精确闹钟/电池设置引导；多成员头像切换（第 14 章） |
| 长辈端家属共享 | 开启/关闭（关闭即删除云端数据并解绑）、生成 10 分钟一次性二维码（本地 ZXing 绘制）、共享范围开关、需确认开关、绑定确认弹窗、已绑定家属列表与撤销、立即同步、清空云端数据并解绑 |
| 家属端 | 相机扫码绑定（CameraX + ML Kit 端侧识别）+ 手动输入备用、长辈列表与异常角标、长辈详情（今日用药/依从率/复查/余药/药单/基本档案）、解除绑定、15 分钟周期同步 + 打开即刷新、漏服/复查/余药本地通知 |
| 后台 | Go 全部 API、Ed25519 无账号设备身份、扫码绑定（一次性/过期/并发单次使用/需确认）、共享范围服务端过滤、增量同步（幂等、游标、410 回退、90 天压缩）、清空数据、限流、指标、JSON 日志、维护任务、MySQL 内嵌迁移、Docker 双容器部署（healthcare-server + healthcare-mysql）与 `.env` 配置 |

### 13.5 与原规划的差异及后续事项
- **依赖注入**：采用轻量 `AppContainer` 手动装配，替代原计划的 Hilt，减少构建复杂度。
- **密钥存储**：Ed25519 密钥对由 BouncyCastle 软件生成（覆盖 API 26+），私钥种子经 Android Keystore AES-256-GCM 加密后落盘；未直接使用 Keystore 内 Ed25519（旧系统不支持）。
- **内容库形态**：权威内容以 `assets/content.json` 随包分发并在内存中加载，替代原计划的预置 SQLite；条目数已扩充至 258 种食物、134 个药品通用名、72 条相互作用、49 条原则、21 个复查模板，并通过 `validate_content.py` 结构校验；**专业人员签字审校仍待完成**（见 `content/REVIEW.md`）。
- **家属端缓存**：使用 JSON 快照缓存 + 增量 changes 合并（SharedPreferences），未单独建 Room 镜像库；告警在家属端本地计算。
- **同步策略**：长辈端每次同步推送当前全部实体（≤200 条分批，服务端按 `version` 跳过未变化项），实现简单且幂等；未做本地待同步队列，同步失败由 WorkManager 周期任务重试。
- **已在第二阶段补齐**：多家庭成员（头像/切换/独立数据与家属端分组）、药盒拍照 OCR、语音录入、就诊摘要 PDF、复查报告归档、本地加密备份/换机恢复、内容库扩充（见第 14 章）。
- **尚未包含**：厂商推送通道、多语言、正式发布签名与上架资料、云端同步复查报告、正式的专业人员签字审校。
- **测试现状**：后台包含真实 MySQL 集成测试并全部通过；Android 已通过 `:app:assembleDebug` 与 `:family-app:assembleDebug` 编译构建，仪器/UI/可用性测试与真机 ROM 矩阵尚未编写和执行。

## 14. 第二阶段实现：多成员与离线增强功能

### 14.1 多家庭成员（爸爸 / 妈妈 ...）
- **数据层**：Room 升级到 v2（`MIGRATION_1_2`，老数据自动归入默认成员“我”）。新增 `profiles` 表保存成员的称呼、头像 emoji、头像底色、关系（爸爸/妈妈/爷爷/奶奶/本人/其他）、出生年份、性别、慢病、过敏；`medications`、`medication_logs`、`followups` 增加 `user_id` 隔离；新增 `reports` 表。同一成员的药单/时间表/服药记录/复查/报告/依从率完全独立。
- **头像与切换**：9 个预设头像（👨 👩 🧓 👴 👵 👦 👧 🧑 👤）+ 8 种底色，圆形头像在首页成员条、“家庭成员”页、“我的”页和家属端都醒目展示。首页顶部横排头像一点即切换当前成员；可添加/删除成员（至少保留一位，删除会级联清理该成员的记录）。
- **提醒与通知**：闹钟触发时按用药所属成员显示“该吃药了（爸爸）：氨氯地平 1 片”；打卡写入对应成员的记录，不影响其他成员。
- **同步与家属端**：每个成员以一条 `profile` 实体（UUID 为主键）同步，药品/记录/复查带 `user_id`；家属端按成员分组显示卡片与详情页头像切换条（多位成员各一张卡片、详情顶部可切换成员），漏服/复查/余药通知按成员分别计算并带称呼。`share_profile` 关闭时服务端仅下发成员显示名/头像/关系（用于分组），出生年份、病种、过敏等敏感字段不下发；开启后才下发完整档案。

### 14.2 内容库扩充与审校
- 新增 `content/extra_data.py`，`generate_content.py` 合并基础条目与扩充条目并去重：8 病种 / 49 条饮食原则 / **258 种食物** / **134 个药品通用名**（作用、常见不良反应、注意事项、别名、来源）/ **72 条药食相互作用** / 8 套三餐示例 / **21 个复查模板**。
- `content/validate_content.py` 校验数量区间、必填字段、名称去重、标签词表、拼音 ASCII、来源声明；`content/REVIEW.md` 记录已完成的检查与待专业人员签字的事项。
- 长辈端“饮食”页新增**药品查询**：搜索通用名/别名/类别 → 药品详情（主要作用、常见不良反应、注意事项、来源、朗读），首页/饮食页所有内容仍完全离线。

### 14.3 药盒拍照 OCR
- 添加用药页点“📷 拍照识别药盒” → `PillOcrScreen`：CameraX 预览 + 拍照，使用 **ML Kit 中文文字识别（端侧离线，不联网）** 识别药盒文字，`OcrParser` 按剂型关键词、批准文号/生产信息过滤规则抽取药名、规格、用法用量，自动填回添加用药表单并提示核对。
- 权限：`CAMERA`（仅进入 OCR 页时申请）；照片只在内存中识别，不保存、不上传。识别为启发式，界面明确提示以药盒和说明书为准。

### 14.4 语音录入
- 通用组件 `VoiceInputButton` 调用系统语音识别（`RecognizerIntent`，zh-CN，`EXTRA_PREFER_OFFLINE=true` 优先离线），无可用语音服务时提示改用手动输入。
- **添加用药**：“🎤 语音录入用药”支持口语描述（如“氨氯地平片，每天一次，每次一片，早上饭后”）；`VoiceParse` 解析时段/中文数字时间（早上八点半、晚上八点等）、一日 N 次（默认 08:00/12:00/18:00 等）、饭前/饭后/随餐/睡前、剂量（片/粒/毫升/毫克等），自动填充表单。
- **添加复查**：“🎤 语音输入复查项目”填入复查项目与备注；**添加家庭成员**支持语音输入称呼；**报告归档**支持语音输入报告名称。

### 14.5 就诊摘要导出
- “我的 → 导出就诊摘要（PDF）”：为当前成员生成 A4 多页 PDF（Android `PdfDocument` 本地绘制），包含基本信息、慢病/过敏、当前用药（剂量/规格/时间/疗程/说明）、近 30 天依从率与各状态次数、近 7 天服药明细、待完成复查、归档报告目录及免责声明。
- 通过 `FileProvider` 以 `application/pdf` 分享或打印，文件仅写入应用缓存目录，由用户主动选择接收方。

### 14.6 复查报告归档
- “复查报告归档”页面：为当前成员添加报告（名称、检查日期、医院/科室、关键结果或医嘱、拍照/从相册选一张照片）；照片复制到应用私有目录 `files/reports/<id>.jpg`，列表展示缩略图与详情；支持删除（同时删照片）。
- 报告仅存本机、**不同步给家属端**，避免敏感就医资料外传；报告标题会出现在就诊摘要 PDF 中。

### 14.7 本地加密备份与换机恢复
- “我的 → 加密备份 / 换机恢复”：导出为 `.hcbak` 文件，内容为全部成员的档案、药单、时间表、服药记录、复查、报告（含照片 base64）的 JSON；密钥由用户密码经 **PBKDF2-HMAC-SHA256（120,000 次、随机 16 字节盐）** 派生 256 位密钥，使用 **AES-256-GCM** 加密，文件格式 `"HCBK1" + salt + iv + ciphertext`。
- 恢复时校验文件头与 GCM 认证标签，密码错误或文件损坏会明确报错；恢复采用事务覆盖本机数据，随后重建提醒并刷新当前成员。备份不包含设备私钥与家属绑定关系，换机后由长辈重新生成二维码让家属绑定即可。

### 14.8 新增依赖与权限（长辈端）
- 依赖：`com.google.mlkit:text-recognition-chinese:16.0.1`（端侧中文 OCR）、CameraX 1.3.4（OCR 拍照；家属端此前已用于扫码）。
- 权限：新增 `CAMERA`（OCR 页按需申请，拒绝后仍可手动填写）；`FileProvider`（`${applicationId}.files`，缓存摘要与报告目录）。
- 仪器/UI 测试与真机验证仍未自动执行：OCR、语音、PDF 分享、备份恢复需在真机或模拟器上完成一轮冒烟测试；OCR 与语音为启发式解析，识别准确性取决于拍摄质量与设备语音服务。
