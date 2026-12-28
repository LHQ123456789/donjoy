package dev.donjoy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.donjoy.dto.BookingViews.*;
import dev.donjoy.mapper.BookingMapper;
import dev.donjoy.service.*;
import dev.donjoy.utils.RedisConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DirtiesContext
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ActiveProfiles("booking-test")
@AutoConfigureMockMvc(print=MockMvcPrint.NONE)
@Import(LoginFlowTest.RedisConfig.class)
@SpringBootTest(properties={
        "spring.datasource.url=jdbc:h2:mem:booking;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
        "spring.datasource.driver-class-name=org.h2.Driver","spring.datasource.username=sa","spring.datasource.password=",
        "spring.redis.host=127.0.0.1","spring.redis.password=",
        "spring.sql.init.mode=always","spring.sql.init.encoding=UTF-8",
        "spring.sql.init.schema-locations=file:db/01-users.sql,file:db/02-venues.sql,file:db/demo-data.sql,file:db/03-booking.sql",
        "donjoy.mock-sms=true","donjoy.booking.jobs=false","donjoy.slots.auto-publish=false"
})
class BookingTest {
    @DynamicPropertySource
    static void isolatedRedis(DynamicPropertyRegistry props) throws IOException {
        LoginFlowTest.startRedis(props);
    }

    @Autowired BookingService bookings;
    @Autowired VenueService venues;
    @Autowired BookingMapper mapper;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redis;
    @Autowired ObjectMapper json;
    @MockBean Clock clock;
    private final LocalDate day = LocalDate.of(2030,3,10);
    private final ZoneId zone = ZoneId.of("Asia/Shanghai");
    private boolean initialized;

    private void at(LocalDateTime time) {
        when(clock.instant()).thenReturn(time.atZone(zone).toInstant());
    }

    @BeforeEach
    void prepare() {
        when(clock.getZone()).thenReturn(zone);
        at(day.atTime(7,0));
        if (initialized) return;
        venues.publish(1);
        venues.publish(2);
        for (int i=1; i<=100; i++) {
            db.update("INSERT INTO tb_user (id,phone) VALUES(?,?)",i,String.valueOf(13800000000L+i));
        }
        initialized = true;
    }

    private long slot(int court, int hour) {
        return db.queryForObject("SELECT id FROM dj_slot WHERE play_date=? AND court_id=? AND start_hour=?",
                Long.class,day,court,hour);
    }

    private Submit submit(String key,Long... cells) {
        Submit request = new Submit();
        request.setRequestId(key);
        request.setSlotIds(Arrays.asList(cells));
        return request;
    }

    private RefundRequest back(String key,Long... items) {
        RefundRequest request = new RefundRequest();
        request.setRequestId(key);
        request.setReservationIds(Arrays.asList(items));
        return request;
    }

    private void fails(String code, Runnable operation) {
        assertEquals(code,assertThrows(VenueException.class,operation::run).getCode());
    }

    private <T> List<T> race(int n,IntFunction<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(n,20));
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> results = new ArrayList<>();
            for (int i=0;i<n;i++) {
                int index = i;
                results.add(pool.submit(() -> {
                    start.await();
                    return task.apply(index);
                }));
            }
            start.countDown();
            List<T> values = new ArrayList<>();
            for (Future<T> f:results) values.add(f.get(30,TimeUnit.SECONDS));
            return values;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void competitionAndAtomicCart() throws Exception {
        long target = slot(101,18);
        long other = slot(101,17);
        List<Boolean> winners = race(100,i -> {
            try {
                bookings.create(i+1,submit("compete-"+i,target));
                return true;
            } catch (VenueException e) {
                assertEquals("SLOT_UNAVAILABLE",e.getCode());
                return false;
            }
        });
        assertEquals(1,Collections.frequency(winners,true));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM dj_reservation WHERE slot_id=?",Integer.class,target).intValue());
        fails("SLOT_UNAVAILABLE",() -> bookings.create(1,submit("combo",target,other)));
        assertTrue(venues.slot(other).isBookable());
        assertNull(mapper.byRequest(1,"combo"));
    }

