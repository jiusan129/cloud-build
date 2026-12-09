# 宠物运输全程监控小程序

本科毕业设计前端工程（23 页面 / 四端角色 / 微信授权登录，原生小程序，当前数据层为本地 mock）。

## 一、快速开始

1. 微信开发者工具 → 小程序 → 导入项目 → 目录选 `D:/微信开发者工具`
2. AppID 自动带出 `wx966b572b340acba7`，后端服务选「不使用云服务」
3. 详情 → 本地设置：勾选「不校验合法域名、web-view、TLS、HTTPS 证书」
4. 编译即可，启动后进入**首页（游客态）**，底部是悬浮胶囊导航

> 若编译后停在别的页面，检查工具栏「编译模式」是否被设成了自定义页面，改回「普通编译」。

## 二、游客模式与登录时机

小程序打开后**直接进入首页的游客态，不弹登录**。底部是悬浮胶囊导航，五个位置：

**首页 / 下单 /（更多）/ 订单 / 我的**

- **首页**：无需登录，展示平台定位、核心能力（实时定位 / 环境监控 / 智能告警 / 送达预测）、托运流程与技术实现
- **下单**：可打开，未登录时展示「登录后即可下单托运」引导，不加载表单
- **更多**（中间凸起圆钮）：`wx.showActionSheet` 弹出快捷面板，游客看到「帮助中心 / 关于 / 登录」，各角色看到自己的常用功能与「切换身份」
- **订单**：可打开，未登录时展示「登录后查看你的订单」引导，不请求数据
- **我的**：未登录时用户卡显示「微信授权登录」，是**主动登录入口**

登录只发生在真正要用功能的时候。登录成功后由**后端判定角色**决定落到哪个页面，前端不做选择。

> **演示开关**：`utils/config.js` 里 `RESET_ON_LAUNCH = true` 表示每次冷启动（含点「编译」）都清空登录态、回到游客首页。改成 `false` 即为常规的「登录态持久保存」。

## 三、登录与身份判定（微信授权）

### 流程

```
小程序 wx.login()
      ↓ code
POST /auth/wxlogin { code, openid? }
      ↓ 后端 code2session 换 openid
      ↓ 查 sys_user.openid
   ┌──────────────┴───────────────┐
命中员工账号                     没命中
   ↓                              ↓
返回 role = DRIVER/CS/ADMIN    自动注册为客户，role = OWNER
   ↓                              ↓
直接 reLaunch 对应工作台        回到触发登录的页面（首页 / 订单 / 我的）
```

**角色不是用户选的，是后台数据决定的。** 这是和"登录页摆四张角色卡片让人挑"最本质的区别——后者等于没做权限控制。

### 员工怎么被录入

1. 管理员在后台（Spring Boot 管理端）录入员工：姓名、部门、角色、工号，系统生成一个 6 位**绑定码**
2. 员工在小程序里点「微信授权登录」→ 未匹配到员工账号，先以客户身份进入
3. 在登录页点「我是员工」→ 输入**工号 + 绑定码** → `POST /auth/bind`
4. 后端把该微信的 `openid` 写入员工账号，返回正式角色 → 直接进对应工作台
5. 之后该微信每次授权登录都会自动进对应工作台

> 为什么用工号+绑定码而不是手机号：**个人主体的微信小程序无法调用 `getPhoneNumber`（需企业认证）**，毕设用的是个人 AppID，走手机号绑定这条路走不通。绑定码方案同样安全，且不依赖认证资质。

### 一个微信只有一个身份

真实环境里 `openid` 与微信一一对应，所以一个人的微信只能是一种角色。答辩演示需要在一个手机上看到四端界面，因此登录页在 **mock 模式下**额外提供「演示模式 · 模拟不同微信号」：点击即以"另一个已绑定的微信"登录，演示按钮产生的身份**不会**写入本机 openid，退出后依旧是游客。

## 四、四端角色体系

### 演示身份（绑定码）

| 角色 | 姓名 | 工号 | 绑定码 | 首页路由 | 主题色 |
|------|------|------|--------|----------|--------|
| 司机端 | 王强 | `DRV-0231` | `231231` | pages/driver/home/home | 蓝 `#3370FF` |
| 客服端 | 陈静 | `CS-008` | `880088` | pages/cs/home/home | 橙 `#FF8800` |
| 管理员端 | 赵明 | `ADM-001` | `110001` | pages/admin/home/home | 紫 `#8B7CF6` |
| 客户端 | 林小满 | — | 微信授权即自动注册 | pages/index/index | 绿 `#2BA471` |

