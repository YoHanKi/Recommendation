package com.whik.infrastructure.payment

import com.whik.domain.payment.PgResult
import feign.RetryableException
import io.github.resilience4j.circuitbreaker.CallNotPermittedException
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.springframework.stereotype.Component
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException

/**
 * PG 호출을 PG별 서킷 브레이커로 감싸고, 예외를 [PgResult]로 분류한다.
 *
 * 분류 기준은 "요청이 PG에 도착했을 수 있는가"다.
 * - 보내지 못했다 (서킷 열림, 연결 실패) → [PgResult.NotSent]: 다시 보내도 안전하다
 * - 도착했을 수 있다 (응답 시간 초과, 5xx) → [PgResult.Unknown]: 다시 보내지 말고 조회한다
 * - PG가 거절했다 → [PgResult.Declined]
 */
@Component
class PgCallGuard(
    private val circuitBreakerRegistry: CircuitBreakerRegistry,
) {
    fun <T> call(circuitBreakerName: String, block: () -> PgResult<T>): PgResult<T> {
        val circuitBreaker = circuitBreakerRegistry.circuitBreaker(circuitBreakerName)
        return try {
            circuitBreaker.executeSupplier(block)
        } catch (e: CallNotPermittedException) {
            PgResult.NotSent("서킷 열림: $circuitBreakerName")
        } catch (e: PgDeclinedException) {
            PgResult.Declined(e.code, e.message)
        } catch (e: PgServerException) {
            PgResult.Unknown("PG 서버 오류 ${e.status} ${e.code.orEmpty()}")
        } catch (e: RetryableException) {
            classifyIoFailure(e)
        }
    }

    private fun classifyIoFailure(e: RetryableException): PgResult<Nothing> =
        when (e.cause) {
            is ConnectException, is UnknownHostException -> PgResult.NotSent("연결 실패: ${e.cause?.javaClass?.simpleName}")
            is InterruptedIOException -> PgResult.Unknown("응답 시간 초과")
            else -> PgResult.Unknown("통신 오류: ${e.cause?.javaClass?.simpleName ?: e.javaClass.simpleName}")
        }
}
