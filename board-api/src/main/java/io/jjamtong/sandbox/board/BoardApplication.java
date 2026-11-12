package io.jjamtong.sandbox.board;

import io.jjamtong.sandbox.common.BuildEvidence;
import java.io.IOException;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication @EnableScheduling
public class BoardApplication {
    public static void main(String[] args) {
        SpringApplication.run(BoardApplication.class, args);
    }

    @Bean
    BuildEvidence buildEvidence() throws IOException {
        return BuildEvidence.fromEnvironment();
    }
}