管理员登录后可在**账号管理 → 员工绑定**里看到这三条员工档案及其微信绑定状态（已绑定 / 待绑定）。

### 各端导航与功能差异

| 角色 | 底部导航（5 个位置，中间为圆钮） | 该角色独有的能力 |
|------|------------------|------------------|
| 客户端（含游客） | 首页 / 下单 / 〔更多〕 / 订单 / 我的 | 下单寄运、宠物档案、取消运单、查看 ETA、确认签收 |
| 司机端 | 工作台 / 任务 / 〔更多〕 / 告警 / 我的 | 接单、上报 GPS 位置、执行交接签收、查看承运运单的环境与轨迹 |
| 客服端 | 工单台 / 运单 / 〔更多〕 / 告警 / 我的 | **处理告警工单**（填写处理说明形成闭环）、全量运单查询、客户回访 |
| 管理员端 | 看板 / 账号 / 〔更多〕 / 运单 / 我的 | 数据看板（7 日趋势、角色分布、承运商排行、系统状态）、**账号启停 + 员工档案与绑定状态** |

### 权限控制实现

`utils/auth.js` 维护四张表：

- `ROLE_LIST`：角色元信息（名称、主题色、首页路由）
- `TABS`：每个角色的底部导航配置（`center: true` 那项渲染为中间圆钮）
- `MORE`：中间圆钮弹出的快捷功能
- `PERMISSIONS`：权限矩阵，如 `order:create` 仅 OWNER、`alarm:handle` 仅 CS/ADMIN、`user:manage` 仅 ADMIN

页面在 `onLoad` 中调用 `auth.guard(['DRIVER'])` 做访问控制；按钮级权限用 `auth.can('alarm:handle')`，例如告警详情的「标记已处理」只有客服和管理员可见。

### 数据隔离

同一份 mock 数据在不同角色下返回不同结果（后端实现 `WHERE` 条件时保持一致）：

- 司机端 `/waybill/list` 只返回自己承运的 3 条运单，告警同理过滤
- 客户端只看自己的运单
- 客服端、管理员端可见全量数据
- 告警处理留痕自动记录当前登录人，如「陈静（客服端）」

### 为什么不用原生 tabBar

小程序原生 `tabBar` 是 `app.json` 中的静态全局配置、最多 5 项、样式几乎不可改，无法按角色切换内容。因此移除原生 `tabBar`，改用 `components/role-tabbar` 自绘：

- **视觉**：左右各留 32rpx 的悬浮胶囊（`border-radius: 58rpx` + 投影），中间凸起 120rpx 圆钮；圆钮下面垫一层更大的白色圆形（`.bump`），让胶囊顶边在圆钮处自然鼓起
- **图标**：全部用 CSS 伪元素绘制（屋顶+屋身 = 首页、圆角方块 = 下单、单据夹 = 订单、头肩 = 我的、圆圈叹号 = 告警、2×2 方块 = 更多），不依赖任何图片或字体文件
- **按角色渲染**：`auth.getTabs(role)` 返回 5 个位置；未登录时回落到客户端那套

每项带 `mode` 字段：`reLaunch` 切根页面 / `navigate` 压栈进入（下单项，保留原生返回箭头）。当前页不属于该角色导航项时组件自动隐藏。

## 五、页面清单（23）

