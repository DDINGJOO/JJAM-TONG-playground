package io.jjamtong.sandbox.executionmvc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = {"io.jjamtong.sandbox.execution", "io.jjamtong.sandbox.executionmvc"})
public class ExecutionMvcApplication {
    public static void main(String[] args) { SpringApplication.run(ExecutionMvcApplication.class, args); }
}
