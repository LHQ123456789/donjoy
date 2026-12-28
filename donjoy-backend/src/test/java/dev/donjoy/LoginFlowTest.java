package dev.donjoy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.donjoy.dto.UserDTO;
import dev.donjoy.dto.LoginFormDTO;
import dev.donjoy.dto.Result;
import dev.donjoy.entity.User;
import dev.donjoy.mapper.UserMapper;
import dev.donjoy.service.impl.UserServiceImpl;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.autoconfigure.data.redis.LettuceClientConfigurationBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;
import org.mockito.AdditionalAnswers;
import dev.donjoy.dto.VenueViews.Venue;
import dev.donjoy.service.VenueService;
import dev.donjoy.service.LoginStore;
import dev.donjoy.utils.UserHolder;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import redis.embedded.RedisServer;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static dev.donjoy.utils.RedisConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DirtiesContext
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "spring.datasource.url=jdbc:h2:mem:auth;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.sql.init.schema-locations=classpath:users-test.sql",
        "spring.redis.host=127.0.0.1", "spring.redis.password=",
        "donjoy.mock-sms=true", "donjoy.admin-ids=987654321"
})
@AutoConfigureMockMvc
class LoginFlowTest {
    private static int port;
    @Autowired TestRestTemplate http;
    @Autowired UserMapper users;
    private static final String OLD = "00000000000000000000000000000000";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StringRedisTemplate redis;
    @Autowired JdbcTemplate db;

    @MockBean VenueService venues;

