package dev.donjoy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static dev.donjoy.utils.RedisConstants.*;

/** 手动执行。使用随机临时库、独立 Redis 前缀以及两个独立 JAR 进程。 */
class BookingClusterIT {
    private final String schema = "donjoy_p5_"+UUID.randomUUID().toString().replace("-","");
    private final String ns = schema+":";
    private final ObjectMapper json = new ObjectMapper();
    private final AtomicInteger retries = new AtomicInteger();
    private final List<String> owned = new ArrayList<>();
    private Connection sql;
    private StringRedisTemplate redis;
    private final Node[] servers={new Node(),new Node()};

    private static void report(String text) { System.out.println("P5> "+text); }

    class Node implements AutoCloseable {
        Process process;
        Thread reader;
        volatile int port;
        AtomicInteger reads=new AtomicInteger();

        void start(String config, boolean bypass) throws Exception {
            ProcessBuilder pb = new ProcessBuilder(Paths.get(System.getProperty("java.home"),"bin","java").toString(),
                    "-Dfile.encoding=UTF-8","-Xmx256m","-jar","target/donjoy-backend.jar",
                    "--spring.config.location=classpath:/application.yaml","--spring.profiles.active=local",
                    "--server.port=0","--server.address=127.0.0.1","--spring.output.ansi.enabled=never",
                    "--donjoy.demo-login=true","--donjoy.mock-sms=true","--donjoy.slots.auto-publish=false",
                    "--donjoy.venue.prefix="+ns+"venue:","--donjoy.login.namespace="+ns,
                    "--donjoy.venue.cache-disabled="+bypass,
                    "--logging.level.dev.donjoy.mapper.VenueMapper.venue=DEBUG",
                    "--logging.pattern.console=%logger|%msg%n");
            pb.environment().put("SPRING_APPLICATION_JSON",config);
            pb.redirectErrorStream(true);
            process=pb.start();
            reader=new Thread(() -> {
                try(BufferedReader in=new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while((line=in.readLine())!=null) {
                        if(line.contains("Tomcat started on port(s): ")) {
                            port=Integer.parseInt(line.split("port\\(s\\): ")[1].split(" ")[0]);
                        }
                        if(line.contains("Preparing:") && line.contains("FROM dj_venue v")) reads.incrementAndGet();
                        if(line.contains("BookingTransactions") || line.contains("预约事务锁冲突")) retries.incrementAndGet();
                    }
                } catch(IOException ignored) { /* 关闭子进程 */ }
            });
            reader.setDaemon(true);
            reader.start();
        }

        void ready() throws Exception {
            for(int i=0;i<450 && port==0 && process.isAlive();i++) Thread.sleep(100);
            assertTrue(port>0 && process.isAlive(),"Child server failed to start");
        }

        JsonNode request(String path,String body,String auth,int expected) throws Exception {
            HttpURLConnection conn=(HttpURLConnection)new URL("http://127.0.0.1:"+port+path).openConnection(Proxy.NO_PROXY);
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(12000);
            if(auth!=null) conn.setRequestProperty("Authorization","Bearer "+auth);
            if(path.equals("/user/local-demo")) conn.setRequestProperty("X-Donjoy-Demo","local");
            if(body!=null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type","application/json");
                try(OutputStream out=conn.getOutputStream()){out.write(body.getBytes(StandardCharsets.UTF_8));}
            }
            int status=conn.getResponseCode();
            JsonNode result;
            try(InputStream stream=status>=400?conn.getErrorStream():conn.getInputStream()){
                result=json.readTree(stream);
            }
            if(expected!=0) assertEquals(expected,status,path+" "+result.path("errorCode"));
            if(status==200) assertTrue(result.path("success").asBoolean(),path+" "+result.path("errorMsg"));
            if(expected==0 && status!=200) {
                assertEquals(409,status);
                assertEquals("SLOT_UNAVAILABLE",result.path("errorCode").asText());
                return null;
            }
            return result.path("data");
        }

