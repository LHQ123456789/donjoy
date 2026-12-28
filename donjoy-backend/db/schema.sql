-- 在 donjoy-backend 目录启动 mysql 客户端，并先选定开发库。
-- 仅补建缺失的表，不更改已有列，不导入演示数据。存量同名表需单独检查结构。
SOURCE db/01-users.sql
SOURCE db/02-venues.sql
SOURCE db/03-booking.sql
SOURCE db/04-cache.sql
