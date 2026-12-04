// 가상 기기 시뮬레이터. Spring 없이 실행한다 (동시성 모델은 Phase 2에서 결정).
plugins {
    id("whik.kotlin-conventions")
    application
}

application {
    mainClass.set("com.whik.simulator.SimulatorKt")
}
