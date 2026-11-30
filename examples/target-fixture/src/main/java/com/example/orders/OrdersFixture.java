package com.example.orders;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Independent consumer example; it is not a fourth reactor module or a monitor service. */
@SpringBootApplication
@RestController
public class OrdersFixture {
    public static void main(String[] args) { SpringApplication.run(OrdersFixture.class, args); }
    @GetMapping("/sample-warning") public String sample() {
        org.slf4j.LoggerFactory.getLogger(OrdersFixture.class).warn("Synthetic diagnostic warning");
        return "Synthetic warning emitted";
    }
}