    @Test
    void parallelReplaysAndCancellation() throws Exception {
        long a=slot(102,9), b=slot(103,9);
        List<Long> ids = race(10,i -> bookings.create(2,i%2==0 ? submit("same",a,b) : submit("same",b,a)).getId());
        assertEquals(1,new HashSet<>(ids).size());
        long id = ids.get(0);
        assertEquals(2800,bookings.find(2,"same").getTotalCents());
        fails("REQUEST_CONFLICT",() -> bookings.create(2,submit("same",a)));
        fails("ORDER_NOT_FOUND",() -> bookings.cancel(1,id));
        fails("ORDER_NOT_FOUND",() -> bookings.pay(1,id));
        fails("ORDER_NOT_FOUND",() -> bookings.detail(1,id));
        race(5,i -> bookings.cancel(2,id));
        assertTrue(venues.slot(a).isBookable());
        Order next = bookings.create(2,submit("next",a));
        bookings.cancel(2,id);
        assertNotEquals(id,next.getId().longValue());
        assertEquals("HELD",venues.slot(a).getStatus());
        assertEquals("CLOSED",bookings.create(2,submit("same",b,a)).getStatus());
    }

    @Test
    void paymentPartialAndFullRefund() throws Exception {
        long a=slot(104,18), b=slot(104,19);
        Order order = bookings.create(3,submit("partial",a,b));
        long id=order.getId(), first=order.getItems().get(0).getId(), second=order.getItems().get(1).getId();
        race(6,i -> bookings.pay(3,id));
        assertEquals("PAID",mapper.payment(id).getStatus());
        fails("ALREADY_PAID",() -> bookings.cancel(3,id));
        fails("ORDER_NOT_FOUND",() -> bookings.refund(4,id,back("wrong",first)));
        fails("WRONG_ITEMS",() -> bookings.refund(3,id,back("wrong",first,9999999L)));
        at(day.atTime(17,0));
        Refund request = bookings.refund(3,id,back("r1",first));
        assertEquals("REFUNDING",venues.slot(a).getStatus());
        assertEquals("BOOKED",venues.slot(b).getStatus());
        fails("REQUEST_CONFLICT",() -> bookings.refund(3,id,back("r1",second)));
        fails("NOT_REFUNDABLE",() -> bookings.refund(3,id,back("r2",first)));
        at(day.atTime(17,1));
        race(5,i -> { bookings.finishRefund(request.getId()); return true; });
        assertEquals("PARTIAL_REFUND",bookings.detail(3,id).getStatus());
        assertEquals(1400,bookings.detail(3,id).getRefundedCents());
        assertEquals("SUCCEEDED",bookings.refund(3,id,back("r1",first)).getStatus());
        assertTrue(venues.slot(a).isBookable());
        bookings.create(4,submit("rebuy",a));
        bookings.finishRefund(request.getId());
        assertEquals("HELD",venues.slot(a).getStatus());
        Refund remaining = bookings.refund(3,id,back("remaining",second));
        bookings.finishRefund(remaining.getId());
        assertEquals("REFUNDED",bookings.detail(3,id).getStatus());
        assertEquals(2800,bookings.detail(3,id).getRefundedCents());
    }

    @Test
    void cutoffAndRollback() {
        long a=slot(105,18), b=slot(105,21);
        Order order = bookings.create(5,submit("cutoff",a,b));
        bookings.pay(5,order.getId());
        at(day.atTime(17,0,0,1));
        fails("REFUND_TOO_LATE",() -> bookings.refund(5,order.getId(),
                back("late",order.getItems().get(1).getId(),order.getItems().get(0).getId())));
        assertEquals("BOOKED",venues.slot(b).getStatus());
        assertNull(mapper.byRefundRequest(order.getId(),"late"));
    }

