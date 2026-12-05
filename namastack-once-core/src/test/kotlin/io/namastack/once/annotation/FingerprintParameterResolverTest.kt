package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import io.namastack.once.RequestFingerprint
import org.aopalliance.intercept.MethodInterceptor
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.springframework.aop.framework.ProxyFactory
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.NoSuchBeanDefinitionException
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

class FingerprintParameterResolverTest {
    @Test
    fun `a named lambda provider must accept the declared parameter type`() {
        AnnotationConfigApplicationContext(Providers::class.java).use { context ->
            val resolver = FingerprintParameterResolver(context.beanFactory)
            val method = Handler::class.java.getDeclaredMethod("namedIncompatible", Int::class.java)

            assertThatIllegalArgumentException()
                .isThrownBy { resolver.resolve(listOf(method), Handler::class.java) }
                .withMessageContaining("java.lang.String cannot accept parameter of type java.lang.Integer")
        }
    }

    @Test
    fun `Spring selects the primary provider for a boxed primitive parameter`() {
        AnnotationConfigApplicationContext(Providers::class.java).use { context ->
            val resolver = FingerprintParameterResolver(context.beanFactory)
            val method = Handler::class.java.getDeclaredMethod("inferred", String::class.java, Int::class.java)

            val parameters = resolver.resolve(listOf(method), Handler::class.java)

            assertThat(
                fingerprint(parameters, "key", 42),
            ).isEqualTo(RequestFingerprint.builder().add("primary-42").build())
        }
    }

    @Test
    fun `a named provider uses the registered JDK proxy and invokes its advice`() {
        val proxyFactory = ProxyFactory(IdempotencyFingerprintProvider<String> { it.trim() })
        proxyFactory.setInterfaces(IdempotencyFingerprintProvider::class.java)
        proxyFactory.addAdvice(
            MethodInterceptor { invocation ->
                val value = invocation.proceed()
                if (invocation.method.name == "fingerprint") "proxied:$value" else value
            },
        )
        val proxy = proxyFactory.proxy
        val beanFactory = DefaultListableBeanFactory()
        beanFactory.registerSingleton("configured", proxy)
        val resolver = FingerprintParameterResolver(beanFactory)
        val method = Handler::class.java.getDeclaredMethod("namedProxy", String::class.java)
        val parameters = resolver.resolve(listOf(method), Handler::class.java)

        assertThat(AopUtils.isJdkDynamicProxy(proxy)).isTrue()
        assertThat(
            fingerprint(parameters, " input "),
        ).isEqualTo(RequestFingerprint.builder().add("proxied:input").build())
    }

    @Test
    fun `several parameters supply versioned parts in signature order`() {
        val parameters = resolve("several")

        assertThat(fingerprint(parameters, " a ", "ignored", 42, "Tenant")).isEqualTo(
            RequestFingerprint
                .builder()
                .add("a")
                .add("primary-42")
                .add("tenant", 3)
                .build(),
        )
    }

    @Test
    fun `methods without fingerprint annotations have no parameters`() {
        assertThat(resolve("unmarked")).isEmpty()
    }

    @Test
    fun `a provider class must be registered as a bean`() {
        assertThatThrownBy { resolve("unregistered") }.isInstanceOf(NoSuchBeanDefinitionException::class.java)
    }

    @Test
    fun `a provider class must accept the declared parameter type`() {
        assertThatIllegalArgumentException()
            .isThrownBy { resolve("incompatible") }
            .withMessageContaining("java.lang.String cannot accept parameter of type java.lang.Integer")
    }

    @Test
    fun `a provider class and a bean name are mutually exclusive`() {
        assertThatIllegalArgumentException()
            .isThrownBy { resolve("ambiguous") }
            .withMessageContaining("Choose provider or providerBean, not both")
    }

    @Test
    fun `part limit and provider versions are validated before the first invocation`() {
        assertThatIllegalArgumentException()
            .isThrownBy { resolve("tooMany") }
            .withMessageContaining("between 1 and 16 parts")
        assertThatIllegalArgumentException()
            .isThrownBy { resolve("invalidVersion") }
            .withMessageContaining("version must be at least 1")
    }

    @Test
    fun `a null argument is passed to the provider`() {
        val parameters = resolve("nullable")

        assertThat(fingerprint(parameters, "key", null)).isEqualTo(RequestFingerprint.builder().add("none").build())
        assertThat(fingerprint(parameters, "key", "a")).isEqualTo(RequestFingerprint.builder().add("a").build())
    }

