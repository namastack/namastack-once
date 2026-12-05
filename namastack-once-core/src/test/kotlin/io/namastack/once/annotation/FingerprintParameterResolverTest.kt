package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import io.namastack.once.RequestFingerprint
import org.aopalliance.intercept.MethodInterceptor
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.springframework.aop.framework.ProxyFactory
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.NoSuchBeanDefinitionException
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

class FingerprintParameterResolverTest {
    @Nested
    inner class Selection {
        @Test
        fun `Spring selects the primary provider by parameter type`() {
            val parameters = resolve(SelectionHandler::class.java, "byType", SelectionProviders::class.java)

            assertThat(fingerprint(parameters, 42)).isEqualTo(fingerprintOf("primary-42"))
        }

        @Test
        fun `a provider class selects its bean`() {
            val parameters = resolve(SelectionHandler::class.java, "byClass", SelectionProviders::class.java)

            assertThat(fingerprint(parameters, "Tenant")).isEqualTo(fingerprintOf("tenant", 3))
        }

        @Test
        fun `a provider class must be registered as a bean`() {
            assertThatThrownBy { resolve(SelectionHandler::class.java, "unregistered", SelectionProviders::class.java) }
                .isInstanceOf(NoSuchBeanDefinitionException::class.java)
        }

        @Test
        fun `a bean name selects the provider`() {
            val parameters = resolve(SelectionHandler::class.java, "byName", SelectionProviders::class.java)

            assertThat(fingerprint(parameters, " a ")).isEqualTo(fingerprintOf("a"))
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

            val parameters = resolve(SelectionHandler::class.java, "namedProxy", beanFactory)

            assertThat(AopUtils.isJdkDynamicProxy(proxy)).isTrue()
            assertThat(fingerprint(parameters, " input ")).isEqualTo(fingerprintOf("proxied:input"))
        }

        @Test
        fun `a provider class and a bean name are mutually exclusive`() {
            assertThatIllegalArgumentException()
                .isThrownBy { resolve(SelectionHandler::class.java, "classAndName", SelectionProviders::class.java) }
                .withMessageContaining("Choose provider or providerBean, not both")
        }
    }

    class SelectionHandler {
        fun byType(
            @IdempotencyFingerprint amount: Int,
        ) = amount

        fun byClass(
            @IdempotencyFingerprint(provider = TenantFingerprintProvider::class) tenant: String,
        ) = tenant

        fun unregistered(
            @IdempotencyFingerprint(provider = UnregisteredFingerprintProvider::class) value: String,
        ) = value

        fun byName(
            @IdempotencyFingerprint(providerBean = "text") value: String,
        ) = value

        fun namedProxy(
            @IdempotencyFingerprint(providerBean = "configured") value: String,
        ) = value

        fun classAndName(
            @IdempotencyFingerprint(provider = TenantFingerprintProvider::class, providerBean = "tenant") value: String,
        ) = value
    }

    class SelectionProviders {
        @Bean
        fun tenant() = TenantFingerprintProvider()

        @Bean
        fun text() = IdempotencyFingerprintProvider<String> { it.trim() }

        @Bean
        @Primary
        fun primaryNumber() = IdempotencyFingerprintProvider<Int> { "primary-$it" }

        @Bean
        fun otherNumber() = IdempotencyFingerprintProvider<Int> { "other-$it" }
    }

    class UnregisteredFingerprintProvider : IdempotencyFingerprintProvider<String> {
        override fun fingerprint(subject: String) = subject
    }

    @Nested
    inner class Compatibility {
        @Test
        fun `a provider class must accept the declared parameter type`() {
            assertThatIllegalArgumentException()
                .isThrownBy { resolve(CompatibilityHandler::class.java, "byClass", CompatibilityProviders::class.java) }
                .withMessageContaining("java.lang.String cannot accept parameter of type java.lang.Integer")
        }

        @Test
        fun `a named lambda provider must accept the declared parameter type`() {
            assertThatIllegalArgumentException()
                .isThrownBy { resolve(CompatibilityHandler::class.java, "byName", CompatibilityProviders::class.java) }
                .withMessageContaining("java.lang.String cannot accept parameter of type java.lang.Integer")
        }
    }

    class CompatibilityHandler {
        fun byClass(
            @IdempotencyFingerprint(provider = TenantFingerprintProvider::class) amount: Int,
        ) = amount

        fun byName(
            @IdempotencyFingerprint(providerBean = "text") amount: Int,
        ) = amount
    }

