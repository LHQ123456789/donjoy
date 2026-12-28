local code = redis.call('hget', KEYS[1], 'code')
if not code then return 0 end
if code == ARGV[1] then
    redis.call('del', KEYS[1])
    return 1
end
if redis.call('hincrby', KEYS[1], 'failures', 1) >= tonumber(ARGV[2]) then
    redis.call('del', KEYS[1])
end
return 0
