package com.whik.support.config

import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.cloud.openfeign.EnableFeignClients
import org.springframework.context.annotation.Configuration

/**
 * 외부 API 클라이언트 설정. 다른 레이어를 import하지 않도록 패키지는 문자열로 지정한다.
 */
@Configuration
@EnableFeignClients(basePackages = ["com.whik.infrastructure"])
@ConfigurationPropertiesScan("com.whik.infrastructure")
class PgClientConfig