    class CompatibilityProviders {
        @Bean
        fun tenant() = TenantFingerprintProvider()

        @Bean
        fun text() = IdempotencyFingerprintProvider<String> { it.trim() }
    }

    @Nested
    inner class Validation {
        @Test
        fun `methods without fingerprint annotations have no parameters`() {
            assertThat(resolve(ValidationHandler::class.java, "unmarked", ValidationProviders::class.java)).isEmpty()
        }

        @Test
        fun `at most 16 parameters are accepted`() {
            assertThatIllegalArgumentException()
                .isThrownBy { resolve(ValidationHandler::class.java, "tooMany", ValidationProviders::class.java) }
                .withMessageContaining("between 1 and 16 parts")
        }

        @Test
        fun `provider versions are validated before the first invocation`() {
            assertThatIllegalArgumentException()
                .isThrownBy {
                    resolve(ValidationHandler::class.java, "invalidVersion", ValidationProviders::class.java)
                }.withMessageContaining("version must be at least 1")
        }
    }

    class ValidationHandler {
        fun unmarked(value: String) = value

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
    }

    class ValidationProviders {
        @Bean
        fun invalidVersion() = InvalidVersionFingerprintProvider()

        @Bean
        fun text() = IdempotencyFingerprintProvider<String> { it.trim() }
    }

    class InvalidVersionFingerprintProvider : IdempotencyFingerprintProvider<String> {
        override fun fingerprint(subject: String) = error("must not be called during validation")

        override fun version() = 0
    }

    @Nested
    inner class Invocation {
        @Test
        fun `several parameters supply versioned parts in signature order`() {
            val parameters = resolve(InvocationHandler::class.java, "several", InvocationProviders::class.java)

            assertThat(fingerprint(parameters, " a ", "ignored", 42, "Tenant")).isEqualTo(
                RequestFingerprint
                    .builder()
                    .add("a")
                    .add("number-42")
                    .add("tenant", 3)
                    .build(),
            )
        }

        @Test
        fun `a null argument is passed to the provider`() {
            val parameters = resolve(InvocationHandler::class.java, "nullable", InvocationProviders::class.java)

            assertThat(fingerprint(parameters, "key", null)).isEqualTo(fingerprintOf("none"))
            assertThat(fingerprint(parameters, "key", "a")).isEqualTo(fingerprintOf("a"))
        }
    }

    class InvocationHandler {
        fun several(
            @IdempotencyFingerprint(providerBean = "text") first: String,
            unmarked: String,
            @IdempotencyFingerprint amount: Int,
            @IdempotencyFingerprint(provider = TenantFingerprintProvider::class) tenant: String,
        ) = "$first-$unmarked-$amount-$tenant"

        fun nullable(
            key: String,
            @IdempotencyFingerprint(providerBean = "optional") value: String?,
        ) = "$key-$value"
    }

    class InvocationProviders {
        @Bean
        fun tenant() = TenantFingerprintProvider()

        @Bean
        fun text() = IdempotencyFingerprintProvider<String> { it.trim() }

        @Bean
        fun number() = IdempotencyFingerprintProvider<Int> { "number-$it" }

        @Bean
        fun optional() = IdempotencyFingerprintProvider<String?> { it ?: "none" }
    }

    class TenantFingerprintProvider : IdempotencyFingerprintProvider<String> {
        override fun fingerprint(subject: String) = subject.lowercase()

        override fun version() = 3
    }

    private fun resolve(
        handler: Class<*>,
        methodName: String,
        providers: Class<*>,
    ): List<FingerprintParameter> =
        AnnotationConfigApplicationContext(providers).use { context ->
            resolve(handler, methodName, context.beanFactory)
        }

    private fun resolve(
        handler: Class<*>,
        methodName: String,
        beanFactory: ConfigurableListableBeanFactory,
    ): List<FingerprintParameter> {
        val method = handler.methods.single { it.name == methodName && !it.isBridge }

        return FingerprintParameterResolver(beanFactory).resolve(listOf(method), handler)
    }

    private fun fingerprint(
        parameters: List<FingerprintParameter>,
        vararg arguments: Any?,
    ): RequestFingerprint {
        val builder = RequestFingerprint.builder()
        parameters.forEach { it.addPart(builder, arrayOf(*arguments)) }

        return builder.build()
    }

    private fun fingerprintOf(
        value: String,
        version: Int = 1,
    ): RequestFingerprint = RequestFingerprint.builder().add(value, version).build()
}