    @Test
    void timeoutReconciliation() {
        long a=slot(106,8), b=slot(106,10), c=slot(106,11);
        at(day.atTime(7,58));
        Order first=bookings.create(6,submit("short",a));
        assertEquals(day.atTime(8,0),first.getPayDeadline());
        Order second=bookings.create(6,submit("uncertain",b));
        Order third=bookings.create(6,submit("captured",c));
        db.update("UPDATE dj_payment SET status='UNKNOWN' WHERE order_id=?",second.getId());
        db.update("UPDATE dj_payment SET status='PAID',paid_at=? WHERE order_id=?",day.atTime(7,59),third.getId());
        at(day.atTime(8,0));
        fails("ORDER_CLOSED",() -> bookings.pay(6,first.getId()));
        assertEquals("CLOSED",bookings.detail(6,first.getId()).getStatus());
        at(day.atTime(8,3));
        BookingJobs jobs = new BookingJobs(bookings,mapper,clock);
        jobs.scan();
        assertEquals("HELD",venues.slot(b).getStatus());
        assertEquals("BOOKED",venues.slot(c).getStatus());
        db.update("UPDATE dj_payment SET status='OPEN' WHERE order_id=?",second.getId());
        at(day.atTime(8,4));
        jobs.scan();
        assertTrue(venues.slot(b).isBookable());
    }

    @Test
    void invalidSlotAndClosedSlot() {
        long a=slot(101,12), b=slot(201,13);
        fails("INVALID_ITEMS",() -> bookings.create(1,submit("bad",a,a)));
        fails("MIXED_SLOTS",() -> bookings.create(1,submit("bad",a,b)));
        fails("SLOT_NOT_FOUND",() -> bookings.create(1,submit("bad",99999999L)));
        db.update("UPDATE dj_slot SET is_open=false WHERE id=?",a);
        fails("SLOT_UNAVAILABLE",() -> bookings.create(1,submit("bad",a)));
        at(day.atTime(13,0));
        fails("OUTSIDE_WINDOW",() -> bookings.create(1,submit("started",b)));
    }