    private fun resolve(methodName: String): List<FingerprintParameter> =
        AnnotationConfigApplicationContext(Providers::class.java).use { context ->
            val method = Handler::class.java.declaredMethods.single { it.name == methodName }

            FingerprintParameterResolver(context.beanFactory).resolve(listOf(method), Handler::class.java)
        }

    private fun fingerprint(
        parameters: List<FingerprintParameter>,
        vararg arguments: Any?,
    ): RequestFingerprint {
        val builder = RequestFingerprint.builder()
        parameters.forEach { it.addPart(builder, arrayOf(*arguments)) }

        return builder.build()
    }

    class TenantFingerprintProvider : IdempotencyFingerprintProvider<String> {
        override fun fingerprint(subject: String) = subject.lowercase()

        override fun version() = 3
    }

    class InvalidVersionFingerprintProvider : IdempotencyFingerprintProvider<String> {
        override fun fingerprint(subject: String) = error("must not be called during validation")

        override fun version() = 0
    }

    class UnregisteredFingerprintProvider : IdempotencyFingerprintProvider<String> {
        override fun fingerprint(subject: String) = subject
    }

    class Providers {
        @Bean
        fun tenant() = TenantFingerprintProvider()

        @Bean
        fun invalidVersion() = InvalidVersionFingerprintProvider()

        @Bean
        fun optional() = IdempotencyFingerprintProvider<String?> { it ?: "none" }

        @Bean
        fun text() = IdempotencyFingerprintProvider<String> { it.trim() }

        @Bean
        @Primary
        fun primaryNumber() = IdempotencyFingerprintProvider<Int> { "primary-$it" }

        @Bean
        fun otherNumber() = IdempotencyFingerprintProvider<Int> { "other-$it" }
    }

    class Handler {
        fun several(
            @IdempotencyFingerprint(providerBean = "text") first: String,
            unmarked: String,
            @IdempotencyFingerprint amount: Int,
            @IdempotencyFingerprint(provider = TenantFingerprintProvider::class) tenant: String,
        ) = "$first-$unmarked-$amount-$tenant"

        fun unmarked(value: String) = value

        fun nullable(
            key: String,
            @IdempotencyFingerprint(providerBean = "optional") value: String?,
        ) = "$key-$value"

        fun unregistered(
            @IdempotencyFingerprint(provider = UnregisteredFingerprintProvider::class) value: String,
        ) = value

        fun incompatible(
            @IdempotencyFingerprint(provider = TenantFingerprintProvider::class) amount: Int,
        ) = amount

        fun ambiguous(
            @IdempotencyFingerprint(provider = TenantFingerprintProvider::class, providerBean = "tenant") value: String,
        ) = value

        fun invalidVersion(
            @IdempotencyFingerprint(provider = InvalidVersionFingerprintProvider::class) value: String,
        ) = value

        @Suppress("UNUSED_PARAMETER")
        fun tooMany(
            @IdempotencyFingerprint(providerBean = "text") p1: String,
            @IdempotencyFingerprint(providerBean = "text") p2: String,
            @IdempotencyFingerprint(providerBean = "text") p3: String,
            @IdempotencyFingerprint(providerBean = "text") p4: String,
            @IdempotencyFingerprint(providerBean = "text") p5: String,
            @IdempotencyFingerprint(providerBean = "text") p6: String,
            @IdempotencyFingerprint(providerBean = "text") p7: String,
            @IdempotencyFingerprint(providerBean = "text") p8: String,
            @IdempotencyFingerprint(providerBean = "text") p9: String,
            @IdempotencyFingerprint(providerBean = "text") p10: String,
            @IdempotencyFingerprint(providerBean = "text") p11: String,
            @IdempotencyFingerprint(providerBean = "text") p12: String,
            @IdempotencyFingerprint(providerBean = "text") p13: String,
            @IdempotencyFingerprint(providerBean = "text") p14: String,
            @IdempotencyFingerprint(providerBean = "text") p15: String,
            @IdempotencyFingerprint(providerBean = "text") p16: String,
            @IdempotencyFingerprint(providerBean = "text") p17: String,
        ) = Unit

        fun namedProxy(
            @IdempotencyFingerprint(providerBean = "configured") value: String,
        ) = value

        fun namedIncompatible(
            @IdempotencyFingerprint(providerBean = "text") amount: Int,
        ) = amount

        fun inferred(
            key: String,
            @IdempotencyFingerprint amount: Int,
        ) = "$key-$amount"
    }
}