| # | 路由 | 说明 | 所属角色 |
|---|------|------|----------|
| 1 | pages/index/index | 首页：游客展示服务入口（运费/客服/指南/须知）、监控能力、托运流程，客户端展示运单概览 | 全部 |
| 2 | pages/login/login | 微信授权登录 + 员工通道 + 演示身份 | 全部 |
| 3 | pages/bind/bind | 员工身份绑定：工号 + 绑定码 | 员工 |
| 4 | pages/driver/home/home | 司机工作台：今日指标、正在运输、待接单、异常提醒 | 司机端 |
| 5 | pages/cs/home/home | 客服工单台：待处理工单（按级别排序）、回访、已办 | 客服端 |
| 6 | pages/admin/home/home | 管理员看板：核心指标、趋势柱图、角色分布、承运商排行 | 管理员端 |
| 7 | pages/admin/users/users | 账号管理：账号列表（启停）+ 员工绑定视图 | 管理员端 |
| 8 | pages/admin/dispatch/dispatch | 派单中心：待派单 / 已派单两个视角，指派、改派、收回三个动作 | 管理员端 |
| 9 | pages/waybill/list/list | 订单列表：状态筛选 + 搜索 + 分页（未登录显示登录引导，标题与数据按角色变化） | 四端共用 |
| 10 | pages/waybill/detail/detail | 运单详情：状态头、宠物、地址、承运、时间轴 | 四端共用 |
| 11 | pages/order/create/create | 下单寄运：三步表单 + 实时计价（游客看引导，非客户端看拦截提示） | 客户端 |
| 12 | pages/track/track | 实时位置：map 轨迹 + 车辆信息卡 | 四端共用 |
| 13 | pages/env/env | 环境监控：canvas 折线 + 阈值线 + 超标标红 | 四端共用 |
| 14 | pages/alarm/list/list | 告警中心：级别筛选、未处理优先 | 四端共用 |
| 15 | pages/alarm/detail/detail | 告警详情：规则、曲线片段、处理闭环 | 四端共用 |
| 16 | pages/eta/eta | ETA 三模型对比：MAE / 置信度 / 融合结果 | 四端共用 |
| 17 | pages/pet/list/list | 宠物档案：列表 + 弹层表单 | 客户端 |
| 18 | pages/carrier/tasks/tasks | 我的运输任务：接单、上报位置、去签收 | 司机端 |
| 19 | pages/sign/sign | 交接签收：健康检查 + 拍照 + 手写签名 | 司机/客户端 |
| 20 | pages/message/message | 消息通知：告警/运单/系统分类 | 四端共用 |
| 21 | pages/mine/mine | 个人中心：未登录为深色头图 + 登录引导 + 我的订单入口 + 通用菜单，登录后按角色渲染统计与菜单 | 四端共用 |
| 22 | pages/help/help | 帮助中心：折叠 FAQ | 四端共用 |
| 23 | pages/about/about | 关于页：技术栈、算法与实现（DBSCAN / 卡尔曼滤波 / 规则引擎）、数据说明与已知局限 | 四端共用 |

## 六、目录结构

```
├── app.js / app.json / app.wxss     全局入口、路由、全局样式
├── components/
│   ├── role-tabbar/                 悬浮胶囊底部导航（按角色渲染，替代原生 tabBar）
│   ├── status-tag/                  状态标签（运单状态 / 告警级别 / 任务状态）
│   ├── empty-state/                 空状态占位
│   ├── metric-card/                 环境指标卡
│   └── timeline/                    运单状态时间轴
├── utils/
│   ├── auth.js                      角色定义、导航与权限矩阵、登录态、openid、页面守卫
│   ├── config.js                    环境切换、阈值常量、演示开关
│   ├── request.js                   统一请求封装（mock / 真实接口共用）
│   └── util.js                      时间、金额、距离格式化
├── mock/
│   ├── index.js                     接口路由表（与 Controller 路径一一对应）
│   ├── waybill.js  pet.js  alarm.js  业务数据
│   ├── env.js                       确定性环境序列生成器（49 点 / 24h）
│   ├── eta.js  message.js  carrier.js
│   └── user.js                      四个角色账号 + 员工档案 + openid 绑定关系
└── pages/                           23 个页面
```

## 七、切换真实后端

打开 `utils/config.js`：

```js
const ENV = 'mock'   // 改成 'dev' 即请求 http://localhost:8080/api/v1
```

`request.js` 中 mock 与真实请求走同一套调用签名，页面代码无需改动。
所有接口统一返回 `{ code: 200, message: 'success', data: {...} }`。

### 接口清单

