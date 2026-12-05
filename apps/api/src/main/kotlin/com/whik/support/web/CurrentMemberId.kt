package com.whik.support.web

/**
 * 요청한 회원의 ID를 컨트롤러 파라미터로 받는다.
 *
 * MVP는 로그인이 없어서 `X-Member-Id` 헤더에서 꺼낸다. 토큰 인증을 붙일 때는
 * [CurrentMemberIdArgumentResolver] 하나만 바꾸면 된다.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
annotation class CurrentMemberId
