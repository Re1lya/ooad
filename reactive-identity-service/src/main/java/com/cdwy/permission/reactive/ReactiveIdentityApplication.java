package com.cdwy.permission.reactive;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.ReactiveUserDetailsServiceAutoConfiguration;

/** 独立运行的响应式身份查询服务。 */
@SpringBootApplication(exclude = ReactiveUserDetailsServiceAutoConfiguration.class)
public class ReactiveIdentityApplication {
  public static void main(String[] args) {
    SpringApplication.run(ReactiveIdentityApplication.class, args);
  }
}
