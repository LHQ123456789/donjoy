package dev.donjoy.config;

import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
@Slf4j
public class RequestLogFilter extends OncePerRequestFilter {
    @Value("${donjoy.http-log:false}")
    private boolean enabled;

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res,
                                    FilterChain chain) throws ServletException, IOException {
        String id = UUID.randomUUID().toString();
        res.setHeader("X-Request-Id",id);
        long start = System.nanoTime();
        String previous = MDC.get("requestId");
        MDC.put("requestId",id);
        boolean complete = false;
        try {
            chain.doFilter(req,res);
            complete = true;
        } finally {
            if (enabled) {
                // 仅记录路由模板。查询参数、请求体、Authorization 和业务 ID 均不进入访问日志。
                Object pattern = req.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                log.info("requestId={} method={} route={} status={} elapsedMs={}",id,req.getMethod(),
                        pattern==null ? "-" : pattern,complete ? res.getStatus() : 500,
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start));
            }
            if (previous==null) MDC.remove("requestId");
            else MDC.put("requestId",previous);
        }
    }
}
