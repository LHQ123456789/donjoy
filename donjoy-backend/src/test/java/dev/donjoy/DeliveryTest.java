package dev.donjoy;

import dev.donjoy.service.LoginStore;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("booking-test")
@AutoConfigureMockMvc
@SpringBootTest(properties={
        "spring.datasource.url=jdbc:h2:mem:delivery;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa","spring.datasource.password=",
        "spring.sql.init.encoding=UTF-8",
        "spring.sql.init.schema-locations=file:db/01-users.sql,file:db/02-venues.sql,file:db/03-booking.sql,file:db/04-cache.sql,file:db/demo-data.sql",
        "donjoy.booking.jobs=false","donjoy.http-log=true"
})
class DeliveryTest {
    @Autowired MockMvc mvc;
    @Autowired RequestMappingHandlerMapping routes;
    @MockBean LoginStore store;

    @Test
    void onlyDonjoyRoutes() {
        Set<String> paths = routes.getHandlerMethods().keySet().stream()
                .flatMap(r -> r.getPatternValues().stream()).collect(Collectors.toSet());
        assertTrue(paths.contains("/venues/nearby"));
        assertTrue(paths.contains("/orders"));
        assertFalse(paths.stream().anyMatch(p->p.matches("/(shop.*|voucher.*|blog.*|follow.*|upload.*|user/info/.*|user/local-demo)")));
    }

    @Test
    void requestsHaveIndependentIdsAndNoThreadLeak() throws Exception {
        String first=mvc.perform(get("/venues")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(6)).andReturn().getResponse().getHeader("X-Request-Id");
        String second=mvc.perform(get("/orders")).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getHeader("X-Request-Id");
        mvc.perform(get("/user/options")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.demoLogin").value(false));
        assertNotNull(first);
        assertNotNull(second);
        assertNotEquals(first,second);
        assertNull(MDC.get("requestId"));
    }
}
