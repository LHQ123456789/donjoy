package dev.donjoy.controller;

import dev.donjoy.config.Access;
import dev.donjoy.dto.Result;
import dev.donjoy.entity.User;
import dev.donjoy.mapper.UserMapper;
import dev.donjoy.service.LoginStore;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import java.util.Set;

/** 仅供本机演示的共享账号，不能指定手机号、用户 ID 或管理员身份。 */
@RestController
@Profile("local")
@ConditionalOnProperty(name={"donjoy.demo-login","donjoy.mock-sms"},havingValue="true")
public class LocalDemoController {
    private final UserMapper users;
    private final LoginStore store;
    private final Set<Long> admins;

    public LocalDemoController(UserMapper users, LoginStore store, @Value("${donjoy.admin-ids:}") Set<Long> admins) {
        this.users=users;
        this.store=store;
        this.admins=admins;
    }

    @Access(Access.Level.PUBLIC)
    @PostMapping("/user/local-demo")
    public Result enter(HttpServletRequest request, @RequestHeader("X-Donjoy-Demo") String confirmation) {
        if (!"127.0.0.1".equals(request.getRemoteAddr()) || !"local".equals(confirmation)) {
            return Result.fail("仅支持本机体验");
        }
        // 独立标识不属于手机号格式，不关联短信用户。
        String key="demo_local";
        QueryWrapper<User> query = new QueryWrapper<User>().eq("phone",key);
        User user=users.selectOne(query);
        if (user==null) {
            user=new User().setPhone(key).setNickName("动享体验官");
            try {
                users.insert(user);
            } catch (DuplicateKeyException duplicate) {
                user=users.selectOne(query);
            }
        }
        if (user==null || admins.contains(user.getId())) return Result.fail("体验账号不可用");
        return Result.ok(store.open(user));
    }
}