    @DynamicPropertySource
    static void startRedis(DynamicPropertyRegistry props) throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }
        props.add("spring.redis.port", () -> port);
    }

    @TestConfiguration
    static class RedisConfig {
        @Bean(destroyMethod = "stop")
        RedisServer testRedis() throws IOException {
            RedisServer server = RedisServer.newRedisServer().bind("127.0.0.1").port(port)
                    .setting("save \"\"").setting("appendonly no").build();
            server.start();
            return server;
        }

        // 依赖关系使 Spring 在停掉 Redis 之前先关闭客户端。
        @Bean
        LettuceClientConfigurationBuilderCustomizer testClient(RedisServer server) {
            return builder -> builder.clientName("donjoy-test");
        }
    }

    @AfterEach
    void contextCleared() {
        assertNull(UserHolder.getUser());
    }

    private String issue(String phone) throws Exception {
        mvc.perform(post("/user/code").param("phone", phone).header("Authorization", OLD))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());
        String code = (String) redis.opsForHash().get(LOGIN_CODE_KEY + phone, "code");
        assertNotNull(code);
        assertTrue(code.matches("[0-9]{6}"));
        return code;
    }

    private ResultActions login(String phone, String code) throws Exception {
        return mvc.perform(post("/user/login").header("Authorization", OLD)
                .contentType("application/json").content("{\"phone\":\"" + phone + "\",\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk());
    }

    private String token(String phone) throws Exception {
        String result = login(phone, issue(phone)).andExpect(jsonPath("$.success").value(true))
                .andReturn().getResponse().getContentAsString();
        return json.readTree(result).get("data").asText();
    }

    @Test
    void sessionRenewalLogoutAndThreadReuse() throws Exception {
        String phone = "13800000001";
        String code = issue(phone);
        String payload = login(phone, code).andExpect(jsonPath("$.success").value(true))
                .andReturn().getResponse().getContentAsString();
        String token = json.readTree(payload).get("data").asText();
        login(phone, code).andExpect(jsonPath("$.success").value(false));
        String key = LOGIN_USER_KEY + token;
        assertTrue(redis.getExpire(key) > 1700);
        redis.expire(key, 30, TimeUnit.SECONDS);
        mvc.perform(get("/user/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.phone").doesNotExist())
                .andExpect(jsonPath("$.data.password").doesNotExist());
        assertNull(UserHolder.getUser());
        assertTrue(redis.getExpire(key) > 1700);
        mvc.perform(get("/user/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/user/logout").header("Authorization", token))
                .andExpect(jsonPath("$.success").value(true));
        assertFalse(redis.hasKey(key));
        mvc.perform(get("/user/me").header("Authorization", token)).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenAndPublicRead() throws Exception {
        String token = token("13800000002");
        redis.expire(LOGIN_USER_KEY + token, 0, TimeUnit.SECONDS);
        mvc.perform(get("/user/me").header("Authorization", token)).andExpect(status().isUnauthorized());
        when(venues.venue(1L)).thenReturn(new Venue());
        mvc.perform(get("/venues/1").header("Authorization", token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(venues).venue(1L);
        mvc.perform(post("/orders").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/admin/venues/1/publish")).andExpect(status().isUnauthorized());
    }

    @Test
    void forbiddenWriteAndFailureDoNotLeakIdentity() throws Exception {
        String token = token("13800000003");
        mvc.perform(post("/admin/venues/1/publish").header("Authorization", token)).andExpect(status().isForbidden());
        assertNull(UserHolder.getUser());
        when(venues.venue(2L)).thenThrow(new org.springframework.dao.DataAccessResourceFailureException("test"));
        mvc.perform(get("/venues/2").header("Authorization", token)).andExpect(status().isServiceUnavailable());
        assertNull(UserHolder.getUser());
        UserHolder.saveUser(new UserDTO());
        mvc.perform(get("/user/me")).andExpect(status().isUnauthorized());
        verify(venues, never()).publish(anyLong());
    }

    @Test
    void invalidInputsCooldownAndRetryLimit() throws Exception {
        mvc.perform(post("/user/login").contentType("application/json").content("null"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/user/code").param("phone","15,12345678"))
                .andExpect(jsonPath("$.success").value(false));
        String phone = "13800000004";
        String code = issue(phone);
        mvc.perform(post("/user/code").param("phone",phone)).andExpect(jsonPath("$.success").value(false));
        login(phone,"ABCDEF").andExpect(jsonPath("$.success").value(false));
        String wrong = code.equals("123456") ? "234567" : "123456";
        for (int i=0; i<5; i++) login(phone, wrong).andExpect(jsonPath("$.success").value(false));
        login(phone,code).andExpect(jsonPath("$.success").value(false));
        assertFalse(redis.hasKey(LOGIN_CODE_KEY + phone));
    }

    @Test
    void concurrentLoginConsumesOnce() throws Exception {
        String phone = "13800000005";
        String code = issue(phone);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Boolean>> attempts = new ArrayList<>();
            for (int i=0; i<8; i++) {
                attempts.add(pool.submit(() -> {
                    start.await();
                    String response = login(phone,code).andReturn().getResponse().getContentAsString();
                    assertNull(UserHolder.getUser());
                    return json.readTree(response).get("success").asBoolean();
                }));
            }
            start.countDown();
            int successes = 0;
            for (Future<Boolean> f : attempts) if (f.get(10, TimeUnit.SECONDS)) successes++;
            assertEquals(1,successes);
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM tb_user WHERE phone=?",Integer.class,phone).intValue());
        } finally {
            pool.shutdownNow();
        }
    }
    @Test
    void httpLoginAndLogout() {
        String phone = "13800000006";
        Result issue = http.postForObject("/user/code?phone=" + phone, null, Result.class);
        assertTrue(issue.getSuccess());
        LoginFormDTO form = new LoginFormDTO();
        form.setPhone(phone);
        form.setCode((String) redis.opsForHash().get(LOGIN_CODE_KEY + phone, "code"));
        Result login = http.postForObject("/user/login", form, Result.class);
        assertTrue(login.getSuccess());
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth((String) login.getData());
        HttpEntity<Void> request = new HttpEntity<>(headers);
        assertTrue(http.exchange("/user/me", HttpMethod.GET, request, Result.class).getBody().getSuccess());
        assertTrue(http.postForObject("/user/logout", request, Result.class).getSuccess());
        assertEquals(401, http.exchange("/user/me", HttpMethod.GET, request, Result.class).getStatusCodeValue());
    }

    @Test
    void concurrentRegistrationUsesSameUserId() throws Exception {
        // 两个已独立通过校验的请求都先查到空，强制执行数据库唯一键冲突路径。
        CyclicBarrier bothRead = new CyclicBarrier(2);
        UserMapper syncMapper = mock(UserMapper.class, AdditionalAnswers.delegatesTo(users));
        doAnswer(invocation -> {
            User user = users.selectOne(invocation.getArgument(0));
            if (user == null) bothRead.await(5, TimeUnit.SECONDS);
            return user;
        }).when(syncMapper).selectOne(any());
        LoginStore validated = mock(LoginStore.class);
        when(validated.consume(anyString(), anyString())).thenReturn(true);
        when(validated.open(any())).thenAnswer(i -> i.getArgument(0, User.class).getId().toString());
        UserServiceImpl service = new UserServiceImpl(validated, true);
        ReflectionTestUtils.setField(service, "baseMapper", syncMapper);
        LoginFormDTO form = new LoginFormDTO();
        form.setPhone("13800000007");
        form.setCode("012345");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Result> a = pool.submit(() -> service.login(form));
            Future<Result> b = pool.submit(() -> service.login(form));
            Object id = a.get(10, TimeUnit.SECONDS).getData();
            assertNotNull(id);
            assertEquals(id, b.get(10, TimeUnit.SECONDS).getData());
            verify(syncMapper, times(2)).insert(any());
            verify(syncMapper, times(3)).selectOne(any());
        } finally {
            pool.shutdownNow();
        }
    }
}
