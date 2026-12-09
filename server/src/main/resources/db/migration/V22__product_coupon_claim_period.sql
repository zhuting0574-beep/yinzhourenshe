ALTER TABLE products
  ADD COLUMN claim_period VARCHAR(20) NOT NULL DEFAULT 'LIFETIME' AFTER per_user_limit;

CREATE INDEX idx_orders_user_product_period
  ON orders(user_id, product_id, created_at, status);
