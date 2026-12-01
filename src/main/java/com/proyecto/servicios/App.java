package com.proyecto.servicios;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling
@EnableFeignClients
public class App {

    static {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Mexico_City"));
        System.setProperty("sun.net.http.retryPost", "false");
    }

    public static void main(String[] args) {
        SpringApplication.run(App.class, args);
    }
}
