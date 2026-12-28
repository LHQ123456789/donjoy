-- 一个手机号在冷却期内不能覆盖已经发送的验证码。
if redis.call('ttl', KEYS[1]) > tonumber(ARGV[2]) - tonumber(ARGV[3]) then
    return 0
end
redis.call('hset', KEYS[1], 'code', ARGV[1], 'failures', '0')
redis.call('expire', KEYS[1], ARGV[2])
return 1
