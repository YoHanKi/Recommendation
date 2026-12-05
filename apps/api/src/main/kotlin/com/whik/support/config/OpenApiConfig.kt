package com.whik.support.config

import com.whik.support.web.CurrentMemberId
import com.whik.support.web.CurrentMemberIdArgumentResolver
import com.whik.support.web.ErrorResponse
import io.swagger.v3.core.converter.ModelConverters
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.media.Content
import io.swagger.v3.oas.models.media.IntegerSchema
import io.swagger.v3.oas.models.media.MediaType
import io.swagger.v3.oas.models.media.Schema
import io.swagger.v3.oas.models.parameters.HeaderParameter
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springdoc.core.customizers.OperationCustomizer
import org.springdoc.core.utils.SpringDocUtils
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * API 문서 (springdoc). 문서 어노테이션은 컨트롤러가 구현하는 presentation의 `XxxApiSpec` 인터페이스에 둔다.
 *
 * `@CurrentMemberId`는 커스텀 인자 리졸버로 헤더에서 꺼내는 값이라 springdoc이 알아보지 못한다 (쿼리 파라미터로 잘못 나온다).
 * 그래서 그 파라미터는 문서에서 빼고, 대신 `X-Member-Id` 헤더 파라미터를 붙인다. 인증을 붙이면 이 부분도 함께 바꾼다.
 */
@Configuration
class OpenApiConfig {
    init {
        SpringDocUtils.getConfig().addAnnotationsToIgnore(CurrentMemberId::class.java)
    }

    @Bean
    fun openApi(): OpenAPI =
        OpenAPI().info(
            Info()
                .title("휙 API")
                .version("v1")
                .description("공유 퍼스널 모빌리티 서버 API. 오류 응답은 모두 {code, message} 형식이다."),
        )

    /**
     * 4xx·5xx 응답의 내용을 공통 오류 형식(ErrorResponse)으로 바꾼다. 스펙 인터페이스에는 상태 코드와 설명만 쓴다.
     * springdoc은 내용을 적지 않은 응답에 메서드 반환 타입을 채워 넣으므로, 비어 있을 때만이 아니라 항상 덮어쓴다.
     */
    @Bean
    fun errorResponseCustomizer(): OpenApiCustomizer =
        OpenApiCustomizer { openApi ->
            ModelConverters.getInstance().readAllAsResolvedSchema(ErrorResponse::class.java)?.let { resolved ->
                openApi.components.addSchemas(ERROR_SCHEMA, resolved.schema)
            }
            val errorContent = Content().addMediaType(JSON, MediaType().schema(Schema<Any>().`$ref`("#/components/schemas/$ERROR_SCHEMA")))
            openApi.paths.orEmpty().values
                .flatMap { it.readOperations() }
                .flatMap { it.responses.orEmpty().entries }
                .filter { (code, _) -> code.startsWith("4") || code.startsWith("5") }
                .forEach { (_, response) -> response.content = errorContent }
        }

    @Bean
    fun memberIdHeaderCustomizer(): OperationCustomizer =
        OperationCustomizer { operation, handlerMethod ->
            if (handlerMethod.methodParameters.any { it.hasParameterAnnotation(CurrentMemberId::class.java) }) {
                operation.addParametersItem(
                    HeaderParameter()
                        .name(CurrentMemberIdArgumentResolver.HEADER)
                        .required(true)
                        .description("요청한 회원 ID. 로그인 도입 전 임시 방식")
                        .schema(IntegerSchema().format("int64")),
                )
            }
            operation
        }

    companion object {
        private const val ERROR_SCHEMA = "ErrorResponse"
        private const val JSON = "application/json"
    }
}