    @Test
    void injectedFailureRollsBackEveryWrite() {
        long a=slot(102,14), b=slot(102,15);
        // 独立测试库里令第二格写入失败，观察第一格和整单是否回滚。
        db.execute("ALTER TABLE dj_occupancy ADD CONSTRAINT test_second_slot CHECK (slot_id <> "+b+")");
        try {
            DataAccessException injected = assertThrows(DataAccessException.class,
                    () -> bookings.create(7,submit("rollback",a,b)));
            assertTrue(injected.getMostSpecificCause().getMessage().toLowerCase(Locale.ROOT).contains("test_second_slot"));
            assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM dj_reservation WHERE slot_id IN (?,?)",
                    Integer.class,a,b).intValue());
            assertNull(mapper.byRequest(7,"rollback"));
            assertTrue(venues.slot(a).isBookable());
            assertTrue(venues.slot(b).isBookable());
        } finally {
            db.execute("ALTER TABLE dj_occupancy DROP CONSTRAINT test_second_slot");
        }
    }

    @Test
    void sameUserDifferentKeysAndReversedCart() throws Exception {
        long a=slot(101,20), b=slot(102,21);
        List<Boolean> results = race(12,i -> {
            String key = "racing-cart-"+i;
            try {
                bookings.create(12,i%2==0 ? submit(key,a,b) : submit(key,b,a));
                return true;
            } catch (VenueException e) {
                assertEquals("SLOT_UNAVAILABLE",e.getCode());
                return false;
            }
        });
        assertEquals(1,Collections.frequency(results,true));
        assertEquals("HELD",venues.slot(a).getStatus());
        assertEquals("HELD",venues.slot(b).getStatus());
    }

    @Test
    void paymentRacesWithTimeoutOnConfirmedCapture() throws Exception {
        long a=slot(103,17);
        Order order=bookings.create(8,submit("pay-race",a));
        db.update("UPDATE dj_payment SET status='PAID',paid_at=? WHERE order_id=?",day.atTime(7,4),order.getId());
        at(day.atTime(7,5));
        race(8,i -> {
            if (i%2==0) bookings.pay(8,order.getId());
            else bookings.expire(order.getId());
            return true;
        });
        assertEquals("PAID",bookings.detail(8,order.getId()).getStatus());
        assertEquals("BOOKED",venues.slot(a).getStatus());
    }

    @Test
    void refundRetryAfterUnknownChannelResult() {
        long a=slot(105,16);
        Order order=bookings.create(9,submit("delayed",a));
        bookings.pay(9,order.getId());
        Refund refund=bookings.refund(9,order.getId(),back("retry",order.getItems().get(0).getId()));
        db.update("UPDATE dj_payment SET status='UNKNOWN' WHERE order_id=?",order.getId());
        BookingJobs jobs = new BookingJobs(bookings,mapper,clock);
        jobs.scan();
        assertEquals("PENDING",mapper.refund(refund.getId()).getStatus());
        assertEquals("REFUNDING",venues.slot(a).getStatus());
        db.update("UPDATE dj_payment SET status='PAID' WHERE order_id=?",order.getId());
        at(day.atTime(7,1));
        jobs.scan();
        assertEquals("SUCCEEDED",mapper.refund(refund.getId()).getStatus());
        assertTrue(venues.slot(a).isBookable());
    }

    @Test
    void loginToRefund() throws Exception {
        String phone="199"+ThreadLocalRandom.current().nextInt(10000000,100000000);
        String codeKey=RedisConstants.LOGIN_CODE_KEY+phone;
        assertFalse(redis.hasKey(codeKey));
        mvc.perform(post("/orders").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/user/code").param("phone",phone)).andExpect(jsonPath("$.success").value(true));
        String code=(String)redis.opsForHash().get(codeKey,"code");
        String payload=mvc.perform(post("/user/login").contentType("application/json")
                .content("{\"phone\":\""+phone+"\",\"code\":\""+code+"\"}"))
                .andExpect(jsonPath("$.success").value(true)).andReturn().getResponse().getContentAsString();
        String auth="Bearer "+json.readTree(payload).get("data").asText();
        try {
            String body=json.writeValueAsString(submit("http",slot(103,19),slot(102,20)));
            String result=mvc.perform(post("/orders").header("Authorization",auth)
                    .contentType("application/json").content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalCents").value(2800))
                    .andReturn().getResponse().getContentAsString();
            JsonNode order=json.readTree(result).get("data");
            long id=order.get("id").asLong();
            long item=order.get("items").get(0).get("id").asLong();
            mvc.perform(get("/orders/by-request/http").header("Authorization",auth))
                    .andExpect(jsonPath("$.data.id").value((int)id));
            mvc.perform(post("/orders/"+id+"/mock-pay").header("Authorization",auth))
                    .andExpect(jsonPath("$.data.status").value("PAID"));
            mvc.perform(get("/orders").header("Authorization",auth))
                    .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.data[0].items.length()").value(2));
            String refund=mvc.perform(post("/orders/"+id+"/refunds").header("Authorization",auth)
                    .contentType("application/json").content(json.writeValueAsString(back("return",item))))
                    .andExpect(jsonPath("$.data.status").value("PENDING")).andReturn().getResponse().getContentAsString();
            long refundId=json.readTree(refund).get("data").get("id").asLong();
            new BookingJobs(bookings,mapper,clock).scan();
            mvc.perform(get("/orders/"+id+"/refunds/"+refundId).header("Authorization",auth))
                    .andExpect(jsonPath("$.data.status").value("SUCCEEDED"));
            mvc.perform(get("/orders/"+id).header("Authorization",auth))
                    .andExpect(jsonPath("$.data.refundedCents").value(1400));
        } finally {
            mvc.perform(post("/user/logout").header("Authorization",auth));
            redis.delete(codeKey);
        }
    }
}
