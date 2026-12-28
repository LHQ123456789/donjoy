package dev.donjoy;

import dev.donjoy.dto.UserDTO;
import dev.donjoy.dto.VenueViews.Slot;
import dev.donjoy.service.LoginStore;
import dev.donjoy.service.VenueService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:venues;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa","spring.datasource.password=",
    "spring.sql.init.encoding=UTF-8",
    // 本测试在同一个回滚事务内混用 JdbcTemplate 构造场景及 MyBatis 查询，避免命中上一次请求的一级缓存。
    "mybatis-plus.configuration.local-cache-scope=STATEMENT",
    "spring.sql.init.schema-locations=classpath:users-test.sql,file:db/02-venues.sql,file:db/demo-data.sql",
    "donjoy.admin-ids=42","donjoy.slots.auto-publish=false"
})
@AutoConfigureMockMvc
@Transactional
class VenueTest {
    @Autowired MockMvc mvc;
    @Autowired VenueService service;
    @Autowired JdbcTemplate db;
    @MockBean LoginStore logins;
    @MockBean Clock clock;
    static final LocalDate TODAY = LocalDate.of(2027,1,30);
    static final LocalDate DAY = TODAY.plusDays(1);
    static final String ADMIN = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    static final String USER = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    @BeforeEach
    void setup() {
        when(clock.getZone()).thenReturn(ZoneId.of("Asia/Shanghai"));
        when(clock.instant()).thenReturn(Instant.parse("2027-01-30T01:00:00Z"));
        UserDTO admin = new UserDTO();
        admin.setId(42L);
        when(logins.refresh(ADMIN)).thenReturn(admin);
        UserDTO normal = new UserDTO();
        normal.setId(43L);
        when(logins.refresh(USER)).thenReturn(normal);
    }