        public void close() throws Exception {
            if(process==null) return;
            process.destroy();
            if(!process.waitFor(8,TimeUnit.SECONDS)) process.destroyForcibly().waitFor();
            reader.join(1000);
        }
    }

    private Map<String,Object> resolved(Map<?,?> spring,String name) {
        org.springframework.core.env.StandardEnvironment env = new org.springframework.core.env.StandardEnvironment();
        Map<String,Object> result=new HashMap<>();
        ((Map<?,?>)spring.get(name)).forEach((key,v) -> {
            if(v!=null) result.put(key.toString(),v instanceof String && v.toString().startsWith("${")
                    ? env.resolveRequiredPlaceholders(v.toString()) : v);
        });
        return result;
    }

    @Test
    void twoServers() throws Exception {
        Path path=Paths.get(System.getProperty("donjoy.test.config","config/application-local.yaml"));
        Map<?,?> settings;
        try(InputStream input=Files.newInputStream(path)){
            settings=new Yaml(new SafeConstructor()).load(input);
        }
        Map<?,?> spring=(Map<?,?>)settings.get("spring");
        Map<String,Object> ds=resolved(spring,"datasource"), cache=resolved(spring,"redis");
        String url=ds.get("url").toString();
        assertTrue(url.matches("jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/\\w+(\\?.*)?"),"本机 MySQL 专用");
        String testUrl=url.replaceFirst("/\\w+(?=\\?|$)","/"+schema);
        assertTrue(testUrl.contains("/"+schema));
        String user=ds.get("username").toString(), pass=ds.get("password").toString();
        assertTrue(schema.matches("donjoy_p5_[0-9a-f]{32}"));
        try(Connection admin=DriverManager.getConnection(url,user,pass); Statement st=admin.createStatement()){
            st.execute("CREATE DATABASE "+schema+" CHARACTER SET utf8mb4");
            try(Connection test=DriverManager.getConnection(testUrl,user,pass)){
                sql=test;
                assertEquals(schema,test.getCatalog());
                for(String file:Arrays.asList("01-users","02-venues","demo-data","03-booking","04-cache")) {
                    ScriptUtils.executeSqlScript(test,new org.springframework.core.io.support.EncodedResource(
                        new FileSystemResource("db/"+file+".sql"),StandardCharsets.UTF_8));
                }
                RedisStandaloneConfiguration rc=new RedisStandaloneConfiguration(cache.get("host").toString(),
                        Integer.parseInt(cache.get("port").toString()));
                if(cache.get("password")!=null) rc.setPassword(cache.get("password").toString());
                if(cache.get("database")!=null) rc.setDatabase(Integer.parseInt(cache.get("database").toString()));
                LettuceConnectionFactory factory=new LettuceConnectionFactory(rc);
                factory.afterPropertiesSet();
                redis=new StringRedisTemplate(factory);
                try(Node a=servers[0]; Node b=servers[1]) {
                    Map<String,Object> db=new HashMap<>();
                    db.put("url",testUrl); db.put("username",user); db.put("password",pass);
                    Map<String,Object> props=new HashMap<>();
                    props.put("datasource",db); props.put("redis",cache);
                    String config=json.writeValueAsString(Collections.singletonMap("spring",props));
                    a.start(config,true);
                    b.start(config,false);
                    a.ready(); b.ready();
                    report("MySQL "+test.getMetaData().getDatabaseProductVersion()+" / Redis "+
                            redisVersion()+
                            " / JVM "+System.getProperty("java.version")+" / ports "+a.port+" "+b.port);
                    scenario();
                    bench(a,b);
                    report("lock retries = "+retries.get());
                } finally {
                    try {
                        for(String suffix:Arrays.asList("detail:1","detail:1:lock")) owned.add(ns+"venue:{catalog}:"+suffix);
                        redis.delete(owned);
                    } finally { factory.destroy(); }
                }
            } finally {
                st.execute("DROP DATABASE "+schema);
                report("temporary database removed");
            }
        }
    }

