package dev.donjoy;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.donjoy.dto.UserDTO;
import dev.donjoy.dto.VenueViews.*;
import dev.donjoy.mapper.VenueMapper;
import dev.donjoy.service.*;
import org.junit.jupiter.api.*;
import org.mockito.AdditionalAnswers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.*;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DirtiesContext
@AutoConfigureMockMvc
@Import(LoginFlowTest.RedisConfig.class)
@SpringBootTest(properties={
        "spring.datasource.url=jdbc:h2:mem:venuecache;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
        "spring.redis.host=127.0.0.1","spring.redis.password=",
        "spring.sql.init.mode=always","spring.sql.init.encoding=UTF-8",
        "spring.sql.init.schema-locations=file:db/01-users.sql,file:db/02-venues.sql,file:db/demo-data.sql,file:db/04-cache.sql",
        "donjoy.admin-ids=42","donjoy.slots.auto-publish=false"
})
class VenueCacheTest {
    static final String PREFIX = "donjoy:test:"+UUID.randomUUID()+":";
    static final String ADMIN = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    @DynamicPropertySource
    static void isolatedRedis(DynamicPropertyRegistry props) throws IOException {
        LoginFlowTest.startRedis(props);
        props.add("donjoy.venue.prefix",()->PREFIX);
    }

    @Autowired VenueService venues;
    @Autowired VenueEditor editor;
    @Autowired VenueInvalidations events;
    @Autowired VenueMapper mapper;
    @Autowired ThreadPoolTaskExecutor pool;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redis;
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager manager;
    @SpyBean VenueRedis keys;
    @MockBean Clock clock;
    @MockBean LoginStore logins;
    VenueMapper counted;

    @BeforeEach
    void prepare() {
        when(clock.millis()).thenReturn(1000L);
        counted = mock(VenueMapper.class,AdditionalAnswers.delegatesTo(mapper));
        UserDTO admin = new UserDTO();
        admin.setId(42L);
        when(logins.refresh(ADMIN)).thenReturn(admin);
    }

    @AfterEach
    void clean() {
        db.update("DELETE FROM dj_venue_invalidation");
        db.update("DELETE FROM dj_venue WHERE id>6");
        db.update("UPDATE dj_venue SET enabled=true,name='西电南校区羽毛球馆' WHERE id=1");
        List<String> owned = new ArrayList<>();
        for (long id : Arrays.asList(1L,2L,3L,4L,5L,6L,999L)) {
            owned.add(keys.detail(id));
            owned.add(keys.lock(keys.detail(id)));
        }
        owned.add(keys.geo());
        owned.add(keys.lock(keys.geo()));
        redis.delete(owned);
    }

    VenueCache cache(ThreadPoolTaskExecutor executor) {
        VenueCache cache = new VenueCache(counted,keys,redis,json,executor,clock);
        ReflectionTestUtils.setField(cache,"hotIds",Collections.singleton(1L));
        return cache;
    }

    @Test
    void readCountsAndNegativeTtl() {
        VenueCache cache = cache(pool);
        for (int i=0;i<20;i++) {
            assertEquals("羽毛球",cache.get(1).getSport());
            assertNull(cache.get(999));
        }
        verify(counted,times(1)).venue(1);
        verify(counted,times(1)).venue(999);
        assertTrue(redis.getExpire(keys.detail(1))>500);
        long ttl=redis.getExpire(keys.detail(999));
        assertTrue(ttl>0 && ttl<=30);
        redis.opsForValue().set(keys.detail(1),"bad-json");
        assertNotNull(cache.get(1));
        verify(counted,times(2)).venue(1);
    }

