package net.hwyz.iov.cloud.iov.rsms.simulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * GB/T 32960 国标监管平台模拟服务（服务端平台模拟器，测试/自验证设施，默认非生产）。
 */
@SpringBootApplication
@EnableScheduling
public class RsmsSimulatorApplication {
    public static void main(String[] args) {
        SpringApplication.run(RsmsSimulatorApplication.class, args);
    }
}
