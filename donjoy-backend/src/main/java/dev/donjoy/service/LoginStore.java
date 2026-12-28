package dev.donjoy.service;

import dev.donjoy.dto.UserDTO;
import dev.donjoy.entity.User;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static dev.donjoy.utils.RedisConstants.*;

@Component
public class LoginStore {
    private static final DefaultRedisScript<Long> ISSUE = script("issue");
    private static final DefaultRedisScript<Long> CONSUME = script("consume");
    private static final DefaultRedisScript<Long> SESSION = script("session");
    private final StringRedisTemplate redis;
    @org.springframework.beans.factory.annotation.Value("${donjoy.login.namespace:}")
    private String namespace = "";

    public LoginStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    private static DefaultRedisScript<Long> script(String name) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("auth/" + name + ".lua"));
        script.setResultType(Long.class);
        return script;
    }

    private boolean execute(DefaultRedisScript<Long> script, String key, String... args) {
        return Long.valueOf(1).equals(redis.execute(script, Collections.singletonList(key), (Object[]) args));
    }

    public boolean issue(String phone, String code) {
        return execute(ISSUE, namespace + LOGIN_CODE_KEY + phone, code,
                String.valueOf(TimeUnit.MINUTES.toSeconds(LOGIN_CODE_TTL)), "60");
    }

    public boolean consume(String phone, String code) {
        return execute(CONSUME, namespace + LOGIN_CODE_KEY + phone, code, "5");
    }

    public String open(User user) {
        String token = UUID.randomUUID().toString().replace("-", "");
        boolean saved = execute(SESSION, namespace + LOGIN_USER_KEY + token, user.getId().toString(),
                Objects.toString(user.getNickName(), ""), Objects.toString(user.getIcon(), ""),
                String.valueOf(TimeUnit.MINUTES.toSeconds(LOGIN_USER_TTL)));
        if (!saved) throw new IllegalStateException("无法保存登录态");
        return token;
    }

    // 兼容原前端的裸 token 和标准 Bearer 请求头。
    public static String tokenFrom(String header) {
        if (header == null) return null;
        String token = header.trim().replaceFirst("(?i)^Bearer +", "");
        return token.matches("[0-9a-f]{32}") ? token : null;
    }

    public UserDTO refresh(String token) {
        String key = namespace + LOGIN_USER_KEY + token;
        Map<String, String> data = redis.<String, String>opsForHash().entries(key);
        String id = data.get("id");
        if (id == null || !id.matches("[1-9][0-9]{0,18}")) return null;
        UserDTO user = new UserDTO();
        try {
            user.setId(Long.valueOf(id));
        } catch (NumberFormatException invalidId) {
            return null;
        }
        user.setNickName(data.get("nickName"));
        user.setIcon(data.get("icon"));
        // 查询后若已注销或过期，不允许使用旧快照，也不重新创建该键。
        return Boolean.TRUE.equals(redis.expire(key, LOGIN_USER_TTL, TimeUnit.MINUTES)) ? user : null;
    }

    public void close(String token) {
        if (token != null) redis.delete(namespace + LOGIN_USER_KEY + token);
    }
}