    @Test
    void hotReadersReturnOldWhileOnlyOneRebuilds() throws Exception {
        VenueCache cache = cache(pool);
        String original = cache.get(1).getName();
        db.update("UPDATE dj_venue SET name='新名称' WHERE id=1");
        when(clock.millis()).thenReturn(62000L);
        CountDownLatch loading=new CountDownLatch(1),resume=new CountDownLatch(1);
        doAnswer(call -> {
            loading.countDown();
            if (!resume.await(8,TimeUnit.SECONDS)) throw new IllegalStateException("test timeout");
            return mapper.venue(1);
        }).when(counted).venue(1);
        ExecutorService readers=Executors.newFixedThreadPool(12);
        try {
            assertEquals(original,cache.get(1).getName());
            assertTrue(loading.await(3,TimeUnit.SECONDS));
            List<Future<String>> results=new ArrayList<>();
            for(int n=0;n<24;n++) results.add(readers.submit(() -> cache.get(1).getName()));
            for(Future<String> result:results) assertEquals(original,result.get(3,TimeUnit.SECONDS));
            verify(counted,times(2)).venue(1);
        } finally {
            resume.countDown();
            readers.shutdownNow();
        }
        for(int i=0;i<150 && Boolean.TRUE.equals(redis.hasKey(keys.lock(keys.detail(1))));i++) Thread.sleep(20);
        assertEquals("新名称",cache.get(1).getName());
        verify(counted,times(2)).venue(1);
    }

    @Test
    void coldWaitHasDeadlineAndCannotOverwriteOwner() {
        String key=keys.detail(1);
        String token=keys.acquire(key);
        assertNotNull(token);
        assertTrue(redis.getExpire(keys.lock(key))>0);
        assertNotNull(cache(pool).get(1));
        assertFalse(redis.hasKey(key));
        assertEquals(token,redis.opsForValue().get(keys.lock(key)));
        keys.invalidate(1);
        String next=keys.acquire(key);
        keys.store(key,token,"stale",10);
        keys.release(key,token);
        assertEquals(next,redis.opsForValue().get(keys.lock(key)));
        assertFalse(redis.hasKey(key));
        keys.release(key,next);
    }

    @Test
    void rejectedTaskAndRebuildFailureReleaseImmediately() {
        ThreadPoolTaskExecutor executor=mock(ThreadPoolTaskExecutor.class);
        VenueCache cache=cache(executor);
        String original=cache.get(1).getName();
        when(clock.millis()).thenReturn(62000L);
        doThrow(new RejectedExecutionException()).doAnswer(call -> {
            ((Runnable)call.getArgument(0)).run();
            return null;
        }).when(executor).execute(any(Runnable.class));
        assertEquals(original,cache.get(1).getName());
        assertFalse(redis.hasKey(keys.lock(keys.detail(1))));
        doThrow(new IllegalStateException()).when(counted).venue(1);
        assertEquals(original,cache.get(1).getName());
        assertFalse(redis.hasKey(keys.lock(keys.detail(1))));
        verify(executor,times(2)).execute(any(Runnable.class));
    }

