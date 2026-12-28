-- 模拟支付流水，一笔订单只对应一笔支付。金额单位为分。
CREATE TABLE IF NOT EXISTS dj_payment (
    order_id BIGINT PRIMARY KEY,
    amount_cents INT NOT NULL,
    status VARCHAR(16) NOT NULL,
    paid_at DATETIME(3),
    closed_at DATETIME(3),
    next_check_at DATETIME(3) NOT NULL,
    CONSTRAINT fk_dj_payment_order FOREIGN KEY (order_id) REFERENCES dj_booking_order(id),
    CONSTRAINT ck_dj_pay_amount CHECK (amount_cents > 0),
    CONSTRAINT ck_dj_pay_state CHECK (status IN ('OPEN','PAID','CLOSED','UNKNOWN')),
    INDEX idx_dj_check_payment (next_check_at,order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 退款单同时作为待处理任务，id 是模拟渠道使用的稳定退款编号。
CREATE TABLE IF NOT EXISTS dj_refund (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    order_id BIGINT NOT NULL,
    request_id VARCHAR(64) NOT NULL,
    amount_cents INT NOT NULL,
    status VARCHAR(16) NOT NULL,
    requested_at DATETIME(3) NOT NULL,
    next_check_at DATETIME(3) NOT NULL,
    completed_at DATETIME(3),
    UNIQUE (order_id,request_id),
    UNIQUE (id,order_id),
    CONSTRAINT fk_dj_refund_order FOREIGN KEY (order_id) REFERENCES dj_booking_order(id),
    CONSTRAINT ck_dj_refund_amount CHECK (amount_cents > 0),
    CONSTRAINT ck_dj_refund_state CHECK (status IN ('PENDING','SUCCEEDED')),
    INDEX idx_dj_pending_refund (status,next_check_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 用 (order_id,slot_id) 引用第二阶段的唯一预约明细，一格只允许全额退一次。
CREATE TABLE IF NOT EXISTS dj_refund_item (
    refund_id BIGINT NOT NULL,
    order_id BIGINT NOT NULL,
    slot_id BIGINT NOT NULL,
    PRIMARY KEY (order_id,slot_id),
    INDEX idx_dj_refund_items (refund_id,order_id),
    CONSTRAINT fk_dj_refund_request FOREIGN KEY (refund_id,order_id) REFERENCES dj_refund(id,order_id),
    CONSTRAINT fk_dj_refund_res FOREIGN KEY (order_id,slot_id) REFERENCES dj_reservation(order_id,slot_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
