package io.jjamtong.sandbox.activity;

import io.jjamtong.sandbox.common.BuildEvidence;
import java.io.IOException;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class ActivityApplication {
    public static void main(String[] args) {
        SpringApplication.run(ActivityApplication.class, args);
    }

    @Bean
    BuildEvidence buildEvidence() throws IOException {
        return BuildEvidence.fromEnvironment();
    }
}