    @Test
    void invalidationFollowsCommitNotRollback() {
        String original=venues.venue(1).getName();
        assertTrue(redis.hasKey(keys.detail(1)));
        Change change=new Change();
        change.setName("已修改");
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            editor.edit(1,change);
            assertTrue(redis.hasKey(keys.detail(1)));
            status.setRollbackOnly();
        });
        assertEquals(original,mapper.venue(1).getName());
        assertTrue(mapper.pending().isEmpty());
        assertTrue(redis.hasKey(keys.detail(1)));
        editor.edit(1,change);
        assertFalse(redis.hasKey(keys.detail(1)));
        assertTrue(mapper.pending().isEmpty());
        assertEquals("已修改",venues.venue(1).getName());
    }

    @Test
    void retrySurvivesFailedDeletion() {
        venues.venue(1);
        doThrow(new RedisConnectionFailureException("test")).doCallRealMethod().when(keys).invalidate(1);
        Change change=new Change();
        change.setName("已修改");
        editor.edit(1,change);
        assertEquals(1,mapper.pending().size());
        assertTrue(redis.hasKey(keys.detail(1)));
        events.retry();
        assertTrue(mapper.pending().isEmpty());
        assertFalse(redis.hasKey(keys.detail(1)));
        assertEquals("已修改",venues.venue(1).getName());
    }

    static final String QUERY="/venues/nearby?longitude=108.831&latitude=34.13&radiusMeters=6000";

    @Test
    void distanceFilterBatchAndPagination() throws Exception {
        VenueGeo geo=new VenueGeo(keys,counted,redis);
        List<Nearby> list=geo.search(108.831,34.13,6000,null,
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1,10)).getRecords();
        assertEquals(Arrays.asList(1L,6L,2L),list.stream().map(Venue::getId).collect(Collectors.toList()));
        assertEquals(0,list.get(0).getDistanceMeters(),0.01);
        assertEquals(2670,list.get(1).getDistanceMeters(),60);
        assertEquals(5040,list.get(2).getDistanceMeters(),60);
        assertEquals(6L,redis.opsForZSet().size(keys.geo()).longValue());
        verify(counted,times(1)).catalog(anyList(),isNull());
        verify(counted,never()).venue(anyLong());
        mvc.perform(get(QUERY+"&sportId=1&page=2&size=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.data[0].id").value(2))
                .andExpect(jsonPath("$.data[0].distanceMeters").isNumber());
        mvc.perform(get(QUERY+"&page=100")).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.data").isEmpty());
        db.update("UPDATE dj_venue SET enabled=false WHERE id=1");
        mvc.perform(get(QUERY+"&size=1")).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.data[0].id").value(6));
    }

    @Test
    void createMoveDisableAndReopen() throws Exception {
        mvc.perform(get(QUERY)).andExpect(jsonPath("$.total").value(3));
        String body="{\"sportId\":1,\"name\":\"测试馆\",\"address\":\"示例路\",\"area\":\"长安区\",\"longitude\":108.831,\"latitude\":34.13}";
        String result=mvc.perform(post("/admin/venues").header("Authorization",ADMIN)
                .contentType("application/json").content(body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        long id=json.readTree(result).get("data").get("id").asLong();
        assertFalse(redis.hasKey(keys.geo()));
        mvc.perform(get(QUERY)).andExpect(jsonPath("$.total").value(4));
        mvc.perform(patch("/admin/venues/"+id).header("Authorization",ADMIN)
                .contentType("application/json").content("{\"longitude\":109,\"latitude\":34}"))
                .andExpect(status().isOk());
        mvc.perform(get(QUERY)).andExpect(jsonPath("$.total").value(3));
        for (boolean enabled:new boolean[]{false,true}) {
            mvc.perform(patch("/admin/venues/1").header("Authorization",ADMIN)
                    .contentType("application/json").content("{\"enabled\":"+enabled+"}")).andExpect(status().isOk());
            mvc.perform(get("/venues/1")).andExpect(status().is(enabled?200:404));
            mvc.perform(get(QUERY)).andExpect(jsonPath("$.total").value(enabled?3:2));
        }
    }

    @Test
    void validationAndAccess() throws Exception {
        for(String invalid:Arrays.asList("longitude=181&latitude=34","longitude=100&latitude=86",
                "longitude=NaN&latitude=34","longitude=1&latitude=1&radiusMeters=0","longitude=1",
                "longitude=1&latitude=1&radiusMeters=Infinity")) {
            mvc.perform(get("/venues/nearby?"+invalid)).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/admin/venues").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
        UserDTO user=new UserDTO();
        user.setId(43L);
        when(logins.refresh(ADMIN)).thenReturn(user);
        mvc.perform(patch("/admin/venues/1").header("Authorization",ADMIN)
                .contentType("application/json").content("{\"enabled\":false}")).andExpect(status().isForbidden());
        user.setId(42L);
        mvc.perform(patch("/admin/venues/1").header("Authorization",ADMIN)
                .contentType("application/json").content("{\"latitude\":34}")).andExpect(status().isBadRequest());
    }

    @Test
    void cacheOutageKeepsPublicDataAndDoesNotGrantAccess() throws Exception {
        StringRedisTemplate offline=mock(StringRedisTemplate.class);
        RedisConnectionFailureException down=new RedisConnectionFailureException("test");
        when(offline.opsForValue()).thenThrow(down);
        when(offline.hasKey(anyString())).thenThrow(down);
        assertEquals(1L,new VenueCache(counted,keys,offline,json,pool,clock).get(1).getId().longValue());
        assertEquals(3,new VenueGeo(keys,counted,offline).search(108.831,34.13,6000,null,
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1,10)).getTotal());
        when(logins.refresh(ADMIN)).thenThrow(down);
        mvc.perform(get("/venues/1").header("Authorization",ADMIN)).andExpect(status().isOk());
        mvc.perform(patch("/admin/venues/1").header("Authorization",ADMIN)
                .contentType("application/json").content("{\"enabled\":false}")).andExpect(status().isServiceUnavailable());
        assertNotNull(mapper.venue(1));
    }
}
