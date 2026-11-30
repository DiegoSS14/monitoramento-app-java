package dev.logcontext.monitor.config;

import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("test")
public class TestCsrfController {

    @PostMapping("/__test/csrf")
    public ResponseEntity<Void> postWithoutCsrf() {
        return ResponseEntity.noContent().build();
    }
}
