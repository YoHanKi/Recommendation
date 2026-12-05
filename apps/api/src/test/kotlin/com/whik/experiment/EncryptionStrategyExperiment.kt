package com.whik.experiment

import com.whik.ApiTestSupport
import com.whik.domain.identity.IdentityVerification
import com.whik.domain.identity.PersonName
import com.whik.support.crypto.BlindIndexer
import com.whik.support.crypto.PersonalDataCipher
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.support.TransactionTemplate
import java.io.File
import java.sql.Timestamp
import java.time.Instant

/**
 * EXP-01: 개인정보 암호화 방식 비교 — 회원 N명의 마스킹 이름 목록을 만드는 시간.
 * A: 컨버터(채택안, @Immutable). 엔티티를 읽으면 암호화 필드 4개를 모두 복호화한다.
 * B: 명시적 암복호화. 암호문 문자열을 읽고 이름만 복호화한다.
 * C: 복호화만 따로 잰 기준선 (같은 암호문 N×4개, N×1개).
 *
 * 실행: ./gradlew :apps:api:experiment   결과: apps/api/build/experiments/EXP-01.md
 */
@Tag("experiment")
class EncryptionStrategyExperiment : ApiTestSupport() {
    @Autowired
    lateinit var cipher: PersonalDataCipher

    @Autowired
    lateinit var blindIndexer: BlindIndexer

    @Autowired
    lateinit var entityManager: EntityManager

    @Autowired
    lateinit var transactionTemplate: TransactionTemplate

    private val members = 1_000
    private val warmup = 5
    private val runs = 20

    @Test
    fun `EXP-01 마스킹 이름 목록 - 컨버터 vs 명시적 복호화`() {
        seed(members)
        val readOnly = TransactionTemplate(transactionTemplate.transactionManager!!).apply { isReadOnly = true }

        val converter =
            measure {
                readOnly.execute {
                    entityManager.createQuery("select i from IdentityVerification i", IdentityVerification::class.java)
                        .resultList.map { it.name.masked() }.also { entityManager.clear() }
                }
            }
        val explicit =
            measure {
                readOnly.execute {
                    entityManager.createQuery("select r from RawIdentityRow r", RawIdentityRow::class.java)
                        .resultList.map { PersonName(cipher.decrypt(it.encryptedName)).masked() }.also { entityManager.clear() }
                }
            }
        val samples = jdbc.queryForList("select ci, name, birth_date, phone from identity_verifications")
            .flatMap { it.values.map(Any?::toString) }
        val decryptAll = measure { samples.forEach(cipher::decrypt) }
        val decryptNames = measure { samples.chunked(4).forEach { cipher.decrypt(it[1]) } }

        val report =
            buildString {
                appendLine("# EXP-01 원시 결과 (${Instant.now()})")
                appendLine()
                appendLine("- 회원 수: $members, 워밍업 $warmup 회, 측정 $runs 회 (ms)")
                appendLine("- JDK: ${System.getProperty("java.vm.name")} ${System.getProperty("java.version")}, 코어 ${Runtime.getRuntime().availableProcessors()}")
                appendLine()
                appendLine("| 후보 | 중앙값 | p90 | 최소 | 최대 |")
                appendLine("|---|---|---|---|---|")
                listOf("A 컨버터 (4필드 복호화)" to converter, "B 명시적 (이름만 복호화)" to explicit,
                    "C1 복호화만 ${members * 4}회" to decryptAll, "C2 복호화만 ${members}회" to decryptNames)
                    .forEach { (name, s) -> appendLine("| $name | ${s.median} | ${s.p90} | ${s.min} | ${s.max} |") }
            }
        File("build/experiments").mkdirs()
        File("build/experiments/EXP-01.md").writeText(report)
        println(report)
    }

    private fun seed(count: Int) {
        val now = Timestamp.from(Instant.parse("2026-12-05T03:00:00Z"))
        jdbc.batchUpdate(
            "insert into members (member_key, referral_code, status, joined_at) values (?, ?, 'ACTIVE', ?)",
            (1..count).map { arrayOf<Any>("exp-member-$it", "EXP${"%05d".format(it)}", now) },
        )
        val ids = jdbc.queryForList("select id from members order by id", Long::class.java)
        jdbc.batchUpdate(
            """insert into identity_verifications (member_id, ci, ci_index, name, birth_date, phone, phone_index, provider, verified_at)
               values (?, ?, ?, ?, ?, ?, ?, 'FAKE', ?)""",
            ids.mapIndexed { i, id ->
                val ci = "CI-${"%080d".format(i)}"
                val phone = "010${"%08d".format(i)}"
                arrayOf<Any>(
                    id!!, cipher.encrypt(ci), blindIndexer.index("ci", ci), cipher.encrypt("회원$i"),
                    cipher.encrypt("1995-01-01"), cipher.encrypt(phone), blindIndexer.index("phone", phone), now,
                )
            },
        )
    }

    private data class Stats(val median: Long, val p90: Long, val min: Long, val max: Long)

    private fun measure(block: () -> Unit): Stats {
        repeat(warmup) { block() }
        val samples = (1..runs).map { val t = System.nanoTime(); block(); (System.nanoTime() - t) / 1_000_000 }.sorted()
        return Stats(samples[runs / 2], samples[(runs * 9) / 10 - 1], samples.first(), samples.last())
    }
}
