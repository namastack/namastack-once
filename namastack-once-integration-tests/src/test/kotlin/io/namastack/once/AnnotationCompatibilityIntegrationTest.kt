package io.namastack.once

import io.namastack.once.annotation.IdempotencyFingerprint
import io.namastack.once.annotation.IdempotencyKey
import io.namastack.once.annotation.Idempotent
import io.namastack.once.annotation.IdempotentMethodInterceptor
import io.namastack.once.annotation.IdempotentMethodResolver
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.aop.framework.ProxyFactory
import org.springframework.beans.factory.annotation.BeanFactoryAnnotationUtils
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.beans.factory.support.AutowireCandidateQualifier
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.core.annotation.AliasFor
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.queryForList
import org.springframework.jdbc.core.queryForObject
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.jdbc.support.JdbcTransactionManager
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.interceptor.TransactionInterceptor
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Clock
import java.util.UUID

class AnnotationCompatibilityIntegrationTest {
    private val dataSource =
        DriverManagerDataSource("jdbc:h2:mem:annotations_${UUID.randomUUID()};DB_CLOSE_DELAY=-1", "sa", "").also {
            initializeTestMarkerSchema(it)
            JdbcTemplate(it).execute("CREATE TABLE business_effect (id VARCHAR(100) PRIMARY KEY)")
        }
    private val jdbc = JdbcTemplate(dataSource)
    private val beanFactory = DefaultListableBeanFactory()
    private val manager = JdbcTransactionManager(dataSource)
    private val once =
        DefaultIdempotencyOperations(
            manager,
            createTestRepository(dataSource, manager),
            IdempotencyKeyNormalizer(),
            Clock.systemUTC(),
        )
    private val resolver = IdempotentMethodResolver(beanFactory)

    init {
        beanFactory.registerSingleton("once", once)
    }

    @Test
    fun `inherited methods retain the scope of each concrete target`() {
        val first = proxy(FirstHandler(jdbc))
        val second = proxy(SecondHandler(jdbc))

        repeat(2) {
            first.handle("same-key")
            second.handle("same-key")
        }

        assertThat(jdbc.queryForList<String>("SELECT scope FROM once_marker"))
            .containsExactlyInAnyOrder("first", "second")
        assertThat(jdbc.queryForList<String>("SELECT id FROM business_effect"))
            .containsExactlyInAnyOrder("first-same-key", "second-same-key")
    }

    @Test
    fun `generic interface keys are discovered through inherited type bindings`() {
        val handler = proxy(StringHandler(jdbc))

        repeat(2) { handler.handle("generic-key") }

        assertThat(jdbc.queryForObject<Int>("SELECT COUNT(*) FROM business_effect")).isEqualTo(1)
        assertThat(jdbc.queryForObject<String>("SELECT scope FROM once_marker")).isEqualTo("generic")
    }

    @Test
    fun `transaction suspension accepts Spring transaction manager qualifiers`() {
        val definition = RootBeanDefinition(JdbcTransactionManager::class.java, { manager })
        definition.addQualifier(AutowireCandidateQualifier(Qualifier::class.java, "orders"))
        beanFactory.registerBeanDefinition("actualManagerName", definition)
        val selectedManager =
            BeanFactoryAnnotationUtils.qualifiedBeanOfType(
                beanFactory,
                PlatformTransactionManager::class.java,
                "orders",
            )
        assertThat(selectedManager).isSameAs(manager)
        val handler = proxy(QualifiedHandler(jdbc), transactional = true)

        repeat(2) { handler.handle("qualified-key") }

        assertThat(jdbc.queryForObject<Int>("SELECT COUNT(*) FROM business_effect")).isEqualTo(1)
        assertThat(jdbc.queryForObject<Int>("SELECT COUNT(*) FROM once_marker")).isEqualTo(1)
    }

    @Test
    fun `overridden methods inherit superclass key annotations`() {
        val handler = proxy(InheritedKeyHandler(jdbc))
        repeat(2) { handler.handle("inherited-key") }
        assertThat(jdbc.queryForList<String>("SELECT id FROM business_effect"))
            .containsExactly("inherited-key")
    }

    @Test
    fun `generic superclass keys survive multiple inheritance levels and bridge methods`() {
        val handler = proxy(GenericKeyHandler(jdbc))
        repeat(2) { handler.handle("generic-base-key") }
        assertThat(jdbc.queryForList<String>("SELECT id FROM business_effect"))
            .containsExactly("generic-base-key")
    }

    @Test
    fun `repeating a superclass key annotation does not introduce a competing key`() {
        val handler = proxy(RepeatedKeyHandler(jdbc))
        repeat(2) { handler.handle("repeated-key") }
        assertThat(jdbc.queryForList<String>("SELECT id FROM business_effect"))
            .containsExactly("repeated-key")
    }

