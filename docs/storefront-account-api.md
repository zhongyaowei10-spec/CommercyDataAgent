# 顾客账号、会话与地址簿接口说明

版本 v1.0 · 2026-12-21 · 对应 `complete-storefront-purchase-flow` 第 1 组（1.1–1.4）

本文件描述顾客自助注册、本人资料与密码维护、地址簿接口，以及登录会话的凭据版本契约。全部接口由同一个 Spring Boot 应用提供，沿用现有登录会话、CSRF 与 `PasswordEncoder`。

## 1. 公开与受保护边界

| 入口 | 方法 | 授权 | 说明 |
|---|---|---|---|
| `/api/auth/register` | POST | 公开（仍校验 CSRF） | 只创建 CUSTOMER，角色不由请求决定 |
| `/api/auth/csrf`、`/api/auth/login` | GET / POST | 公开 | 既有入口，未改变 |
| `/api/auth/session` | GET | 需登录 | 既有入口，未改变 |
| `/api/customer/profile` | GET / PUT | `ROLE_CUSTOMER` | 本人资料 |
| `/api/customer/password` | PUT | `ROLE_CUSTOMER` | 验证原密码后改密 |
| `/api/customer/addresses` | GET / POST | `ROLE_CUSTOMER` | 本人地址簿 |
| `/api/customer/addresses/{id}` | PUT / DELETE | `ROLE_CUSTOMER` | 编辑、删除（DELETE 带 `revision` 查询参数） |
| `/api/customer/addresses/{id}/default` | PUT | `ROLE_CUSTOMER` | 设为默认地址 |

公开入口只精确放开注册这一个写操作，其余一律 `denyAll`；`/api/customer/**` 仍要求顾客角色。地址、图片等新表只对 `commerce_app` 授权，查询、评测参考与事实角色没有新权限。

## 2. 注册

`POST /api/auth/register`，请求体 JSON：

```json
{ "username": "customer-x", "password": "Commerce123!", "nickname": "小橙" }
```

- 用户名：3–32 位 ASCII 字母、数字、下划线或连字符；唯一性按 `LOWER(username)` 判定，与登录一致。提交仅大小写不同的已存在用户名返回 `409`。
- 密码：8–64 个字符，且 UTF-8 编码后不超过 72 字节（bcrypt 上限），避免哈希实现静默截断。
- 昵称：选填，最多 50 个字符，空白视为不设置。
- 请求中提交 `role` 且不是 `CUSTOMER` 时直接返回 `400`，不会创建提权账号。
- 密码只以编码哈希保存；响应只返回 `username`、`nickname`、`role`，不包含密码、哈希或凭据版本。
- 注册同时建立 `customer_profiles` 经营资料行，新顾客订单可参与日常经营查询。
- 注册成功后不自动登录，由页面引导登录。

## 3. 资料与密码

- `GET /api/customer/profile` 返回本人 `username`、`nickname`、`role`。
- `PUT /api/customer/profile` 只接受 `nickname`，用户名与角色不可通过本接口修改。
- `PUT /api/customer/password` 请求体为 `{"currentPassword": "...", "newPassword": "..."}`，成功后返回 `204`。原密码错误返回 `400`，并发改密落败返回 `409`。

## 4. 会话契约

- 登录会话在登录当时保存账号的 `credentials_version`。每次认证请求在授权之前核对数据库当前版本，不一致即清空安全上下文并使该会话失效。
- 修改密码会递增凭据版本，因此该账号在所有浏览器中的既有会话在下一个请求即失效，需要重新登录。
- 被失效的会话仍可访问公开入口（CSRF、登录、注册），否则浏览器无法取得新的 CSRF 令牌而永远无法重新登录；受保护接口返回 `401`。
- 不新增分布式会话设施，不改变 Cookie 属性。
- 前端每次登录创建独立请求作用域（`workspace-session`），商城与后台都使用；退出、失效或换人后，迟到的旧响应不会写回页面。

## 5. 地址簿

- 字段：`recipient`（≤100）、`phone`（≤32，允许数字与 `+ - ( ) 空格`，有效数字 5–20 位）、`street`（≤255），均去除首尾空白后校验，非空。
- 每位顾客最多 20 条，超出返回 `409`。
- 第一条地址自动成为默认地址；显式要求默认时先清除原默认。
- 每位顾客至多一个默认地址，由 `(owner_id) WHERE is_default` 部分唯一索引与顾客级串行锁（`SELECT ... FOR UPDATE`）共同保证。
- 内容编辑与删除必须提交读取到的 `revision`，不一致返回 `409`；编辑会递增修订号。
- 设置默认只改变默认标记，不改变内容修订号，避免仅切换默认就使既有结算预览失效。
- 删除默认地址后，按创建时间与标识选取剩余第一条作为默认；无剩余则不保留默认。
- 所有读写都带服务端 owner 条件，访问他人地址返回 `404`，不返回他人联系方式。
- 订单只保存下单时的地址快照，地址簿的修改与删除不影响历史订单。

## 6. 页面操作

- 商城登录卡片新增「注册顾客账号」，注册成功后回到登录并提示；注册或登录成功后按同源相对路径返回原位置，外站或协议相对地址一律忽略。
- 「账号资料」展示登录账号，可修改昵称；修改密码成功后立即结束本地会话并提示重新登录。
- 「收货地址」维护本人地址，支持新增、编辑、删除与设为默认；结算表单在顾客尚未填写时自动使用默认地址填充。

## 7. 迁移与验证

追加迁移 `V010__customer_accounts.sql`（`accounts.nickname`、`accounts.credentials_version`，迁移前检查 `LOWER(username)` 重名并直接失败）与 `V011__customer_addresses.sql`（`customer_addresses` 表、默认地址部分唯一索引）。既有迁移与种子不改写。

```powershell
# 真实 PG 集成验证（隔离库 commerce_storefront_test，端口 15439）
$env:COMMERCE_PG_STOREFRONT_IT = 'true'
.\backend\mvnw.cmd -f backend/pom.xml test

# 前端单元与真实后端浏览器验收
pnpm --dir frontend test
$env:COMMERCE_TEST_URL = 'http://127.0.0.1:18091'
pnpm --dir frontend exec playwright test --config playwright.storefront.config.cjs
```
