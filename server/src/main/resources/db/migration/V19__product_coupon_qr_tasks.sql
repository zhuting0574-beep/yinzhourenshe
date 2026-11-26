CREATE TABLE product_coupon_qr_tasks (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  product_id BIGINT NULL,
  admin_id BIGINT NOT NULL,
  status VARCHAR(24) NOT NULL DEFAULT 'PROCESSING',
  total_count INT NOT NULL DEFAULT 0,
  success_count INT NOT NULL DEFAULT 0,
  failed_count INT NOT NULL DEFAULT 0,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  completed_at DATETIME NULL,
  expire_at DATETIME NOT NULL,
  INDEX idx_product_coupon_qr_task_expire (expire_at),
  INDEX idx_product_coupon_qr_task_admin (admin_id, created_at)
);

CREATE TABLE product_coupon_qr_task_items (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  task_id BIGINT NOT NULL,
  original_name VARCHAR(255) NOT NULL,
  temp_path VARCHAR(1000) NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'PROCESSING',
  code_value VARCHAR(500) NULL,
  error_message VARCHAR(500) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  completed_at DATETIME NULL,
  INDEX idx_product_coupon_qr_item_task (task_id, id),
  INDEX idx_product_coupon_qr_item_status (task_id, status)
);
