redis.call('hset', KEYS[1], 'id', ARGV[1], 'nickName', ARGV[2], 'icon', ARGV[3])
return redis.call('expire', KEYS[1], ARGV[4])
