package dev.donjoy.service;

import com.baomidou.mybatisplus.extension.service.IService;
import dev.donjoy.dto.LoginFormDTO;
import dev.donjoy.dto.Result;
import dev.donjoy.entity.User;

/**
 * <p>
 *  服务类
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
public interface IUserService extends IService<User> {

    Result sendCode(String phone);

    Result login(LoginFormDTO loginForm);

    Result logout(String authorization);
}
