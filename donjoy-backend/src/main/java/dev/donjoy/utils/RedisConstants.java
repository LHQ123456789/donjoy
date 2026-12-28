package dev.donjoy.utils;

public class RedisConstants {
    public static final String LOGIN_CODE_KEY = "donjoy:login:code:";
    public static final Long LOGIN_CODE_TTL = 2L;
    public static final String LOGIN_USER_KEY = "donjoy:login:token:";
    public static final Long LOGIN_USER_TTL = 30L;
}
