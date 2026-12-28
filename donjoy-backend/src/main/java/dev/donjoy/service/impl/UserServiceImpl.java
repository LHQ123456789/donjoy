package dev.donjoy.service.impl;

import cn.hutool.core.util.RandomUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import dev.donjoy.dto.LoginFormDTO;
import dev.donjoy.dto.Result;
import dev.donjoy.entity.User;
import dev.donjoy.mapper.UserMapper;
import dev.donjoy.service.IUserService;
import dev.donjoy.service.LoginStore;
import dev.donjoy.utils.RegexUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Locale;

import static dev.donjoy.utils.SystemConstants.USER_NICK_NAME_PREFIX;

@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {
    private final SecureRandom random = new SecureRandom();
    private final LoginStore store;
    private final boolean mockSms;

    public UserServiceImpl(LoginStore store, @Value("${donjoy.mock-sms:false}") boolean mockSms) {
        this.store = store;
        this.mockSms = mockSms;
    }

    @Override
    public Result sendCode(String phone) {
        if (RegexUtils.isPhoneInvalid(phone)) return Result.fail("手机号格式错误");
        if (!mockSms) return Result.fail("尚未配置短信服务");
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1000000));
        // 开发环境用 Redis 模拟收件箱，验证码不写入响应或日志。
        return store.issue(phone, code) ? Result.ok() : Result.fail("发送频繁，请稍后重试");
    }

    @Override
    public Result login(LoginFormDTO form) {
        if (form == null || RegexUtils.isPhoneInvalid(form.getPhone())) {
            return Result.fail("手机号格式错误");
        }
        String phone = form.getPhone();
        if (RegexUtils.isCodeInvalid(form.getCode()) || !store.consume(phone, form.getCode())) {
            return Result.fail("验证码错误或已过期");
        }
        return Result.ok(store.open(findOrCreate(phone)));
    }

    private User findOrCreate(String phone) {
        QueryWrapper<User> query = new QueryWrapper<User>().eq("phone", phone);
        User existing = baseMapper.selectOne(query);
        if (existing != null) return existing;

        User user = new User().setPhone(phone)
                .setNickName(USER_NICK_NAME_PREFIX + RandomUtil.randomString(10));
        try {
            baseMapper.insert(user);
            return user;
        } catch (DuplicateKeyException conflict) {
            // 依赖 tb_user.phone 唯一索引。并发请求已先创建用户时重新读取。
            User winner = baseMapper.selectOne(query);
            if (winner == null) throw conflict;
            return winner;
        }
    }

    @Override
    public Result logout(String authorization) {
        store.close(LoginStore.tokenFrom(authorization));
        return Result.ok();
    }
}
