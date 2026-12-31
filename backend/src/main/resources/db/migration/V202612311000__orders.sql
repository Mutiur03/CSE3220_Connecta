CREATE TABLE orders (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    conversation_id UUID         NOT NULL REFERENCES conversations (id) ON DELETE CASCADE,
    product_id      UUID         REFERENCES products (id) ON DELETE SET NULL,
    product_name    VARCHAR(150) NOT NULL,
    quantity        INTEGER      NOT NULL,
    unit_price      NUMERIC(12, 2) NOT NULL,
    customer_name   VARCHAR(100) NOT NULL,
    phone           VARCHAR(30)  NOT NULL,
    address         VARCHAR(500) NOT NULL,
    created_by      UUID         REFERENCES users (id) ON DELETE SET NULL,
    created_by_name VARCHAR(150) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT orders_quantity_positive CHECK (quantity > 0),
    CONSTRAINT orders_unit_price_not_negative CHECK (unit_price >= 0),
    CONSTRAINT orders_customer_name_not_blank CHECK (btrim(customer_name) <> ''),
    CONSTRAINT orders_phone_not_blank CHECK (btrim(phone) <> ''),
    CONSTRAINT orders_address_not_blank CHECK (btrim(address) <> '')
);

CREATE INDEX orders_conversation_created_idx ON orders (conversation_id, created_at);
CREATE INDEX orders_organization_created_idx ON orders (organization_id, created_at);
CREATE INDEX orders_product_idx ON orders (product_id);
CREATE INDEX orders_created_by_idx ON orders (created_by);
