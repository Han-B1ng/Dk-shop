# M0 + M1 接口

根路径为 `/api/v1`。完整结构见本地 [Swagger UI](http://127.0.0.1:18080/swagger-ui/index.html) 与 [OpenAPI](http://127.0.0.1:18080/v3/api-docs)。商城与后台均通过 Vite 代理同源请求，使用同一主机时共享会话。管理员与普通用户并行验证请使用不同浏览器上下文。

| 权限 | 方法 | 路径 | 用途 |
|---|---|---|---|
| 公开 | GET | /health | 应用存活检查 |
| 公开 | GET | /auth/csrf | 获取当前会话 CSRF 令牌 |
| 公开 | POST | /auth/register | username、password，创建普通用户 |
| 公开 | POST | /auth/login | 登录并更换会话 |
| 公开 | GET | /auth/me | 用户名与 admin 标记，游客用户名为空 |
| 登录 | POST | /auth/logout | 注销，成功返回 204 |
| 公开 | GET | /site/config | 店名、公告、Telegram、微信、邮箱、主页 |
| 公开 | GET | /categories | 分类列表 |
| 公开 | GET | /products | 已发布商品分页 |
| 公开 | GET | /products/{slug} | 已发布商品详情 |
| 登录 | GET | /favorites | 本人收藏分页 |
| 登录 | PUT、DELETE | /favorites/{slug} | 添加或取消收藏 |
| 管理员 | POST | /admin/categories | 新建分类 |
| 管理员 | PUT、DELETE | /admin/categories/{id} | 修改或删除分类 |
| 管理员 | GET、POST | /admin/products | 全状态分页或创建商品 |
| 管理员 | GET | /admin/products/{slug} | 查看任意状态的商品 |
| 管理员 | PUT、DELETE | /admin/products/{id} | 完整更新或删除商品 |
| 管理员 | PUT | /admin/site/config | 完整更新公开配置 |

所有写请求先 GET /auth/csrf，携带同一会话 Cookie，并把响应的 token 放入 X-CSRF-TOKEN。登录后重新获取。共享客户端已处理。错误体为 code、message，常见状态码为 400 参数错误、401 需要登录或凭据错误、403 权限或令牌错误、404 不存在或已下架、409 重复或关联冲突。

## 查询与可售状态

- 分页返回 items、total、page、size，page 从 1 开始，size 默认 20，最大 100。后台商品支持 q。公开商品支持 q、category（分类 slug）、delivery（交付枚举）、services、sort。排序为 latest、price_asc 或 price_desc，按最低规格价排序，无价格排最后。
- 示例请求为 [定制服务](http://127.0.0.1:18080/api/v1/products?services=true) 和 [独立详情](http://127.0.0.1:18080/api/v1/products/custom-website-dev)。services=true 查询自营且定价为 CUSTOM 或交付方式为 MANUAL 的商品。
- 新建与更新使用 ProductInput，含完整 skus 和 images 列表。status 可选 DRAFT、PUBLISHED、UNPUBLISHED。修改 slug 会改变分享链接。封面和详情图只保存 HTTPS 地址，未接入 OSS。
- 公开商品统一返回 slug、summary、iconText、coverImage、deliveryNote、skus、images、favorite、purchasable 和 unavailableReason 等展示字段。返回模型显式列出字段，不返回采购成本、内部配置、加价规则或供应商标识。
- purchasable 表示目录可售条件。定制咨询、供应商 Mock、成本加价未启用、未配置规格或全部缺货时返回 false 及原因。可售时原因为 null。M1 未接交易，按钮仅跳转咨询，Telegram 只预填草稿。

## M3

以下路径相对于 `/api/v1`，写请求使用上文的会话及 CSRF 令牌。所有交易均为模拟。普通用户只能查看和操作自己的订单。

| 方法 | 路径 | 用途 |
|---|---|---|
| GET | /site/simulated-orders | 公开布尔值，控制商城及后台模拟交易入口，默认关闭 |
| POST | /orders | 单件下单，传 slug、skuName、expectedPrice、contact、fields 和 UUID 格式的 requestId。同一用户重试同一次提交应复用 requestId |
| GET | /orders | 本人订单列表 |
| GET | /orders/{no} | 商品快照、付款记录、状态历史和交付结果 |
| POST | /orders/{no}/cancel | 取消待付款订单，无请求体 |
| POST | /orders/{no}/pay | amount 与 scenario。SUCCESS 模拟成功，FAIL 模拟失败，TIMEOUT 模拟已支付后供应商交付结果未知 |
| GET | /orders/{no}/download | 本人已交付的测试文件 |
| GET | /admin/orders | 管理员查看模拟订单及其流水 |
| POST | /admin/orders/{no}/complete | 管理员核验后以 content 记录人工交付结果 |
| GET | /admin/inventory | 管理员按商品规格查看可用与已用测试卡密数量 |
| POST | /admin/inventory | 管理员传 slug、skuName、codes，单次最多 100 条测试码 |

订单 status、支付 paymentStatus 和交付 deliveryStatus 分开判断。PAID 与 UNKNOWN 同时出现时，用户无需再次支付。模拟支付接口使用登录会话，不能作为第三方支付回调接口。

## M4-A 邮箱与会话

沿用会话和 CSRF。GET /auth/me 返回 username、admin、email 和 emailAuthEnabled。游客也可查询是否启用邮箱验证。正式环境强制开启验证。

| 请求 | 用途 |
|---|---|
| POST /auth/code | email、purpose。用途为 REGISTER、RESET 或 ADMIN_LOGIN。有效格式的请求统一返回 204，不能据此判断邮件已送达 |
| POST /auth/register | username、password、email、code |
| POST /auth/login | username、password。管理员另传 code |
| POST /auth/reset | email、code、newPassword，仅普通用户 |
| POST /account/password | currentPassword、newPassword。修改或找回密码后全部会话失效 |
| GET /account/sessions | 当前账号的设备描述、最近活跃时间、会话标识和当前设备标记 |
| DELETE /account/sessions/{id} | 撤销本人会话，标识与浏览器 Cookie 分离 |

验证码有效期 10 分钟，最多尝试 5 次。同一邮箱两次申请至少间隔 60 秒，包含跨用途请求。原有无邮箱账户暂时仅支持凭原密码登录和改密。
