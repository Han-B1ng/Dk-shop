# PostgreSQL 17 数据模型

Flyway 从 [V1](../backend/src/main/resources/db/migration/V1__shop.sql) 创建结构，[V2](../backend/src/main/resources/db/migration/V2__examples.sql) 写入站点配置、两个分类、三项咨询服务、一个多规格模板和一个供应商 Mock。样例仅用于本地演示。实际表结构以迁移为准，后续改动新增版本。

```mermaid
erDiagram
    categories ||--o{ products : groups
    products ||--o{ product_skus : offers
    products ||--o{ product_images : displays
    products ||--o{ favorites : saved
    users ||--o{ favorites : saves
    users {
        bigint id PK
        varchar username UK
        varchar password_hash
        varchar role
        timestamptz created_at
    }
    categories {
        bigint id PK
        varchar name UK
        varchar slug UK
    }
    products {
        bigint id PK
        bigint category_id FK
        varchar slug UK
        varchar title
        varchar summary
        varchar icon_text
        varchar cover_image
        varchar delivery_note
        text description
        jsonb extra_config
        varchar source_type
        varchar pricing_type
        varchar delivery_type
        varchar status
        timestamptz created_at
    }
    product_skus {
        bigint id PK
        bigint product_id FK
        varchar name
        numeric price
        int stock
    }
    product_images {
        bigint product_id PK,FK
        int position_index PK
        varchar url
    }
    favorites {
        bigint user_id PK,FK
        bigint product_id PK,FK
    }
    site_config {
        int id PK
        varchar name
        varchar announcement
        varchar telegram
        varchar homepage
        varchar wechat
        varchar email
    }
    api_logs {
        bigint id PK
        varchar operation
        int status_code
        jsonb details
        timestamptz created_at
    }
```

- 账户名按小写保存。密码采用 BCrypt，角色为 USER 或 ADMIN。站点配置固定为一行，ID 为 1。
- 商品 slug 唯一，限 120 字符。分类仍有关联商品时禁止删除。商品下架后保留收藏关系，重新发布可恢复显示。删除商品会级联清除规格、图片关联及收藏。
- 同一商品内规格名称唯一，售价 NUMERIC(12,2)，库存为非负整数。图片按 position_index 排序。编辑商品在同一事务内替换规格和详情图，规格 ID 会重新生成。引入订单前须设计稳定的 SKU 标识和订单快照。
- extra_config 和 details 仅接受 JSONB 对象。api_logs 预留给后续脱敏调用记录，当前未启用日志写入。不要存请求密钥、原始认证头或密码。
