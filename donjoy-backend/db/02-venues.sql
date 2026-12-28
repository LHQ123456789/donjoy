-- MySQL 8.0.16+，先准备带 BIGINT UNSIGNED 主键的 tb_user。
-- 以北京时间的预约日和整点表示时段，金额单位为分。
CREATE TABLE IF NOT EXISTS dj_sport (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(30) NOT NULL UNIQUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS dj_venue (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  sport_id BIGINT NOT NULL,
  name VARCHAR(80) NOT NULL,
  area VARCHAR(40) NOT NULL,
  address VARCHAR(180) NOT NULL,
  longitude DECIMAL(10,6) NOT NULL,
  latitude DECIMAL(9,6) NOT NULL,
  image_url VARCHAR(512),
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  demo BOOLEAN NOT NULL DEFAULT FALSE,
  CONSTRAINT fk_dj_v_sport FOREIGN KEY (sport_id) REFERENCES dj_sport(id),
  CONSTRAINT ck_dj_coords CHECK (longitude BETWEEN -180 AND 180 AND latitude BETWEEN -90 AND 90),
  INDEX idx_dj_venue_filter (enabled,sport_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS dj_court (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  venue_id BIGINT NOT NULL,
  court_no INT NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (venue_id,court_no),
  UNIQUE (id,venue_id),
  CONSTRAINT ck_dj_c_no CHECK (court_no > 0),
  CONSTRAINT fk_dj_c_venue FOREIGN KEY (venue_id) REFERENCES dj_venue(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS dj_slot (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  venue_id BIGINT NOT NULL,
  court_id BIGINT NOT NULL,
  play_date DATE NOT NULL,
  start_hour INT NOT NULL,
  price_cents INT NOT NULL DEFAULT 1400,
  is_open BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (court_id,play_date,start_hour),
  UNIQUE (id,venue_id,play_date),
  INDEX idx_dj_slot_calendar (venue_id,play_date,court_id,start_hour),
  CONSTRAINT fk_dj_slot_court FOREIGN KEY (court_id,venue_id) REFERENCES dj_court(id,venue_id),
  CONSTRAINT ck_dj_hour CHECK (start_hour BETWEEN 8 AND 21),
  CONSTRAINT ck_dj_fee CHECK (price_cents = 1400)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 一笔合并订单限定同馆同日，request_id 由调用方为一次提交生成。
CREATE TABLE IF NOT EXISTS dj_booking_order (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  user_id BIGINT UNSIGNED NOT NULL,
  request_id VARCHAR(64) NOT NULL,
  venue_id BIGINT NOT NULL,
  play_date DATE NOT NULL,
  total_cents INT NOT NULL,
  status VARCHAR(20) NOT NULL,
  pay_deadline DATETIME(3) NOT NULL,
  paid_at DATETIME(3),
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  UNIQUE (user_id,request_id),
  UNIQUE (id,venue_id,play_date),
  INDEX idx_dj_user_orders (user_id,created_at,id),
  INDEX idx_dj_payment_timeout (status,pay_deadline),
  CONSTRAINT fk_dj_order_user FOREIGN KEY (user_id) REFERENCES tb_user(id),
  CONSTRAINT fk_dj_order_venue FOREIGN KEY (venue_id) REFERENCES dj_venue(id),
  CONSTRAINT ck_dj_total CHECK (total_cents > 0 AND MOD(total_cents,1400)=0),
  CONSTRAINT ck_dj_order_state CHECK (status IN ('PENDING','PAID','CLOSED','PARTIAL_REFUND','REFUNDED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 每次订一格生成一条明细。历史明细永远不占用 slot_id 的全局唯一性。
CREATE TABLE IF NOT EXISTS dj_reservation (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  order_id BIGINT NOT NULL,
  slot_id BIGINT NOT NULL,
  venue_id BIGINT NOT NULL,
  play_date DATE NOT NULL,
  price_cents INT NOT NULL,
  status VARCHAR(20) NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  cancelled_at DATETIME(3),
  refund_requested_at DATETIME(3),
  refunded_at DATETIME(3),
  UNIQUE (order_id,slot_id),
  UNIQUE (id,slot_id),
  INDEX idx_dj_res_history (slot_id,id),
  CONSTRAINT fk_dj_res_order FOREIGN KEY (order_id,venue_id,play_date) REFERENCES dj_booking_order(id,venue_id,play_date),
  CONSTRAINT fk_dj_res_slot FOREIGN KEY (slot_id,venue_id,play_date) REFERENCES dj_slot(id,venue_id,play_date),
  CONSTRAINT ck_dj_res_fee CHECK (price_cents=1400),
  CONSTRAINT ck_dj_res_state CHECK (status IN ('HELD','BOOKED','CANCELLED','REFUNDING','REFUNDED','COMPLETED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 当前占位是唯一排他依据。释放须同时匹配 slot_id 和 reservation_id。
CREATE TABLE IF NOT EXISTS dj_occupancy (
  slot_id BIGINT PRIMARY KEY,
  reservation_id BIGINT NOT NULL UNIQUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_dj_current FOREIGN KEY (reservation_id,slot_id) REFERENCES dj_reservation(id,slot_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
