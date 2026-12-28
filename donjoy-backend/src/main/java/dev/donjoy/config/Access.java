package dev.donjoy.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** 默认需要登录。只有明确标记的方法才允许匿名访问或要求管理员身份。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface Access {
    Level value();
    enum Level { PUBLIC, USER, ADMIN }
}
