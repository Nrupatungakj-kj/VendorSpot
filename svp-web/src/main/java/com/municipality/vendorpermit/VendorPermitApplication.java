package com.municipality.vendorpermit;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class VendorPermitApplication {

    public static void main(String[] args) {
        SpringApplication.run(VendorPermitApplication.class, args);
    }
}
