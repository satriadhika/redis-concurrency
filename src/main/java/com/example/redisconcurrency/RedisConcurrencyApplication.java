package com.example.redisconcurrency;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class RedisConcurrencyApplication {

    public static void main(String[] args) {
        SpringApplication.run(RedisConcurrencyApplication.class, args);
    }
}
