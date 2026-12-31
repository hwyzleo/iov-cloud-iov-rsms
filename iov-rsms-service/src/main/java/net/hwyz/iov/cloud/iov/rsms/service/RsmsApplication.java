package net.hwyz.iov.cloud.iov.rsms.service;

import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.framework.security.annotation.EnableCustomConfig;
import net.hwyz.iov.cloud.framework.security.annotation.EnableCustomFeignClients;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * IOV-RSMS 远程服务与管理系统（GB/T 32960 云端监管服务）启动类。
 *
 * @author hwyz_leo
 */
@Slf4j
@EnableAsync
@EnableCustomConfig
@EnableCustomFeignClients
@EnableDiscoveryClient
@EnableScheduling
@SpringBootApplication
public class RsmsApplication {

    public static void main(String[] args) {
        SpringApplication.run(RsmsApplication.class, args);
        log.info("IOV-RSMS 应用启动完成");
    }
}