    @Test
    fun `unrelated overloads cannot supply an inherited key`() {
        assertThatThrownBy { proxy(OverloadedKeyHandler()) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("exactly one key expression or @IdempotencyKey")
    }

    @Test
    fun `composed annotation aliases use Spring merged annotation semantics`() {
        val handler = proxy(AliasedHandler(jdbc))
        repeat(2) { handler.handle("aliased-key") }
        assertThat(jdbc.queryForList<String>("SELECT scope FROM once_marker"))
            .containsExactly("alias-scope")
        assertThat(jdbc.queryForList<String>("SELECT id FROM business_effect"))
            .containsExactly("aliased-key")
    }

    @Test
    fun `one annotated command has the same fingerprint as a programmatic request`() {
        beanFactory.registerSingleton("payments", PaymentFingerprintProvider())
        beanFactory.registerSingleton("foldCase", IdempotencyFingerprintProvider<String> { it.lowercase() })
        beanFactory.registerSingleton("trim", IdempotencyFingerprintProvider<String> { it.trim() })
        val target = FingerprintHandler()
        val handler = proxy(target)
        val payment = Payment(7, "eur", "trace1")
        assertThat(handler.handle("key", payment)).isEqualTo(IdempotencyResult.executed("created"))
        val request = IdempotencyRequest.of("annotated", "key").withFingerprint("EUR:7", 9)
        assertThat(once.executeWithoutResult(request) { error("must skip") })
            .isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(handler.handle("key", payment.copy(currency = "EUR", traceId = "trace2")))
            .isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(handler.handle("key", payment.copy(amount = 8))).isInstanceOf(IdempotencyResult.Mismatch::class.java)

        handler.named("key", "ABC")
        assertThat(handler.named("key", "abc")).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        handler.handleWithoutResult("key", "original")
        handler.handleWithoutResult("key", "changed")
        assertThat(target.executions()).isEqualTo(3)
    }

    @Test
    fun `combines fingerprint parameters from interface and implementation`() {
        val payments = PaymentFingerprintProvider()
        val tenants = TenantFingerprintProvider()
        beanFactory.registerSingleton("payments", payments)
        beanFactory.registerSingleton("tenants", tenants)
        val handler = proxy(TenantPaymentHandler())
        val payment = Payment(7, "eur", "trace")
        assertThat(handler.pay("key", "Acme", payment, "first")).isEqualTo(IdempotencyResult.executed("created"))

        val fingerprint =
            RequestFingerprint
                .builder()
                .add("acme", tenants)
                .add(payment, payments)
                .build()
        val request = IdempotencyRequest.of("combined", "key").withFingerprint(fingerprint)
        assertThat(jdbc.queryForObject<String>("SELECT request_fingerprint FROM once_marker")).startsWith("1,9:")
        assertThat(once.executeWithoutResult(request) { error("must skip") })
            .isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(handler.pay("key", "ACME", payment, "second")).isInstanceOf(IdempotencyResult.Duplicate::class.java)
        assertThat(handler.pay("key", "other", payment, "first")).isInstanceOf(IdempotencyResult.Mismatch::class.java)
        assertThat(handler.pay("key", "Acme", payment.copy(amount = 8), "first"))
            .isInstanceOf(IdempotencyResult.Mismatch::class.java)
    }

    @Test
    fun `a repeated fingerprint annotation must select the same provider`() {
        val handlers = listOf(ConflictingProviderBeanHandler::class.java, ConflictingProviderClassHandler::class.java)
        for (handler in handlers) {
            assertThatThrownBy { resolver.validateClass(handler) }
                .isInstanceOf(IllegalArgumentException::class.java)
                .hasMessageContaining("must select the same provider")
        }
    }

    data class Payment(
        val amount: Int,
        val currency: String,
        val traceId: String,
    )

    class PaymentFingerprintProvider : IdempotencyFingerprintProvider<Payment> {
        override fun version() = 9

        override fun fingerprint(subject: Payment) = "${subject.currency.uppercase()}:${subject.amount}"
    }

    interface FingerprintPort {
        @Idempotent(scope = "annotated")
        fun handle(
            @IdempotencyKey key: String,
            @IdempotencyFingerprint payment: Payment,
        ): IdempotencyResult<String>
    }

    class TenantFingerprintProvider : IdempotencyFingerprintProvider<String> {
        override fun fingerprint(subject: String) = subject.lowercase()
    }

    interface TenantPaymentPort {
        @Idempotent(scope = "combined")
        fun pay(
            @IdempotencyKey key: String,
            tenant: String,
            @IdempotencyFingerprint payment: Payment,
            traceId: String,
        ): IdempotencyResult<String>
    }

    open class TenantPaymentHandler : TenantPaymentPort {
        override fun pay(
            key: String,
            @IdempotencyFingerprint(provider = TenantFingerprintProvider::class) tenant: String,
            payment: Payment,
            traceId: String,
        ): IdempotencyResult<String> = IdempotencyResult.executed("created")
    }

    open class ConflictingProviderClassHandler : FingerprintPort {
        override fun handle(
            key: String,
            @IdempotencyFingerprint(provider = PaymentFingerprintProvider::class) payment: Payment,
        ): IdempotencyResult<String> = IdempotencyResult.executed("created")
    }

    open class ConflictingProviderBeanHandler : FingerprintPort {
        override fun handle(
            key: String,
            @IdempotencyFingerprint(providerBean = "payments") payment: Payment,
        ): IdempotencyResult<String> = IdempotencyResult.executed("created")
    }

    open class FingerprintHandler : FingerprintPort {
        private var executions = 0

        override fun handle(
            key: String,
            @IdempotencyFingerprint payment: Payment,
        ): IdempotencyResult<String> {
            executions++
            return IdempotencyResult.executed("created")
        }

        @Idempotent(scope = "namedFingerprint")
        open fun named(
            @IdempotencyKey key: String,
            @IdempotencyFingerprint(providerBean = "foldCase") name: String,
        ): IdempotencyResult<String> {
            executions++
            return IdempotencyResult.executed(name)
        }

        @Idempotent(scope = "voidFingerprint")
        open fun handleWithoutResult(
            @IdempotencyKey key: String,
            @IdempotencyFingerprint(providerBean = "trim") value: String,
        ) {
            executions++
        }

        open fun executions() = executions
    }

    private fun <T : Any> proxy(
        target: T,
        transactional: Boolean = false,
    ): T {
        resolver.validateClass(target.javaClass)
        val factory = ProxyFactory(target)
        factory.isProxyTargetClass = true
        if (transactional) {
            val transactionAdvice = TransactionInterceptor()
            transactionAdvice.setBeanFactory(beanFactory)
            transactionAdvice.setTransactionAttributeSource(AnnotationTransactionAttributeSource())
            transactionAdvice.afterPropertiesSet()
            factory.addAdvice(transactionAdvice)
        }
        factory.addAdvice(IdempotentMethodInterceptor(resolver, beanFactory))

        @Suppress("UNCHECKED_CAST")
        return factory.proxy as T
    }

    interface FirstPort {
        @Idempotent(scope = "first", key = "#p0")
        fun handle(id: String)
    }

    interface SecondPort {
        @Idempotent(scope = "second", key = "#p0")
        fun handle(id: String)
    }

    open class BaseHandler(
        private val jdbc: JdbcTemplate,
        private val prefix: String,
    ) {
        open fun handle(id: String) {
            jdbc.update("INSERT INTO business_effect VALUES (?)", "$prefix-$id")
        }
    }

    open class FirstHandler(
        jdbc: JdbcTemplate,
    ) : BaseHandler(jdbc, "first"),
        FirstPort

    open class SecondHandler(
        jdbc: JdbcTemplate,
    ) : BaseHandler(jdbc, "second"),
        SecondPort

    interface GenericPort<T> {
        @Idempotent(scope = "generic")
        fun handle(
            @IdempotencyKey id: T,
        )
    }

    interface StringPort : GenericPort<String>

    open class StringHandler(
        private val jdbc: JdbcTemplate,
    ) : StringPort {
        override fun handle(id: String) {
            jdbc.update("INSERT INTO business_effect VALUES (?)", id)
        }
    }

    open class QualifiedHandler(
        private val jdbc: JdbcTemplate,
    ) {
        @Transactional(transactionManager = "orders", propagation = Propagation.NOT_SUPPORTED)
        @Idempotent(scope = "qualified", key = "#p0")
        open fun handle(id: String) {
            check(TransactionSynchronizationManager.isActualTransactionActive())
            jdbc.update("INSERT INTO business_effect VALUES (?)", id)
        }
    }

    open class KeyBase {
        @Idempotent(scope = "inherited")
        open fun handle(
            @IdempotencyKey id: String,
        ) {}
    }

    open class InheritedKeyHandler(
        private val jdbc: JdbcTemplate,
    ) : KeyBase() {
        override fun handle(id: String) {
            jdbc.update("INSERT INTO business_effect VALUES (?)", id)
        }
    }

    open class RepeatedKeyHandler(
        private val jdbc: JdbcTemplate,
    ) : KeyBase() {
        override fun handle(
            @IdempotencyKey id: String,
        ) {
            jdbc.update("INSERT INTO business_effect VALUES (?)", id)
        }
    }

    open class GenericKeyBase<T> {
        @Idempotent(scope = "generic-base")
        open fun handle(
            @IdempotencyKey id: T,
        ) {}
    }

    open class IntermediateKeyBase<T> : GenericKeyBase<T>()

    open class GenericKeyHandler(
        private val jdbc: JdbcTemplate,
    ) : IntermediateKeyBase<String>() {
        override fun handle(id: String) {
            jdbc.update("INSERT INTO business_effect VALUES (?)", id)
        }
    }

    open class OverloadBase {
        open fun handle(
            @IdempotencyKey id: Int,
        ) {}
    }

    open class OverloadedKeyHandler : OverloadBase() {
        @Idempotent(scope = "overload")
        open fun handle(id: String) {}
    }

    @Idempotent(scope = "default-scope", key = "#p0")
    @Target(AnnotationTarget.FUNCTION)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class AliasedIdempotent(
        @get:AliasFor(annotation = Idempotent::class, attribute = "scope")
        val value: String = "default-scope",
    )

    open class AliasedHandler(
        private val jdbc: JdbcTemplate,
    ) {
        @AliasedIdempotent("alias-scope")
        open fun handle(id: String) {
            jdbc.update("INSERT INTO business_effect VALUES (?)", id)
        }
    }
}
