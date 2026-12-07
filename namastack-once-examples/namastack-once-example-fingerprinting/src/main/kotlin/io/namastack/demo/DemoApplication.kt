package io.namastack.demo

import io.namastack.once.IdempotencyResult
import org.slf4j.LoggerFactory
import org.springframework.boot.CommandLineRunner
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import java.util.Currency
import java.util.UUID

@SpringBootApplication
class DemoApplication(
    private val payments: ProgrammaticPaymentHandler,
) : CommandLineRunner {
    private val logger = LoggerFactory.getLogger(DemoApplication::class.java)

    override fun run(vararg args: String) {
        val requestId = UUID.randomUUID()
        val payment = PaymentCommand(1250, Currency.getInstance("EUR"), UUID.randomUUID())

        logOutcome("Original payment", payments.record(requestId, payment))
        val retry = payment.copy(traceId = UUID.randomUUID())
        logOutcome("Retry with a new trace ID", payments.record(requestId, retry))
        logOutcome("Retry with a changed amount", payments.record(requestId, payment.copy(amountMinor = 1500)))
    }

    private fun logOutcome(attempt: String, result: IdempotencyResult<UUID>) {
        val outcome = result.fold({ "Executed" }, { "Duplicate" }, { "Mismatch" })
        logger.info("{} -> {}", attempt, outcome)
    }
}

fun main(args: Array<String>) {
    runApplication<DemoApplication>(*args)
}
