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
