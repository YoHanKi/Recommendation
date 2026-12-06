package com.whik.experiment.pgintx

/**
 * EXP-02 조건: 반납 유스케이스에서 PG 승인 호출이 DB 트랜잭션과 어떤 관계에 있는가.
 * OSIV(B+OSIV)는 변형이 아니라 spring.jpa.open-in-view 설정으로 켠다.
 */
enum class ReturnVariant {
    /** 반납 + 결제를 바깥 @Transactional 하나로 감쌌다. 결제 서비스의 구간 트랜잭션(REQUIRED)이 바깥에 합류해 PG 호출이 트랜잭션 안에 들어간다 */
    A,

    /** 반납 커밋 뒤, 같은 요청 스레드에서 결제(구간별 트랜잭션)를 동기로 부른다. 바깥 트랜잭션 없음 */
    B,

    /** 반납 트랜잭션의 AFTER_COMMIT 이벤트 리스너가 @Async 없이 같은 스레드에서 결제를 부른다 */
    C,

    /** C에서 결제 호출만 PROPAGATION_NOT_SUPPORTED로 감싸 끝난 반납 트랜잭션을 보류한다 (조건 이름 C-NS) */
    C_NS,

    /** 현재 운영 코드 그대로: RentalPaymentHandler(@Async + AFTER_COMMIT). 반납 응답은 PG를 기다리지 않는다 */
    D,
}
