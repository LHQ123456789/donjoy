-- 与场馆修改一起提交。Redis 失效成功后按任务主键移除，保留失败任务以供重试。
CREATE TABLE IF NOT EXISTS dj_venue_invalidation (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    venue_id BIGINT NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_dj_invalidation_venue (venue_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
