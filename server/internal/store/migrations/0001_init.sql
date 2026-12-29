CREATE TABLE IF NOT EXISTS schema_migrations (
  version VARCHAR(64) NOT NULL PRIMARY KEY,
  applied_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS devices (
  id CHAR(36) NOT NULL PRIMARY KEY,
  role ENUM('elder','family') NOT NULL,
  name VARCHAR(64) NOT NULL DEFAULT '',
  platform VARCHAR(32) NOT NULL DEFAULT '',
  pubkey VARBINARY(32) NOT NULL,
  created_at DATETIME(3) NOT NULL,
  last_seen_at DATETIME(3) NOT NULL,
  revoked_at DATETIME(3) NULL,
  UNIQUE KEY uk_devices_pubkey (pubkey)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS bind_codes (
  id CHAR(36) NOT NULL PRIMARY KEY,
  code_hash BINARY(32) NOT NULL,
  elder_device_id CHAR(36) NOT NULL,
  expires_at DATETIME(3) NOT NULL,
  used_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL,
  UNIQUE KEY uk_bind_codes_hash (code_hash),
  KEY idx_bind_codes_elder (elder_device_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS bindings (
  id CHAR(36) NOT NULL PRIMARY KEY,
  elder_device_id CHAR(36) NOT NULL,
  family_device_id CHAR(36) NOT NULL,
  status ENUM('pending','active','revoked') NOT NULL,
  elder_label VARCHAR(64) NOT NULL DEFAULT '',
  created_at DATETIME(3) NOT NULL,
  confirmed_at DATETIME(3) NULL,
  revoked_at DATETIME(3) NULL,
  KEY idx_bindings_elder (elder_device_id, status),
  KEY idx_bindings_family (family_device_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS share_settings (
  elder_device_id CHAR(36) NOT NULL PRIMARY KEY,
  share_meds TINYINT(1) NOT NULL DEFAULT 1,
  share_followups TINYINT(1) NOT NULL DEFAULT 1,
  share_stock TINYINT(1) NOT NULL DEFAULT 1,
  share_profile TINYINT(1) NOT NULL DEFAULT 0,
  share_diet TINYINT(1) NOT NULL DEFAULT 0,
  require_confirm TINYINT(1) NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sync_objects (
  elder_id CHAR(36) NOT NULL,
  entity VARCHAR(32) NOT NULL,
  entity_id VARCHAR(64) NOT NULL,
  version BIGINT NOT NULL,
  deleted TINYINT(1) NOT NULL DEFAULT 0,
  payload JSON NOT NULL,
  updated_at DATETIME(3) NOT NULL,
  PRIMARY KEY (elder_id, entity, entity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sync_changes (
  seq BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  elder_id CHAR(36) NOT NULL,
  entity VARCHAR(32) NOT NULL,
  entity_id VARCHAR(64) NOT NULL,
  version BIGINT NOT NULL,
  deleted TINYINT(1) NOT NULL DEFAULT 0,
  payload JSON NOT NULL,
  created_at DATETIME(3) NOT NULL,
  KEY idx_sync_changes_elder_seq (elder_id, seq),
  KEY idx_sync_changes_created (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS sync_cursors (
  elder_id CHAR(36) NOT NULL PRIMARY KEY,
  compacted_seq BIGINT UNSIGNED NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS request_nonces (
  device_id CHAR(36) NOT NULL,
  nonce VARBINARY(64) NOT NULL,
  expires_at DATETIME(3) NOT NULL,
  PRIMARY KEY (device_id, nonce),
  KEY idx_request_nonces_exp (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
