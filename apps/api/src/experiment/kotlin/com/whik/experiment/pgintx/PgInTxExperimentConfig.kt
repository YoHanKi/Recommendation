package com.whik.experiment.pgintx

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.support.BeanDefinitionRegistry
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment

/**
 * EXP-02 실험 설정 (실험 jar에만 들어간다. 서버 코드의 설정 위치 규칙(support.config)은 실험 코드에 적용하지 않는다).
 *
 * A·B·C 조건에서는 운영 코드의 반납 후 결제 처리기(RentalPaymentHandler, @Async + AFTER_COMMIT)를 빈에서 뺀다.
 * 그대로 두면 실험 흐름의 결제와 운영 처리기의 결제가 같은 대여에 겹쳐 실행된다.
 * 서버 코드에 실험용 스위치를 넣지 않으려고, 빈 정의 단계에서 지운다.
 */
@Configuration(proxyBeanMethods = false)
class PgInTxExperimentConfig {
    companion object {
        const val VARIANT_PROPERTY = "whik.experiment.variant"
        private const val PRODUCTION_HANDLER_BEAN = "rentalPaymentHandler"
        private val log = LoggerFactory.getLogger(PgInTxExperimentConfig::class.java)

        /** 빈 정의를 바꾸는 후처리기는 다른 빈보다 먼저 만들어져야 해서 static(@JvmStatic)으로 둔다 */
        @JvmStatic
        @Bean
        fun productionPaymentHandlerRemover(environment: Environment): BeanDefinitionRegistryPostProcessor =
            BeanDefinitionRegistryPostProcessor { registry: BeanDefinitionRegistry ->
                val variant = ReturnVariant.valueOf(environment.getRequiredProperty(VARIANT_PROPERTY))
                val osiv = environment.getProperty("spring.jpa.open-in-view")
                log.info("EXP-02 조건: variant={}, spring.jpa.open-in-view={}", variant, osiv)
                if (variant != ReturnVariant.D && registry.containsBeanDefinition(PRODUCTION_HANDLER_BEAN)) {
                    registry.removeBeanDefinition(PRODUCTION_HANDLER_BEAN)
                    log.info("EXP-02: {} 조건이라 운영 처리기 {}를 뺐다", variant, PRODUCTION_HANDLER_BEAN)
                }
            }
    }
}