    private String redisVersion() {
        // Windows 路径含反斜线，不能将整个 INFO 输出当作 Java Properties 解析。
        Object raw = redis.execute((org.springframework.data.redis.core.RedisCallback<Object>)
                c -> c.execute("INFO","server".getBytes(StandardCharsets.UTF_8)));
        String info = raw instanceof byte[] ? new String((byte[])raw,StandardCharsets.UTF_8) : String.valueOf(raw);
        return Arrays.stream(info.split("\\r?\\n")).filter(line -> line.startsWith("redis_version:"))
                .map(line -> line.substring(14).trim()).findFirst().orElse("unknown");
    }

    private long scalar(String query) throws SQLException {
        try(Statement st=sql.createStatement();ResultSet rs=st.executeQuery(query)) {
            assertTrue(rs.next());return rs.getLong(1);
        }
    }

    interface Task<T> { T run(int i) throws Exception; }
    private <T> List<T> parallel(int n,int workers,Task<T> job) throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(workers);
        CountDownLatch go=new CountDownLatch(1);
        try {
            List<Future<T>> results=new ArrayList<>();
            for(int i=0;i<n;i++) {
                final int index=i;
                results.add(pool.submit(() -> {go.await();return job.run(index);}));
            }
            go.countDown();
            List<T> values=new ArrayList<>();
            for(Future<T> f:results) values.add(f.get(30,TimeUnit.SECONDS));
            return values;
        } finally {pool.shutdownNow();}
    }

    private String login(int i) throws Exception {
        String phone="199"+String.format(Locale.ROOT,"%08d",i);
        String key=ns+LOGIN_CODE_KEY+phone;
        owned.add(key);
        servers[0].request("/user/code?phone="+phone,"",null,200);
        String code=(String)redis.opsForHash().get(key,"code");
        assertNotNull(code);
        String token=servers[1].request("/user/login","{\"phone\":\""+phone+"\",\"code\":\""+code+"\"}",null,200).asText();
        owned.add(ns+LOGIN_USER_KEY+token);
        return token;
    }

    private String submit(String key,String slots) {
        return "{\"requestId\":\""+key+"\",\"slotIds\":["+slots+"]}";
    }

    private void scenario() throws Exception {
        Node a=servers[0],b=servers[1];
        try(Statement s=sql.createStatement()){
            s.execute("INSERT INTO dj_slot (venue_id,court_id,play_date,start_hour,price_cents,is_open) "+
                    "SELECT 1,id,CURRENT_DATE + INTERVAL 2 DAY,18,1400,TRUE FROM dj_court WHERE venue_id=1 ORDER BY id");
        }
        List<String> tokens=new ArrayList<>();
        for(int i=0;i<32;i++) tokens.add(login(i));
        String token=tokens.get(0);
        assertEquals(32,scalar("SELECT COUNT(*) FROM tb_user"));
        a.request("/user/me",null,token,200);
        List<JsonNode> race=parallel(32,12,i ->
                servers[i%2].request("/orders",submit("race"+i,"1"),tokens.get(i),0));
        assertEquals(1,race.stream().filter(Objects::nonNull).count());
        assertEquals(1,scalar("SELECT COUNT(*) FROM dj_occupancy"));
        assertEquals(1,scalar("SELECT COUNT(*) FROM dj_reservation"));
        assertEquals(1,scalar("SELECT COUNT(*) FROM dj_booking_order"));
        int winner=0;
        while(race.get(winner)==null) winner++;
        String win=tokens.get(winner);
        long order=race.get(winner).path("id").asLong();
        a.request("/orders/"+order,null,tokens.get((winner+1)%32),404);
        parallel(8,8,i -> servers[i%2].request("/orders/"+order+"/cancel","",win,200));
        assertEquals(0,scalar("SELECT COUNT(*) FROM dj_occupancy"));
        report("32 users / 12 threads: 1 winner, 31 SLOT_UNAVAILABLE, 0 unexpected errors. 8 cancellations, 0 holds.");

        List<JsonNode> repeated=parallel(12,8,i->servers[i%2].request("/orders",
                submit("multi",i%2==0?"1,2":"2,1"),token,200));
        JsonNode cart=repeated.get(0);
        long id=cart.path("id").asLong();
        assertTrue(repeated.stream().allMatch(x -> x.path("id").asLong()==id));
        assertEquals(id,b.request("/orders/by-request/multi",null,token,200).path("id").asLong());
        a.request("/orders",submit("multi","3"),token,409);
        a.request("/orders/"+order+"/cancel","",win,200);
        assertEquals(2,scalar("SELECT COUNT(*) FROM dj_occupancy"));
        parallel(6,6,i->servers[i%2].request("/orders/"+id+"/mock-pay","",token,200));
        assertEquals(1,scalar("SELECT COUNT(*) FROM dj_payment WHERE status='PAID' AND amount_cents=2800"));
        String refund="{\"requestId\":\"half\",\"reservationIds\":["+cart.path("items").get(0).path("id").asLong()+"]}";
        parallel(6,6,i->servers[i%2].request("/orders/"+id+"/refunds",refund,token,200));
        for(int i=0;i<60 && scalar("SELECT COUNT(*) FROM dj_refund WHERE status='SUCCEEDED'")==0;i++) Thread.sleep(200);
        assertEquals(1,scalar("SELECT COUNT(*) FROM dj_refund"));
        assertEquals(1400,scalar("SELECT amount_cents FROM dj_refund WHERE status='SUCCEEDED'"));
        assertEquals(1,scalar("SELECT COUNT(*) FROM dj_occupancy WHERE slot_id=2"));
        assertEquals(0,scalar("SELECT COUNT(*) FROM dj_occupancy WHERE slot_id=1"));
        assertEquals(1,scalar("SELECT COUNT(*) FROM dj_booking_order WHERE status='PARTIAL_REFUND'"));
        b.request("/orders",submit("again","1"),tokens.get(1),200);
        assertEquals(2,scalar("SELECT COUNT(*) FROM dj_occupancy"));
        report("12 duplicate submits: 1 order; 6 payments: 1 paid; 6 refunds: 1 x 1400 cents, rebook OK.");

        try(Statement s=sql.createStatement()) {
            s.execute("ALTER TABLE dj_occupancy ADD CONSTRAINT p5_fault CHECK (slot_id <> 4)");
        }
        a.request("/orders",submit("rollback","3,4"),token,503);
        assertEquals(0,scalar("SELECT COUNT(*) FROM dj_booking_order WHERE request_id='rollback'"));
        assertEquals(0,scalar("SELECT COUNT(*) FROM dj_reservation WHERE slot_id IN (3,4)"));
        assertEquals(0,scalar("SELECT COUNT(*) FROM dj_occupancy WHERE slot_id IN (3,4)"));
        b.request("/user/logout","",token,200);
        a.request("/orders",null,token,401);
        report("Injected CHECK violation: expected 503, no residue in 3 tables. Cross-node logout 401.");
    }

    private void bench(Node a,Node b) throws Exception {
        for(Node node:servers) parallel(40,8,i->node.request("/venues/1",null,null,200));
        Thread.sleep(200);
        for(Node node:new Node[]{a,b,b,a}) {
            int before=node.reads.get();
            long begin=System.nanoTime();
            List<Long> samples=parallel(300,8,i -> {
                long start=System.nanoTime();
                assertEquals(1,node.request("/venues/1",null,null,200).path("id").asInt());
                return System.nanoTime()-start;
            });
            double seconds=(System.nanoTime()-begin)/1e9;
            Thread.sleep(150);
            Collections.sort(samples);
            int reads=node.reads.get()-before;
            report(String.format(Locale.ROOT,"%s n=300 c=8 SQL=%d avg=%.3fms p50=%.3fms p95=%.3fms %.1f req/s errors=0",
                    node==a?"DB":"Redis",reads,samples.stream().mapToLong(x->x).average().getAsDouble()/1e6,
                    samples.get(149)/1e6,samples.get(284)/1e6,300/seconds));
            assertEquals(node==a?300:0,reads);
        }
    }
}