```
POST /auth/wxlogin           微信授权登录（code → openid → 判定角色），返回 token + role + user + openid + bound
POST /auth/bind              员工首次绑定工作身份（workNo / bindCode / openid）
POST /auth/demo              演示用：模拟另一个已绑定的微信号
POST /auth/login             账号密码登录（Web 管理端备用）
POST /auth/logout            退出登录
GET  /home/overview          客户端首页概览
GET  /driver/home            司机工作台（今日指标 + 待接单 + 进行中 + 告警）
GET  /cs/home                客服工单台（待处理工单 + 已办）
GET  /admin/dashboard        管理员看板（指标 + 趋势 + 排行 + 角色分布 + 系统状态）
GET  /admin/users            账号列表（role / keyword）
POST /admin/user/toggle      启用 / 停用账号
GET  /admin/staff            员工档案 + 微信绑定状态
GET  /waybill/list           运单分页（status / keyword / page / pageSize，按角色过滤）
GET  /waybill/detail         运单详情（含 timeline、route）
POST /waybill/create         创建运单
POST /waybill/cancel         取消运单
GET  /env/series             环境序列（waybillNo）
GET  /alarm/list             告警列表（level / onlyUnhandled，按角色过滤）
GET  /alarm/detail           告警详情
POST /alarm/handle           处理告警（记录当前登录人为处理人）
GET  /pet/list               宠物档案列表
POST /pet/save               新增或更新宠物
POST /pet/delete             删除宠物
GET  /eta/compare            ETA 三模型对比
GET  /message/list           消息列表
POST /message/read           标记已读
GET  /carrier/tasks          承运任务
POST /carrier/pickup         接单
POST /sign/submit            提交签收
GET  /user/profile           当前登录用户信息
```

### 后端表结构（已落地，以 `sql/01_schema.sql` 为准）

> 这一节原是前端阶段的「建议」，现已全部实现。早期版本建议单独建 `sys_staff` 存员工档案，
> 后来按指导教师「表偏多」的意见把员工档案并进了 `sys_user`：档案与账号是 1:1，
> 拆两张表只是多一次 join。字段名以建表脚本为准，接口返回结构见后端 README。

```sql
-- 所有用户（客户 + 员工）统一在 sys_user
sys_user(
  id, openid UNIQUE, unionid, nickname, avatar, phone,
  role_code ENUM('OWNER','DRIVER','CS','ADMIN') DEFAULT 'OWNER',
  status ENUM('ACTIVE','DISABLED','UNBOUND') DEFAULT 'ACTIVE',
  created_at, last_login_at,

  -- 员工档案（原 sys_staff，并入主表）
  work_no, bind_code, bind_status, bind_at, bind_openid, dept, plate_no,
  -- 订阅消息额度（原 message_subscribe，并入主表）
  sub_alarm_quota, sub_alarm_total, sub_alarm_banned,
  sub_eta_quota, sub_eta_total, sub_eta_banned, sub_updated_at
)
```

关键实现点：

1. **openid 只能服务端拿**：`https://api.weixin.qq.com/sns/jscode2session?appid=&secret=&js_code=&grant_type=authorization_code`，appsecret 绝不能出现在小程序端
2. **绑定码用完即焚**：认领成功后 `bind_code` 置空；再有人拿同一个码来试，提示会区分「该工号已绑定其他微信」和「绑定码已失效」两种情况
3. **角色不能只信前端**：token 里带 role，但拦截器每个请求回查一次主键，用库里的最新状态判定 —— 后台点「停用」后下一个请求就拦住，不用等 token 过期
4. **停用账号要拦**：`status = DISABLED` 时拒绝签发 token；已签发的旧 token 在下一个请求被拦截器打回 401

## 八、实现说明与限制