    @Test
    void publicCatalogAndPagination() throws Exception {
        mvc.perform(get("/sports").param("size","1").param("page","2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.data[0].name").value("网球"));
        mvc.perform(get("/venues").param("sportId","1").param("keyword","西电").param("size","1"))
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.data[0].id").value(1))
                .andExpect(jsonPath("$.data[0].demo").value(true)).andExpect(jsonPath("$.data[0].courts").value(6));
        mvc.perform(get("/venues").param("area","长安区").param("sportId","1").param("page","3").param("size","1"))
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/venues/1").header("Authorization","00000000000000000000000000000000"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.sport").value("羽毛球"));
        mvc.perform(get("/venues/1/courts")).andExpect(jsonPath("$.data.length()").value(6))
                .andExpect(jsonPath("$.data[0].courtNo").value(1));
        db.update("update dj_venue set enabled=false where id=1");
        mvc.perform(get("/venues/1")).andExpect(status().isNotFound());
        mvc.perform(get("/venues")).andExpect(jsonPath("$.total").value(5));
    }

    @Test
    void publishOnlyMissingAndAdvanceDay() throws Exception {
        assertEquals(1176,service.publish(1));
        assertEquals(0,service.publish(1));
        mvc.perform(get("/venues/1/slots").param("date",DAY.toString()).param("size","14").param("page","2"))
                .andExpect(jsonPath("$.total").value(84)).andExpect(jsonPath("$.data[0].courtNo").value(2))
                .andExpect(jsonPath("$.data[0].priceCents").value(1400))
                .andExpect(jsonPath("$.data[0].bookingDeadline").value("2027-01-31T08:00:00"))
                .andExpect(jsonPath("$.data[0].refundDeadline").value("2027-01-31T07:00:00"))
                .andExpect(jsonPath("$.data[13].endTime").value("2027-01-31T22:00:00"));
        assertEquals(14,service.slots(1,TODAY.plusDays(13),101L,1,20).getTotal());
        when(clock.instant()).thenReturn(Instant.parse("2027-01-30T16:00:00Z"));
        assertEquals(84,service.publish(1));
        assertEquals(84,service.slots(1,TODAY.plusDays(14),null,1,100).getTotal());
    }

    @Test
    void timeBoundaryAndAdminControls() throws Exception {
        mvc.perform(post("/admin/venues/1/publish")).andExpect(status().isUnauthorized());
        mvc.perform(post("/admin/venues/1/publish").header("Authorization",USER)).andExpect(status().isForbidden());
        mvc.perform(post("/admin/venues/1/publish").header("Authorization",ADMIN))
                .andExpect(jsonPath("$.data.inserted").value(1176));
        List<Slot> slots = service.slots(1,TODAY,101L,1,14).getRecords();
        assertEquals("PAST",slots.get(1).getStatus());
        assertFalse(slots.get(1).isBookable());
        assertTrue(slots.get(2).isBookable());
        String url="/admin/slots/{id}/availability";
        mvc.perform(put(url,slots.get(1).getId()).header("Authorization",ADMIN)
                        .contentType("application/json").content("{\"open\":false}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("SLOT_STARTED"));
    }

    @Test
    void closeSurvivesRepublishAndCanReopen() throws Exception {
        service.publish(1);
        long id = first();
        String url="/admin/slots/"+id+"/availability";
        mvc.perform(put(url).header("Authorization",USER).contentType("application/json").content("{\"open\":false}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(url).header("Authorization",ADMIN).contentType("application/json").content("{\"open\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.bookable").value(false));
        assertEquals(0,service.publish(1));
        mvc.perform(get("/slots/"+id)).andExpect(jsonPath("$.data.status").value("CLOSED"));
        mvc.perform(put(url).header("Authorization",ADMIN).contentType("application/json").content("{\"open\":true}"))
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"));
    }

    @Test
    void rejectsInvalidParameters() throws Exception {
        for(String day:new String[]{"2027-02-30","2027-01-29","2027-02-13","tomorrow"}) {
            mvc.perform(get("/venues/1/slots").param("date",day)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.errorCode").exists());
        }
        mvc.perform(get("/venues/1/slots")).andExpect(status().isBadRequest());
        mvc.perform(get("/venues/1/slots").param("date",DAY.toString()).param("courtId","201"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("COURT_NOT_FOUND"));
        mvc.perform(get("/venues/0")).andExpect(status().isBadRequest());
        mvc.perform(get("/venues/99999")).andExpect(status().isNotFound());
        mvc.perform(get("/slots/99999")).andExpect(status().isNotFound());
        mvc.perform(get("/venues").param("page","0")).andExpect(status().isBadRequest());
        mvc.perform(get("/venues").param("size","201")).andExpect(status().isBadRequest());
        mvc.perform(put("/admin/slots/1/availability").header("Authorization",ADMIN)
                .contentType("application/json").content("{}")).andExpect(status().isBadRequest());
    }

    private long first() {
        return service.slots(1,DAY,101L,1,1).getRecords().get(0).getId();
    }

    private void history(long order, long slot) {
        db.update("insert into dj_booking_order(id,user_id,request_id,venue_id,play_date,total_cents,status,pay_deadline) values(?,42,?,1,?,1400,'PENDING',?)",
                order,"req-"+order,DAY,TODAY.atStartOfDay());
        db.update("insert into dj_reservation(id,order_id,slot_id,venue_id,play_date,price_cents,status) values(?,?,?,1,?,1400,'HELD')",
                order,order,slot,DAY);
    }

    @Test
    void historicalReservationCannotReleaseNewOwner() throws Exception {
        service.publish(1);
        long id = first();
        db.update("insert into tb_user(id,phone) values (42,'13800000001')");
        history(1001,id);
        db.update("insert into dj_occupancy(slot_id,reservation_id) values(?,1001)",id);
        assertEquals("HELD",service.slot(id).getStatus());
        assertFalse(service.slot(id).isBookable());
        for (String state:new String[]{"BOOKED","REFUNDING"}) {
            db.update("update dj_reservation set status=? where id=1001",state);
            mvc.perform(get("/slots/"+id)).andExpect(jsonPath("$.data.status").value(state))
                    .andExpect(jsonPath("$.data.bookable").value(false))
                    .andExpect(jsonPath("$.data.reservationId").doesNotExist());
        }
        mvc.perform(put("/admin/slots/"+id+"/availability").header("Authorization",ADMIN)
                .contentType("application/json").content("{\"open\":false}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("SLOT_OCCUPIED"));
        db.update("update dj_reservation set status='REFUNDED' where id=1001");
        db.update("delete from dj_occupancy where slot_id=? and reservation_id=1001",id);
        assertTrue(service.slot(id).isBookable());
        history(1002,id);
        db.update("insert into dj_occupancy(slot_id,reservation_id) values(?,1002)",id);
        assertEquals(0,db.update("delete from dj_occupancy where slot_id=? and reservation_id=1001",id));
        assertFalse(service.slot(id).isBookable());
        assertEquals(2,db.queryForObject("select count(*) from dj_reservation where slot_id=?",Integer.class,id).intValue());
        history(1003,id);
        assertThrows(DataIntegrityViolationException.class, () ->
                db.update("insert into dj_occupancy(slot_id,reservation_id) values(?,1003)",id));
    }

    @Test
    void uniqueSlotAndFixedHoursAndPrice() {
        String insert="insert into dj_slot(venue_id,court_id,play_date,start_hour,price_cents) values(1,101,?,?,?)";
        db.update(insert,DAY,8,1400);
        assertThrows(DataIntegrityViolationException.class,()->db.update(insert,DAY,8,1400));
        assertThrows(DataIntegrityViolationException.class,()->db.update(insert,DAY,22,1400));
        assertThrows(DataIntegrityViolationException.class,()->db.update(insert,DAY,9,1));
    }
}
