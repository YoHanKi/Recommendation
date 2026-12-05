package com.whik.support.config

import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.context.annotation.Configuration

/**
 * application 계층의 업무 설정값(`@ConfigurationProperties`)을 등록한다.
 * support가 다른 레이어를 import하지 않도록 패키지는 문자열로 지정한다.
 */
@Configuration
@ConfigurationPropertiesScan("com.whik.application")
class ApplicationPropertiesConfig
