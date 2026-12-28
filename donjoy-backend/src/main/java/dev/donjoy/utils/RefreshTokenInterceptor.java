package dev.donjoy.utils;

import dev.donjoy.config.Access;
import dev.donjoy.dto.UserDTO;
import org.springframework.dao.DataAccessException;
import org.springframework.web.method.HandlerMethod;
import dev.donjoy.service.LoginStore;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

public class RefreshTokenInterceptor implements AsyncHandlerInterceptor {
    private final LoginStore store;

    public RefreshTokenInterceptor(LoginStore store) {
        this.store = store;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        UserHolder.removeUser();
        String token = LoginStore.tokenFrom(request.getHeader("Authorization"));
        if (token != null) {
            try {
                UserDTO user = store.refresh(token);
                if (user != null) UserHolder.saveUser(user);
            } catch (DataAccessException unavailable) {
                // 公开查询可降级为匿名访问，受保护接口不能绕过身份校验。
                Access access = handler instanceof HandlerMethod
                        ? ((HandlerMethod) handler).getMethodAnnotation(Access.class) : null;
                if (access == null || access.value() != Access.Level.PUBLIC) throw unavailable;
            }
        }
        // 失效 token 按匿名请求继续，权限由下一层判断。
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserHolder.removeUser();
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response,
                                               Object handler) {
        UserHolder.removeUser();
    }
}
