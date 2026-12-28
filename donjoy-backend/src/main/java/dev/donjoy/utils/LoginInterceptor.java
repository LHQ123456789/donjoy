package dev.donjoy.utils;

import dev.donjoy.config.Access;
import dev.donjoy.dto.UserDTO;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.DispatcherType;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;

public class LoginInterceptor implements HandlerInterceptor {
    private final Set<Long> adminIds;

    public LoginInterceptor(Set<Long> adminIds) {
        this.adminIds = adminIds;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
                             Object handler) throws IOException {
        if (request.getDispatcherType() == DispatcherType.ERROR) return true;
        Access rule = handler instanceof HandlerMethod
                ? ((HandlerMethod) handler).getMethodAnnotation(Access.class) : null;
        Access.Level required = rule == null ? Access.Level.USER : rule.value();
        if (required == Access.Level.PUBLIC) return true;
        UserDTO user = UserHolder.getUser();
        if (user == null) return reject(response, 401, "请先登录");
        if (required == Access.Level.ADMIN && !adminIds.contains(user.getId())) {
            return reject(response, 403, "需要管理员权限");
        }
        return true;
    }

    private boolean reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"success\":false,\"errorMsg\":\"" + message + "\"}");
        return false;
    }
}
