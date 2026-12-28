package dev.donjoy;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@MapperScan("dev.donjoy.mapper")
@SpringBootApplication
public class DonjoyApplication {

    public static void main(String[] args) {
        SpringApplication.run(DonjoyApplication.class, args);
    }

}
