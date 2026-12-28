package dev.donjoy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.donjoy.dto.LoginFormDTO;
import dev.donjoy.utils.UserHolder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.AfterTransaction;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static dev.donjoy.utils.RedisConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 仅在独立开发环境手动执行 mvn "-Dtest=LocalLoginIT" test。
 * MockMvc 与本测试在同一线程，MySQL 写入随测试回滚。Redis 键单独清理。
 */
@ActiveProfiles("local")
@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class LocalLoginIT {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired ObjectMapper json;
    @Value("${donjoy.mock-sms:false}") boolean mockSms;

    private String testPhone;

    @AfterTransaction
    void confirmRollback() {
        if (testPhone != null) {
            Integer count = jdbc.queryForObject("select count(*) from tb_user where phone=?", Integer.class, testPhone);
            assertEquals(0, count.intValue(), "测试用户应已回滚");
        }
    }

    @Test
    @Transactional
    void loginAgainstLocalServices() throws Exception {
        assertTrue(mockSms, "仅允许在模拟短信环境执行");
        String phone = "199" + ThreadLocalRandom.current().nextInt(10000000, 100000000);
        assertEquals(0, jdbc.queryForObject("select count(*) from tb_user where phone=?", Integer.class, phone).intValue());
        testPhone = phone;
        String codeKey = LOGIN_CODE_KEY + phone;
        assertFalse(redis.hasKey(codeKey));
        String token = null;
        try {
            mvc.perform(post("/user/code").param("phone", phone))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
            LoginFormDTO form = new LoginFormDTO();
            form.setPhone(phone);
            form.setCode((String) redis.opsForHash().get(codeKey, "code"));
            String response = mvc.perform(post("/user/login").contentType("application/json")
                            .content(json.writeValueAsBytes(form)))
                    .andExpect(jsonPath("$.success").value(true)).andReturn().getResponse().getContentAsString();
            assertFalse(redis.hasKey(codeKey));
            token = json.readTree(response).get("data").asText();
            assertTrue(redis.expire(LOGIN_USER_KEY + token, 20, TimeUnit.SECONDS));
            mvc.perform(get("/user/me").header("Authorization", token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").isNumber());
            assertTrue(redis.getExpire(LOGIN_USER_KEY + token) > 1700);
            assertNull(UserHolder.getUser());
            mvc.perform(post("/user/logout").header("Authorization",token))
                    .andExpect(jsonPath("$.success").value(true));
            mvc.perform(get("/user/me").header("Authorization",token)).andExpect(status().isUnauthorized());
            assertFalse(redis.hasKey(LOGIN_USER_KEY + token));
            mvc.perform(get("/sports").header("Authorization",token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        } finally {
            redis.delete(codeKey);
            if (token != null) redis.delete(LOGIN_USER_KEY + token);
        }
    }
}
