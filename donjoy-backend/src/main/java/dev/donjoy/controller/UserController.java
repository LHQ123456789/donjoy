package dev.donjoy.controller;

import dev.donjoy.config.Access;
import dev.donjoy.dto.LoginFormDTO;
import dev.donjoy.dto.Result;
import dev.donjoy.dto.UserDTO;
import dev.donjoy.service.IUserService;
import dev.donjoy.utils.UserHolder;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;

/**
 * <p>
 * 前端控制器
 * </p>
 *
 * @author 虎哥
 * @since 2021-12-22
 */
@RestController
@RequestMapping("/user")
public class UserController {

    @Resource
    private IUserService userService;

    @Access(Access.Level.PUBLIC)
    @GetMapping("/options")
    public Result options(javax.servlet.http.HttpServletRequest request) {
        boolean demo = demoController.getIfAvailable()!=null && "127.0.0.1".equals(request.getRemoteAddr());
        return Result.ok(java.util.Collections.singletonMap("demoLogin",demo));
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.beans.factory.ObjectProvider<LocalDemoController> demoController;

    /**
     * 发送手机验证码
     */
    @Access(Access.Level.PUBLIC)
    @PostMapping("code")
    public Result sendCode(@RequestParam("phone") String phone) {
        //发送短信验证码并保存验证码
        return userService.sendCode(phone);
    }

    /**
     * 登录功能
     * @param loginForm 登录参数，包含手机号、验证码
     */
    @Access(Access.Level.PUBLIC)
    @PostMapping("/login")
    public Result login(@RequestBody LoginFormDTO loginForm){
        //实现登录功能
        return userService.login(loginForm);
    }

    /**
     * 登出功能
     * @return 无
     */
    @PostMapping("/logout")
    public Result logout(@RequestHeader("Authorization") String authorization) {
        return userService.logout(authorization);
    }

    @GetMapping("/me")
    public Result me(){
        //获取当前登录的用户并返回
        UserDTO user = UserHolder.getUser();
        return Result.ok(user);
    }

}
