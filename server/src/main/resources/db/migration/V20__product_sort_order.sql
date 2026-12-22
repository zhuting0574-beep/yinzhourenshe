ALTER TABLE products
  ADD COLUMN sort_order INT NOT NULL DEFAULT 0 AFTER per_user_limit;

CREATE INDEX idx_products_status_sort
  ON products(status, sort_order, id);