- **角色由后端决定**：登录页只有「微信授权登录」一个主按钮，没有"选择我是谁"的入口，避免权限形同虚设；演示按钮仅存在于 mock 模式，用于答辩时在一个手机上展示四端。
- **多角色数据隔离**：前端通过 `auth.guard` 与按钮级 `auth.can` 控制可见性，mock 层按角色过滤数据；真实后端必须再做一次服务端鉴权。
- **地图轨迹**：用 `polyline` 画路径、`circles` 标起终点与当前位置，不依赖任何图片资源；轨迹每 3 秒推进一个点模拟 GPS 上报。
- **环境曲线**：`canvas type="2d"` 手绘，含阈值虚线、超标点标红；数据由线性同余伪随机生成，同一运单每次进入形状一致。
- **签收签名**：`canvas 2d` + touch 事件手写，提交前校验健康项、姓名、签名三者齐全。
- **无图片依赖**：宠物头像用「首字 + 色块」，底部导航图标用 CSS 伪元素绘制，工程内不含任何 png / svg / 字体文件。
- **客服入口**：`config.SERVICE_PHONE` 是演示号码（400-800-1234），首页「客服热线」与「我的 → 在线客服」共用同一常量，拨号会真的拉起系统拨号盘，但号码不可达。
- **分享**：首页与运单详情页实现了 `onShareAppMessage`（首页另有 `onShareTimeline`），其余页面未开放分享，避免把需要登录的页面转给未登录用户。
- **定位权限**：`app.json` 已声明 `permission.scope.userLocation` 与 `requiredPrivateInfos: ["getLocation"]`，缺任一项真机调用 `wx.getLocation` 会直接失败。除此之外，还需在「微信公众平台 → 开发管理 → 接口设置」申请开通地理位置接口；未开通时司机端「上报位置」会自动降级为模拟坐标上报并提示，不会卡住演示。
- **限制**：当前无后端联调、无真实定位与传感器；mock 的 openid 是 `code` 派生的假值，真实环境必须由 `code2session` 获取；ETA 的 MAE 来自仿真轨迹。
- **仿真数据已重建**：v1 的距离与时长互不相干（138 km 走 25 小时，隐含均速 3.7 km/h，而注释写着设计车速 80 km/h），环境曲线又把 49 个点铺成 24 小时。现在改由 `dataset/gen.py` 按「速度积分出时间」重新生成，三张运单的实际均速为 54.6 / 58.3 / 38.2 km/h，`mock/waybill.js`、`mock/env.js`、`mock/alarm.js` 均已按生成结果对齐。生成器与校验报告见 `C:\Users\Admin（无密码）\WorkBuddy\2026-10-26-12-31-23\dataset\`。

## 九、告警订阅消息（微信推送）

告警中心顶部有一张订阅卡片，只对**宠物主**和**司机**显示——客服与管理员是坐席/后台角色，站内处理即可，不需要手机推送。

### 为什么要本地记账

微信订阅消息的规则是「**一次订阅、一次推送**」：用户点一次「允许」，服务端只能推一条，推完即失效。所以不能只判断"有没有订阅过"，必须记额度：

| 状态 | 卡片文案 | 按钮 |
|---|---|---|
| 未订阅 | 开启告警提醒 | 开启 |
| 额度 > 0 | 还可接收 N 条微信推送 | 续订 |
| 被关闭（`ban` / `errCode 20004`） | 订阅消息已被关闭 | 去设置 |

额度存在 `wx.setStorageSync('sub_quota')`，由 `utils/subscribe.js` 维护；用户每点一次「允许」加 1，服务端每推一条调一次 `consume()` 减 1。客服处理告警走站内，不占额度。

### 接入真实模板

1. 微信公众平台 → 功能 → 订阅消息 → 选用模板（建议「设备报警通知」类），拿到模板 ID
2. 把 ID 回填到 `utils/config.js`：

```js
SUBSCRIBE: {
  enabled: true,
  templates: { alarm: '你的模板ID', eta: '你的模板ID' }
}
```

3. 后端在 `POST /message/subscribe` 落库（`message_subscribe` 表：`user_id`、`tmpl_key`、`quota`），推送前查额度，额度为 0 时降级为站内消息

**未填模板 ID 时**：`mock` 环境下 `subscribe.request()` 走模拟分支，直接返回 `accept` 并加 1 额度，卡片右上角标一个「演示」小标签。这样即使没有企业主体、申请不到模板，答辩也能把交互完整演示一遍，且不会假装成真实推送。

### 代码位置

- `utils/subscribe.js`：`status()` / `request()` / `consume()` / `setBanned()`
- `pages/alarm/list`：订阅卡片与三种状态的文案切换
- `mock/message.js`：订阅台账 `subscriptions`，配合 `POST/GET /message/subscribe` 演示服务端记账

### 注意

`wx.requestSubscribeMessage` 必须在**用户点击事件的同步调用栈**里发起，放到 `onLoad` / `onShow` 里会直接失败。本实现把它放在卡片的 `bindtap` 里，不要改成页面加载自动弹出。
