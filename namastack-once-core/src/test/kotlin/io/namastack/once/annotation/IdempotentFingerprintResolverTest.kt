package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import io.namastack.once.RequestFingerprint
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalArgumentException
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

class IdempotentFingerprintResolverTest {
    @Test
    fun `a named lambda provider must accept the declared parameter type`() {
        AnnotationConfigApplicationContext(Providers::class.java).use { context ->
            val resolver = IdempotentFingerprintResolver(context.beanFactory)
            val method = Handler::class.java.getDeclaredMethod("named", Int::class.java)

            assertThatIllegalArgumentException()
                .isThrownBy { resolver.resolve(listOf(method), Handler::class.java) }
                .withMessageContaining("java.lang.String cannot accept parameter of type java.lang.Integer")
        }
    }

    @Test
    fun `Spring selects the primary provider for a boxed primitive parameter`() {
        AnnotationConfigApplicationContext(Providers::class.java).use { context ->
            val resolver = IdempotentFingerprintResolver(context.beanFactory)
            val method = Handler::class.java.getDeclaredMethod("inferred", String::class.java, Int::class.java)

            val parameter = requireNotNull(resolver.resolve(listOf(method), Handler::class.java))

            assertThat(parameter.computeFingerprint(arrayOf("key", 42))).isEqualTo(RequestFingerprint("primary-42"))
        }
    }

    class Providers {
        @Bean
        fun text() = IdempotencyFingerprintProvider<String> { it.trim() }

        @Bean
        @Primary
        fun primaryNumber() = IdempotencyFingerprintProvider<Int> { "primary-$it" }

        @Bean
        fun otherNumber() = IdempotencyFingerprintProvider<Int> { "other-$it" }
    }

    class Handler {
        fun named(
            @IdempotencyFingerprint(providerBean = "text") amount: Int,
        ) = amount

        fun inferred(
            key: String,
            @IdempotencyFingerprint amount: Int,
        ) = "$key-$amount"
    }
}
