package com.ultimate00s.tripadvisor.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 스케줄 작업을 쓰는 모듈마다 켜지 않고 한 곳에서 켠다 (place 가 빠져도 다른 작업이 돈다). */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
